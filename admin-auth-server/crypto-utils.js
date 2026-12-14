"use strict";

const crypto = require("node:crypto");

const OWNER_ADMIN_UID = "msUb7EcbUye0HyBqCNMe7FCIKvA3";
const OWNER_ADMIN_EMAIL = "joshua.dangana@gmail.com";
const EXPECTED_PROJECT_ID = "gen-lang-client-0200990761";
const ADMIN_CLAIM_KEY = "jySingleAdmin";
const REQUIRED_ADMIN_ROLE = "admin";
const OWNER_ADMIN_PHONE_LOCAL = "07031677024";
const OWNER_ADMIN_PHONE_E164 = "+2347031677024";
const SINGLE_ADMIN_UID = OWNER_ADMIN_UID;
const SCRYPT_N = 16384;
const SCRYPT_R = 8;
const SCRYPT_P = 1;
const SCRYPT_KEYLEN = 64;

// Precomputed dummy scrypt hash so unauthorized phone numbers execute identical scrypt work
const DUMMY_SALT = Buffer.from("00112233445566778899aabbccddeeff", "hex");
const DUMMY_KEY = crypto.scryptSync("dummy-constant-time-work", DUMMY_SALT, SCRYPT_KEYLEN, {
  N: SCRYPT_N,
  r: SCRYPT_R,
  p: SCRYPT_P,
});

function hashSecret(plainText) {
  if (typeof plainText !== "string" || plainText.length === 0) {
    throw new Error("Secret value must be a non-empty string.");
  }
  const salt = crypto.randomBytes(16);
  const derived = crypto.scryptSync(plainText, salt, SCRYPT_KEYLEN, {
    N: SCRYPT_N,
    r: SCRYPT_R,
    p: SCRYPT_P,
  });
  return `scrypt$${SCRYPT_N}$${SCRYPT_R}$${SCRYPT_P}$${salt.toString("base64url")}$${derived.toString("base64url")}`;
}

function verifySecret(plainText, encodedHash) {
  if (typeof plainText !== "string" || plainText.length === 0 || typeof encodedHash !== "string") {
    crypto.scryptSync(plainText || "invalid", DUMMY_SALT, SCRYPT_KEYLEN, {
      N: SCRYPT_N,
      r: SCRYPT_R,
      p: SCRYPT_P,
    });
    return false;
  }
  const parts = encodedHash.split("$");
  if (parts.length !== 6 || parts[0] !== "scrypt") {
    crypto.scryptSync(plainText, DUMMY_SALT, SCRYPT_KEYLEN, {
      N: SCRYPT_N,
      r: SCRYPT_R,
      p: SCRYPT_P,
    });
    return false;
  }
  const N = Number(parts[1]);
  const r = Number(parts[2]);
  const p = Number(parts[3]);
  const salt = Buffer.from(parts[4], "base64url");
  const expected = Buffer.from(parts[5], "base64url");
  if (!Number.isFinite(N) || !Number.isFinite(r) || !Number.isFinite(p) || salt.length < 8 || expected.length < 16) {
    crypto.scryptSync(plainText, DUMMY_SALT, SCRYPT_KEYLEN, {
      N: SCRYPT_N,
      r: SCRYPT_R,
      p: SCRYPT_P,
    });
    return false;
  }
  const derived = crypto.scryptSync(plainText, salt, expected.length, { N, r, p });
  return crypto.timingSafeEqual(derived, expected);
}

function constantTimeEquals(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const aHash = crypto.createHash("sha256").update(a, "utf8").digest();
  const bHash = crypto.createHash("sha256").update(b, "utf8").digest();
  return crypto.timingSafeEqual(aHash, bHash);
}

/**
 * Strictly normalizes Nigerian mobile numbers (`07031677024`, `+2347031677024`,
 * `2347031677024`, `002347031677024`, `+23407031677024` with optional spaces/dashes/parens)
 * to `{ local, e164 }` or returns `null` if invalid.
 */
