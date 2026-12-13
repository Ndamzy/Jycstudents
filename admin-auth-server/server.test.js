"use strict";

const { test, beforeEach, afterEach } = require("node:test");
const assert = require("node:assert/strict");
const { createAdminAuthService, normalizeIp } = require("./server");
const { createMemoryBackedStore } = require("./firestore-store");
const { provisionOwnerAdminClaims } = require("./provision-firebase-admin");
const {
  OWNER_ADMIN_UID,
  OWNER_ADMIN_EMAIL,
  EXPECTED_PROJECT_ID,
  ADMIN_CLAIM_KEY,
  REQUIRED_ADMIN_ROLE,
  OWNER_ADMIN_PHONE_LOCAL,
  OWNER_ADMIN_PHONE_E164,
  normalizeNigerianPhone,
  isOwnerAdminPhone,
  hashSecret,
} = require("./crypto-utils");

const TEST_SECRET = "0123456789abcdef0123456789abcdef0123456789abcdef";
const TEST_ADMIN_PASSWORD = "JyOwner#2026!StrongPassword";
const TEST_ADMIN_PASSWORD_2 = "JyOwner#2026!RotatedStrong";
const TEST_RECOVERY_KEY = "JyRecoveryKey-998877665544";

let currentNow = 1_700_000_000_000;
let server;
let baseUrl;
let service;
let sharedStore;
let tokenMap = new Map();
let ownerServerClaims = {};
let revokedUids = [];
let paymentOutcome = { verified: true, message: "Paystack transfer confirmed" };

function validCustomAdminDecoded(overrides = {}) {
  return {
    uid: OWNER_ADMIN_UID,
    email: OWNER_ADMIN_EMAIL,
    email_verified: true,
    [ADMIN_CLAIM_KEY]: true,
    role: REQUIRED_ADMIN_ROLE,
    ...overrides,
    firebase: {
      sign_in_provider: "custom",
      ...(overrides.firebase || {}),
    },
  };
}

function validOwnerGoogleDecoded(overrides = {}) {
  return {
    uid: OWNER_ADMIN_UID,
    email: OWNER_ADMIN_EMAIL,
    email_verified: true,
    ...overrides,
    firebase: {
      sign_in_provider: "google.com",
      ...(overrides.firebase || {}),
    },
  };
}

function makeVerifier() {
  return async (token) => {
    if (token === "revoked_token") {
      throw Object.assign(new Error("Token revoked"), { code: "auth/id-token-revoked" });
    }
    const decoded = tokenMap.get(token);
    if (!decoded) {
      throw Object.assign(new Error("Invalid ID token"), { code: "auth/invalid-id-token" });
    }
    return decoded;
  };
}

