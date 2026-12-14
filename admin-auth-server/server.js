"use strict";

const http = require("node:http");
const crypto = require("node:crypto");
const {
  OWNER_ADMIN_UID,
  OWNER_ADMIN_EMAIL,
  EXPECTED_PROJECT_ID,
  ADMIN_CLAIM_KEY,
  REQUIRED_ADMIN_ROLE,
  OWNER_ADMIN_PHONE_LOCAL,
  OWNER_ADMIN_PHONE_E164,
  SINGLE_ADMIN_UID,
  hashSecret,
  verifySecret,
  constantTimeEquals,
  normalizeNigerianPhone,
  isOwnerAdminPhone,
  validateStrongPassword,
  signSessionToken,
  verifySessionToken,
  parseCookies,
  createEmulatorCustomToken,
  normalizeAndValidateNin,
  validateAdminSessionSecret,
  validateNinHmacSecret,
  computeNinHmac,
} = require("./crypto-utils");
const {
  DEFAULT_FIRESTORE_DATABASE_ID,
  sanitizeDeviceInfo,
  sanitizeScalarString,
  buildAuditDocument,
} = require("./audit-logger");
const {
  createFirestoreEmulatorStore,
  createFirebaseAdminFirestoreStore,
} = require("./firestore-store");

const DEFAULT_MAX_FAILED_ATTEMPTS = 5;
const DEFAULT_ATTEMPT_WINDOW_MS = 15 * 60 * 1000; // 15 minutes
const DEFAULT_LOCKOUT_MS = 15 * 60 * 1000; // 15 minutes
const DEFAULT_SESSION_TTL_MS = 8 * 60 * 60 * 1000; // 8 hours
const DEFAULT_INACTIVITY_TIMEOUT_MS = 30 * 60 * 1000; // 30 minutes
const DEFAULT_TRUSTED_PROXY_HOPS = 1;
const MAX_BODY_BYTES = 16 * 1024;
const MAX_NIN_REGISTER_BODY_BYTES = 512 * 1024;

function parseTrustedProxyHops(raw) {
  if (raw === undefined || raw === null || raw === "") return DEFAULT_TRUSTED_PROXY_HOPS;
  const parsed = Number(raw);
  if (!Number.isInteger(parsed) || parsed < 0 || parsed > 10) {
    return DEFAULT_TRUSTED_PROXY_HOPS;
  }
  return parsed;
}

/**
 * Resolves the real client IP using the rightmost untrusted proxy hop
 * rather than trusting client-spoofed leftmost `X-Forwarded-For` values.
 */
function normalizeIp(req, trustedProxyHops = DEFAULT_TRUSTED_PROXY_HOPS) {
  const socketIp = String(req.socket?.remoteAddress || "").trim();
  const hops = parseTrustedProxyHops(trustedProxyHops);
  if (hops <= 0) {
    return socketIp || "unknown";
  }

  const fwd = req.headers["x-forwarded-for"];
  if (typeof fwd === "string" && fwd.trim()) {
    const chain = fwd
      .split(",")
      .map((part) => part.trim())
      .filter(Boolean);
    if (chain.length >= hops) {
      return chain[chain.length - hops];
    }
    if (chain.length > 0) {
      return chain[0];
    }
  }
  return socketIp || "unknown";
}

function sendJson(res, statusCode, payload, extraHeaders = {}) {
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    Pragma: "no-cache",
    "X-Content-Type-Options": "nosniff",
    "X-Frame-Options": "DENY",
    ...extraHeaders,
  });
  res.end(body);
}

function readJsonBody(req, maxBytes = MAX_BODY_BYTES) {
  if (Buffer.isBuffer(req.rawBody)) {
    if (req.rawBody.length > maxBytes) {
      return Promise.reject(Object.assign(new Error("Request body too large."), { statusCode: 413 }));
    }
    if (req.rawBody.length === 0) {
      return Promise.resolve({});
    }
    if (req.body && typeof req.body === "object" && !Buffer.isBuffer(req.body) && !Array.isArray(req.body)) {
      return Promise.resolve(req.body);
    }
    try {
      const parsed = JSON.parse(req.rawBody.toString("utf8"));
      return Promise.resolve(parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed : {});
    } catch {
      return Promise.reject(Object.assign(new Error("Invalid JSON payload."), { statusCode: 400 }));
    }
  }

  if (req.body !== undefined && req.body !== null) {
    if (Buffer.isBuffer(req.body)) {
      if (req.body.length > maxBytes) {
        return Promise.reject(Object.assign(new Error("Request body too large."), { statusCode: 413 }));
      }
      if (req.body.length === 0) return Promise.resolve({});
      try {
        const parsed = JSON.parse(req.body.toString("utf8"));
        return Promise.resolve(parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed : {});
      } catch {
        return Promise.reject(Object.assign(new Error("Invalid JSON payload."), { statusCode: 400 }));
      }
    }
    if (typeof req.body === "string") {
      if (Buffer.byteLength(req.body, "utf8") > maxBytes) {
        return Promise.reject(Object.assign(new Error("Request body too large."), { statusCode: 413 }));
      }
      if (!req.body.trim()) return Promise.resolve({});
      try {
        const parsed = JSON.parse(req.body);
        return Promise.resolve(parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed : {});
      } catch {
        return Promise.reject(Object.assign(new Error("Invalid JSON payload."), { statusCode: 400 }));
      }
    }
    if (typeof req.body === "object" && !Array.isArray(req.body)) {
      return Promise.resolve(req.body);
    }
    return Promise.resolve({});
  }

  if (req.readableEnded) {
    return Promise.resolve({});
  }

  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > maxBytes) {
        reject(Object.assign(new Error("Request body too large."), { statusCode: 413 }));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => {
      if (chunks.length === 0) {
        resolve({});
        return;
      }
      try {
        const parsed = JSON.parse(Buffer.concat(chunks).toString("utf8"));
        resolve(parsed && typeof parsed === "object" ? parsed : {});
      } catch {
        reject(Object.assign(new Error("Invalid JSON payload."), { statusCode: 400 }));
      }
    });
    req.on("error", reject);
  });
}

function buildCookieHeader(name, value, maxAgeSeconds, { httpOnly = true, secure = true } = {}) {
  const parts = [`${name}=${encodeURIComponent(value)}`, "Path=/", "SameSite=Strict", `Max-Age=${maxAgeSeconds}`];
  if (httpOnly) parts.push("HttpOnly");
  if (secure) parts.push("Secure");
  return parts.join("; ");
}

function buildClearCookieHeader(name, { httpOnly = true, secure = true } = {}) {
  const parts = [`${name}=`, "Path=/", "SameSite=Strict", "Max-Age=0"];
  if (httpOnly) parts.push("HttpOnly");
  if (secure) parts.push("Secure");
  return parts.join("; ");
}

function mergeOwnerAdminClaims(existingClaims = {}) {
  const next = existingClaims && typeof existingClaims === "object" ? { ...existingClaims } : {};
  delete next.admin;
  next[ADMIN_CLAIM_KEY] = true;
  next.role = REQUIRED_ADMIN_ROLE;
  return next;
}

