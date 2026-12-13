"use strict";

const crypto = require("node:crypto");
const {
  stripSensitiveFieldsDeep,
  toFirestoreRestFields,
  toFirestoreRestValue,
  fromFirestoreRestFields,
} = require("./audit-logger");

function safeDocIdFromKey(key) {
  return crypto.createHash("sha256").update(String(key), "utf8").digest("hex");
}

function docIdFromName(docName) {
  if (typeof docName !== "string") return "";
  const idx = docName.lastIndexOf("/");
  return idx >= 0 ? docName.slice(idx + 1) : docName;
}

/**
 * Shared in-memory store for multi-instance / restart unit tests without live Firestore.
 */
function createMemoryBackedStore(initialData = {}) {
  const sessions = initialData.sessions || new Map();
  const throttles = initialData.throttles || new Map();
  const auditLogs = initialData.auditLogs || [];
  const payments = initialData.payments || new Map();
  let adminCredentials = initialData.adminCredentials ? { ...initialData.adminCredentials } : null;

  // Simple async mutex chain per key to prevent check-then-act races under concurrent calls
  const keyLocks = new Map();
  async function withLock(lockKey, fn) {
    const prev = keyLocks.get(lockKey) || Promise.resolve();
    let release;
    const next = new Promise((resolve) => {
      release = resolve;
    });
    const chained = prev.then(() => next);
    keyLocks.set(lockKey, chained);
    await prev;
    try {
      return await fn();
    } finally {
      release();
      if (keyLocks.get(lockKey) === chained) {
        keyLocks.delete(lockKey);
      }
    }
  }

  return {
    mode: "memory-shared",
    async getSession(sessionId) {
      const rec = sessions.get(sessionId);
      return rec ? { ...rec } : null;
    },
    async setSession(sessionId, record) {
      sessions.set(sessionId, { ...record });
    },
    async touchSession(sessionId, lastActivityAtMs) {
      const rec = sessions.get(sessionId);
      if (!rec) return false;
      sessions.set(sessionId, { ...rec, lastActivityAtMs });
      return true;
    },
    async deleteSession(sessionId) {
      sessions.delete(sessionId);
    },
    async deleteAllSessions() {
      sessions.clear();
    },
    async getSessionCount() {
      return sessions.size;
    },
    async getThrottle(key) {
      const state = throttles.get(key);
      return state
        ? { failures: [...(state.failures || [])], lockedUntilMs: Number(state.lockedUntilMs || 0) }
        : null;
    },
    async recordFailedAttempt(key, { nowMs, attemptWindowMs, maxFailedAttempts, lockoutMs }) {
      return withLock(`throttle:${key}`, async () => {
        const current = throttles.get(key) || { failures: [], lockedUntilMs: 0 };
        const failures = (current.failures || []).filter((ts) => nowMs - ts <= attemptWindowMs);
        failures.push(nowMs);
        let lockedUntilMs = Number(current.lockedUntilMs || 0);
        let triggeredLock = false;
        if (failures.length >= maxFailedAttempts) {
          lockedUntilMs = nowMs + lockoutMs;
          triggeredLock = true;
        }
        throttles.set(key, { failures, lockedUntilMs });
        return { triggeredLock, state: { failures, lockedUntilMs } };
      });
    },
    async clearThrottle(key) {
      throttles.delete(key);
    },
    async appendAuditLog(doc) {
      const clean = stripSensitiveFieldsDeep(doc);
      const entry = {
        id: crypto.randomUUID(),
        timestamp: clean.timestampIso,
        details: clean.reason,
        ip: clean.clientIp,
        ...clean,
      };
      auditLogs.unshift(entry);
      if (auditLogs.length > 500) auditLogs.length = 500;
      return entry;
    },
    async listAuditLogs(limit = 100) {
      return auditLogs.slice(0, limit).map((e) => stripSensitiveFieldsDeep({ ...e }));
    },
    async getPaymentById(paymentId) {
      const rec = payments.get(paymentId);
      return rec ? { id: paymentId, ...rec } : null;
    },
    async findPaymentByReference(referenceNormalized) {
      const target = String(referenceNormalized || "").trim().toUpperCase();
      for (const [id, rec] of payments.entries()) {
        const recRef = String(rec.referenceNormalized || rec.reference || "")
          .trim()
          .toUpperCase();
        if (recRef === target) {
          return { id, ...rec };
        }
      }
      return null;
    },
    seedPayment(paymentId, record) {
      payments.set(paymentId, { ...record });
    },
    async getAdminCredentials() {
      return adminCredentials ? { ...adminCredentials } : null;
    },
    async setAdminCredentials(record) {
      return withLock("admin_security:credentials", async () => {
        adminCredentials = { ...record };
        return { ...adminCredentials };
      });
    },
    async bootstrapAdminCredentials(record) {
      return withLock("admin_security:credentials", async () => {
        if (adminCredentials && adminCredentials.passwordHash) {
          return { created: false };
        }
        adminCredentials = { ...record };
        return { created: true, record: { ...adminCredentials } };
      });
    },
  };
}