function normalizeNigerianPhone(rawPhone) {
  if (typeof rawPhone !== "string") return null;
  const compact = rawPhone.replace(/[\s\-().]/g, "").trim();
  if (!/^\+?[0-9]+$/.test(compact)) return null;

  let national = null;
  if (compact.startsWith("+2340") && compact.length === 15) {
    national = compact.slice(5);
  } else if (compact.startsWith("+234") && compact.length === 14) {
    national = compact.slice(4);
  } else if (compact.startsWith("002340") && compact.length === 17) {
    national = compact.slice(6);
  } else if (compact.startsWith("00234") && compact.length === 16) {
    national = compact.slice(5);
  } else if (compact.startsWith("2340") && compact.length === 14) {
    national = compact.slice(4);
  } else if (compact.startsWith("234") && compact.length === 13) {
    national = compact.slice(3);
  } else if (compact.startsWith("0") && compact.length === 11) {
    national = compact.slice(1);
  } else {
    return null;
  }

  if (!/^[789][01][0-9]{8}$/.test(national)) {
    return null;
  }
  return {
    local: `0${national}`,
    e164: `+234${national}`,
  };
}

function isOwnerAdminPhone(rawPhone) {
  const normalized = normalizeNigerianPhone(rawPhone);
  if (!normalized) return false;
  return constantTimeEquals(normalized.e164, OWNER_ADMIN_PHONE_E164);
}

function validateStrongPassword(password) {
  if (typeof password !== "string" || password.length < 12) {
    return "Password must be at least 12 characters long.";
  }
  if (!/[A-Z]/.test(password)) {
    return "Password must include at least one uppercase letter.";
  }
  if (!/[a-z]/.test(password)) {
    return "Password must include at least one lowercase letter.";
  }
  if (!/[0-9]/.test(password)) {
    return "Password must include at least one digit.";
  }
  if (!/[^A-Za-z0-9]/.test(password)) {
    return "Password must include at least one special character.";
  }
  return null;
}

function signSessionToken(payloadObj, secret) {
  const payloadB64 = Buffer.from(JSON.stringify(payloadObj), "utf8").toString("base64url");
  const sig = crypto.createHmac("sha256", secret).update(payloadB64).digest("base64url");
  return `${payloadB64}.${sig}`;
}

function verifySessionToken(token, secret) {
  if (typeof token !== "string" || !token.includes(".")) return null;
  const dotIdx = token.indexOf(".");
  const payloadB64 = token.slice(0, dotIdx);
  const sigB64 = token.slice(dotIdx + 1);
  if (!payloadB64 || !sigB64) return null;
  const expectedSig = crypto.createHmac("sha256", secret).update(payloadB64).digest("base64url");
  if (!constantTimeEquals(sigB64, expectedSig)) return null;
  try {
    return JSON.parse(Buffer.from(payloadB64, "base64url").toString("utf8"));
  } catch {
    return null;
  }
}

function parseCookies(cookieHeader) {
  const result = Object.create(null);
  if (typeof cookieHeader !== "string" || !cookieHeader.trim()) return result;
  for (const part of cookieHeader.split(";")) {
    const eq = part.indexOf("=");
    if (eq <= 0) continue;
    const key = part.slice(0, eq).trim();
    const val = part.slice(eq + 1).trim();
    if (key) result[key] = decodeURIComponent(val);
  }
  return result;
}

/**
 * Builds an unsigned custom token accepted ONLY by the Firebase Auth Emulator.
 * Used when FIREBASE_AUTH_EMULATOR_HOST is explicitly configured in test/local environments.
 */
function createEmulatorCustomToken(uid, claims = {}) {
  const nowSec = Math.floor(Date.now() / 1000);
  const header = Buffer.from(JSON.stringify({ alg: "none", typ: "JWT" })).toString("base64url");
  const payload = Buffer.from(
    JSON.stringify({
      iss: "firebase-auth-emulator@example.com",
      sub: "firebase-auth-emulator@example.com",
      aud: "https://identitytoolkit.googleapis.com/google.identity.identitytoolkit.v1.IdentityToolkit",
      iat: nowSec,
      exp: nowSec + 3600,
      uid,
      claims,
    })
  ).toString("base64url");
  return `${header}.${payload}.`;
}

/**
 * Normalizes and validates an 11-digit Nigerian National Identification Number (NIN).
 * Strips surrounding whitespace and rejects non-digit characters or lengths != 11.
 */