beforeEach(async () => {
  currentNow = 1_700_000_000_000;
  ownerServerClaims = { department: "executive", admin: true, role: "superadmin" };
  revokedUids = [];

  sharedStore = createMemoryBackedStore();
  await sharedStore.setAdminCredentials({
    phoneNumber: OWNER_ADMIN_PHONE_E164,
    uid: OWNER_ADMIN_UID,
    ownerEmail: OWNER_ADMIN_EMAIL,
    passwordHash: hashSecret(TEST_ADMIN_PASSWORD),
    recoveryKeyHash: hashSecret(TEST_RECOVERY_KEY),
    enabled: true,
    updatedAtMs: currentNow,
  });

  sharedStore.seedPayment("pay_online_1", {
    userId: "student_uid_123",
    studentIdNumber: "JYC-2026-001",
    amountNaira: 5000,
    method: "online_gateway",
    status: "pending",
    reference: "JYC-PAY-1234",
    referenceNormalized: "JYC-PAY-1234",
  });
  sharedStore.seedPayment("pay_opay_1", {
    userId: "student_uid_123",
    studentIdNumber: "JYC-2026-001",
    amountNaira: 5000,
    method: "opay_transfer",
    status: "pending",
    reference: "OPAY-998877",
    referenceNormalized: "OPAY-998877",
  });
  sharedStore.seedPayment("pay_rejected_1", {
    userId: "student_uid_123",
    studentIdNumber: "JYC-2026-001",
    amountNaira: 5000,
    method: "online_gateway",
    status: "rejected",
    reference: "JYC-PAY-REJ",
    referenceNormalized: "JYC-PAY-REJ",
  });

  tokenMap = new Map([
    ["valid_custom_admin_token", validCustomAdminDecoded()],
    ["valid_custom_admin_no_email", validCustomAdminDecoded({ email: undefined, email_verified: undefined })],
    ["owner_google_token", validOwnerGoogleDecoded()],
    [
      "owner_phone_otp_token",
      {
        uid: "phone_temp_uid_owner",
        phone_number: OWNER_ADMIN_PHONE_E164,
        firebase: { sign_in_provider: "phone" },
      },
    ],
    [
      "other_phone_otp_token",
      {
        uid: "phone_temp_uid_other",
        phone_number: "+2348031234567",
        firebase: { sign_in_provider: "phone" },
      },
    ],
    [
      "old_superadmin_google_token",
      {
        uid: OWNER_ADMIN_UID,
        email: OWNER_ADMIN_EMAIL,
        email_verified: true,
        admin: true,
        role: "superadmin",
        firebase: { sign_in_provider: "google.com" },
      },
    ],
    [
      "custom_missing_role",
      validCustomAdminDecoded({ role: "superadmin" }),
    ],
    [
      "student_token",
      {
        uid: "student_uid_123",
        email: "student@example.com",
        email_verified: true,
        firebase: { sign_in_provider: "google.com" },
      },
    ],
    [
      "other_student_token",
      {
        uid: "other_student_456",
        email: "other@example.com",
        email_verified: true,
        firebase: { sign_in_provider: "google.com" },
      },
    ],
    ["wrong_uid_spoof", validCustomAdminDecoded({ uid: "other_uid_spoof" })],
    ["wrong_email_spoof", validCustomAdminDecoded({ email: "intruder@gmail.com" })],
    ["wrong_provider_password", validCustomAdminDecoded({ firebase: { sign_in_provider: "password" } })],
  ]);
  paymentOutcome = { verified: true, message: "Paystack transfer confirmed" };

  service = createAdminAuthService({
    sessionSecret: TEST_SECRET,
    paymentGatewaySecret: "sk_test_mock_server_only",
    nowFn: () => currentNow,
    maxFailedAttempts: 5,
    lockoutMs: 15 * 60 * 1000,
    sessionTtlMs: 8 * 60 * 60 * 1000,
    inactivityTimeoutMs: 30 * 60 * 1000,
    trustedProxyHops: 1,
    store: sharedStore,
    idTokenVerifier: makeVerifier(),
    async customTokenCreator(uid, claims) {
      return `custom_jwt.${Buffer.from(JSON.stringify({ uid, claims })).toString("base64url")}.sig`;
    },
    async paymentVerifier({ reference }) {
      return { ...paymentOutcome, reference };
    },
    firebaseBridge: {
      mode: "test-stub",
      verifyIdToken: makeVerifier(),
      async ensureOwnerAdminClaims(uid) {
        if (uid !== OWNER_ADMIN_UID) throw new Error("Wrong UID");
        const next = { ...ownerServerClaims };
        delete next.admin;
        next[ADMIN_CLAIM_KEY] = true;
        next.role = REQUIRED_ADMIN_ROLE;
        ownerServerClaims = next;
      },
      async createCustomToken(uid, claims) {
        return `custom_jwt.${Buffer.from(JSON.stringify({ uid, claims })).toString("base64url")}.sig`;
      },
      async revokeRefreshTokens(uid) {
        revokedUids.push(uid);
      },
    },
  });
  server = service.createHttpServer();
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  baseUrl = `http://127.0.0.1:${server.address().port}`;
});

afterEach(async () => {
  if (server) {
    server.closeAllConnections?.();
    await new Promise((resolve) => server.close(resolve));
  }
});