/**
 * Firestore Emulator REST-backed store (`FIRESTORE_EMULATOR_HOST`).
 */
function createFirestoreEmulatorStore({ emulatorHost, projectId, databaseId }) {
  const host = String(emulatorHost || "").replace(/^https?:\/\//, "").trim();
  const baseUrl = `http://${host}/v1/projects/${encodeURIComponent(projectId)}/databases/${encodeURIComponent(databaseId)}/documents`;

  async function getDoc(collection, docId) {
    const url = `${baseUrl}/${encodeURIComponent(collection)}/${encodeURIComponent(docId)}`;
    const resp = await fetch(url, {
      method: "GET",
      headers: { Authorization: "Bearer owner" },
    });
    if (resp.status === 404) return null;
    if (!resp.ok) {
      throw new Error(`Firestore emulator GET ${collection}/${docId} failed (${resp.status})`);
    }
    const json = await resp.json();
    return { id: docIdFromName(json.name), ...fromFirestoreRestFields(json.fields || {}) };
  }

  async function setDoc(collection, docId, data) {
    const url = `${baseUrl}/${encodeURIComponent(collection)}/${encodeURIComponent(docId)}`;
    const resp = await fetch(url, {
      method: "PATCH",
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer owner",
      },
      body: JSON.stringify({ fields: toFirestoreRestFields(data) }),
    });
    if (!resp.ok) {
      const errText = await resp.text().catch(() => "");
      throw new Error(`Firestore emulator PATCH ${collection}/${docId} failed (${resp.status}): ${errText}`);
    }
  }

  async function deleteDoc(collection, docId) {
    const url = `${baseUrl}/${encodeURIComponent(collection)}/${encodeURIComponent(docId)}`;
    const resp = await fetch(url, {
      method: "DELETE",
      headers: { Authorization: "Bearer owner" },
    });
    if (resp.status === 404) return;
    if (!resp.ok) {
      throw new Error(`Firestore emulator DELETE ${collection}/${docId} failed (${resp.status})`);
    }
  }

  return {
    mode: "firestore-emulator",
    async getSession(sessionId) {
      return getDoc("admin_sessions", safeDocIdFromKey(sessionId));
    },
    async setSession(sessionId, record) {
      await setDoc("admin_sessions", safeDocIdFromKey(sessionId), record);
    },
    async touchSession(sessionId, lastActivityAtMs) {
      const existing = await getDoc("admin_sessions", safeDocIdFromKey(sessionId));
      if (!existing) return false;
      const { id: _id, ...rest } = existing;
      await setDoc("admin_sessions", safeDocIdFromKey(sessionId), {
        ...rest,
        lastActivityAtMs,
      });
      return true;
    },
    async deleteSession(sessionId) {
      await deleteDoc("admin_sessions", safeDocIdFromKey(sessionId));
    },
    async deleteAllSessions() {
      const url = `${baseUrl}/admin_sessions?pageSize=200`;
      const resp = await fetch(url, { headers: { Authorization: "Bearer owner" } });
      if (!resp.ok) return;
      const json = await resp.json();
      for (const doc of json.documents || []) {
        await deleteDoc("admin_sessions", docIdFromName(doc.name));
      }
    },
    async getThrottle(key) {
      return getDoc("admin_login_throttle", safeDocIdFromKey(key));
    },
    async recordFailedAttempt(key, { nowMs, attemptWindowMs, maxFailedAttempts, lockoutMs }) {
      const docId = safeDocIdFromKey(key);
      const current = (await getDoc("admin_login_throttle", docId)) || {
        failures: [],
        lockedUntilMs: 0,
      };
      const failures = (Array.isArray(current.failures) ? current.failures : [])
        .map(Number)
        .filter((ts) => Number.isFinite(ts) && nowMs - ts <= attemptWindowMs);
      failures.push(nowMs);
      let lockedUntilMs = Number(current.lockedUntilMs || 0);
      let triggeredLock = false;
      if (failures.length >= maxFailedAttempts) {
        lockedUntilMs = nowMs + lockoutMs;
        triggeredLock = true;
      }
      await setDoc("admin_login_throttle", docId, { failures, lockedUntilMs });
      return { triggeredLock, state: { failures, lockedUntilMs } };
    },
    async clearThrottle(key) {
      await deleteDoc("admin_login_throttle", safeDocIdFromKey(key));
    },
    async appendAuditLog(doc) {
      const clean = stripSensitiveFieldsDeep(doc);
      const fields = toFirestoreRestFields(clean);
      fields.createdAt = { timestampValue: clean.timestampIso || new Date().toISOString() };
      const resp = await fetch(`${baseUrl}/admin_auth_audit`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: "Bearer owner",
        },
        body: JSON.stringify({ fields }),
      });
      if (!resp.ok) {
        const errText = await resp.text().catch(() => "");
        throw new Error(`Firestore emulator audit write failed (${resp.status}): ${errText}`);
      }
      const created = await resp.json();
      return {
        id: docIdFromName(created.name),
        timestamp: clean.timestampIso,
        details: clean.reason,
        ip: clean.clientIp,
        ...clean,
      };
    },
    async listAuditLogs(limit = 100) {
      const queryUrl = `http://${host}/v1/projects/${encodeURIComponent(projectId)}/databases/${encodeURIComponent(databaseId)}/documents:runQuery`;
      const resp = await fetch(queryUrl, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: "Bearer owner",
        },
        body: JSON.stringify({
          structuredQuery: {
            from: [{ collectionId: "admin_auth_audit" }],
            orderBy: [{ field: { fieldPath: "createdAt" }, direction: "DESCENDING" }],
            limit,
          },
        }),
      });
      if (!resp.ok) {
        throw new Error(`Firestore emulator listAuditLogs failed (${resp.status})`);
      }
      const rows = await resp.json();
      return (Array.isArray(rows) ? rows : [])
        .filter((row) => row.document)
        .map((row) => {
          const decoded = fromFirestoreRestFields(row.document.fields || {});
          return stripSensitiveFieldsDeep({
            id: docIdFromName(row.document.name),
            timestamp: decoded.timestampIso || "",
            details: decoded.reason || "",
            ip: decoded.clientIp || "",
            ...decoded,
          });
        });
    },
    async getPaymentById(paymentId) {
      if (!paymentId) return null;
      return getDoc("payments", paymentId);
    },
    async findPaymentByReference(referenceNormalized) {
      const queryUrl = `http://${host}/v1/projects/${encodeURIComponent(projectId)}/databases/${encodeURIComponent(databaseId)}/documents:runQuery`;
      const resp = await fetch(queryUrl, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: "Bearer owner",
        },
        body: JSON.stringify({
          structuredQuery: {
            from: [{ collectionId: "payments" }],
            where: {
              fieldFilter: {
                field: { fieldPath: "referenceNormalized" },
                op: "EQUAL",
                value: toFirestoreRestValue(String(referenceNormalized || "").trim().toUpperCase()),
              },
            },
            limit: 5,
          },
        }),
      });
      if (!resp.ok) {
        throw new Error(`Firestore emulator findPaymentByReference failed (${resp.status})`);
      }
      const rows = await resp.json();
      const first = (Array.isArray(rows) ? rows : []).find((row) => row.document);
      if (!first) return null;
      return {
        id: docIdFromName(first.document.name),
        ...fromFirestoreRestFields(first.document.fields || {}),
      };
    },
    async getAdminCredentials() {
      return getDoc("admin_security", "credentials");
    },
    async setAdminCredentials(record) {
      await setDoc("admin_security", "credentials", record);
      return { id: "credentials", ...record };
    },
    async bootstrapAdminCredentials(record) {
      const existing = await getDoc("admin_security", "credentials");
      if (existing && existing.passwordHash) {
        return { created: false };
      }
      await setDoc("admin_security", "credentials", record);
      return { created: true, record: { id: "credentials", ...record } };
    },
  };
}