function resolveDefaultFirebaseBridgeAndStore(logger, options = {}) {
  const databaseId =
    options.firestoreDatabaseId ||
    process.env.FIRESTORE_DATABASE_ID ||
    DEFAULT_FIRESTORE_DATABASE_ID;
  const projectId =
    options.firebaseProjectId ||
    process.env.GOOGLE_CLOUD_PROJECT ||
    process.env.GCLOUD_PROJECT ||
    process.env.GCP_PROJECT ||
    (process.env.FIREBASE_AUTH_EMULATOR_HOST ? "demo-no-project" : EXPECTED_PROJECT_ID);

  let bridge = null;
  let defaultStore = null;

  if (process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    const authHost = process.env.FIREBASE_AUTH_EMULATOR_HOST;
    bridge = {
      mode: "emulator",
      async verifyIdToken(idToken) {
        if (typeof idToken !== "string" || !idToken.trim()) {
          throw Object.assign(new Error("Missing Firebase ID token."), { code: "auth/invalid-id-token" });
        }
        const lookupUrl = `http://${authHost}/identitytoolkit.googleapis.com/v1/projects/${projectId}/accounts:lookup`;
        const resp = await fetch(lookupUrl, {
          method: "POST",
          headers: { "Content-Type": "application/json", Authorization: "Bearer owner" },
          body: JSON.stringify({ idToken }),
        });
        let user = null;
        if (resp.ok) {
          const data = await resp.json();
          user = Array.isArray(data.users) ? data.users[0] : null;
        }
        if (!user) {
          const fallbackLookupUrl = `http://${authHost}/identitytoolkit.googleapis.com/v1/accounts:lookup?key=emulator-key`;
          const fallbackResp = await fetch(fallbackLookupUrl, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ idToken }),
          });
          if (!fallbackResp.ok) {
            throw Object.assign(new Error("Firebase ID token verification failed against Auth Emulator."), {
              code: "auth/invalid-id-token",
            });
          }
          const fallbackData = await fallbackResp.json();
          user = Array.isArray(fallbackData.users) ? fallbackData.users[0] : null;
        } else if (!resp.ok) {
          throw Object.assign(new Error("Firebase ID token verification failed against Auth Emulator."), {
            code: "auth/invalid-id-token",
          });
        }
        if (!user) {
          throw Object.assign(new Error("Firebase Auth Emulator user not found for token."), {
            code: "auth/user-not-found",
          });
        }
        let customClaims = {};
        if (typeof user.customAttributes === "string" && user.customAttributes.trim()) {
          try {
            customClaims = JSON.parse(user.customAttributes);
          } catch {
            customClaims = {};
          }
        }
        const parts = idToken.split(".");
        let decodedPayload = {};
        if (parts.length >= 2) {
          try {
            decodedPayload = JSON.parse(Buffer.from(parts[1], "base64url").toString("utf8"));
          } catch {
            decodedPayload = {};
          }
        }
        return {
          uid: user.localId,
          email: user.email || decodedPayload.email || "",
          email_verified: Boolean(user.emailVerified),
          phone_number: user.phoneNumber || decodedPayload.phone_number || "",
          ...(decodedPayload[ADMIN_CLAIM_KEY] !== undefined
            ? { [ADMIN_CLAIM_KEY]: decodedPayload[ADMIN_CLAIM_KEY] }
            : {}),
          ...(decodedPayload.role !== undefined ? { role: decodedPayload.role } : {}),
          ...customClaims,
          firebase: {
            sign_in_provider:
              decodedPayload.firebase?.sign_in_provider ||
              (user.providerUserInfo || [])[0]?.providerId ||
              (user.phoneNumber ? "phone" : "custom"),
          },
        };
      },
      async ensureOwnerAdminClaims(uid) {
        if (uid !== OWNER_ADMIN_UID) return;
        const createUrl = `http://${authHost}/identitytoolkit.googleapis.com/v1/projects/${projectId}/accounts`;
        await fetch(createUrl, {
          method: "POST",
          headers: { "Content-Type": "application/json", Authorization: "Bearer owner" },
          body: JSON.stringify({
            localId: OWNER_ADMIN_UID,
            email: OWNER_ADMIN_EMAIL,
            emailVerified: true,
            displayName: "Dr. Joshua Dangana",
          }),
        }).catch(() => {});

        const lookupUrl = `http://${authHost}/identitytoolkit.googleapis.com/v1/projects/${projectId}/accounts:lookup`;
        let existingClaims = {};
        const lookupResp = await fetch(lookupUrl, {
          method: "POST",
          headers: { "Content-Type": "application/json", Authorization: "Bearer owner" },
          body: JSON.stringify({ localId: [uid] }),
        }).catch(() => null);
        if (lookupResp && lookupResp.ok) {
          const data = await lookupResp.json().catch(() => ({}));
          const u = Array.isArray(data.users) ? data.users[0] : null;
          if (u && typeof u.customAttributes === "string" && u.customAttributes.trim()) {
            try {
              existingClaims = JSON.parse(u.customAttributes);
            } catch {
              existingClaims = {};
            }
          }
        }
        const merged = mergeOwnerAdminClaims(existingClaims);
        const updateUrl = `http://${authHost}/identitytoolkit.googleapis.com/v1/projects/${projectId}/accounts:update`;
        await fetch(updateUrl, {
          method: "POST",
          headers: { "Content-Type": "application/json", Authorization: "Bearer owner" },
          body: JSON.stringify({
            localId: uid,
            emailVerified: true,
            customAttributes: JSON.stringify(merged),
          }),
        });
      },
      async createCustomToken(uid, claims = {}) {
        return createEmulatorCustomToken(uid, claims);
      },
      async revokeRefreshTokens(_uid) {},
    };
    if (process.env.FIRESTORE_EMULATOR_HOST) {
      defaultStore = createFirestoreEmulatorStore({
        emulatorHost: process.env.FIRESTORE_EMULATOR_HOST,
        projectId,
        databaseId,
      });
    }
    return { bridge, defaultStore };
  }

  let adminSdk;
  try {
    adminSdk = require("firebase-admin");
  } catch {
    logger.warn?.("firebase-admin is unavailable outside emulator mode; server will fail closed.");
    return { bridge: null, defaultStore: null };
  }

  if (!adminSdk.apps.length) {
    adminSdk.initializeApp({ projectId });
  }

  const { getFirestore, FieldValue } = require("firebase-admin/firestore");
  const firestoreDb = getFirestore(adminSdk.app(), databaseId);
  defaultStore = process.env.FIRESTORE_EMULATOR_HOST
    ? createFirestoreEmulatorStore({
        emulatorHost: process.env.FIRESTORE_EMULATOR_HOST,
        projectId,
        databaseId,
      })
    : createFirebaseAdminFirestoreStore({ firestoreDb, FieldValue });

  bridge = {
    mode: "firebase-admin",
    async verifyIdToken(idToken, checkRevoked = true) {
      return adminSdk.auth().verifyIdToken(idToken, checkRevoked);
    },
    async ensureOwnerAdminClaims(uid) {
      if (uid !== OWNER_ADMIN_UID) {
        throw new Error("Refusing to assign admin claims to non-owner UID.");
      }
      const userRecord = await adminSdk.auth().getUser(uid);
      const existing = userRecord.customClaims || {};
      if (existing[ADMIN_CLAIM_KEY] === true && existing.role === REQUIRED_ADMIN_ROLE && existing.admin === undefined) {
        return;
      }
      const merged = mergeOwnerAdminClaims(existing);
      await adminSdk.auth().setCustomUserClaims(uid, merged);
    },
    async createCustomToken(uid, claims = {}) {
      return adminSdk.auth().createCustomToken(uid, claims);
    },
    async revokeRefreshTokens(uid) {
      await adminSdk.auth().revokeRefreshTokens(uid);
    },
  };

  return { bridge, defaultStore };
}

function extractBearerToken(req) {
  const authHeader = req.headers.authorization || "";
  if (typeof authHeader === "string" && authHeader.startsWith("Bearer ")) {
    const token = authHeader.slice(7).trim();
    if (token) return token;
  }
  return "";
}

/**
 * Hardened Owner-Phone (07031677024 / +2347031677024) + Firebase Custom Token Backend Service.
 * Authenticates the single owner administrator via verified Firebase Phone OTP ID token and/or
 * salted scrypt password, minting Custom Tokens for UID msUb7EcbUye0HyBqCNMe7FCIKvA3.
 * All credentials, sessions, IP throttles, and audit logs persist via `store` (`admin_security`,
 * `admin_sessions`, `admin_login_throttle`, `admin_auth_audit` — locked from client access).
 */
