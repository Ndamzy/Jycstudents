"use strict";

const DEFAULT_FIRESTORE_DATABASE_ID =
  "ai-studio-android-jycomput-682cf32f-41f3-47bf-a6b2-6ad57154d3a5";

const SAFE_DEVICE_STRING_FIELDS = [
  "platform",
  "manufacturer",
  "brand",
  "model",
  "device",
  "osVersion",
  "appVersion",
  "appPackage",
];

const OWNER_ADMIN_UID = "msUb7EcbUye0HyBqCNMe7FCIKvA3";

const FORBIDDEN_KEY_PATTERN =
  /^(password|pass|passwd|pwd|secret|token|idtoken|phoneidtoken|customtoken|sessiontoken|csrftoken|recoverykey|totpsecret|sharedsecretkey|hash|salt|cookie|authorization|username|credential|credentials|apikey|phonenumber|phone|otp|smscode|verificationid|verificationcode|(?:raw_?|new_?|old_?|student_?)?nin(?:_?number|_?hmac|_?hash|_?hmac_?secret)?|national_?id(?:entification)?(?:_?number)?)$/i;

const LABELED_NIN_PATTERN =
  /\b(?:nin|national[\s_-]*id(?:entification)?(?:[\s_-]*number)?)\s*[:=#_-]?\s*[0-9]{4,11}\b/gi;

const STANDALONE_NIN_11_PATTERN = /\b[0-9]{11}\b/g;

function redactSensitiveText(text) {
  if (typeof text !== "string") return "";
  const trimmed = text.trim();
  if (!trimmed) return text;
  if (/^scrypt\$|^bearer\s+|^eyJ[A-Za-z0-9_-]+\./i.test(trimmed)) {
    return "[REDACTED]";
  }
  return text
    .replace(/\bscrypt\$[^\s]+/gi, "[REDACTED]")
    .replace(/\bBearer\s+[A-Za-z0-9._-]{10,}/gi, "[REDACTED]")
    .replace(/\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9._-]+/g, "[REDACTED]")
    .replace(LABELED_NIN_PATTERN, "[REDACTED]")
    .replace(STANDALONE_NIN_11_PATTERN, "[REDACTED]");
}

function sanitizeScalarString(value, maxLen = 120) {
  if (typeof value !== "string") return "";
  const collapsed = value.replace(/[\r\n\t\u0000-\u001f]+/g, " ").trim();
  if (!collapsed) return "";
  return redactSensitiveText(collapsed).slice(0, maxLen).trim();
}

function sanitizeDeviceInfo(rawDeviceInfo, req) {
  const input =
    rawDeviceInfo && typeof rawDeviceInfo === "object" && !Array.isArray(rawDeviceInfo)
      ? rawDeviceInfo
      : {};

  const safe = {};
  for (const field of SAFE_DEVICE_STRING_FIELDS) {
    const val = sanitizeScalarString(input[field], 120);
    if (val) safe[field] = val;
  }

  if (Number.isInteger(input.sdkInt) && input.sdkInt >= 1 && input.sdkInt <= 1000) {
    safe.sdkInt = input.sdkInt;
  }

  const uaHeader = req?.headers?.["user-agent"];
  const userAgent = sanitizeScalarString(
    typeof uaHeader === "string" ? uaHeader : input.userAgent,
    200
  );
  if (userAgent) {
    safe.userAgent = userAgent;
  }

  if (!safe.platform) {
    safe.platform = "unknown";
  }

  return safe;
}

function stripSensitiveFieldsDeep(value, visited = new WeakSet()) {
  if (value === null || value === undefined) return value;
  if (value instanceof Date) return value;
  if (Array.isArray(value)) {
    if (visited.has(value)) return [];
    visited.add(value);
    return value.map((item) => stripSensitiveFieldsDeep(item, visited));
  }
  if (typeof value === "object") {
    if (visited.has(value)) return {};
    visited.add(value);
    const out = {};
    for (const [k, v] of Object.entries(value)) {
      if (FORBIDDEN_KEY_PATTERN.test(k)) {
        continue;
      }
      out[k] = stripSensitiveFieldsDeep(v, visited);
    }
    return out;
  }
  if (typeof value === "number") {
    if (Number.isInteger(value) && value >= 10000000000 && value <= 99999999999) {
      return "[REDACTED]";
    }
    return value;
  }
  if (typeof value === "string") {
    return redactSensitiveText(value);
  }
  return value;
}