/**
 * Production Firebase Admin Firestore-backed store.
 */
function createFirebaseAdminFirestoreStore({ firestoreDb, FieldValue }) {
  return {
    mode: "firebase-admin-firestore",
    async getSession(sessionId) {
      const snap = await firestoreDb.collection("admin_sessions").doc(safeDocIdFromKey(sessionId)).get();
      return snap.exists ? { id: snap.id, ...snap.data() } : null;
    },
    async setSession(sessionId, record) {
      await firestoreDb.collection("admin_sessions").doc(safeDocIdFromKey(sessionId)).set(record);
    },
    async touchSession(sessionId, lastActivityAtMs) {
      const ref = firestoreDb.collection("admin_sessions").doc(safeDocIdFromKey(sessionId));
      return firestoreDb.runTransaction(async (tx) => {
        const snap = await tx.get(ref);
        if (!snap.exists) return false;
        tx.update(ref, { lastActivityAtMs });
        return true;
      });
    },
    async deleteSession(sessionId) {
      await firestoreDb.collection("admin_sessions").doc(safeDocIdFromKey(sessionId)).delete();
    },
    async deleteAllSessions() {
      const snap = await firestoreDb.collection("admin_sessions").limit(200).get();
      if (snap.empty) return;
      const batch = firestoreDb.batch();
      snap.docs.forEach((doc) => batch.delete(doc.ref));
      await batch.commit();
    },
    async getThrottle(key) {
      const snap = await firestoreDb.collection("admin_login_throttle").doc(safeDocIdFromKey(key)).get();
      if (!snap.exists) return null;
      const data = snap.data() || {};
      return {
        failures: Array.isArray(data.failures) ? data.failures.map(Number) : [],
        lockedUntilMs: Number(data.lockedUntilMs || 0),
      };
    },
    async recordFailedAttempt(key, { nowMs, attemptWindowMs, maxFailedAttempts, lockoutMs }) {
      const ref = firestoreDb.collection("admin_login_throttle").doc(safeDocIdFromKey(key));
      return firestoreDb.runTransaction(async (tx) => {
        const snap = await tx.get(ref);
        const current = snap.exists ? snap.data() || {} : {};
        const failures = (Array.isArray(current.failures) ? current.failures : [])
          .map(Number)
          .filter((ts) => Number.isFinite(ts) && nowMs - ts <= attemptWindowMs);
        failures.push(nowMs);
        let lockedUntilMs = Number(current.lockedUntilMs || 0);
        let triggeredLock = false;
        if (failures.length >= maxFailedAttempts) {
          lockedUntilMs = nowMs + lockoutMs;
          triggeredLock = true;
        }
        tx.set(ref, { failures, lockedUntilMs });
        return { triggeredLock, state: { failures, lockedUntilMs } };
      });
    },
    async clearThrottle(key) {
      await firestoreDb.collection("admin_login_throttle").doc(safeDocIdFromKey(key)).delete();
    },
    async appendAuditLog(doc) {
      const clean = stripSensitiveFieldsDeep(doc);
      const ref = await firestoreDb.collection("admin_auth_audit").add({
        ...clean,
        createdAt: FieldValue ? FieldValue.serverTimestamp() : new Date(clean.timestampIso || Date.now()),
      });
      return {
        id: ref.id,
        timestamp: clean.timestampIso,
        details: clean.reason,
        ip: clean.clientIp,
        ...clean,
      };
    },
    async listAuditLogs(limit = 100) {
      const snap = await firestoreDb
        .collection("admin_auth_audit")
        .orderBy("createdAt", "desc")
        .limit(limit)
        .get();
      return snap.docs.map((doc) => {
        const data = doc.data() || {};
        return stripSensitiveFieldsDeep({
          id: doc.id,
          timestamp: data.timestampIso || "",
          details: data.reason || "",
          ip: data.clientIp || "",
          eventType: data.eventType || "",
          outcome: data.outcome || "",
          targetUid: data.targetUid || "",
          identityMatched: Boolean(data.identityMatched ?? data.usernameMatched),
          reason: data.reason || "",
          clientIp: data.clientIp || "",
          deviceInfo: data.deviceInfo || {},
          timestampIso: data.timestampIso || "",
        });
      });
    },
    async getPaymentById(paymentId) {
      if (!paymentId) return null;
      const snap = await firestoreDb.collection("payments").doc(paymentId).get();
      return snap.exists ? { id: snap.id, ...snap.data() } : null;
    },
    async findPaymentByReference(referenceNormalized) {
      const snap = await firestoreDb
        .collection("payments")
        .where("referenceNormalized", "==", String(referenceNormalized || "").trim().toUpperCase())
        .limit(5)
        .get();
      if (snap.empty) return null;
      const doc = snap.docs[0];
      return { id: doc.id, ...doc.data() };
    },
    async getAdminCredentials() {
      const snap = await firestoreDb.collection("admin_security").doc("credentials").get();
      return snap.exists ? { id: snap.id, ...snap.data() } : null;
    },
    async setAdminCredentials(record) {
      const ref = firestoreDb.collection("admin_security").doc("credentials");
      await ref.set(record, { merge: false });
      return { id: "credentials", ...record };
    },
    async bootstrapAdminCredentials(record) {
      const ref = firestoreDb.collection("admin_security").doc("credentials");
      return firestoreDb.runTransaction(async (tx) => {
        const snap = await tx.get(ref);
        if (snap.exists && snap.data()?.passwordHash) {
          return { created: false };
        }
        tx.set(ref, record);
        return { created: true, record: { id: "credentials", ...record } };
      });
    },
  };
}

module.exports = {
  safeDocIdFromKey,
  createMemoryBackedStore,
  createFirestoreEmulatorStore,
  createFirebaseAdminFirestoreStore,
};