test("TEST 1: POST /admin/login authenticates exclusive owner phone (07031677024 / +2347031677024) via scrypt password or Firebase Phone OTP ID token and mints Custom Token for owner UID", async () => {
  // Normalization checks
  assert.deepEqual(normalizeNigerianPhone("07031677024"), { local: "07031677024", e164: "+2347031677024" });
  assert.deepEqual(normalizeNigerianPhone("+234 703-167-7024"), { local: "07031677024", e164: "+2347031677024" });
  assert.deepEqual(normalizeNigerianPhone("2347031677024"), { local: "07031677024", e164: "+2347031677024" });
  assert.equal(normalizeNigerianPhone("jyadmin"), null);
  assert.equal(normalizeNigerianPhone("0703167702"), null);
  assert.equal(isOwnerAdminPhone("08031234567"), false);
  assert.equal(isOwnerAdminPhone("+2347031677024"), true);

  // 1A: Local format + password
  const res = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Cookie: "jy_admin_sid=attacker_fixed_session",
    },
    body: JSON.stringify({
      phoneNumber: OWNER_ADMIN_PHONE_LOCAL,
      password: TEST_ADMIN_PASSWORD,
      deviceInfo: { platform: "Android", model: "Pixel 8" },
    }),
  });
  assert.equal(res.status, 200);
  const json = await res.json();
  assert.equal(json.authenticated, true);
  assert.equal(json.uid, OWNER_ADMIN_UID);
  assert.equal(json.email, OWNER_ADMIN_EMAIL);
  assert.equal(json.phoneNumber, OWNER_ADMIN_PHONE_LOCAL);
  assert.equal(json.phoneNumberE164, OWNER_ADMIN_PHONE_E164);
  assert.equal(json.authMethod, "phone_password");
  assert.equal(json[ADMIN_CLAIM_KEY], true);
  assert.equal(json.role, "admin");
  assert.ok(json.customToken && json.customToken.startsWith("custom_jwt."));
  assert.ok(json.sessionToken);
  assert.ok(json.csrfToken);
  assert.notEqual(json.sessionToken, "attacker_fixed_session");

  // Unrelated claims preserved, legacy `admin` removed, new claims set
  assert.deepEqual(ownerServerClaims, {
    department: "executive",
    jySingleAdmin: true,
    role: "admin",
  });

  const payload = JSON.parse(Buffer.from(json.customToken.split(".")[1], "base64url").toString("utf8"));
  assert.equal(payload.uid, OWNER_ADMIN_UID);
  assert.deepEqual(payload.claims, { jySingleAdmin: true, role: "admin" });

  const setCookies = res.headers.getSetCookie();
  assert.ok(setCookies.some((c) => c.startsWith("jy_admin_sid=") && c.includes("HttpOnly") && c.includes("Secure") && c.includes("SameSite=Strict")));
  assert.ok(setCookies.some((c) => c.startsWith("jy_admin_csrf=") && c.includes("SameSite=Strict") && !c.includes("HttpOnly")));

  // 1B: Normalized E.164 international format + Firebase Phone OTP ID token
  const otpRes = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      phoneNumber: "+234 703-167-7024",
      phoneIdToken: "owner_phone_otp_token",
    }),
  });
  assert.equal(otpRes.status, 200);
  const otpJson = await otpRes.json();
  assert.equal(otpJson.authenticated, true);
  assert.equal(otpJson.uid, OWNER_ADMIN_UID);
  assert.equal(otpJson.authMethod, "phone_otp");
  assert.equal(otpJson[ADMIN_CLAIM_KEY], true);
  assert.equal(otpJson.role, "admin");
});

test("TEST 2: Legacy jyadmin username, other Nigerian phones, wrong OTP phone, phone-only without proof, and bad passwords return 401 uniformly", async () => {
  const cases = [
    { label: "wrong password", body: { phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: "WrongPassword123!" } },
    { label: "other Nigerian phone with owner password", body: { phoneNumber: "08031234567", password: TEST_ADMIN_PASSWORD } },
    { label: "other Nigerian E164 phone", body: { phoneNumber: "+2348099999999", password: TEST_ADMIN_PASSWORD } },
    { label: "legacy jyadmin username", body: { username: "jyadmin", password: TEST_ADMIN_PASSWORD } },
    { label: "jyadmin combined with owner phone", body: { username: "jyadmin", phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD } },
    { label: "phone only without OTP or password", body: { phoneNumber: OWNER_ADMIN_PHONE_LOCAL } },
    { label: "OTP token for different phone number", body: { phoneNumber: OWNER_ADMIN_PHONE_E164, phoneIdToken: "other_phone_otp_token" } },
    { label: "Google token masquerading as phoneIdToken", body: { phoneNumber: OWNER_ADMIN_PHONE_E164, phoneIdToken: "owner_google_token" } },
    { label: "empty payload", body: { phoneNumber: "", password: "" } },
  ];

  for (let i = 0; i < cases.length; i++) {
    const c = cases[i];
    const res = await fetch(`${baseUrl}/admin/login`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Forwarded-For": `198.51.100.${10 + i}`,
      },
      body: JSON.stringify(c.body),
    });
    assert.equal(res.status, 401, `Expected 401 for case: ${c.label}`);
    const bodyJson = await res.json();
    assert.equal(bodyJson.error, "Invalid administrator phone number or verification credentials.");
  }
});