function normalizeAndValidateNin(rawNin) {
  if (typeof rawNin !== "string") return null;
  const trimmed = rawNin.trim();
  if (!/^[0-9]{11}$/.test(trimmed)) {
    return null;
  }
  return trimmed;
}

const MIN_ADMIN_SESSION_SECRET_LENGTH = 32;
const MIN_NIN_HMAC_SECRET_LENGTH = 32;
const PLACEHOLDER_SECRET_PATTERN = /^(?:replace_with|my_|your_|changeme|example|placeholder)/i;

function isPlaceholderSecret(secret) {
  if (typeof secret !== "string") return true;
  const trimmed = secret.trim();
  if (!trimmed) return true;
  return PLACEHOLDER_SECRET_PATTERN.test(trimmed);
}

function validateAdminSessionSecret(secret) {
  if (typeof secret !== "string") {
    return `Administrator backend session secret (ADMIN_SESSION_SECRET) must be at least ${MIN_ADMIN_SESSION_SECRET_LENGTH} characters (64 hex chars recommended).`;
  }
  const trimmed = secret.trim();
  if (trimmed.length < MIN_ADMIN_SESSION_SECRET_LENGTH || isPlaceholderSecret(trimmed)) {
    return `Administrator backend session secret (ADMIN_SESSION_SECRET) is missing, a placeholder, or weaker than ${MIN_ADMIN_SESSION_SECRET_LENGTH} characters (64 hex chars recommended).`;
  }
  return null;
}

function validateNinHmacSecret(ninSecret, sessionSecret = "") {
  if (typeof ninSecret !== "string") {
    return `Student NIN verification backend (NIN_HMAC_SECRET) must be configured with at least ${MIN_NIN_HMAC_SECRET_LENGTH} characters (64 hex chars recommended).`;
  }
  const trimmedNin = ninSecret.trim();
  if (trimmedNin.length < MIN_NIN_HMAC_SECRET_LENGTH || isPlaceholderSecret(trimmedNin)) {
    return `Student NIN verification backend (NIN_HMAC_SECRET) is missing, a placeholder, or weaker than ${MIN_NIN_HMAC_SECRET_LENGTH} characters (64 hex chars recommended).`;
  }
  const trimmedSession = typeof sessionSecret === "string" ? sessionSecret.trim() : "";
  if (trimmedSession && constantTimeEquals(trimmedNin, trimmedSession)) {
    return "Student NIN verification backend secret (NIN_HMAC_SECRET) must be distinct from ADMIN_SESSION_SECRET.";
  }
  return null;
}

/**
 * Computes a server-side keyed HMAC-SHA256 digest and non-identifying last-4 digits
 * from a validated 11-digit NIN. Never logs or returns the raw 11-digit NIN.
 */
function computeNinHmac(nin11, secret) {
  const normalized = normalizeAndValidateNin(nin11);
  if (!normalized) {
    throw new Error("Valid 11-digit NIN is required.");
  }
  const secretErr = validateNinHmacSecret(secret);
  if (secretErr) {
    throw new Error(secretErr);
  }
  const cleanSecret = secret.trim();
  const ninHmac = crypto
    .createHmac("sha256", cleanSecret)
    .update(`jy-nin-v1:${normalized}`, "utf8")
    .digest("hex");
  return {
    ninHmac,
    ninLast4: normalized.slice(-4),
  };
}

module.exports = {
  OWNER_ADMIN_UID,
  OWNER_ADMIN_EMAIL,
  EXPECTED_PROJECT_ID,
  ADMIN_CLAIM_KEY,
  REQUIRED_ADMIN_ROLE,
  OWNER_ADMIN_PHONE_LOCAL,
  OWNER_ADMIN_PHONE_E164,
  SINGLE_ADMIN_UID,
  MIN_ADMIN_SESSION_SECRET_LENGTH,
  MIN_NIN_HMAC_SECRET_LENGTH,
  DUMMY_KEY,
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
  isPlaceholderSecret,
  validateAdminSessionSecret,
  validateNinHmacSecret,
  computeNinHmac,
};