function createAdminAuthService(options = {}) {
  const nowFn = options.nowFn || (() => Date.now());
  const logger = options.logger || console;

  const configuredPhoneRaw =
    options.adminPhoneNumber ??
    options.adminPhone ??
    process.env.ADMIN_PHONE_NUMBER ??
    OWNER_ADMIN_PHONE_E164;
  const configuredNormalizedPhone = normalizeNigerianPhone(configuredPhoneRaw);
  const pinnedPhoneMatches =
    configuredNormalizedPhone !== null &&
    constantTimeEquals(configuredNormalizedPhone.e164, OWNER_ADMIN_PHONE_E164);

  const config = {
    sessionSecret: options.sessionSecret ?? process.env.ADMIN_SESSION_SECRET ?? "",
    ninHmacSecret: options.ninHmacSecret ?? process.env.NIN_HMAC_SECRET ?? "",
    adminPhoneE164: pinnedPhoneMatches ? OWNER_ADMIN_PHONE_E164 : "",
    adminPasswordHash: options.adminPasswordHash ?? process.env.ADMIN_PASSWORD_HASH ?? "",
    recoveryKeyHash: options.recoveryKeyHash ?? process.env.ADMIN_RECOVERY_KEY_HASH ?? "",
    paymentGatewaySecret: options.paymentGatewaySecret ?? process.env.PAYMENT_GATEWAY_SECRET ?? "",
    expectedProjectId: options.expectedProjectId ?? process.env.GOOGLE_CLOUD_PROJECT ?? EXPECTED_PROJECT_ID,
    firestoreDatabaseId: options.firestoreDatabaseId ?? process.env.FIRESTORE_DATABASE_ID ?? DEFAULT_FIRESTORE_DATABASE_ID,
    maxFailedAttempts: options.maxFailedAttempts ?? Number(process.env.ADMIN_MAX_FAILED_ATTEMPTS || DEFAULT_MAX_FAILED_ATTEMPTS),
    attemptWindowMs: options.attemptWindowMs ?? Number(process.env.ADMIN_ATTEMPT_WINDOW_MS || DEFAULT_ATTEMPT_WINDOW_MS),
    lockoutMs: options.lockoutMs ?? Number(process.env.ADMIN_LOCKOUT_MS || DEFAULT_LOCKOUT_MS),
    sessionTtlMs: options.sessionTtlMs ?? Number(process.env.ADMIN_SESSION_TTL_MS || DEFAULT_SESSION_TTL_MS),
    inactivityTimeoutMs: options.inactivityTimeoutMs ?? Number(process.env.ADMIN_INACTIVITY_TIMEOUT_MS || DEFAULT_INACTIVITY_TIMEOUT_MS),
    secureCookies: options.secureCookies ?? process.env.ADMIN_SECURE_COOKIES !== "false",
    trustedProxyHops: parseTrustedProxyHops(options.trustedProxyHops ?? process.env.TRUSTED_PROXY_HOPS),
  };

  const resolved =
    options.firebaseBridge !== undefined && options.store !== undefined
      ? { bridge: options.firebaseBridge, defaultStore: options.store }
      : resolveDefaultFirebaseBridgeAndStore(logger, options);

  const firebaseBridge =
    options.firebaseBridge !== undefined ? options.firebaseBridge : resolved.bridge;
  const store = options.store !== undefined ? options.store : resolved.defaultStore;

  const idTokenVerifier =
    options.idTokenVerifier ||
    (firebaseBridge && typeof firebaseBridge.verifyIdToken === "function"
      ? (token) => firebaseBridge.verifyIdToken(token, true)
      : null);

  const customTokenCreator =
    options.customTokenCreator ||
    (firebaseBridge && typeof firebaseBridge.createCustomToken === "function"
      ? (uid, claims) => firebaseBridge.createCustomToken(uid, claims)
      : null);

  const paymentVerifier = options.paymentVerifier || null;
  const sessionVersion = Number(options.initialSessionVersion || 1);

  function isServerConfigured() {
    return (
      pinnedPhoneMatches &&
      validateAdminSessionSecret(config.sessionSecret) === null &&
      typeof idTokenVerifier === "function" &&
      typeof customTokenCreator === "function" &&
      store !== null &&
      store !== undefined
    );
  }

  function getServerConfigError() {
    if (!pinnedPhoneMatches) {
      return "Administrator phone configuration violates single-owner phone policy.";
    }
    if (!store) {
      return "Administrator authentication backend persistent store is unavailable.";
    }
    const sessionErr = validateAdminSessionSecret(config.sessionSecret);
    if (sessionErr) {
      return sessionErr;
    }
    if (typeof idTokenVerifier !== "function" || typeof customTokenCreator !== "function") {
      return "Firebase Admin SDK authentication bridge is unavailable on the backend.";
    }
    return "Administrator authentication backend is not configured.";
  }

  async function resolveAdminCredentials() {
    if (store && typeof store.getAdminCredentials === "function") {
      const stored = await store.getAdminCredentials();
      if (stored && typeof stored === "object") {
        const storedPhoneRaw = typeof stored.phoneNumber === "string" ? stored.phoneNumber.trim() : "";
        const phoneAuthorized = storedPhoneRaw ? isOwnerAdminPhone(storedPhoneRaw) : true;
        return {
          phoneNumber: OWNER_ADMIN_PHONE_E164,
          phoneAuthorized,
          uid: String(stored.uid || OWNER_ADMIN_UID).trim(),
          ownerEmail: String(stored.ownerEmail || OWNER_ADMIN_EMAIL).trim().toLowerCase(),
          passwordHash: typeof stored.passwordHash === "string" ? stored.passwordHash.trim() : "",
          recoveryKeyHash: String(stored.recoveryKeyHash || config.recoveryKeyHash || "").trim(),
          enabled: stored.enabled !== false && phoneAuthorized,
          source: "store",
        };
      }
    }
    if (typeof config.adminPasswordHash === "string" && config.adminPasswordHash.trim()) {
      return {
        phoneNumber: OWNER_ADMIN_PHONE_E164,
        phoneAuthorized: true,
        uid: OWNER_ADMIN_UID,
        ownerEmail: OWNER_ADMIN_EMAIL,
        passwordHash: config.adminPasswordHash.trim(),
        recoveryKeyHash: String(config.recoveryKeyHash || "").trim(),
        enabled: true,
        source: "env",
      };
    }
    return null;
  }

  function isPaymentGatewayConfigured() {
    return (
      typeof paymentVerifier === "function" ||
      (typeof config.paymentGatewaySecret === "string" && config.paymentGatewaySecret.trim().length > 0)
    );
  }

  function getNinConfigError() {
    if (!store || typeof store.registerStudentWithNin !== "function") {
      return "Student NIN verification backend persistent store is unavailable.";
    }
    if (typeof idTokenVerifier !== "function") {
      return "Firebase ID token verification backend is unavailable.";
    }
    const ninErr = validateNinHmacSecret(config.ninHmacSecret, config.sessionSecret);
    if (ninErr) {
      return `${ninErr} Operation is blocked in fail-closed mode.`;
    }
    return "Student NIN verification backend is not configured.";
  }

  function isNinVerificationConfigured() {
    return (
      store !== null &&
      store !== undefined &&
      typeof store.registerStudentWithNin === "function" &&
      typeof idTokenVerifier === "function" &&
      validateNinHmacSecret(config.ninHmacSecret, config.sessionSecret) === null
    );
  }

  async function recordAudit({
    eventType,
    outcome,
    phoneMatched = false,
    usernameMatched = false,
    targetUid = OWNER_ADMIN_UID,
    details,
    ip,
    deviceInfo,
  }) {
    const doc = buildAuditDocument({
      eventType,
      outcome,
      phoneMatched: Boolean(phoneMatched || usernameMatched),
      targetUid,
      reason: details,
      clientIp: ip,
      deviceInfo,
      nowMs: nowFn(),
    });
    if (store && typeof store.appendAuditLog === "function") {
      try {
        await Promise.race([
          store.appendAuditLog(doc),
          new Promise((_, reject) => setTimeout(() => reject(new Error("Audit store write timeout")), 2500)),
        ]);
        return;
      } catch (err) {
        logger.warn?.(`Failed to persist audit entry to store (${doc.eventType}): ${err?.message || "unknown error"}`);
      }
    }
    if (typeof firebaseBridge?.writeAuditLog === "function") {
      try {
        await Promise.race([
          firebaseBridge.writeAuditLog(doc),
          new Promise((_, reject) => setTimeout(() => reject(new Error("Audit bridge write timeout")), 2500)),
        ]);
      } catch (err) {
        logger.warn?.(`Failed to persist audit entry via bridge (${doc.eventType}): ${err?.message || "unknown error"}`);
      }
    }
  }

  // Per-IP rate limiting only (never global lockout across all IPs)
  function getThrottleKeys(ip) {
    const safeIp = String(ip || "unknown").trim() || "unknown";
    return [`ip:${safeIp}`];
  }

  async function checkLockout(ip) {
    if (!store) return 0;
    const now = nowFn();
    let maxRetryMs = 0;
    for (const key of getThrottleKeys(ip)) {
      const state = await store.getThrottle(key);
      if (state && Number(state.lockedUntilMs || 0) > now) {
        maxRetryMs = Math.max(maxRetryMs, Number(state.lockedUntilMs) - now);
      }
    }
    return maxRetryMs;
  }

  async function recordFailedAttempt(ip) {
    if (!store) return false;
    const now = nowFn();
    let triggeredLock = false;
    for (const key of getThrottleKeys(ip)) {
      const res = await store.recordFailedAttempt(key, {
        nowMs: now,
        attemptWindowMs: config.attemptWindowMs,
        maxFailedAttempts: config.maxFailedAttempts,
        lockoutMs: config.lockoutMs,
      });
      if (res?.triggeredLock) {
        triggeredLock = true;
      }
    }
    return triggeredLock;
  }

  async function clearThrottle(ip) {
    if (!store) return;
    for (const key of getThrottleKeys(ip)) {
      await store.clearThrottle(key);
    }
  }

  async function verifyFirebaseTokenOrFail(req, body = {}) {
    if (typeof idTokenVerifier !== "function") {
      return { ok: false, statusCode: 503, error: "Firebase ID token verification backend is unavailable." };
    }
    const token = extractBearerToken(req) || (typeof body.idToken === "string" ? body.idToken.trim() : "");
    if (!token) {
      return { ok: false, statusCode: 401, error: "Authorization Bearer Firebase ID token is required." };
    }
    try {
      const decoded = await idTokenVerifier(token);
      if (!decoded || typeof decoded.uid !== "string" || !decoded.uid.trim()) {
        return { ok: false, statusCode: 401, error: "Invalid Firebase ID token." };
      }
      return { ok: true, decoded };
    } catch (err) {
      const msg = err?.code === "auth/id-token-revoked"
        ? "Firebase ID token has been revoked."
        : "Invalid or expired Firebase ID token.";
      return { ok: false, statusCode: 401, error: msg };
    }
  }

  function validateCustomAdminClaims(decoded) {
    const uid = String(decoded.uid || "").trim();
    const email = String(decoded.email || "").trim().toLowerCase();
    const emailVerified = decoded.email_verified === true;
    const provider = decoded.firebase?.sign_in_provider || "";
    const isSingleAdmin = decoded[ADMIN_CLAIM_KEY] === true;
    const roleClaim = decoded.role;

    const emailOk = !email || (email === OWNER_ADMIN_EMAIL && emailVerified);

    if (
      uid !== OWNER_ADMIN_UID ||
      !emailOk ||
      provider !== "custom" ||
      !isSingleAdmin ||
      roleClaim !== REQUIRED_ADMIN_ROLE
    ) {
      return {
        ok: false,
        statusCode: 403,
        code: "FORBIDDEN_ADMIN_CLAIMS",
        error: "Forbidden: valid owner UID with custom-token { jySingleAdmin: true, role: 'admin' } claims is required.",
      };
    }

    return { ok: true };
  }

  function validateOwnerGoogleClaims(decoded) {
    const uid = String(decoded.uid || "").trim();
    const email = String(decoded.email || "").trim().toLowerCase();
    const emailVerified = decoded.email_verified === true;
    const provider = decoded.firebase?.sign_in_provider || "";
    return (
      uid === OWNER_ADMIN_UID &&
      email === OWNER_ADMIN_EMAIL &&
      emailVerified &&
      provider === "google.com"
    );
  }

  function validateOwnerPhoneOtpClaims(decoded) {
    const provider = decoded?.firebase?.sign_in_provider || "";
    const phoneClaim = typeof decoded?.phone_number === "string" ? decoded.phone_number : "";
    return provider === "phone" && isOwnerAdminPhone(phoneClaim);
  }

  async function issueAdminSession(ip, phoneNumber = OWNER_ADMIN_PHONE_E164) {
    const now = nowFn();
    const sessionId = crypto.randomBytes(32).toString("hex");
    const csrfToken = crypto.randomBytes(32).toString("base64url");
    const expiresAtMs = now + config.sessionTtlMs;

    const sessionRecord = {
      sessionId,
      csrfToken,
      sessionVersion,
      issuedAtMs: now,
      expiresAtMs,
      lastActivityAtMs: now,
      ip,
      phoneNumber,
    };
    await store.setSession(sessionId, sessionRecord);

    const sessionToken = signSessionToken(
      {
        sid: sessionId,
        uid: SINGLE_ADMIN_UID,
        [ADMIN_CLAIM_KEY]: true,
        role: REQUIRED_ADMIN_ROLE,
        sv: sessionVersion,
        exp: expiresAtMs,
      },
      config.sessionSecret
    );

    const maxAgeSec = Math.max(1, Math.floor(config.sessionTtlMs / 1000));
    const cookies = [
      buildCookieHeader("jy_admin_sid", sessionToken, maxAgeSec, {
        httpOnly: true,
        secure: config.secureCookies,
      }),
      buildCookieHeader("jy_admin_csrf", csrfToken, maxAgeSec, {
        httpOnly: false,
        secure: config.secureCookies,
      }),
    ];

    return { sessionId, csrfToken, sessionToken, expiresAtMs, cookies };
  }

  async function authenticateSessionRequest(req, { requireCsrfForCookie = true } = {}) {
    if (!isServerConfigured()) {
      return { ok: false, statusCode: 503, error: getServerConfigError() };
    }
    const now = nowFn();
    const authHeader = req.headers.authorization || "";
    const cookies = parseCookies(req.headers.cookie);

    let presentedToken = null;
    let viaCookie = false;
    if (authHeader.startsWith("Bearer ")) {
      presentedToken = authHeader.slice(7).trim();
    } else if (cookies.jy_admin_sid) {
      presentedToken = cookies.jy_admin_sid;
      viaCookie = true;
    }

    if (!presentedToken) {
      return { ok: false, statusCode: 401, error: "Administrator authentication required." };
    }

    const decoded = verifySessionToken(presentedToken, config.sessionSecret);
    if (!decoded || !decoded.sid) {
      return { ok: false, statusCode: 401, error: "Invalid or expired administrator session." };
    }

    const session = await store.getSession(decoded.sid);
    if (!session) {
      return { ok: false, statusCode: 401, error: "Session has been revoked or expired." };
    }

    if (
      decoded.uid !== SINGLE_ADMIN_UID ||
      decoded[ADMIN_CLAIM_KEY] !== true ||
      decoded.role !== REQUIRED_ADMIN_ROLE ||
      Number(session.sessionVersion) !== sessionVersion ||
      Number(decoded.sv) !== sessionVersion
    ) {
      await store.deleteSession(decoded.sid);
      return { ok: false, statusCode: 401, error: "Session invalidated due to security state change." };
    }

    if (now > Number(session.expiresAtMs || 0)) {
      await store.deleteSession(decoded.sid);
      return { ok: false, statusCode: 401, error: "Administrator session expired." };
    }

    if (now - Number(session.lastActivityAtMs || 0) > config.inactivityTimeoutMs) {
      await store.deleteSession(decoded.sid);
      return { ok: false, statusCode: 401, error: "Administrator session expired due to inactivity." };
    }

    if (viaCookie && requireCsrfForCookie) {
      const headerCsrf = String(req.headers["x-csrf-token"] || "");
      const cookieCsrf = String(cookies.jy_admin_csrf || "");
      if (
        !headerCsrf ||
        !cookieCsrf ||
        !constantTimeEquals(headerCsrf, session.csrfToken) ||
        !constantTimeEquals(cookieCsrf, session.csrfToken)
      ) {
        return { ok: false, statusCode: 403, error: "CSRF validation failed." };
      }
    }

    return { ok: true, session };
  }

  async function verifyGatewayWithPaystack(referenceNormalized, amountNaira) {
    const resp = await fetch(`https://api.paystack.co/transaction/verify/${encodeURIComponent(referenceNormalized)}`, {
      method: "GET",
      headers: {
        Authorization: `Bearer ${config.paymentGatewaySecret}`,
      },
    });
    if (!resp.ok) {
      return {
        verified: false,
        pendingManualReview: true,
        message: `Gateway returned HTTP ${resp.status}. Queued for manual administrator verification.`,
      };
    }
    const json = await resp.json();
    const txData = json?.data;
    const gatewayRefNormalized = String(txData?.reference || "").trim().toUpperCase();
    const gatewayCurrency = String(txData?.currency || "").trim().toUpperCase();
    const paidKobo = Number(txData?.amount || 0);
    const expectedKobo = Math.round(amountNaira * 100);

    if (
      json?.status === true &&
      txData?.status === "success" &&
      gatewayCurrency === "NGN" &&
      gatewayRefNormalized === referenceNormalized &&
      Number.isFinite(paidKobo) &&
      paidKobo >= expectedKobo
    ) {
      return {
        verified: true,
        pendingManualReview: false,
        message: "Verified via Paystack merchant API and reconciled with payment record.",
      };
    }
    return {
      verified: false,
      pendingManualReview: true,
      message: "Gateway transaction fields did not match expected NGN settlement; pending administrator review.",
    };
  }

  function reconcileFirestorePaymentRecord(paymentRecord, { callerUid, callerIsAdmin, referenceNormalized, studentIdNumber, amountNaira }) {
    if (!paymentRecord) {
      return {
        ok: false,
        statusCode: 200,
        reason: "Pending payment record not found in Firestore for reconciliation; queued for manual administrator review.",
      };
    }
    const recordOwnerUid = String(paymentRecord.userId || "").trim();
    if (!callerIsAdmin && recordOwnerUid !== callerUid) {
      return {
        ok: false,
        statusCode: 403,
        reason: "Forbidden: payment record belongs to another user.",
      };
    }
    const recordRef = String(paymentRecord.referenceNormalized || paymentRecord.reference || "").trim().toUpperCase();
    if (recordRef !== referenceNormalized) {
      return {
        ok: false,
        statusCode: 200,
        reason: "Payment reference mismatch against stored Firestore record; queued for manual review.",
      };
    }
    const recordStudentId = String(paymentRecord.studentIdNumber || "").trim();
    if (recordStudentId !== studentIdNumber) {
      return {
        ok: false,
        statusCode: 200,
        reason: "Student ID mismatch against stored Firestore record; queued for manual review.",
      };
    }
    const recordAmount = Number(paymentRecord.amountNaira || 0);
    if (!Number.isFinite(recordAmount) || recordAmount !== amountNaira) {
      return {
        ok: false,
        statusCode: 200,
        reason: "Payment amount mismatch against stored Firestore record; queued for manual review.",
      };
    }
    const method = String(paymentRecord.method || "").trim();
    if (method !== "online_gateway") {
      return {
        ok: false,
        statusCode: 200,
        reason: `Direct settlement verification is only supported for online_gateway (Paystack); method '${method || "unknown"}' requires manual administrator verification.`,
      };
    }
    const status = String(paymentRecord.status || "").trim();
    if (status !== "pending") {
      return {
        ok: false,
        statusCode: 200,
        reason: `Payment record status is '${status || "unknown"}'; only pending online payments can be verified automatically.`,
      };
    }
    return { ok: true };
  }

  async function handler(req, res) {
    const ip = normalizeIp(req, config.trustedProxyHops);
    const rawPath = (typeof req.path === "string" && req.path ? req.path : req.url || "/").split("?")[0];
    const urlPath = rawPath.replace(/^\/adminAuth(?=\/|$)/, "") || "/";

    try {
      // Health check (exposes ZERO secrets or raw owner phone PII)
      if (req.method === "GET" && urlPath === "/health") {
        const creds = store ? await resolveAdminCredentials().catch(() => null) : null;
        return sendJson(res, 200, {
          ok: true,
          configured: isServerConfigured(),
          credentialsConfigured: Boolean(creds && creds.passwordHash),
          ownerPhonePinned: pinnedPhoneMatches,
          supportsPhoneOtp: typeof idTokenVerifier === "function",
          persistenceMode: store ? store.mode : "unconfigured",
          projectId: config.expectedProjectId,
          databaseId: config.firestoreDatabaseId,
          paymentGatewayConfigured: isPaymentGatewayConfigured(),
          ninVerificationConfigured: isNinVerificationConfigured(),
        });
      }

      // Explicitly block any public admin registration / second admin creation attempts
      if (
        urlPath === "/admin/register" ||
        urlPath === "/admin/create" ||
        urlPath === "/admin/signup" ||
        urlPath === "/admin/grant"
      ) {
        await recordAudit({
          eventType: "BLOCKED_SECOND_ADMIN_CREATION",
          outcome: "blocked",
          details: `Blocked ${req.method} request to disabled admin provisioning route`,
          ip,
          deviceInfo: sanitizeDeviceInfo(null, req),
        });
        return sendJson(res, 403, {
          error: "Single-administrator policy: creating additional administrator accounts is permanently disabled.",
        });
      }

      // 1A. POST /admin/login — Exclusive owner phone (07031677024 / +2347031677024) + Phone OTP ID token OR scrypt password -> mints Firebase Custom Token
      if (req.method === "POST" && urlPath === "/admin/login") {
        if (!isServerConfigured()) {
          return sendJson(res, 503, { error: getServerConfigError() });
        }

        const body = await readJsonBody(req);
        const deviceInfo = sanitizeDeviceInfo(body.deviceInfo, req);

        const retryMs = await checkLockout(ip);
        if (retryMs > 0) {
          const retrySec = Math.max(1, Math.ceil(retryMs / 1000));
          await recordAudit({
            eventType: "ADMIN_LOGIN_LOCKED_OUT",
            outcome: "locked_out",
            phoneMatched: false,
            details: "Rejected administrator login during active per-IP lockout window",
            ip,
            deviceInfo,
          });
          return sendJson(
            res,
            429,
            {
              error: `Too many failed administrator login attempts from this IP. Try again in ${Math.ceil(retrySec / 60)} minute(s).`,
              retryAfterSeconds: retrySec,
            },
            { "Retry-After": String(retrySec) }
          );
        }

        const creds = await resolveAdminCredentials();
        if (creds && (!creds.enabled || creds.uid !== OWNER_ADMIN_UID || !creds.phoneAuthorized)) {
          await recordFailedAttempt(ip);
          await recordAudit({
            eventType: "ADMIN_ACCESS_DENIED",
            outcome: "denied",
            phoneMatched: false,
            details: "Administrator account is disabled or violates single-owner binding",
            ip,
            deviceInfo,
          });
          return sendJson(res, 403, {
            error: "Administrator access is disabled or blocked by single-owner policy.",
          });
        }

        const submittedPhoneRaw = typeof body.phoneNumber === "string" ? body.phoneNumber.trim() : "";
        const normalizedPhone = normalizeNigerianPhone(submittedPhoneRaw);
        const phoneMatches =
          normalizedPhone !== null &&
          constantTimeEquals(normalizedPhone.e164, OWNER_ADMIN_PHONE_E164) &&
          typeof body.username !== "string";

        const submittedPhoneIdToken = typeof body.phoneIdToken === "string" ? body.phoneIdToken.trim() : "";
        const submittedPassword = typeof body.password === "string" ? body.password : "";

        let otpVerified = false;
        if (submittedPhoneIdToken) {
          try {
            const decodedPhone = await idTokenVerifier(submittedPhoneIdToken);
            otpVerified = validateOwnerPhoneOtpClaims(decodedPhone);
          } catch {
            otpVerified = false;
          }
        }

        if (phoneMatches && !submittedPhoneIdToken && submittedPassword && (!creds || !creds.passwordHash)) {
          return sendJson(res, 503, {
            error: "Administrator password credentials are not provisioned on the backend server. Sign in using Owner Phone SMS OTP verification or run owner setup.",
          });
        }

        const passwordMatches = submittedPassword
          ? verifySecret(submittedPassword, phoneMatches && creds?.passwordHash ? creds.passwordHash : "")
          : (verifySecret("", ""), false);

        const credentialProofVerified = otpVerified || passwordMatches;

        if (!phoneMatches || !credentialProofVerified) {
          const lockedNow = await recordFailedAttempt(ip);
          await recordAudit({
            eventType: lockedNow ? "ADMIN_LOGIN_LOCKED_OUT" : "ADMIN_LOGIN_FAILED",
            outcome: lockedNow ? "locked_out" : "failed",
            phoneMatched: phoneMatches,
            details: "Rejected administrator login: unauthorized phone number or invalid verification credentials",
            ip,
            deviceInfo,
          });
          if (lockedNow) {
            const retrySec = Math.max(1, Math.ceil(config.lockoutMs / 1000));
            return sendJson(
              res,
              429,
              {
                error: "Too many failed login attempts. Administrator login is temporarily locked for this IP.",
                retryAfterSeconds: retrySec,
              },
              { "Retry-After": String(retrySec) }
            );
          }
          return sendJson(res, 401, {
            error: "Invalid administrator phone number or verification credentials.",
          });
        }

        await clearThrottle(ip);

        if (typeof firebaseBridge?.ensureOwnerAdminClaims === "function") {
          await firebaseBridge.ensureOwnerAdminClaims(OWNER_ADMIN_UID);
        }

        const customClaims = {
          [ADMIN_CLAIM_KEY]: true,
          role: REQUIRED_ADMIN_ROLE,
        };
        let customToken;
        try {
          customToken = await customTokenCreator(OWNER_ADMIN_UID, customClaims);
        } catch (err) {
          logger.error?.(`Failed to mint Firebase custom token: ${err?.message || "unknown error"}`);
          return sendJson(res, 503, {
            error: "Unable to sign Firebase Custom Token on backend. Verify IAM Service Account Token Creator permissions.",
          });
        }

        const authMethod = otpVerified ? "phone_otp" : "phone_password";
        const { csrfToken, sessionToken, expiresAtMs, cookies } = await issueAdminSession(ip, OWNER_ADMIN_PHONE_E164);

        await recordAudit({
          eventType: "ADMIN_LOGIN_SUCCESS",
          outcome: "success",
          phoneMatched: true,
          details: `Owner administrator authenticated via ${authMethod} and issued Firebase custom token`,
          ip,
          deviceInfo,
        });

        return sendJson(
          res,
          200,
          {
            authenticated: true,
            uid: OWNER_ADMIN_UID,
            email: OWNER_ADMIN_EMAIL,
            phoneNumber: OWNER_ADMIN_PHONE_LOCAL,
            phoneNumberE164: OWNER_ADMIN_PHONE_E164,
            authMethod,
            [ADMIN_CLAIM_KEY]: true,
            role: REQUIRED_ADMIN_ROLE,
            customToken,
            sessionToken,
            csrfToken,
            expiresAtMs,
            inactivityTimeoutMs: config.inactivityTimeoutMs,
            sessionVersion,
          },
          { "Set-Cookie": cookies }
        );
      }

      // 1B. POST /admin/verify — Verifies existing Firebase Custom-Token ID Token on session resume
      if (req.method === "POST" && urlPath === "/admin/verify") {
        if (!isServerConfigured()) {
          return sendJson(res, 503, { error: getServerConfigError() });
        }

        const body = await readJsonBody(req);
        const deviceInfo = sanitizeDeviceInfo(body.deviceInfo, req);

        const retryMs = await checkLockout(ip);
        if (retryMs > 0) {
          const retrySec = Math.max(1, Math.ceil(retryMs / 1000));
          await recordAudit({
            eventType: "ADMIN_LOGIN_LOCKED_OUT",
            outcome: "locked_out",
            usernameMatched: false,
            details: "Rejected verification attempt during active per-IP lockout window",
            ip,
            deviceInfo,
          });
          return sendJson(
            res,
            429,
            {
              error: `Too many failed administrator verification attempts from this IP. Try again in ${Math.ceil(retrySec / 60)} minute(s).`,
              retryAfterSeconds: retrySec,
            },
            { "Retry-After": String(retrySec) }
          );
        }

        const tokenCheck = await verifyFirebaseTokenOrFail(req, body);
        if (!tokenCheck.ok) {
          const lockedNow = await recordFailedAttempt(ip);
          await recordAudit({
            eventType: lockedNow ? "ADMIN_LOGIN_LOCKED_OUT" : "ADMIN_TOKEN_INVALID",
            outcome: lockedNow ? "locked_out" : "failed",
            usernameMatched: false,
            details: tokenCheck.error,
            ip,
            deviceInfo,
          });
          if (lockedNow) {
            const retrySec = Math.max(1, Math.ceil(config.lockoutMs / 1000));
            return sendJson(
              res,
              429,
              {
                error: "Too many failed verification attempts. Administrator verification is temporarily locked for this IP.",
                retryAfterSeconds: retrySec,
              },
              { "Retry-After": String(retrySec) }
            );
          }
          return sendJson(res, tokenCheck.statusCode, { error: tokenCheck.error });
        }

        const claimCheck = validateCustomAdminClaims(tokenCheck.decoded);
        if (!claimCheck.ok) {
          const lockedNow = await recordFailedAttempt(ip);
          await recordAudit({
            eventType: "ADMIN_ACCESS_DENIED",
            outcome: "denied",
            usernameMatched: tokenCheck.decoded.uid === OWNER_ADMIN_UID,
            details: claimCheck.error,
            ip,
            deviceInfo,
          });
          if (lockedNow) {
            const retrySec = Math.max(1, Math.ceil(config.lockoutMs / 1000));
            return sendJson(
              res,
              429,
              {
                error: "Too many unauthorized administrator verification attempts from this IP. Temporarily locked.",
                retryAfterSeconds: retrySec,
              },
              { "Retry-After": String(retrySec) }
            );
          }
          return sendJson(res, claimCheck.statusCode, {
            error: claimCheck.error,
            code: claimCheck.code,
          });
        }

        const creds = await resolveAdminCredentials();
        if (creds && (!creds.enabled || !creds.phoneAuthorized || creds.uid !== OWNER_ADMIN_UID)) {
          return sendJson(res, 403, { error: "Administrator account is disabled." });
        }

        await clearThrottle(ip);
        const { csrfToken, sessionToken, expiresAtMs, cookies } = await issueAdminSession(ip, OWNER_ADMIN_PHONE_E164);

        await recordAudit({
          eventType: "ADMIN_SESSION_VERIFIED",
          outcome: "success",
          phoneMatched: true,
          details: "Owner administrator verified via Firebase custom-token ID token",
          ip,
          deviceInfo,
        });

        return sendJson(
          res,
          200,
          {
            authenticated: true,
            uid: OWNER_ADMIN_UID,
            email: OWNER_ADMIN_EMAIL,
            phoneNumber: OWNER_ADMIN_PHONE_LOCAL,
            phoneNumberE164: OWNER_ADMIN_PHONE_E164,
            [ADMIN_CLAIM_KEY]: true,
            role: REQUIRED_ADMIN_ROLE,
            sessionToken,
            csrfToken,
            expiresAtMs,
            inactivityTimeoutMs: config.inactivityTimeoutMs,
            sessionVersion,
          },
          { "Set-Cookie": cookies }
        );
      }

      // 1C. POST /admin/setup — Owner-verified write-once initial password setup when unprovisioned
      if (req.method === "POST" && urlPath === "/admin/setup") {
        if (!isServerConfigured()) {
          return sendJson(res, 503, { error: getServerConfigError() });
        }
        const retryMs = await checkLockout(ip);
        if (retryMs > 0) {
          const retrySec = Math.max(1, Math.ceil(retryMs / 1000));
          return sendJson(res, 429, { error: "Too many setup attempts from this IP.", retryAfterSeconds: retrySec }, { "Retry-After": String(retrySec) });
        }

        const existing = await resolveAdminCredentials();
        if (existing && existing.passwordHash) {
          return sendJson(res, 403, {
            error: "Administrator credentials are already configured. Initial setup is permanently locked.",
          });
        }

        const body = await readJsonBody(req);
        const deviceInfo = sanitizeDeviceInfo(body.deviceInfo, req);
        const tokenCheck = await verifyFirebaseTokenOrFail(req, body);
        if (!tokenCheck.ok) {
          await recordFailedAttempt(ip);
          return sendJson(res, tokenCheck.statusCode, { error: tokenCheck.error });
        }
        if (!validateOwnerGoogleClaims(tokenCheck.decoded)) {
          await recordFailedAttempt(ip);
          await recordAudit({
            eventType: "ADMIN_SETUP_DENIED",
            outcome: "denied",
            usernameMatched: false,
            details: "Rejected initial admin setup from non-owner Google account",
            ip,
            deviceInfo,
          });
          return sendJson(res, 403, {
            error: `Initial setup is restricted strictly to verified owner Google account (${OWNER_ADMIN_EMAIL}).`,
          });
        }

        const newPassword = typeof body.newPassword === "string" ? body.newPassword : "";
        const pwError = validateStrongPassword(newPassword);
        if (pwError) {
          return sendJson(res, 400, { error: pwError });
        }

        const rawRecoveryKey = crypto.randomBytes(24).toString("base64url");
        const passwordHash = hashSecret(newPassword);
        const recoveryKeyHash = hashSecret(rawRecoveryKey);

        const bootstrap = await store.bootstrapAdminCredentials({
          phoneNumber: OWNER_ADMIN_PHONE_E164,
          uid: OWNER_ADMIN_UID,
          ownerEmail: OWNER_ADMIN_EMAIL,
          passwordHash,
          recoveryKeyHash,
          enabled: true,
          updatedAtMs: nowFn(),
        });
        if (!bootstrap?.created) {
          return sendJson(res, 403, {
            error: "Administrator credentials are already configured. Initial setup is permanently locked.",
          });
        }

        if (typeof firebaseBridge?.ensureOwnerAdminClaims === "function") {
          await firebaseBridge.ensureOwnerAdminClaims(OWNER_ADMIN_UID);
        }
        await clearThrottle(ip);

        await recordAudit({
          eventType: "ADMIN_INITIAL_SETUP",
          outcome: "success",
          phoneMatched: true,
          details: "Owner completed initial administrator password setup",
          ip,
          deviceInfo,
        });

        return sendJson(res, 201, {
          configured: true,
          phoneNumber: OWNER_ADMIN_PHONE_LOCAL,
          phoneNumberE164: OWNER_ADMIN_PHONE_E164,
          uid: OWNER_ADMIN_UID,
          recoveryKey: rawRecoveryKey,
        });
      }

      // 1D. POST /admin/recover — Owner-verified password reset (Owner Google ID token OR valid server recovery key)
      if (req.method === "POST" && urlPath === "/admin/recover") {
        if (!isServerConfigured()) {
          return sendJson(res, 503, { error: getServerConfigError() });
        }

        const retryMs = await checkLockout(ip);
        if (retryMs > 0) {
          const retrySec = Math.max(1, Math.ceil(retryMs / 1000));
          return sendJson(
            res,
            429,
            { error: "Too many failed administrator recovery attempts from this IP.", retryAfterSeconds: retrySec },
            { "Retry-After": String(retrySec) }
          );
        }

        const body = await readJsonBody(req);
        const deviceInfo = sanitizeDeviceInfo(body.deviceInfo, req);
        const existing = await resolveAdminCredentials();

        const hasBearerOrIdToken = Boolean(extractBearerToken(req) || (typeof body.idToken === "string" && body.idToken.trim()));
        const rawRecoveryKey = typeof body.recoveryKey === "string" ? body.recoveryKey.trim() : "";

        if (!hasBearerOrIdToken && !rawRecoveryKey) {
          await recordFailedAttempt(ip);
          return sendJson(res, 401, {
            error: "Verified owner Google authentication or valid recovery key is required.",
          });
        }

        let ownerVerified = false;

        if (hasBearerOrIdToken) {
          const tokenCheck = await verifyFirebaseTokenOrFail(req, body);
          if (!tokenCheck.ok || !validateOwnerGoogleClaims(tokenCheck.decoded)) {
            await recordFailedAttempt(ip);
            await recordAudit({
              eventType: "ADMIN_RECOVERY_DENIED",
              outcome: "denied",
              usernameMatched: false,
              details: "Rejected admin password recovery: caller failed owner Google verification",
              ip,
              deviceInfo,
            });
            return sendJson(res, 403, {
              error: `Access denied. Only the verified owner account (${OWNER_ADMIN_EMAIL}) can reset the administrator password.`,
            });
          }
          ownerVerified = true;
        }

        if (rawRecoveryKey) {
          const storedRecoveryHash = existing?.recoveryKeyHash || config.recoveryKeyHash || "";
          const recoveryMatched = storedRecoveryHash ? verifySecret(rawRecoveryKey, storedRecoveryHash) : false;
          if (!recoveryMatched) {
            await recordFailedAttempt(ip);
            await recordAudit({
              eventType: "ADMIN_RECOVERY_DENIED",
              outcome: "denied",
              usernameMatched: false,
              details: "Rejected admin password recovery: invalid recovery key",
              ip,
              deviceInfo,
            });
            return sendJson(res, 403, { error: "Invalid administrator recovery key." });
          }
          ownerVerified = true;
        }

        if (!ownerVerified) {
          await recordFailedAttempt(ip);
          return sendJson(res, 403, { error: "Owner verification failed." });
        }

        const newPassword = typeof body.newPassword === "string" ? body.newPassword : "";
        const pwError = validateStrongPassword(newPassword);
        if (pwError) {
          return sendJson(res, 400, { error: pwError });
        }

        const newPasswordHash = hashSecret(newPassword);
        const recoveryKeyHash = existing?.recoveryKeyHash || config.recoveryKeyHash || hashSecret(crypto.randomBytes(24).toString("base64url"));

        await store.setAdminCredentials({
          phoneNumber: OWNER_ADMIN_PHONE_E164,
          uid: OWNER_ADMIN_UID,
          ownerEmail: OWNER_ADMIN_EMAIL,
          passwordHash: newPasswordHash,
          recoveryKeyHash,
          enabled: true,
          updatedAtMs: nowFn(),
        });

        if (typeof firebaseBridge?.ensureOwnerAdminClaims === "function") {
          await firebaseBridge.ensureOwnerAdminClaims(OWNER_ADMIN_UID);
        }
        await firebaseBridge?.revokeRefreshTokens?.(OWNER_ADMIN_UID).catch(() => {});
        await store.deleteAllSessions();
        await clearThrottle(ip);

        await recordAudit({
          eventType: "ADMIN_PASSWORD_RECOVERED",
          outcome: "success",
          phoneMatched: true,
          details: "Owner administrator password reset and all active sessions revoked",
          ip,
          deviceInfo,
        });

        return sendJson(res, 200, {
          recovered: true,
          phoneNumber: OWNER_ADMIN_PHONE_LOCAL,
          phoneNumberE164: OWNER_ADMIN_PHONE_E164,
          uid: OWNER_ADMIN_UID,
          message: "Administrator password updated. All previous sessions were revoked.",
        });
      }

      // 2. POST /admin/refresh
      if (req.method === "POST" && urlPath === "/admin/refresh") {
        const authCheck = await authenticateSessionRequest(req, { requireCsrfForCookie: true });
        if (!authCheck.ok) {
          return sendJson(res, authCheck.statusCode, { error: authCheck.error });
        }
        const refreshedAt = nowFn();
        const touched = await store.touchSession(authCheck.session.sessionId, refreshedAt);
        if (!touched) {
          return sendJson(res, 401, { error: "Session has been revoked or expired." });
        }
        return sendJson(res, 200, {
          authenticated: true,
          uid: OWNER_ADMIN_UID,
          [ADMIN_CLAIM_KEY]: true,
          role: REQUIRED_ADMIN_ROLE,
          expiresAtMs: authCheck.session.expiresAtMs,
          inactivityTimeoutMs: config.inactivityTimeoutMs,
          sessionVersion,
        });
      }

      // 3. GET /admin/session
      if (req.method === "GET" && urlPath === "/admin/session") {
        const authCheck = await authenticateSessionRequest(req, { requireCsrfForCookie: false });
        if (!authCheck.ok) {
          return sendJson(res, authCheck.statusCode, { error: authCheck.error });
        }
        return sendJson(res, 200, {
          authenticated: true,
          uid: OWNER_ADMIN_UID,
          [ADMIN_CLAIM_KEY]: true,
          role: REQUIRED_ADMIN_ROLE,
          expiresAtMs: authCheck.session.expiresAtMs,
          sessionVersion,
        });
      }

      // 4. GET /admin/audit-logs (protected admin audit log viewer backed by store)
      if (req.method === "GET" && urlPath === "/admin/audit-logs") {
        const authCheck = await authenticateSessionRequest(req, { requireCsrfForCookie: false });
        if (!authCheck.ok) {
          return sendJson(res, authCheck.statusCode, { error: authCheck.error });
        }
        const logs = await store.listAuditLogs(100);
        return sendJson(res, 200, { logs });
      }

      // 5. POST /admin/logout
      if (req.method === "POST" && urlPath === "/admin/logout") {
        const authCheck = await authenticateSessionRequest(req, { requireCsrfForCookie: true });
        if (!authCheck.ok) {
          return sendJson(res, authCheck.statusCode, { error: authCheck.error });
        }
        const body = await readJsonBody(req).catch(() => ({}));
        const deviceInfo = sanitizeDeviceInfo(body.deviceInfo, req);
        await store.deleteSession(authCheck.session.sessionId);
        await firebaseBridge?.revokeRefreshTokens?.(OWNER_ADMIN_UID).catch(() => {});
        await recordAudit({
          eventType: "ADMIN_LOGOUT",
          outcome: "success",
          usernameMatched: true,
          details: "Owner administrator signed out and session invalidated",
          ip,
          deviceInfo,
        });
        return sendJson(
          res,
          200,
          { loggedOut: true },
          {
            "Set-Cookie": [
              buildClearCookieHeader("jy_admin_sid", { httpOnly: true, secure: config.secureCookies }),
              buildClearCookieHeader("jy_admin_csrf", { httpOnly: false, secure: config.secureCookies }),
            ],
          }
        );
      }

      // 6. POST /payments/verify (requires verified Firebase ID Token + Firestore reconciliation + Paystack settlement check)
      if (req.method === "POST" && urlPath === "/payments/verify") {
        const body = await readJsonBody(req);
        const tokenCheck = await verifyFirebaseTokenOrFail(req, body);
        if (!tokenCheck.ok) {
          return sendJson(res, tokenCheck.statusCode, { error: tokenCheck.error });
        }

        const reference = typeof body.reference === "string" ? body.reference.trim() : "";
        const referenceNormalized = reference.toUpperCase();
        const studentIdNumber = typeof body.studentIdNumber === "string" ? body.studentIdNumber.trim() : "";
        const paymentId = typeof body.paymentId === "string" ? body.paymentId.trim() : "";
        const amountNaira = Number(body.amountNaira);

        if (
          reference.length < 4 ||
          reference.length > 100 ||
          studentIdNumber.length < 2 ||
          studentIdNumber.length > 40 ||
          paymentId.length > 128 ||
          !Number.isFinite(amountNaira) ||
          amountNaira <= 0
        ) {
          return sendJson(res, 400, {
            error: "Invalid payment verification payload: reference, positive amountNaira, and studentIdNumber are required.",
          });
        }

        const callerIsAdmin = validateCustomAdminClaims(tokenCheck.decoded).ok;
        if (typeof body.userId === "string" && body.userId.trim() && body.userId.trim() !== tokenCheck.decoded.uid && !callerIsAdmin) {
          return sendJson(res, 403, { error: "Forbidden: cannot verify payment for another user." });
        }

        const deviceInfo = sanitizeDeviceInfo(body.deviceInfo, req);

        if (!store || typeof store.getPaymentById !== "function" || typeof store.findPaymentByReference !== "function") {
          await recordAudit({
            eventType: "PAYMENT_VERIFY_QUEUED",
            outcome: "pending_manual_review",
            usernameMatched: callerIsAdmin,
            details: `Payment reconciliation store unavailable (ref=${referenceNormalized})`,
            ip,
            deviceInfo,
          });
          return sendJson(res, 200, {
            verified: false,
            pendingManualReview: true,
            gatewayReference: reference,
            message: "Payment verification store unavailable; transaction remains pending manual administrator review.",
          });
        }

        const paymentRecord = paymentId
          ? await store.getPaymentById(paymentId)
          : await store.findPaymentByReference(referenceNormalized);

        const reconciliation = reconcileFirestorePaymentRecord(paymentRecord, {
          callerUid: tokenCheck.decoded.uid,
          callerIsAdmin,
          referenceNormalized,
          studentIdNumber,
          amountNaira,
        });

        if (!reconciliation.ok) {
          if (reconciliation.statusCode === 403) {
            await recordAudit({
              eventType: "PAYMENT_VERIFY_FORBIDDEN",
              outcome: "denied",
              usernameMatched: callerIsAdmin,
              details: `Cross-user payment verify blocked (ref=${referenceNormalized})`,
              ip,
              deviceInfo,
            });
            return sendJson(res, 403, { error: reconciliation.reason });
          }
          await recordAudit({
            eventType: "PAYMENT_VERIFY_PENDING",
            outcome: "pending_manual_review",
            usernameMatched: callerIsAdmin,
            details: `Payment reconciliation pending (ref=${referenceNormalized}): ${reconciliation.reason}`,
            ip,
            deviceInfo,
          });
          return sendJson(res, 200, {
            verified: false,
            pendingManualReview: true,
            gatewayReference: reference,
            message: reconciliation.reason,
          });
        }

        if (!isPaymentGatewayConfigured()) {
          await recordAudit({
            eventType: "PAYMENT_VERIFY_QUEUED",
            outcome: "pending_manual_review",
            usernameMatched: callerIsAdmin,
            details: `Payment verification queued for manual review; gateway secret unset (ref=${referenceNormalized})`,
            ip,
            deviceInfo,
          });
          return sendJson(res, 200, {
            verified: false,
            pendingManualReview: true,
            gatewayReference: reference,
            message:
              "Payment record reconciled; Paystack gateway secret is not configured so transaction remains pending administrator review.",
          });
        }

        const result = paymentVerifier
          ? await paymentVerifier({
              reference,
              referenceNormalized,
              amountNaira,
              studentIdNumber,
              paymentId: paymentRecord.id || paymentId,
              callerUid: tokenCheck.decoded.uid,
              paymentRecord,
            })
          : await verifyGatewayWithPaystack(referenceNormalized, amountNaira);

        await recordAudit({
          eventType: result.verified ? "PAYMENT_VERIFY_CONFIRMED" : "PAYMENT_VERIFY_PENDING",
          outcome: result.verified ? "verified" : "pending_manual_review",
          usernameMatched: callerIsAdmin,
          details: `Payment verify ${result.verified ? "confirmed" : "pending"} for ${referenceNormalized}`,
          ip,
          deviceInfo,
        });

        return sendJson(res, 200, {
          verified: Boolean(result.verified),
          pendingManualReview: !result.verified,
          gatewayReference: reference,
          message: result.message || (result.verified ? "Verified by payment backend" : "Pending manual verification"),
        });
      }

      // 7A. POST /students/register-nin — Atomic student registration with compulsory unique 11-digit NIN
      if (req.method === "POST" && urlPath === "/students/register-nin") {
        if (!isNinVerificationConfigured()) {
          return sendJson(res, 503, {
            code: "NIN_SERVICE_UNAVAILABLE",
            error: getNinConfigError(),
          });
        }

        const body = await readJsonBody(req, MAX_NIN_REGISTER_BODY_BYTES);
        const deviceInfo = sanitizeDeviceInfo(body.deviceInfo, req);
        const tokenCheck = await verifyFirebaseTokenOrFail(req, body);
        if (!tokenCheck.ok) {
          return sendJson(res, tokenCheck.statusCode, { error: tokenCheck.error });
        }

        const callerIsAdmin = validateCustomAdminClaims(tokenCheck.decoded).ok;
        const requestedTargetUid = typeof body.targetUid === "string" ? body.targetUid.trim() : "";
        const uid = requestedTargetUid || tokenCheck.decoded.uid;

        if (!/^[a-zA-Z0-9_-]{1,128}$/.test(uid)) {
          return sendJson(res, 400, { code: "INVALID_TARGET_UID", error: "Invalid target student UID." });
        }
        if (!callerIsAdmin && uid !== tokenCheck.decoded.uid) {
          return sendJson(res, 403, { error: "Forbidden: cannot register another user's profile." });
        }

        const nin11 = normalizeAndValidateNin(typeof body.nin === "string" ? body.nin : "");
        if (!nin11) {
          return sendJson(res, 400, {
            code: "INVALID_NIN",
            error: "A valid 11-digit National Identification Number (NIN) is compulsory for registration.",
          });
        }

        const str = (v) => (typeof v === "string" ? v.trim() : "");
        const boundStr = (v, max) => str(v).slice(0, max);
        const fullName = str(body.fullName);
        const gender = str(body.gender) || "Male";
        const dateOfBirth = str(body.dateOfBirth);
        const phoneNumber = str(body.phoneNumber);
        const whatsappNumber = boundStr(body.whatsappNumber, 30);
        const email = str(body.email);
        const nationality = boundStr(body.nationality, 60) || "Nigerian";
        const residentialAddress = str(body.residentialAddress);
        const stateOfOrigin = str(body.stateOfOrigin);
        const localGovernmentArea = str(body.localGovernmentArea);
        const highestQualification = boundStr(body.highestQualification, 80);
        const institutionName = boundStr(body.institutionName, 150);
        const academicStatus = boundStr(body.academicStatus, 80);
        const areaOfSpecialization = boundStr(body.areaOfSpecialization, 120);
        const rawKnowledge = str(body.computerKnowledgeLevel);
        const computerKnowledgeLevel = ["Beginner", "Intermediate", "Advanced"].includes(rawKnowledge) ? rawKnowledge : "Beginner";
        const previousTraining = boundStr(body.previousTraining, 200);
        const existingSkills = boundStr(body.existingSkills, 200);
        const nextOfKin = str(body.nextOfKin);
        const nextOfKinRelationship = boundStr(body.nextOfKinRelationship, 60);
        const nextOfKinPhone = str(body.nextOfKinPhone);
        const nextOfKinAltPhone = boundStr(body.nextOfKinAltPhone, 30);
        const guardianName = boundStr(body.guardianName, 120);
        const guardianPhone = boundStr(body.guardianPhone, 30);
        const passportPhotoBase64 = typeof body.passportPhotoBase64 === "string" ? body.passportPhotoBase64 : "";
        const selectedProgrammeId = str(body.selectedProgrammeId);
        const selectedProgrammeTitle = str(body.selectedProgrammeTitle);
        const courseCategory = boundStr(body.courseCategory, 80);
        const rawLevel = str(body.trainingLevel);
        const trainingLevel = ["Beginner", "Intermediate", "Advanced"].includes(rawLevel) ? rawLevel : "Beginner";
        const trainingDuration = boundStr(body.trainingDuration, 40);
        const startDate = boundStr(body.startDate, 40);
        const expectedEndDate = boundStr(body.expectedEndDate, 40);
        const trainingSessionId = boundStr(body.trainingSessionId, 128);
        const trainingSessionLabel = boundStr(body.trainingSessionLabel, 120);
        const trainingLocation = boundStr(body.trainingLocation, 120);
        const trainingMode = boundStr(body.trainingMode, 80);
        const declarationAccepted = body.declarationAccepted === true;
        const studentIdNumber = str(body.studentIdNumber) || `JYC-${new Date(nowFn()).getUTCFullYear()}-${String(Math.floor(1000 + Math.random() * 9000))}`;
        const registrationDate = str(body.registrationDate) || new Date(nowFn()).toISOString().slice(0, 10);

        if (
          fullName.length < 2 || fullName.length > 120 ||
          gender.length < 1 || gender.length > 30 ||
          dateOfBirth.length < 1 || dateOfBirth.length > 30 ||
          phoneNumber.length < 4 || phoneNumber.length > 30 ||
          email.length < 3 || email.length > 120 ||
          residentialAddress.length < 2 || residentialAddress.length > 250 ||
          stateOfOrigin.length < 2 || stateOfOrigin.length > 60 ||
          localGovernmentArea.length > 80 ||
          nextOfKin.length < 2 || nextOfKin.length > 120 ||
          nextOfKinPhone.length < 4 || nextOfKinPhone.length > 30 ||
          passportPhotoBase64.length > 350000 ||
          selectedProgrammeId.length < 1 || selectedProgrammeId.length > 128 ||
          selectedProgrammeTitle.length < 2 || selectedProgrammeTitle.length > 120 ||
          studentIdNumber.length < 3 || studentIdNumber.length > 40 ||
          registrationDate.length < 2 || registrationDate.length > 40
        ) {
          return sendJson(res, 400, {
            code: "INVALID_REGISTRATION_PAYLOAD",
            error: "Please complete all required student registration fields accurately.",
          });
        }

        const approvalStatus = callerIsAdmin && body.approvalStatus === "approved" ? "approved" : "pending";
        const paymentStatus = callerIsAdmin && ["unpaid", "pending"].includes(body.paymentStatus) ? body.paymentStatus : "unpaid";

        const { ninHmac, ninLast4 } = computeNinHmac(nin11, config.ninHmacSecret);
        const userProfile = {
          userId: uid,
          role: "student",
          studentIdNumber,
          fullName,
          gender,
          dateOfBirth,
          phoneNumber,
          whatsappNumber,
          email,
          nationality,
          residentialAddress,
          stateOfOrigin,
          localGovernmentArea,
          highestQualification,
          institutionName,
          academicStatus,
          areaOfSpecialization,
          computerKnowledgeLevel,
          previousTraining,
          existingSkills,
          nextOfKin,
          nextOfKinRelationship,
          nextOfKinPhone,
          nextOfKinAltPhone,
          guardianName,
          guardianPhone,
          passportPhotoBase64,
          selectedProgrammeId,
          selectedProgrammeTitle,
          courseCategory,
          trainingLevel,
          trainingDuration,
          startDate,
          expectedEndDate,
          trainingSessionId,
          trainingSessionLabel,
          trainingLocation,
          trainingMode,
          trainingStatus: "upcoming",
          scheduleHistory: [],
          declarationAccepted,
          practicalAssignmentsCompleted: 0,
          registrationDate,
          approvalStatus,
          paymentStatus,
          courseProgressPercent: 0,
          status: "active",
        };
        const directoryEntry = {
          userId: uid,
          fullName,
          studentIdNumber,
          role: "student",
          selectedProgrammeTitle,
          isOnline: true,
        };
        const activityLog = {
          actorUid: tokenCheck.decoded.uid,
          actorName: callerIsAdmin ? "Administrator" : fullName,
          action: "REGISTER_STUDENT_NIN",
          targetId: uid,
          details: `Registered ${fullName} (${studentIdNumber}) with verified NIN`,
        };

        const txRes = await store.registerStudentWithNin({
          uid,
          ninHmac,
          ninLast4,
          userProfile,
          directoryEntry,
          activityLog,
          nowMs: nowFn(),
        });

        if (!txRes.ok) {
          await recordAudit({
            eventType: txRes.code === "DUPLICATE_NIN" ? "STUDENT_NIN_DUPLICATE_BLOCKED" : "STUDENT_NIN_REJECTED",
            outcome: "rejected",
            usernameMatched: callerIsAdmin,
            targetUid: uid,
            details: `Blocked student NIN registration (${txRes.code})`,
            ip,
            deviceInfo,
          });
          return sendJson(res, txRes.statusCode || 409, {
            code: txRes.code,
            error: txRes.error,
          });
        }

        await recordAudit({
          eventType: "STUDENT_NIN_REGISTERED",
          outcome: "success",
          usernameMatched: callerIsAdmin,
          targetUid: uid,
          details: `Completed unique NIN registration for student ${studentIdNumber}`,
          ip,
          deviceInfo,
        });

        return sendJson(res, 201, {
          registered: true,
          uid,
          studentIdNumber,
          ninVerified: true,
          ninLast4,
        });
      }

      // 7B. POST /students/verify-legacy-nin — One-time NIN linking for legacy student accounts without ninVerified
      if (req.method === "POST" && urlPath === "/students/verify-legacy-nin") {
        if (!isNinVerificationConfigured()) {
          return sendJson(res, 503, {
            code: "NIN_SERVICE_UNAVAILABLE",
            error: getNinConfigError(),
          });
        }

        const body = await readJsonBody(req);
        const deviceInfo = sanitizeDeviceInfo(body.deviceInfo, req);
        const tokenCheck = await verifyFirebaseTokenOrFail(req, body);
        if (!tokenCheck.ok) {
          return sendJson(res, tokenCheck.statusCode, { error: tokenCheck.error });
        }

        const callerIsAdmin = validateCustomAdminClaims(tokenCheck.decoded).ok;
        const requestedTargetUid = typeof body.targetUid === "string" ? body.targetUid.trim() : "";
        const uid = requestedTargetUid || tokenCheck.decoded.uid;

        if (!/^[a-zA-Z0-9_-]{1,128}$/.test(uid)) {
          return sendJson(res, 400, { code: "INVALID_TARGET_UID", error: "Invalid student UID." });
        }
        if (!callerIsAdmin && uid !== tokenCheck.decoded.uid) {
          return sendJson(res, 403, { error: "Forbidden: cannot link NIN for another user." });
        }

        const nin11 = normalizeAndValidateNin(typeof body.nin === "string" ? body.nin : "");
        if (!nin11) {
          return sendJson(res, 400, {
            code: "INVALID_NIN",
            error: "Please enter a valid 11-digit National Identification Number (NIN).",
          });
        }

        const { ninHmac, ninLast4 } = computeNinHmac(nin11, config.ninHmacSecret);
        const txRes = await store.linkLegacyStudentNin({
          uid,
          ninHmac,
          ninLast4,
          activityLog: {
            actorUid: tokenCheck.decoded.uid,
            actorName: callerIsAdmin ? "Administrator" : "Student",
            action: "LEGACY_STUDENT_NIN_LINKED",
            targetId: uid,
            details: "Linked verified NIN to existing student account",
          },
          nowMs: nowFn(),
        });

        if (!txRes.ok) {
          await recordAudit({
            eventType: txRes.code === "DUPLICATE_NIN" ? "LEGACY_NIN_DUPLICATE_BLOCKED" : "LEGACY_NIN_LINK_REJECTED",
            outcome: "rejected",
            usernameMatched: callerIsAdmin,
            targetUid: uid,
            details: `Blocked legacy NIN link (${txRes.code})`,
            ip,
            deviceInfo,
          });
          return sendJson(res, txRes.statusCode || 409, {
            code: txRes.code,
            error: txRes.error,
          });
        }

        await recordAudit({
          eventType: "LEGACY_STUDENT_NIN_LINKED",
          outcome: "success",
          usernameMatched: callerIsAdmin,
          targetUid: uid,
          details: "Legacy student account linked unique NIN successfully",
          ip,
          deviceInfo,
        });

        return sendJson(res, 200, {
          verified: true,
          uid,
          ninVerified: true,
          ninLast4,
        });
      }

      // 7C. POST /admin/students/nin-correction — Owner-Admin-only atomic NIN recovery/correction
      if (req.method === "POST" && urlPath === "/admin/students/nin-correction") {
        if (!isNinVerificationConfigured()) {
          return sendJson(res, 503, {
            code: "NIN_SERVICE_UNAVAILABLE",
            error: getNinConfigError(),
          });
        }

        const body = await readJsonBody(req);
        const deviceInfo = sanitizeDeviceInfo(body.deviceInfo, req);
        const tokenCheck = await verifyFirebaseTokenOrFail(req, body);
        if (!tokenCheck.ok) {
          return sendJson(res, tokenCheck.statusCode, { error: tokenCheck.error });
        }

        const claimCheck = validateCustomAdminClaims(tokenCheck.decoded);
        if (!claimCheck.ok) {
          await recordAudit({
            eventType: "ADMIN_NIN_CORRECTION_DENIED",
            outcome: "denied",
            usernameMatched: tokenCheck.decoded.uid === OWNER_ADMIN_UID,
            targetUid: typeof body.targetUid === "string" ? body.targetUid.trim() : OWNER_ADMIN_UID,
            details: "Rejected student NIN correction from non-admin caller",
            ip,
            deviceInfo,
          });
          return sendJson(res, claimCheck.statusCode, {
            code: claimCheck.code,
            error: claimCheck.error,
          });
        }

        const targetUid = typeof body.targetUid === "string" ? body.targetUid.trim() : "";
        if (!/^[a-zA-Z0-9_-]{1,128}$/.test(targetUid)) {
          return sendJson(res, 400, { code: "INVALID_TARGET_UID", error: "Valid target student UID is required." });
        }

        const newNin11 = normalizeAndValidateNin(typeof body.newNin === "string" ? body.newNin : typeof body.nin === "string" ? body.nin : "");
        if (!newNin11) {
          return sendJson(res, 400, {
            code: "INVALID_NIN",
            error: "Please enter a valid 11-digit National Identification Number (NIN).",
          });
        }

        const safeReason = sanitizeScalarString(typeof body.reason === "string" ? body.reason : "", 200) || "Owner administrator NIN correction";
        if (safeReason.length < 3) {
          return sendJson(res, 400, {
            code: "INVALID_REASON",
            error: "Please provide a brief administrative reason for the NIN correction.",
          });
        }

        const { ninHmac: newNinHmac, ninLast4: newNinLast4 } = computeNinHmac(newNin11, config.ninHmacSecret);
        const txRes = await store.correctStudentNinAdmin({
          targetUid,
          newNinHmac,
          newNinLast4,
          activityLog: {
            actorUid: OWNER_ADMIN_UID,
            actorName: "Owner Administrator",
            action: "ADMIN_NIN_CORRECTION",
            targetId: targetUid,
            details: `Administrator updated student NIN record (${safeReason})`,
          },
          nowMs: nowFn(),
        });

        if (!txRes.ok) {
          await recordAudit({
            eventType: "ADMIN_NIN_CORRECTION_FAILED",
            outcome: "rejected",
            phoneMatched: true,
            targetUid,
            details: `NIN correction rejected (${txRes.code}): ${safeReason}`,
            ip,
            deviceInfo,
          });
          return sendJson(res, txRes.statusCode || 409, {
            code: txRes.code,
            error: txRes.error,
          });
        }

        await recordAudit({
          eventType: "ADMIN_STUDENT_NIN_CORRECTED",
          outcome: "success",
          phoneMatched: true,
          targetUid,
          details: `Owner administrator corrected student NIN (${safeReason})`,
          ip,
          deviceInfo,
        });

        return sendJson(res, 200, {
          corrected: true,
          uid: targetUid,
          ninVerified: true,
          ninLast4: newNinLast4,
          previousNinCleared: Boolean(txRes.previousNinCleared),
        });
      }

      // Deny-by-default for any unrecognized endpoint
      return sendJson(res, 404, { error: "Endpoint not found." });
    } catch (err) {
      const code = err?.statusCode || 500;
      return sendJson(res, code, { error: code === 500 ? "Internal authentication server error." : err.message });
    }
  }

  return {
    handler,
    createHttpServer: () => http.createServer(handler),
    getAuditLogs: async (limit = 100) => (store ? store.listAuditLogs(limit) : []),
    getActiveSessionCount: async () => (store && store.getSessionCount ? store.getSessionCount() : 0),
    getStore: () => store,
  };
}

if (require.main === module) {
  const port = Number(process.env.PORT || 8080);
  const service = createAdminAuthService();
  const server = service.createHttpServer();
  server.listen(port, "0.0.0.0", () => {
    console.log(`JY-COMPUTERS Owner Administrator Auth Server listening on port ${port}`);
  });
}

module.exports = {
  createAdminAuthService,
  normalizeIp,
  parseTrustedProxyHops,
  mergeOwnerAdminClaims,
};