test("TEST 3: POST /admin/verify validates Firebase Custom Token ID token ({jySingleAdmin:true, role:'admin', custom}) and rejects students, legacy superadmin tokens, wrong UIDs, and revoked tokens", async () => {
  const valid = await fetch(`${baseUrl}/admin/verify`, {
    method: "POST",
    headers: { Authorization: "Bearer valid_custom_admin_token" },
  });
  assert.equal(valid.status, 200);
  const validJson = await valid.json();
  assert.equal(validJson.authenticated, true);
  assert.equal(validJson.jySingleAdmin, true);
  assert.equal(validJson.role, "admin");

  const validNoEmail = await fetch(`${baseUrl}/admin/verify`, {
    method: "POST",
    headers: { Authorization: "Bearer valid_custom_admin_no_email" },
  });
  assert.equal(validNoEmail.status, 200);

  for (const tok of ["missing", "garbage_token", "revoked_token"]) {
    const res = await fetch(`${baseUrl}/admin/verify`, {
      method: "POST",
      headers: tok === "missing" ? {} : { Authorization: `Bearer ${tok}` },
    });
    assert.equal(res.status, 401, `Expected 401 for token=${tok}`);
  }

  const invalidTokens = [
    "student_token",
    "owner_google_token",
    "old_superadmin_google_token",
    "custom_missing_role",
    "wrong_uid_spoof",
    "wrong_email_spoof",
    "wrong_provider_password",
  ];
  for (let i = 0; i < invalidTokens.length; i++) {
    const tok = invalidTokens[i];
    const res = await fetch(`${baseUrl}/admin/verify`, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${tok}`,
        "X-Forwarded-For": `198.51.100.${50 + i}`,
      },
    });
    assert.equal(res.status, 403, `Expected 403 for token=${tok}`);
  }
});

test("TEST 4: Protected admin session, CSRF validation, logout, refresh token revocation, and inactivity expiry", async () => {
  const noAuth = await fetch(`${baseUrl}/admin/session`);
  assert.equal(noAuth.status, 401);
  const noAuthLogs = await fetch(`${baseUrl}/admin/audit-logs`);
  assert.equal(noAuthLogs.status, 401);

  const loginRes = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
  });
  const { sessionToken, csrfToken } = await loginRes.json();

  const missingCsrf = await fetch(`${baseUrl}/admin/refresh`, {
    method: "POST",
    headers: { Cookie: `jy_admin_sid=${sessionToken}; jy_admin_csrf=${csrfToken}` },
  });
  assert.equal(missingCsrf.status, 403);

  const withCsrf = await fetch(`${baseUrl}/admin/refresh`, {
    method: "POST",
    headers: {
      Cookie: `jy_admin_sid=${sessionToken}; jy_admin_csrf=${csrfToken}`,
      "X-CSRF-Token": csrfToken,
    },
  });
  assert.equal(withCsrf.status, 200);

  const logoutRes = await fetch(`${baseUrl}/admin/logout`, {
    method: "POST",
    headers: { Authorization: `Bearer ${sessionToken}` },
  });
  assert.equal(logoutRes.status, 200);
  assert.ok(revokedUids.includes(OWNER_ADMIN_UID));

  const afterLogout = await fetch(`${baseUrl}/admin/session`, {
    headers: { Authorization: `Bearer ${sessionToken}` },
  });
  assert.equal(afterLogout.status, 401);

  const login2 = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
  });
  const { sessionToken: token2 } = await login2.json();
  currentNow += 31 * 60 * 1000;
  const expired = await fetch(`${baseUrl}/admin/session`, {
    headers: { Authorization: `Bearer ${token2}` },
  });
  assert.equal(expired.status, 401);
});

test("TEST 5: Public admin registration/signup/create/grant endpoints are permanently blocked (403)", async () => {
  const loginRes = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
  });
  const { sessionToken } = await loginRes.json();

  for (const route of ["/admin/register", "/admin/create", "/admin/signup", "/admin/grant"]) {
    const res = await fetch(`${baseUrl}${route}`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${sessionToken}` },
      body: JSON.stringify({ phoneNumber: "+2348031234567", email: "second_admin@gmail.com" }),
    });
    assert.equal(res.status, 403);
  }
});

test("TEST 6: Per-IP rate limiting locks only offending IP, resists X-Forwarded-For spoofing, and unlocks after window", async () => {
  assert.equal(
    normalizeIp({ headers: { "x-forwarded-for": "1.2.3.4, 198.51.100.42" }, socket: { remoteAddress: "10.0.0.1" } }, 1),
    "198.51.100.42"
  );
  assert.equal(
    normalizeIp({ headers: { "x-forwarded-for": "1.2.3.4, 198.51.100.42" }, socket: { remoteAddress: "10.0.0.1" } }, 0),
    "10.0.0.1"
  );

  for (let i = 0; i < 4; i++) {
    const fail = await fetch(`${baseUrl}/admin/login`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Forwarded-For": `203.0.113.${i + 1}, 198.51.100.10`,
      },
      body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: "BadPassword!" }),
    });
    assert.equal(fail.status, 401);
  }

  const fifth = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Forwarded-For": "203.0.113.99, 198.51.100.10",
    },
    body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: "BadPassword!" }),
  });
  assert.equal(fifth.status, 429);
  assert.ok(fifth.headers.get("retry-after"));

  const ownerDifferentIp = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Forwarded-For": "198.51.100.77",
    },
    body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
  });
  assert.equal(ownerDifferentIp.status, 200);

  currentNow += 16 * 60 * 1000;
  const unlocked = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Forwarded-For": "198.51.100.10",
    },
    body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_E164, password: TEST_ADMIN_PASSWORD }),
  });
  assert.equal(unlocked.status, 200);
});