function buildAuditDocument({
  eventType,
  outcome,
  phoneMatched = false,
  usernameMatched = false,
  targetUid = OWNER_ADMIN_UID,
  reason,
  clientIp,
  deviceInfo,
  nowMs = Date.now(),
}) {
  const identityMatched = Boolean(phoneMatched || usernameMatched);
  const doc = {
    eventType: sanitizeScalarString(String(eventType || "UNKNOWN_EVENT"), 64),
    outcome: sanitizeScalarString(String(outcome || "unknown"), 32),
    targetUid: sanitizeScalarString(String(targetUid || OWNER_ADMIN_UID), 128) || OWNER_ADMIN_UID,
    identityMatched,
    reason: sanitizeScalarString(String(reason || ""), 240),
    clientIp: sanitizeScalarString(String(clientIp || "unknown"), 64) || "unknown",
    deviceInfo: stripSensitiveFieldsDeep(deviceInfo || { platform: "unknown" }),
    timestampIso: new Date(nowMs).toISOString(),
  };
  return stripSensitiveFieldsDeep(doc);
}

function toFirestoreRestValue(val) {
  if (val === null || val === undefined) return { nullValue: null };
  if (typeof val === "boolean") return { booleanValue: val };
  if (typeof val === "number") {
    if (Number.isInteger(val)) return { integerValue: String(val) };
    return { doubleValue: val };
  }
  if (typeof val === "string") return { stringValue: val };
  if (val instanceof Date) return { timestampValue: val.toISOString() };
  if (Array.isArray(val)) {
    return { arrayValue: { values: val.map(toFirestoreRestValue) } };
  }
  if (typeof val === "object") {
    const fields = {};
    for (const [k, v] of Object.entries(val)) {
      if (v !== undefined) {
        fields[k] = toFirestoreRestValue(v);
      }
    }
    return { mapValue: { fields } };
  }
  return { stringValue: String(val) };
}

function toFirestoreRestFields(obj) {
  const fields = {};
  for (const [k, v] of Object.entries(obj || {})) {
    if (v !== undefined) {
      fields[k] = toFirestoreRestValue(v);
    }
  }
  return fields;
}

function fromFirestoreRestValue(val) {
  if (!val || typeof val !== "object") return undefined;
  if ("nullValue" in val) return null;
  if ("booleanValue" in val) return Boolean(val.booleanValue);
  if ("integerValue" in val) return Number(val.integerValue);
  if ("doubleValue" in val) return Number(val.doubleValue);
  if ("stringValue" in val) return String(val.stringValue);
  if ("timestampValue" in val) return String(val.timestampValue);
  if ("arrayValue" in val) {
    const values = val.arrayValue?.values;
    return Array.isArray(values) ? values.map(fromFirestoreRestValue) : [];
  }
  if ("mapValue" in val) {
    return fromFirestoreRestFields(val.mapValue?.fields || {});
  }
  return undefined;
}

function fromFirestoreRestFields(fields) {
  const out = {};
  for (const [k, v] of Object.entries(fields || {})) {
    out[k] = fromFirestoreRestValue(v);
  }
  return out;
}

async function writeAuditToFirestoreEmulator(entry, { emulatorHost, projectId, databaseId }) {
  const host = String(emulatorHost || "").replace(/^https?:\/\//, "").trim();
  if (!host) return false;
  const url = `http://${host}/v1/projects/${encodeURIComponent(projectId)}/databases/${encodeURIComponent(databaseId)}/documents/admin_auth_audit`;

  const fields = toFirestoreRestFields(entry);
  fields.createdAt = { timestampValue: entry.timestampIso || new Date().toISOString() };

  const resp = await fetch(url, {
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
  return true;
}

module.exports = {
  DEFAULT_FIRESTORE_DATABASE_ID,
  sanitizeScalarString,
  sanitizeDeviceInfo,
  stripSensitiveFieldsDeep,
  buildAuditDocument,
  toFirestoreRestValue,
  toFirestoreRestFields,
  fromFirestoreRestValue,
  fromFirestoreRestFields,
  writeAuditToFirestoreEmulator,
};
