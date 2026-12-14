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

function stripRawNinKeys(obj) {
  const copy = { ...(obj || {}) };
  delete copy.nin;
  delete copy.rawNin;
  delete copy.newNin;
  delete copy.oldNin;
  delete copy.ninNumber;
  delete copy.nationalId;
  delete copy.nationalIdentificationNumber;
  return copy;
}

function sanitizeDirectoryPayload(obj) {
  const copy = stripRawNinKeys(obj);
  delete copy.ninHmac;
  delete copy.ninLast4;
  delete copy.ninVerified;
  return copy;
}

/**
 * Shared in-memory store for multi-instance / restart unit tests without live Firestore.
 */
function createMemoryBackedStore(initialData = {}) {
  const sessions = initialData.sessions || new Map();
  const throttles = initialData.throttles || new Map();
  const auditLogs = initialData.auditLogs || [];
  const payments = initialData.payments || new Map();
  const users = initialData.users || new Map();
  const directory = initialData.directory || new Map();
  const studentNinIndex = initialData.studentNinIndex || new Map();
  const activityLogs = initialData.activityLogs || [];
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
    seedUserProfile(uid, record) {
      users.set(uid, { ...stripRawNinKeys(record) });
    },
    seedNinIndex(ninHmac, record) {
      studentNinIndex.set(ninHmac, { ...record });
    },
    async getUserProfile(uid) {
      const rec = users.get(uid);
      return rec ? { id: uid, ...rec } : null;
    },
    async getDirectoryEntry(uid) {
      const rec = directory.get(uid);
      return rec ? { id: uid, ...rec } : null;
    },
    async getNinIndexEntry(ninHmac) {
      const rec = studentNinIndex.get(ninHmac);
      return rec ? { id: ninHmac, ...rec } : null;
    },
    async listActivityLogs() {
      return activityLogs.map((a) => ({ ...a }));
    },
    async registerStudentWithNin({ uid, ninHmac, ninLast4, userProfile, directoryEntry, activityLog, nowMs }) {
      return withLock("nin_tx:global", async () => {
        const existingUser = users.get(uid);
        if (existingUser) {
          return {
            ok: false,
            statusCode: 409,
            code: "USER_ALREADY_REGISTERED",
            error:
              existingUser.ninVerified === true
                ? "This account is already registered with a verified NIN."
                : "This account already has an existing profile. Sign in and use one-time legacy NIN verification instead of re-registering.",
          };
        }
        const existingIdx = studentNinIndex.get(ninHmac);
        if (existingIdx && (existingIdx.uid !== uid || existingIdx.active !== false)) {
          return {
            ok: false,
            statusCode: 409,
            code: "DUPLICATE_NIN",
            error: "This National Identification Number (NIN) is already registered to another student account. Multiple accounts with the same NIN are not permitted.",
          };
        }
        const nowDate = new Date(nowMs || Date.now());
        studentNinIndex.set(ninHmac, {
          uid,
          ninLast4,
          active: true,
          createdAt: nowDate,
          updatedAt: nowDate,
        });
        const cleanProfile = {
          ...stripRawNinKeys(userProfile),
          userId: uid,
          ninHmac,
          ninLast4,
          ninVerified: true,
          createdAt: nowDate,
          updatedAt: nowDate,
        };
        users.set(uid, cleanProfile);
        if (directoryEntry) {
          directory.set(uid, {
            ...sanitizeDirectoryPayload(directoryEntry),
            userId: uid,
            lastSeenAt: nowDate,
            updatedAt: nowDate,
          });
        }
        if (activityLog) {
          activityLogs.unshift({
            id: `act_${crypto.randomUUID().replace(/-/g, "").slice(0, 16)}`,
            ...stripSensitiveFieldsDeep(stripRawNinKeys(activityLog)),
            createdAt: nowDate,
          });
        }
        return { ok: true, uid, ninLast4, ninVerified: true };
      });
    },
    async linkLegacyStudentNin({ uid, ninHmac, ninLast4, activityLog, nowMs }) {
      return withLock("nin_tx:global", async () => {
        const existingUser = users.get(uid);
        if (!existingUser) {
          return {
            ok: false,
            statusCode: 404,
            code: "STUDENT_NOT_FOUND",
            error: "Student profile not found.",
          };
        }
        if (existingUser.role && existingUser.role !== "student") {
          return {
            ok: false,
            statusCode: 403,
            code: "INVALID_ROLE",
            error: "Only student accounts can link a student NIN.",
          };
        }
        if (existingUser.ninVerified === true) {
          return {
            ok: false,
            statusCode: 409,
            code: "STUDENT_ALREADY_VERIFIED",
            error: "This student account already has a verified NIN linked. Contact an administrator for NIN corrections.",
          };
        }
        const existingIdx = studentNinIndex.get(ninHmac);
        if (existingIdx && existingIdx.uid !== uid) {
          return {
            ok: false,
            statusCode: 409,
            code: "DUPLICATE_NIN",
            error: "This National Identification Number (NIN) is already registered to another student account. Multiple accounts with the same NIN are not permitted.",
          };
        }
        const nowDate = new Date(nowMs || Date.now());
        studentNinIndex.set(ninHmac, {
          uid,
          ninLast4,
          active: true,
          createdAt: existingIdx?.createdAt || nowDate,
          updatedAt: nowDate,
        });
        users.set(uid, {
          ...existingUser,
          ninHmac,
          ninLast4,
          ninVerified: true,
          updatedAt: nowDate,
        });
        if (activityLog) {
          activityLogs.unshift({
            id: `act_${crypto.randomUUID().replace(/-/g, "").slice(0, 16)}`,
            ...stripSensitiveFieldsDeep(stripRawNinKeys(activityLog)),
            createdAt: nowDate,
          });
        }
        return { ok: true, uid, ninLast4, ninVerified: true };
      });
    },
    async correctStudentNinAdmin({ targetUid, newNinHmac, newNinLast4, activityLog, nowMs }) {
      return withLock("nin_tx:global", async () => {
        const existingUser = users.get(targetUid);
        if (!existingUser) {
          return {
            ok: false,
            statusCode: 404,
            code: "STUDENT_NOT_FOUND",
            error: "Target student profile not found.",
          };
        }
        if (existingUser.role && existingUser.role !== "student") {
          return {
            ok: false,
            statusCode: 400,
            code: "INVALID_TARGET_ROLE",
            error: "NIN correction applies only to student accounts.",
          };
        }
        const existingNewIdx = studentNinIndex.get(newNinHmac);
        if (existingNewIdx && existingNewIdx.uid !== targetUid) {
          return {
            ok: false,
            statusCode: 409,
            code: "DUPLICATE_NIN",
            error: "Cannot reassign: the new National Identification Number (NIN) is already registered to another student account.",
          };
        }
        const oldNinHmac = typeof existingUser.ninHmac === "string" ? existingUser.ninHmac.trim() : "";
        let previousNinCleared = false;
        if (oldNinHmac && oldNinHmac !== newNinHmac) {
          const oldIdx = studentNinIndex.get(oldNinHmac);
          if (oldIdx && oldIdx.uid === targetUid) {
            studentNinIndex.delete(oldNinHmac);
            previousNinCleared = true;
          }
        }
        const nowDate = new Date(nowMs || Date.now());
        studentNinIndex.set(newNinHmac, {
          uid: targetUid,
          ninLast4: newNinLast4,
          active: true,
          createdAt: existingNewIdx?.createdAt || nowDate,
          updatedAt: nowDate,
        });
        users.set(targetUid, {
          ...existingUser,
          ninHmac: newNinHmac,
          ninLast4: newNinLast4,
          ninVerified: true,
          updatedAt: nowDate,
        });
        if (activityLog) {
          activityLogs.unshift({
            id: `act_${crypto.randomUUID().replace(/-/g, "").slice(0, 16)}`,
            ...stripSensitiveFieldsDeep(stripRawNinKeys(activityLog)),
            createdAt: nowDate,
          });
        }
        return {
          ok: true,
          uid: targetUid,
          ninLast4: newNinLast4,
          ninVerified: true,
          previousNinCleared,
        };
      });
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

  const dbRootPath = `projects/${projectId}/databases/${databaseId}/documents`;

  function fullDocName(collection, docId) {
    return `${dbRootPath}/${collection}/${docId}`;
  }

  async function runEmulatorTransaction(fn) {
    const maxAttempts = 4;
    for (let attempt = 1; attempt <= maxAttempts; attempt++) {
      const beginResp = await fetch(`http://${host}/v1/${dbRootPath}:beginTransaction`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: "Bearer owner",
        },
        body: JSON.stringify({ options: { readWrite: {} } }),
      });
      if (!beginResp.ok) {
        const errText = await beginResp.text().catch(() => "");
        throw new Error(`Firestore emulator beginTransaction failed (${beginResp.status}): ${errText}`);
      }
      const beginJson = await beginResp.json();
      const txId = beginJson.transaction;

      let committed = false;
      try {
        const txCtx = {
          async get(collection, docId) {
            const url = `${baseUrl}/${encodeURIComponent(collection)}/${encodeURIComponent(docId)}?transaction=${encodeURIComponent(txId)}`;
            const resp = await fetch(url, {
              method: "GET",
              headers: { Authorization: "Bearer owner" },
            });
            if (resp.status === 404) return null;
            if (!resp.ok) {
              const txt = await resp.text().catch(() => "");
              throw new Error(`Firestore emulator tx GET ${collection}/${docId} failed (${resp.status}): ${txt}`);
            }
            const json = await resp.json();
            return {
              id: docIdFromName(json.name),
              updateTime: json.updateTime,
              ...fromFirestoreRestFields(json.fields || {}),
            };
          },
        };

        const outcome = await fn(txCtx);
        if (outcome && Array.isArray(outcome.writes) && outcome.writes.length > 0) {
          const commitResp = await fetch(`http://${host}/v1/${dbRootPath}:commit`, {
            method: "POST",
            headers: {
              "Content-Type": "application/json",
              Authorization: "Bearer owner",
            },
            body: JSON.stringify({
              transaction: txId,
              writes: outcome.writes,
            }),
          });
          if (!commitResp.ok) {
            const errText = await commitResp.text().catch(() => "");
            const isRetryable =
              commitResp.status === 409 ||
              errText.includes("ABORTED") ||
              errText.includes("ALREADY_EXISTS") ||
              errText.includes("FAILED_PRECONDITION");
            if (isRetryable && attempt < maxAttempts) {
              continue;
            }
            throw new Error(`Firestore emulator tx commit failed (${commitResp.status}): ${errText}`);
          }
          committed = true;
          return outcome.result;
        } else {
          await fetch(`http://${host}/v1/${dbRootPath}:rollback`, {
            method: "POST",
            headers: { "Content-Type": "application/json", Authorization: "Bearer owner" },
            body: JSON.stringify({ transaction: txId }),
          }).catch(() => {});
          committed = true;
          return outcome ? outcome.result : outcome;
        }
      } catch (err) {
        if (!committed) {
          await fetch(`http://${host}/v1/${dbRootPath}:rollback`, {
            method: "POST",
            headers: { "Content-Type": "application/json", Authorization: "Bearer owner" },
            body: JSON.stringify({ transaction: txId }),
          }).catch(() => {});
        }
        if (attempt < maxAttempts && /ABORTED|409/.test(String(err?.message || ""))) {
          continue;
        }
        throw err;
      }
    }
    throw new Error("Firestore emulator transaction aborted after maximum retries.");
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
    async getUserProfile(uid) {
      if (!uid) return null;
      return getDoc("users", uid);
    },
    async getDirectoryEntry(uid) {
      if (!uid) return null;
      return getDoc("directory", uid);
    },
    async getNinIndexEntry(ninHmac) {
      if (!ninHmac) return null;
      return getDoc("student_nin_index", ninHmac);
    },
    async registerStudentWithNin({ uid, ninHmac, ninLast4, userProfile, directoryEntry, activityLog, nowMs }) {
      return runEmulatorTransaction(async (tx) => {
        const existingUser = await tx.get("users", uid);
        if (existingUser) {
          return {
            writes: [],
            result: {
              ok: false,
              statusCode: 409,
              code: "USER_ALREADY_REGISTERED",
              error:
                existingUser.ninVerified === true
                  ? "This account is already registered with a verified NIN."
                  : "This account already has an existing profile. Sign in and use one-time legacy NIN verification instead of re-registering.",
            },
          };
        }
        const existingIdx = await tx.get("student_nin_index", ninHmac);
        if (existingIdx && (existingIdx.uid !== uid || existingIdx.active !== false)) {
          return {
            writes: [],
            result: {
              ok: false,
              statusCode: 409,
              code: "DUPLICATE_NIN",
              error: "This National Identification Number (NIN) is already registered to another student account. Multiple accounts with the same NIN are not permitted.",
            },
          };
        }

        const nowDate = new Date(nowMs || Date.now());
        const cleanProfile = {
          ...stripRawNinKeys(userProfile),
          userId: uid,
          ninHmac,
          ninLast4,
          ninVerified: true,
          createdAt: nowDate,
          updatedAt: nowDate,
        };
        const writes = [
          {
            update: {
              name: fullDocName("student_nin_index", ninHmac),
              fields: toFirestoreRestFields({
                uid,
                ninLast4,
                active: true,
                createdAt: nowDate,
                updatedAt: nowDate,
              }),
            },
            currentDocument: existingIdx ? { updateTime: existingIdx.updateTime } : { exists: false },
          },
          {
            update: {
              name: fullDocName("users", uid),
              fields: toFirestoreRestFields(cleanProfile),
            },
            currentDocument: { exists: false },
          },
        ];
        if (directoryEntry) {
          writes.push({
            update: {
              name: fullDocName("directory", uid),
              fields: toFirestoreRestFields({
                ...sanitizeDirectoryPayload(directoryEntry),
                userId: uid,
                lastSeenAt: nowDate,
                updatedAt: nowDate,
              }),
            },
          });
        }
        if (activityLog) {
          const logId = `act_${crypto.randomUUID().replace(/-/g, "").slice(0, 16)}`;
          writes.push({
            update: {
              name: fullDocName("activity_logs", logId),
              fields: toFirestoreRestFields({
                ...stripSensitiveFieldsDeep(stripRawNinKeys(activityLog)),
                createdAt: nowDate,
              }),
            },
            currentDocument: { exists: false },
          });
        }
        return {
          writes,
          result: { ok: true, uid, ninLast4, ninVerified: true },
        };
      });
    },
    async linkLegacyStudentNin({ uid, ninHmac, ninLast4, activityLog, nowMs }) {
      return runEmulatorTransaction(async (tx) => {
        const existingUser = await tx.get("users", uid);
        if (!existingUser) {
          return {
            writes: [],
            result: {
              ok: false,
              statusCode: 404,
              code: "STUDENT_NOT_FOUND",
              error: "Student profile not found.",
            },
          };
        }
        if (existingUser.role && existingUser.role !== "student") {
          return {
            writes: [],
            result: {
              ok: false,
              statusCode: 403,
              code: "INVALID_ROLE",
              error: "Only student accounts can link a student NIN.",
            },
          };
        }
        if (existingUser.ninVerified === true) {
          return {
            writes: [],
            result: {
              ok: false,
              statusCode: 409,
              code: "STUDENT_ALREADY_VERIFIED",
              error: "This student account already has a verified NIN linked. Contact an administrator for NIN corrections.",
            },
          };
        }
        const existingIdx = await tx.get("student_nin_index", ninHmac);
        if (existingIdx && existingIdx.uid !== uid) {
          return {
            writes: [],
            result: {
              ok: false,
              statusCode: 409,
              code: "DUPLICATE_NIN",
              error: "This National Identification Number (NIN) is already registered to another student account. Multiple accounts with the same NIN are not permitted.",
            },
          };
        }

        const nowDate = new Date(nowMs || Date.now());
        const writes = [
          {
            update: {
              name: fullDocName("student_nin_index", ninHmac),
              fields: toFirestoreRestFields({
                uid,
                ninLast4,
                active: true,
                createdAt: nowDate,
                updatedAt: nowDate,
              }),
            },
            currentDocument: existingIdx ? { updateTime: existingIdx.updateTime } : { exists: false },
          },
          {
            update: {
              name: fullDocName("users", uid),
              fields: toFirestoreRestFields({
                ninHmac,
                ninLast4,
                ninVerified: true,
                updatedAt: nowDate,
              }),
            },
            updateMask: { fieldPaths: ["ninHmac", "ninLast4", "ninVerified", "updatedAt"] },
            currentDocument: { updateTime: existingUser.updateTime },
          },
        ];
        if (activityLog) {
          const logId = `act_${crypto.randomUUID().replace(/-/g, "").slice(0, 16)}`;
          writes.push({
            update: {
              name: fullDocName("activity_logs", logId),
              fields: toFirestoreRestFields({
                ...stripSensitiveFieldsDeep(stripRawNinKeys(activityLog)),
                createdAt: nowDate,
              }),
            },
            currentDocument: { exists: false },
          });
        }
        return {
          writes,
          result: { ok: true, uid, ninLast4, ninVerified: true },
        };
      });
    },
    async correctStudentNinAdmin({ targetUid, newNinHmac, newNinLast4, activityLog, nowMs }) {
      return runEmulatorTransaction(async (tx) => {
        const existingUser = await tx.get("users", targetUid);
        if (!existingUser) {
          return {
            writes: [],
            result: {
              ok: false,
              statusCode: 404,
              code: "STUDENT_NOT_FOUND",
              error: "Target student profile not found.",
            },
          };
        }
        if (existingUser.role && existingUser.role !== "student") {
          return {
            writes: [],
            result: {
              ok: false,
              statusCode: 400,
              code: "INVALID_TARGET_ROLE",
              error: "NIN correction applies only to student accounts.",
            },
          };
        }
        const existingNewIdx = await tx.get("student_nin_index", newNinHmac);
        if (existingNewIdx && existingNewIdx.uid !== targetUid) {
          return {
            writes: [],
            result: {
              ok: false,
              statusCode: 409,
              code: "DUPLICATE_NIN",
              error: "Cannot reassign: the new National Identification Number (NIN) is already registered to another student account.",
            },
          };
        }
        const oldNinHmac = typeof existingUser.ninHmac === "string" ? existingUser.ninHmac.trim() : "";
        const oldIdx = oldNinHmac && oldNinHmac !== newNinHmac ? await tx.get("student_nin_index", oldNinHmac) : null;

        const nowDate = new Date(nowMs || Date.now());
        const writes = [];
        let previousNinCleared = false;
        if (oldIdx && oldIdx.uid === targetUid) {
          writes.push({
            delete: fullDocName("student_nin_index", oldNinHmac),
            currentDocument: { updateTime: oldIdx.updateTime },
          });
          previousNinCleared = true;
        }
        writes.push(
          {
            update: {
              name: fullDocName("student_nin_index", newNinHmac),
              fields: toFirestoreRestFields({
                uid: targetUid,
                ninLast4: newNinLast4,
                active: true,
                createdAt: nowDate,
                updatedAt: nowDate,
              }),
            },
            currentDocument: existingNewIdx ? { updateTime: existingNewIdx.updateTime } : { exists: false },
          },
          {
            update: {
              name: fullDocName("users", targetUid),
              fields: toFirestoreRestFields({
                ninHmac: newNinHmac,
                ninLast4: newNinLast4,
                ninVerified: true,
                updatedAt: nowDate,
              }),
            },
            updateMask: { fieldPaths: ["ninHmac", "ninLast4", "ninVerified", "updatedAt"] },
            currentDocument: { updateTime: existingUser.updateTime },
          }
        );
        if (activityLog) {
          const logId = `act_${crypto.randomUUID().replace(/-/g, "").slice(0, 16)}`;
          writes.push({
            update: {
              name: fullDocName("activity_logs", logId),
              fields: toFirestoreRestFields({
                ...stripSensitiveFieldsDeep(stripRawNinKeys(activityLog)),
                createdAt: nowDate,
              }),
            },
            currentDocument: { exists: false },
          });
        }
        return {
          writes,
          result: {
            ok: true,
            uid: targetUid,
            ninLast4: newNinLast4,
            ninVerified: true,
            previousNinCleared,
          },
        };
      });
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
    async getUserProfile(uid) {
      if (!uid) return null;
      const snap = await firestoreDb.collection("users").doc(uid).get();
      return snap.exists ? { id: snap.id, ...snap.data() } : null;
    },
    async getDirectoryEntry(uid) {
      if (!uid) return null;
      const snap = await firestoreDb.collection("directory").doc(uid).get();
      return snap.exists ? { id: snap.id, ...snap.data() } : null;
    },
    async getNinIndexEntry(ninHmac) {
      if (!ninHmac) return null;
      const snap = await firestoreDb.collection("student_nin_index").doc(ninHmac).get();
      return snap.exists ? { id: snap.id, ...snap.data() } : null;
    },
    async registerStudentWithNin({ uid, ninHmac, ninLast4, userProfile, directoryEntry, activityLog, nowMs }) {
      const userRef = firestoreDb.collection("users").doc(uid);
      const dirRef = firestoreDb.collection("directory").doc(uid);
      const idxRef = firestoreDb.collection("student_nin_index").doc(ninHmac);
      const ts = FieldValue ? FieldValue.serverTimestamp() : new Date(nowMs || Date.now());
      return firestoreDb.runTransaction(async (tx) => {
        const userSnap = await tx.get(userRef);
        const idxSnap = await tx.get(idxRef);
        if (userSnap.exists) {
          const existingUser = userSnap.data() || {};
          return {
            ok: false,
            statusCode: 409,
            code: "USER_ALREADY_REGISTERED",
            error:
              existingUser.ninVerified === true
                ? "This account is already registered with a verified NIN."
                : "This account already has an existing profile. Sign in and use one-time legacy NIN verification instead of re-registering.",
          };
        }
        const existingIdx = idxSnap.exists ? idxSnap.data() || {} : null;
        if (existingIdx && (existingIdx.uid !== uid || existingIdx.active !== false)) {
          return {
            ok: false,
            statusCode: 409,
            code: "DUPLICATE_NIN",
            error: "This National Identification Number (NIN) is already registered to another student account. Multiple accounts with the same NIN are not permitted.",
          };
        }
        tx.set(idxRef, {
          uid,
          ninLast4,
          active: true,
          createdAt: ts,
          updatedAt: ts,
        });
        tx.set(userRef, {
          ...stripRawNinKeys(userProfile),
          userId: uid,
          ninHmac,
          ninLast4,
          ninVerified: true,
          createdAt: ts,
          updatedAt: ts,
        });
        if (directoryEntry) {
          tx.set(dirRef, {
            ...sanitizeDirectoryPayload(directoryEntry),
            userId: uid,
            lastSeenAt: ts,
            updatedAt: ts,
          });
        }
        if (activityLog) {
          const logRef = firestoreDb.collection("activity_logs").doc();
          tx.set(logRef, {
            ...stripSensitiveFieldsDeep(stripRawNinKeys(activityLog)),
            createdAt: ts,
          });
        }
        return { ok: true, uid, ninLast4, ninVerified: true };
      });
    },
    async linkLegacyStudentNin({ uid, ninHmac, ninLast4, activityLog, nowMs }) {
      const userRef = firestoreDb.collection("users").doc(uid);
      const idxRef = firestoreDb.collection("student_nin_index").doc(ninHmac);
      const ts = FieldValue ? FieldValue.serverTimestamp() : new Date(nowMs || Date.now());
      return firestoreDb.runTransaction(async (tx) => {
        const userSnap = await tx.get(userRef);
        const idxSnap = await tx.get(idxRef);
        if (!userSnap.exists) {
          return {
            ok: false,
            statusCode: 404,
            code: "STUDENT_NOT_FOUND",
            error: "Student profile not found.",
          };
        }
        const existingUser = userSnap.data() || {};
        if (existingUser.role && existingUser.role !== "student") {
          return {
            ok: false,
            statusCode: 403,
            code: "INVALID_ROLE",
            error: "Only student accounts can link a student NIN.",
          };
        }
        if (existingUser.ninVerified === true) {
          return {
            ok: false,
            statusCode: 409,
            code: "STUDENT_ALREADY_VERIFIED",
            error: "This student account already has a verified NIN linked. Contact an administrator for NIN corrections.",
          };
        }
        const existingIdx = idxSnap.exists ? idxSnap.data() || {} : null;
        if (existingIdx && existingIdx.uid !== uid) {
          return {
            ok: false,
            statusCode: 409,
            code: "DUPLICATE_NIN",
            error: "This National Identification Number (NIN) is already registered to another student account. Multiple accounts with the same NIN are not permitted.",
          };
        }
        tx.set(idxRef, {
          uid,
          ninLast4,
          active: true,
          createdAt: ts,
          updatedAt: ts,
        });
        tx.update(userRef, {
          ninHmac,
          ninLast4,
          ninVerified: true,
          updatedAt: ts,
        });
        if (activityLog) {
          const logRef = firestoreDb.collection("activity_logs").doc();
          tx.set(logRef, {
            ...stripSensitiveFieldsDeep(stripRawNinKeys(activityLog)),
            createdAt: ts,
          });
        }
        return { ok: true, uid, ninLast4, ninVerified: true };
      });
    },
    async correctStudentNinAdmin({ targetUid, newNinHmac, newNinLast4, activityLog, nowMs }) {
      const userRef = firestoreDb.collection("users").doc(targetUid);
      const newIdxRef = firestoreDb.collection("student_nin_index").doc(newNinHmac);
      const ts = FieldValue ? FieldValue.serverTimestamp() : new Date(nowMs || Date.now());
      return firestoreDb.runTransaction(async (tx) => {
        const userSnap = await tx.get(userRef);
        if (!userSnap.exists) {
          return {
            ok: false,
            statusCode: 404,
            code: "STUDENT_NOT_FOUND",
            error: "Target student profile not found.",
          };
        }
        const existingUser = userSnap.data() || {};
        if (existingUser.role && existingUser.role !== "student") {
          return {
            ok: false,
            statusCode: 400,
            code: "INVALID_TARGET_ROLE",
            error: "NIN correction applies only to student accounts.",
          };
        }
        const newIdxSnap = await tx.get(newIdxRef);
        const oldNinHmac = typeof existingUser.ninHmac === "string" ? existingUser.ninHmac.trim() : "";
        const oldIdxRef = oldNinHmac && oldNinHmac !== newNinHmac
          ? firestoreDb.collection("student_nin_index").doc(oldNinHmac)
          : null;
        const oldIdxSnap = oldIdxRef ? await tx.get(oldIdxRef) : null;

        const existingNewIdx = newIdxSnap.exists ? newIdxSnap.data() || {} : null;
        if (existingNewIdx && existingNewIdx.uid !== targetUid) {
          return {
            ok: false,
            statusCode: 409,
            code: "DUPLICATE_NIN",
            error: "Cannot reassign: the new National Identification Number (NIN) is already registered to another student account.",
          };
        }
        let previousNinCleared = false;
        if (oldIdxRef && oldIdxSnap?.exists && oldIdxSnap.data()?.uid === targetUid) {
          tx.delete(oldIdxRef);
          previousNinCleared = true;
        }
        tx.set(newIdxRef, {
          uid: targetUid,
          ninLast4: newNinLast4,
          active: true,
          createdAt: existingNewIdx?.createdAt || ts,
          updatedAt: ts,
        });
        tx.update(userRef, {
          ninHmac: newNinHmac,
          ninLast4: newNinLast4,
          ninVerified: true,
          updatedAt: ts,
        });
        if (activityLog) {
          const logRef = firestoreDb.collection("activity_logs").doc();
          tx.set(logRef, {
            ...stripSensitiveFieldsDeep(stripRawNinKeys(activityLog)),
            createdAt: ts,
          });
        }
        return {
          ok: true,
          uid: targetUid,
          ninLast4: newNinLast4,
          ninVerified: true,
          previousNinCleared,
        };
      });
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