test("TEST 7: POST /admin/setup works once when unprovisioned (owner Google verified) and stays locked permanently afterwards", async () => {
  const emptyStore = createMemoryBackedStore();
  const setupService = createAdminAuthService({
    sessionSecret: TEST_SECRET,
    nowFn: () => currentNow,
    store: emptyStore,
    idTokenVerifier: makeVerifier(),
    async customTokenCreator(uid, claims) {
      return `custom_jwt.${Buffer.from(JSON.stringify({ uid, claims })).toString("base64url")}.sig`;
    },
    firebaseBridge: {
      mode: "test-stub",
      verifyIdToken: makeVerifier(),
      async ensureOwnerAdminClaims() {},
      async createCustomToken(uid, claims) {
        return `custom_jwt.${Buffer.from(JSON.stringify({ uid, claims })).toString("base64url")}.sig`;
      },
      async revokeRefreshTokens() {},
    },
  });
  const setupServer = setupService.createHttpServer();
  await new Promise((resolve) => setupServer.listen(0, "127.0.0.1", resolve));
  const setupUrl = `http://127.0.0.1:${setupServer.address().port}`;
  try {
    // Student cannot run /admin/setup
    const studentSetup = await fetch(`${setupUrl}/admin/setup`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
      body: JSON.stringify({ newPassword: TEST_ADMIN_PASSWORD }),
    });
    assert.equal(studentSetup.status, 403);

    // Owner Google can provision initial password once
    const ownerSetup = await fetch(`${setupUrl}/admin/setup`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer owner_google_token" },
      body: JSON.stringify({ newPassword: TEST_ADMIN_PASSWORD }),
    });
    assert.equal(ownerSetup.status, 201);
    const setupJson = await ownerSetup.json();
    assert.equal(setupJson.configured, true);
    assert.equal(setupJson.phoneNumber, OWNER_ADMIN_PHONE_LOCAL);
    assert.equal(setupJson.phoneNumberE164, OWNER_ADMIN_PHONE_E164);
    assert.ok(setupJson.recoveryKey && setupJson.recoveryKey.length >= 20);

    // Second setup attempt is permanently rejected
    const secondSetup = await fetch(`${setupUrl}/admin/setup`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer owner_google_token" },
      body: JSON.stringify({ newPassword: TEST_ADMIN_PASSWORD_2 }),
    });
    assert.equal(secondSetup.status, 403);

    // Login works with the newly configured password + owner phone
    const loginAfterSetup = await fetch(`${setupUrl}/admin/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
    });
    assert.equal(loginAfterSetup.status, 200);
  } finally {
    setupServer.closeAllConnections?.();
    await new Promise((resolve) => setupServer.close(resolve));
  }
});

test("TEST 8: POST /admin/recover restricts password reset to verified owner Google identity or valid recoveryKey, revokes sessions, and rotates password", async () => {
  // Login first to create an active session
  const initialLogin = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
  });
  assert.equal(initialLogin.status, 200);
  const { sessionToken: oldSession } = await initialLogin.json();

  // Unauthenticated phone-only recovery is rejected
  const unauthRecover = await fetch(`${baseUrl}/admin/recover`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, newPassword: TEST_ADMIN_PASSWORD_2 }),
  });
  assert.equal(unauthRecover.status, 401);

  // Student Google token is rejected
  const studentRecover = await fetch(`${baseUrl}/admin/recover`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
    body: JSON.stringify({ newPassword: TEST_ADMIN_PASSWORD_2 }),
  });
  assert.equal(studentRecover.status, 403);

  // Wrong recovery key is rejected
  const wrongKeyRecover = await fetch(`${baseUrl}/admin/recover`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ recoveryKey: "wrong-key", newPassword: TEST_ADMIN_PASSWORD_2 }),
  });
  assert.equal(wrongKeyRecover.status, 403);

  // Verified owner Google token succeeds and rotates password
  const ownerRecover = await fetch(`${baseUrl}/admin/recover`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer owner_google_token" },
    body: JSON.stringify({ newPassword: TEST_ADMIN_PASSWORD_2 }),
  });
  assert.equal(ownerRecover.status, 200);
  const recJson = await ownerRecover.json();
  assert.equal(recJson.recovered, true);
  assert.equal(recJson.phoneNumber, OWNER_ADMIN_PHONE_LOCAL);

  // Previous session was invalidated and Firebase refresh tokens were revoked
  const oldSessionCheck = await fetch(`${baseUrl}/admin/session`, {
    headers: { Authorization: `Bearer ${oldSession}` },
  });
  assert.equal(oldSessionCheck.status, 401);
  assert.ok(revokedUids.includes(OWNER_ADMIN_UID));

  // Old password no longer works
  const oldPwLogin = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
  });
  assert.equal(oldPwLogin.status, 401);

  // New password succeeds
  const newPwLogin = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD_2 }),
  });
  assert.equal(newPwLogin.status, 200);

  // Valid recoveryKey alone can also recover to a third password
  const keyRecover = await fetch(`${baseUrl}/admin/recover`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ recoveryKey: TEST_RECOVERY_KEY, newPassword: "JyOwner#2026!Recovery3" }),
  });
  assert.equal(keyRecover.status, 200);
});

test("TEST 9: Multi-instance store persistence, redacted audit logs (zero password/phone/OTP/token leaks), and concurrent rate limiting", async () => {
  const concurrentResults = await Promise.all(
    Array.from({ length: 7 }, () =>
      fetch(`${baseUrl}/admin/login`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "X-Forwarded-For": "198.51.100.200",
        },
        body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: "BadPassword!" }),
      })
    )
  );
  const statusCodes = concurrentResults.map((r) => r.status);
  assert.equal(statusCodes.filter((s) => s === 401).length, 4);
  assert.equal(statusCodes.filter((s) => s === 429).length, 3);

  const loginRes = await fetch(`${baseUrl}/admin/login`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Forwarded-For": "198.51.100.201",
      "User-Agent": "Bearer leaked_token_in_ua",
    },
    body: JSON.stringify({
      phoneNumber: OWNER_ADMIN_PHONE_LOCAL,
      password: TEST_ADMIN_PASSWORD,
      deviceInfo: {
        platform: "Android",
        model: "Pixel 8",
        phoneNumber: OWNER_ADMIN_PHONE_LOCAL,
        otp: "123456",
        phoneIdToken: "leaked_phone_id_token",
        password: TEST_ADMIN_PASSWORD,
        customToken: "leaked_custom_token",
      },
    }),
  });
  assert.equal(loginRes.status, 200);
  const { sessionToken, customToken } = await loginRes.json();

  const service2 = createAdminAuthService({
    sessionSecret: TEST_SECRET,
    paymentGatewaySecret: "sk_test_mock_server_only",
    nowFn: () => currentNow,
    maxFailedAttempts: 5,
    lockoutMs: 15 * 60 * 1000,
    trustedProxyHops: 1,
    store: sharedStore,
    idTokenVerifier: makeVerifier(),
    async customTokenCreator(uid, claims) {
      return `custom_jwt.${Buffer.from(JSON.stringify({ uid, claims })).toString("base64url")}.sig`;
    },
    firebaseBridge: {
      mode: "test-stub",
      verifyIdToken: makeVerifier(),
      async ensureOwnerAdminClaims() {},
      async revokeRefreshTokens() {},
    },
  });
  const server2 = service2.createHttpServer();
  await new Promise((resolve) => server2.listen(0, "127.0.0.1", resolve));
  const baseUrl2 = `http://127.0.0.1:${server2.address().port}`;

  try {
    const session2Res = await fetch(`${baseUrl2}/admin/session`, {
      headers: { Authorization: `Bearer ${sessionToken}` },
    });
    assert.equal(session2Res.status, 200);

    const stillLockedOn2 = await fetch(`${baseUrl2}/admin/login`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Forwarded-For": "198.51.100.200",
      },
      body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
    });
    assert.equal(stillLockedOn2.status, 429);

    const logsRes = await fetch(`${baseUrl2}/admin/audit-logs`, {
      headers: { Authorization: `Bearer ${sessionToken}` },
    });
    assert.equal(logsRes.status, 200);
    const logsJson = await logsRes.json();
    assert.ok(Array.isArray(logsJson.logs) && logsJson.logs.length >= 2);
    const serialized = JSON.stringify(logsJson.logs);
    for (const secret of [
      TEST_SECRET,
      TEST_ADMIN_PASSWORD,
      TEST_RECOVERY_KEY,
      OWNER_ADMIN_PHONE_LOCAL,
      sessionToken,
      customToken,
      "leaked_token_in_ua",
      "leaked_custom_token",
      "leaked_phone_id_token",
      "123456",
    ]) {
      assert.ok(!serialized.includes(secret), `Secret leaked in audit logs: ${secret}`);
    }

    const logout2 = await fetch(`${baseUrl2}/admin/logout`, {
      method: "POST",
      headers: { Authorization: `Bearer ${sessionToken}` },
    });
    assert.equal(logout2.status, 200);

    const checkOn1 = await fetch(`${baseUrl}/admin/session`, {
      headers: { Authorization: `Bearer ${sessionToken}` },
    });
    assert.equal(checkOn1.status, 401);
  } finally {
    server2.closeAllConnections?.();
    await new Promise((resolve) => server2.close(resolve));
  }
});

test("TEST 10: Server fails closed (503) if persistent store is unavailable", async () => {
  const noStoreService = createAdminAuthService({
    sessionSecret: TEST_SECRET,
    store: null,
    idTokenVerifier: makeVerifier(),
    firebaseBridge: null,
  });
  const noStoreServer = noStoreService.createHttpServer();
  await new Promise((resolve) => noStoreServer.listen(0, "127.0.0.1", resolve));
  const url = `http://127.0.0.1:${noStoreServer.address().port}`;
  try {
    const health = await (await fetch(`${url}/health`)).json();
    assert.equal(health.configured, false);
    assert.equal(health.persistenceMode, "unconfigured");

    const login = await fetch(`${url}/admin/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
    });
    assert.equal(login.status, 503);
  } finally {
    noStoreServer.closeAllConnections?.();
    await new Promise((resolve) => noStoreServer.close(resolve));
  }
});

test("TEST 11: POST /payments/verify requires auth, reconciles against Firestore payments record, and rejects OPay auto-verify", async () => {
  const unauth = await fetch(`${baseUrl}/payments/verify`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ reference: "JYC-PAY-1234", amountNaira: 5000, studentIdNumber: "JYC-2026-001" }),
  });
  assert.equal(unauth.status, 401);

  const crossUserRecord = await fetch(`${baseUrl}/payments/verify`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer other_student_token" },
    body: JSON.stringify({
      paymentId: "pay_online_1",
      reference: "JYC-PAY-1234",
      amountNaira: 5000,
      studentIdNumber: "JYC-2026-001",
    }),
  });
  assert.equal(crossUserRecord.status, 403);

  const opayTransfer = await (await fetch(`${baseUrl}/payments/verify`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
    body: JSON.stringify({
      paymentId: "pay_opay_1",
      reference: "OPAY-998877",
      amountNaira: 5000,
      studentIdNumber: "JYC-2026-001",
    }),
  })).json();
  assert.equal(opayTransfer.verified, false);
  assert.equal(opayTransfer.pendingManualReview, true);

  const ok = await fetch(`${baseUrl}/payments/verify`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
    body: JSON.stringify({
      paymentId: "pay_online_1",
      reference: "jyc-pay-1234",
      amountNaira: 5000,
      studentIdNumber: "JYC-2026-001",
    }),
  });
  assert.equal(ok.status, 200);
  const okJson = await ok.json();
  assert.equal(okJson.verified, true);
  assert.equal(okJson.pendingManualReview, false);
});

test("TEST 12: provisionOwnerAdminClaims defaults to read-only, assigns {jySingleAdmin:true, role:'admin'} preserving unrelated claims, and cleans legacy claims", async () => {
  const setCalls = [];
  const revokeCalls = [];
  let clearedSessionsCalled = false;

  const users = new Map([
    [
      OWNER_ADMIN_UID,
      {
        uid: OWNER_ADMIN_UID,
        email: OWNER_ADMIN_EMAIL,
        emailVerified: true,
        providerData: [{ providerId: "google.com" }],
        customClaims: { admin: true, role: "superadmin", department: "executive" },
      },
    ],
    [
      "stray_admin_uid",
      {
        uid: "stray_admin_uid",
        email: "stray@example.com",
        emailVerified: true,
        providerData: [{ providerId: "google.com" }],
        customClaims: { admin: true, jySingleAdmin: true, role: "admin", tier: "beta" },
      },
    ],
  ]);

  const fakeAuth = {
    async getUser(uid) {
      const u = users.get(uid);
      if (!u) throw Object.assign(new Error("Not found"), { code: "auth/user-not-found" });
      return u;
    },
    async getUserByEmail(email) {
      for (const u of users.values()) {
        if (u.email === email) return u;
      }
      throw Object.assign(new Error("Not found"), { code: "auth/user-not-found" });
    },
    async setCustomUserClaims(uid, claims) {
      setCalls.push({ uid, claims });
      users.get(uid).customClaims = claims;
    },
    async revokeRefreshTokens(uid) {
      revokeCalls.push(uid);
    },
    async listUsers() {
      return { users: Array.from(users.values()), pageToken: undefined };
    },
  };

  await assert.rejects(
    () =>
      provisionOwnerAdminClaims({
        auth: fakeAuth,
        projectId: "wrong-project-id",
        allowEmulatorProject: false,
        logger: { log() {} },
      }),
    /project ID mismatch/i
  );

  const defaultReadOnly = await provisionOwnerAdminClaims({
    auth: fakeAuth,
    projectId: EXPECTED_PROJECT_ID,
    allowEmulatorProject: false,
    logger: { log() {} },
  });
  assert.equal(defaultReadOnly.mode, "verify-only");
  assert.equal(setCalls.length, 0);

  for (const flags of [{ cleanLegacy: true }, { revokeOthers: true }, { revokeSessions: true }]) {
    await assert.rejects(
      () =>
        provisionOwnerAdminClaims({
          auth: fakeAuth,
          projectId: EXPECTED_PROJECT_ID,
          ...flags,
          allowEmulatorProject: false,
          logger: { log() {} },
        }),
      /without explicit --apply/i
    );
  }
  assert.equal(setCalls.length, 0);

  const stageRes = await provisionOwnerAdminClaims({
    auth: fakeAuth,
    projectId: EXPECTED_PROJECT_ID,
    apply: true,
    allowEmulatorProject: false,
    logger: { log() {} },
  });
  assert.deepEqual(stageRes.customClaims, {
    admin: true,
    department: "executive",
    jySingleAdmin: true,
    role: "admin",
  });

  const cleanRes = await provisionOwnerAdminClaims({
    auth: fakeAuth,
    projectId: EXPECTED_PROJECT_ID,
    apply: true,
    cleanLegacy: true,
    revokeOthers: true,
    revokeSessions: true,
    sessionStore: {
      async deleteAllSessions() {
        clearedSessionsCalled = true;
      },
    },
    allowEmulatorProject: false,
    logger: { log() {} },
  });
  assert.deepEqual(cleanRes.customClaims, {
    department: "executive",
    jySingleAdmin: true,
    role: "admin",
  });
  assert.equal(cleanRes.revokedCount, 1);
  assert.equal(cleanRes.clearedSessions, true);
  assert.deepEqual(revokeCalls, [OWNER_ADMIN_UID]);
  assert.equal(clearedSessionsCalled, true);
  assert.deepEqual(users.get("stray_admin_uid").customClaims, { tier: "beta" });
});

test("TEST 13: Handler supports pre-parsed Express/Cloud Functions req.body, req.rawBody, and /adminAuth prefix", async () => {
  const { EventEmitter } = require("node:events");
  const { PassThrough } = require("node:stream");

  function createMockExpressRes() {
    let resolveDone;
    const done = new Promise((r) => {
      resolveDone = r;
    });
    const state = { statusCode: 200, headers: {}, bodyText: "" };
    const res = {
      writeHead(code, headers = {}) {
        state.statusCode = code;
        state.headers = headers;
      },
      end(chunk) {
        state.bodyText = chunk ? String(chunk) : "";
        resolveDone(state);
      },
    };
    return { res, done };
  }

  // Case A: Cloud Functions v2 Express pre-parsed req.body + rawBody + req.path
  const rawPayload = Buffer.from(
    JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
    "utf8"
  );
  const fakeReq = Object.assign(new PassThrough(), {
    method: "POST",
    url: "/admin/login",
    path: "/adminAuth/admin/login",
    headers: { "content-type": "application/json", "x-forwarded-for": "198.51.100.88" },
    socket: { remoteAddress: "10.0.0.1" },
    rawBody: rawPayload,
    body: { phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD },
  });
  fakeReq.end(); // Already drained by Express body-parser

  const mockA = createMockExpressRes();
  await service.handler(fakeReq, mockA.res);
  const resA = await mockA.done;
  assert.equal(resA.statusCode, 200);
  const jsonA = JSON.parse(resA.bodyText);
  assert.equal(jsonA.authenticated, true);
  assert.equal(jsonA[ADMIN_CLAIM_KEY], true);
  assert.equal(jsonA.role, "admin");
  assert.ok(jsonA.customToken);

  // Case B: Malformed rawBody buffer returns 400 Invalid JSON payload cleanly
  const badReq = Object.assign(new EventEmitter(), {
    method: "POST",
    url: "/admin/login",
    path: "/admin/login",
    headers: { "x-forwarded-for": "198.51.100.89" },
    socket: { remoteAddress: "10.0.0.1" },
    rawBody: Buffer.from("{bad-json", "utf8"),
    body: undefined,
  });
  const mockB = createMockExpressRes();
  await service.handler(badReq, mockB.res);
  const resB = await mockB.done;
  assert.equal(resB.statusCode, 400);
});

