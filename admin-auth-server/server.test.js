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
const TEST_NIN_HMAC_SECRET = "nin_hmac_test_secret_0123456789abcdef0123456789abcdef";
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
    ninHmacSecret: TEST_NIN_HMAC_SECRET,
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

function buildStudentPayload(overrides = {}) {
  return {
    nin: "12345678901",
    fullName: "Amina Ibrahim",
    gender: "Female",
    dateOfBirth: "2002-07-14",
    phoneNumber: "08031112222",
    email: "amina@example.com",
    residentialAddress: "Plot 12 Karu, Nasarawa State",
    stateOfOrigin: "Nasarawa",
    localGovernmentArea: "Karu",
    nextOfKin: "Musa Ibrahim",
    nextOfKinPhone: "08039998888",
    passportPhotoBase64: "data:image/jpeg;base64,AAAA",
    selectedProgrammeId: "coding_programme",
    selectedProgrammeTitle: "Coding Programme",
    trainingLevel: "Beginner",
    studentIdNumber: "JYC-2026-4411",
    registrationDate: "2026-12-13",
    ...overrides,
  };
}

test("TEST 14: NIN endpoints fail closed (503) if NIN_HMAC_SECRET is unset, while Admin login remains operational", async () => {
  const noNinService = createAdminAuthService({
    sessionSecret: TEST_SECRET,
    ninHmacSecret: "",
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
  const noNinServer = noNinService.createHttpServer();
  await new Promise((resolve) => noNinServer.listen(0, "127.0.0.1", resolve));
  const url = `http://127.0.0.1:${noNinServer.address().port}`;
  try {
    const health = await (await fetch(`${url}/health`)).json();
    assert.equal(health.configured, true);
    assert.equal(health.ninVerificationConfigured, false);

    const adminLogin = await fetch(`${url}/admin/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
    });
    assert.equal(adminLogin.status, 200);

    const regNin = await fetch(`${url}/students/register-nin`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
      body: JSON.stringify(buildStudentPayload()),
    });
    assert.equal(regNin.status, 503);
    const regJson = await regNin.json();
    assert.equal(regJson.code, "NIN_SERVICE_UNAVAILABLE");
  } finally {
    noNinServer.closeAllConnections?.();
    await new Promise((resolve) => noNinServer.close(resolve));
  }
});

test("TEST 15: Compulsory 11-digit NIN validation, unique student registration, 409 duplicate blocking, concurrency race safety, and zero raw NIN exposure", async () => {
  const unauth = await fetch(`${baseUrl}/students/register-nin`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(buildStudentPayload()),
  });
  assert.equal(unauth.status, 401);

  for (const badNin of ["", "1234567890", "123456789012", "1234567890A", "123 456 78901"]) {
    const badRes = await fetch(`${baseUrl}/students/register-nin`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
      body: JSON.stringify(buildStudentPayload({ nin: badNin })),
    });
    assert.equal(badRes.status, 400);
    const badJson = await badRes.json();
    assert.equal(badJson.code, "INVALID_NIN");
  }

  const rawNin = "51928374650";
  const crossUserAttempt = await fetch(`${baseUrl}/students/register-nin`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
    body: JSON.stringify(buildStudentPayload({ targetUid: "other_student_456", nin: rawNin })),
  });
  assert.equal(crossUserAttempt.status, 403);

  // Race two students registering simultaneously with the exact same NIN
  const [raceA, raceB] = await Promise.all([
    fetch(`${baseUrl}/students/register-nin`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
      body: JSON.stringify(buildStudentPayload({ nin: rawNin, studentIdNumber: "JYC-2026-8801" })),
    }),
    fetch(`${baseUrl}/students/register-nin`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer other_student_token" },
      body: JSON.stringify(buildStudentPayload({ nin: rawNin, fullName: "Other User", email: "other@example.com", studentIdNumber: "JYC-2026-8802" })),
    }),
  ]);
  const raceStatuses = [raceA.status, raceB.status].sort((a, b) => a - b);
  assert.deepEqual(raceStatuses, [201, 409]);

  // Verify duplicate check fails reliably on subsequent attempt
  const dupRes = await fetch(`${baseUrl}/students/register-nin`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer valid_custom_admin_token" },
    body: JSON.stringify(buildStudentPayload({ targetUid: "third_student_789", nin: rawNin, studentIdNumber: "JYC-2026-8803" })),
  });
  assert.equal(dupRes.status, 409);
  const dupJson = await dupRes.json();
  assert.equal(dupJson.code, "DUPLICATE_NIN");

  // Confirm zero raw NIN or HMAC leakage in directory, user docs, activity logs, or audit logs
  const snapshotJson = JSON.stringify({
    users: Array.from(sharedStore.users?.entries?.() || []),
    directory: Array.from(sharedStore.directory?.entries?.() || []),
    activityLogs: await sharedStore.listActivityLogs(),
    auditLogs: await service.getAuditLogs(100),
  });
  assert.ok(!snapshotJson.includes(rawNin), "Raw 11-digit NIN must NEVER be stored or logged anywhere");
});

test("TEST 16: Legacy student one-time NIN linking preserves existing studentId/records and rejects duplicate or repeat linking", async () => {
  sharedStore.seedUserProfile("legacy_stu_1", {
    userId: "legacy_stu_1",
    role: "student",
    studentIdNumber: "JYC-2024-LEGACY1",
    fullName: "Legacy Student",
    gender: "Male",
    dateOfBirth: "2001-03-10",
    phoneNumber: "08022223333",
    email: "legacy@example.com",
    residentialAddress: "Jikwoyi Abuja",
    stateOfOrigin: "FCT Abuja",
    localGovernmentArea: "AMAC",
    nextOfKin: "Grace",
    nextOfKinPhone: "08024445555",
    selectedProgrammeId: "diploma_1",
    selectedProgrammeTitle: "Diploma 1",
    trainingLevel: "Intermediate",
    registrationDate: "2024-09-01",
    approvalStatus: "approved",
    paymentStatus: "paid",
    courseProgressPercent: 75,
    status: "active",
    createdAt: new Date(currentNow - 86_400_000),
    updatedAt: new Date(currentNow - 86_400_000),
  });
  tokenMap.set("legacy_stu_token", {
    uid: "legacy_stu_1",
    email: "legacy@example.com",
    email_verified: true,
    firebase: { sign_in_provider: "google.com" },
  });

  // Register a different student with a claimed NIN first
  const claimedNin = "77112233445";
  const regFirst = await fetch(`${baseUrl}/students/register-nin`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer other_student_token" },
    body: JSON.stringify(buildStudentPayload({ nin: claimedNin })),
  });
  assert.equal(regFirst.status, 201);

  // Legacy student cannot claim an already-used NIN
  const legacyDup = await fetch(`${baseUrl}/students/verify-legacy-nin`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer legacy_stu_token" },
    body: JSON.stringify({ nin: claimedNin }),
  });
  assert.equal(legacyDup.status, 409);

  // Legacy student links a fresh unique NIN
  const uniqueLegacyNin = "99887766551";
  const legacyOk = await fetch(`${baseUrl}/students/verify-legacy-nin`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer legacy_stu_token" },
    body: JSON.stringify({ nin: uniqueLegacyNin }),
  });
  assert.equal(legacyOk.status, 200);
  const okJson = await legacyOk.json();
  assert.equal(okJson.verified, true);
  assert.equal(okJson.ninLast4, "6551");

  const updatedProfile = await sharedStore.getUserProfile("legacy_stu_1");
  assert.equal(updatedProfile.studentIdNumber, "JYC-2024-LEGACY1");
  assert.equal(updatedProfile.courseProgressPercent, 75);
  assert.equal(updatedProfile.paymentStatus, "paid");
  assert.equal(updatedProfile.ninVerified, true);
  assert.equal(updatedProfile.ninLast4, "6551");

  // Second self-link attempt is blocked
  const repeatAttempt = await fetch(`${baseUrl}/students/verify-legacy-nin`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer legacy_stu_token" },
    body: JSON.stringify({ nin: "11223344556" }),
  });
  assert.equal(repeatAttempt.status, 409);
  const repeatJson = await repeatAttempt.json();
  assert.equal(repeatJson.code, "STUDENT_ALREADY_VERIFIED");
});

test("TEST 17: Owner-Admin NIN correction enforces custom-token admin claims, releases old NIN lock, and blocks collision", async () => {
  const originalNinA = "41002200331";
  const originalNinB = "41002200332";
  const replacementNinA = "41002200999";

  assert.equal(
    (
      await fetch(`${baseUrl}/students/register-nin`, {
        method: "POST",
        headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
        body: JSON.stringify(buildStudentPayload({ nin: originalNinA })),
      })
    ).status,
    201
  );
  assert.equal(
    (
      await fetch(`${baseUrl}/students/register-nin`, {
        method: "POST",
        headers: { "Content-Type": "application/json", Authorization: "Bearer other_student_token" },
        body: JSON.stringify(buildStudentPayload({ nin: originalNinB, email: "other@example.com" })),
      })
    ).status,
    201
  );

  // Student cannot call admin NIN correction endpoint
  const studentDenied = await fetch(`${baseUrl}/admin/students/nin-correction`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
    body: JSON.stringify({ targetUid: "student_uid_123", newNin: replacementNinA, reason: "Self edit" }),
  });
  assert.equal(studentDenied.status, 403);

  // Admin cannot overwrite student A with student B's active NIN
  const collisionRes = await fetch(`${baseUrl}/admin/students/nin-correction`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer valid_custom_admin_token" },
    body: JSON.stringify({
      targetUid: "student_uid_123",
      newNin: originalNinB,
      reason: "Attempt collision",
    }),
  });
  assert.equal(collisionRes.status, 409);

  // Owner Admin successfully corrects Student A NIN
  const adminOk = await fetch(`${baseUrl}/admin/students/nin-correction`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer valid_custom_admin_token" },
    body: JSON.stringify({
      targetUid: "student_uid_123",
      newNin: replacementNinA,
      reason: "Corrected NIN typo after reviewing verified NIMC slip",
    }),
  });
  assert.equal(adminOk.status, 200);
  const okJson = await adminOk.json();
  assert.equal(okJson.corrected, true);
  assert.equal(okJson.ninLast4, "0999");
  assert.equal(okJson.previousNinCleared, true);

  // Old NIN lock was released cleanly so a new student can now register with originalNinA
  tokenMap.set("third_student_token", {
    uid: "third_stu_uid",
    email: "third@example.com",
    email_verified: true,
    firebase: { sign_in_provider: "google.com" },
  });
  const reuseOldRes = await fetch(`${baseUrl}/students/register-nin`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer third_student_token" },
    body: JSON.stringify(buildStudentPayload({ nin: originalNinA, email: "third@example.com" })),
  });
  assert.equal(reuseOldRes.status, 201);

  const logsText = JSON.stringify(await service.getAuditLogs(100));
  assert.ok(!logsText.includes(originalNinA));
  assert.ok(!logsText.includes(originalNinB));
  assert.ok(!logsText.includes(replacementNinA));
});

test("TEST 18: registerStudentWithNin rejects any pre-existing /users/{uid} profile with 409 USER_ALREADY_REGISTERED while legacy linking remains intact", async () => {
  sharedStore.seedUserProfile("legacy_unverified_uid", {
    userId: "legacy_unverified_uid",
    role: "student",
    studentIdNumber: "JYC-2024-9001",
    fullName: "Amina Ibrahim",
    gender: "Female",
    dateOfBirth: "2000-05-12",
    phoneNumber: "08051112222",
    email: "amina@example.com",
    residentialAddress: "Shop 4 Area, Jikwoyi, Abuja",
    stateOfOrigin: "FCT Abuja",
    localGovernmentArea: "AMAC",
    nextOfKin: "Ibrahim Musa",
    nextOfKinPhone: "08053334444",
    selectedProgrammeId: "diploma_1",
    selectedProgrammeTitle: "Diploma 1",
    trainingLevel: "Advanced",
    registrationDate: "2024-06-01",
    approvalStatus: "approved",
    paymentStatus: "paid",
    courseProgressPercent: 85,
    ninVerified: false,
    status: "active",
  });
  tokenMap.set("legacy_unverified_token", {
    uid: "legacy_unverified_uid",
    email: "amina@example.com",
    email_verified: true,
    firebase: { sign_in_provider: "google.com" },
  });

  const attemptedNin = "60708090123";
  const regBlocked = await fetch(`${baseUrl}/students/register-nin`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer legacy_unverified_token" },
    body: JSON.stringify(
      buildStudentPayload({
        nin: attemptedNin,
        fullName: "Overwrite Attempt",
        studentIdNumber: "JYC-2026-9999",
      })
    ),
  });
  assert.equal(regBlocked.status, 409);
  const blockedJson = await regBlocked.json();
  assert.equal(blockedJson.code, "USER_ALREADY_REGISTERED");

  // Existing profile fields remain untouched and attemptedNin was NOT claimed
  const preservedProfile = await sharedStore.getUserProfile("legacy_unverified_uid");
  assert.equal(preservedProfile.fullName, "Amina Ibrahim");
  assert.equal(preservedProfile.studentIdNumber, "JYC-2024-9001");
  assert.equal(preservedProfile.approvalStatus, "approved");
  assert.equal(preservedProfile.paymentStatus, "paid");
  assert.equal(preservedProfile.courseProgressPercent, 85);
  assert.equal(preservedProfile.ninVerified, false);

  // Dedicated legacy NIN linking still works and preserves all existing fields
  const legacyLink = await fetch(`${baseUrl}/students/verify-legacy-nin`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer legacy_unverified_token" },
    body: JSON.stringify({ nin: attemptedNin }),
  });
  assert.equal(legacyLink.status, 200);
  const linkedProfile = await sharedStore.getUserProfile("legacy_unverified_uid");
  assert.equal(linkedProfile.studentIdNumber, "JYC-2024-9001");
  assert.equal(linkedProfile.approvalStatus, "approved");
  assert.equal(linkedProfile.paymentStatus, "paid");
  assert.equal(linkedProfile.courseProgressPercent, 85);
  assert.equal(linkedProfile.ninVerified, true);
  assert.equal(linkedProfile.ninLast4, "0123");
});

test("TEST 19: Audit and activity logs recursively redact standalone and labeled 11-digit NINs, nested metadata, and admin correction reasons", async () => {
  const { buildAuditDocument, sanitizeScalarString, stripSensitiveFieldsDeep } = require("./audit-logger");

  // 1. Unit assertions on bare 11-digit sequences, labeled NINs, boundary truncation, and nested structures
  const boundaryInput = `${"A".repeat(235)} 12345678901 trailing`;
  const boundarySanitized = sanitizeScalarString(boundaryInput, 240);
  assert.ok(!boundarySanitized.includes("12345678901"), "Boundary truncation must never leak partial raw NIN digits");
  assert.ok(!boundarySanitized.includes("12345"), "Must redact before slicing to maxLen");

  const strippedDeep = stripSensitiveFieldsDeep({
    actorName: "Admin",
    details: "Moved from 11223344556 to NIN: 66778899001",
    nested: {
      note: "(33445566778)",
      numericLeak: 44556677889,
      list: ["prefix 99887766554 suffix"],
      rawNin: "should_be_removed",
      studentNin: "should_also_be_removed",
      timestampMs: 1700000000000, // 13 digits should remain intact
    },
  });
  const deepStr = JSON.stringify(strippedDeep);
  for (const leak of ["11223344556", "66778899001", "33445566778", "44556677889", "99887766554", "should_be_removed"]) {
    assert.ok(!deepStr.includes(leak), `Deep sanitizer leaked ${leak}`);
  }
  assert.equal(strippedDeep.nested.timestampMs, 1700000000000);
  assert.equal(strippedDeep.nested.rawNin, undefined);
  assert.equal(strippedDeep.nested.studentNin, undefined);

  const auditDoc = buildAuditDocument({
    eventType: "ADMIN_STUDENT_NIN_CORRECTED",
    outcome: "success",
    reason: "Updated record from 10203040506 per NIMC slip",
    deviceInfo: {
      platform: "android",
      model: "Pixel 10203040507",
      nested: { note: "nin_10203040508", items: [10203040509] },
    },
  });
  const auditStr = JSON.stringify(auditDoc);
  for (const leak of ["10203040506", "10203040507", "10203040508", "10203040509"]) {
    assert.ok(!auditStr.includes(leak), `Audit doc leaked ${leak}`);
  }

  // 2. End-to-end HTTP /admin/students/nin-correction with raw 11-digit reason
  assert.equal(
    (
      await fetch(`${baseUrl}/students/register-nin`, {
        method: "POST",
        headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
        body: JSON.stringify(buildStudentPayload({ nin: "71727374750" })),
      })
    ).status,
    201
  );

  const bareReasonNin = "71727374751";
  const labeledReasonNin = "71727374752";
  const newTargetNin = "71727374753";
  const corrRes = await fetch(`${baseUrl}/admin/students/nin-correction`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer valid_custom_admin_token" },
    body: JSON.stringify({
      targetUid: "student_uid_123",
      newNin: newTargetNin,
      reason: `Replaced ${bareReasonNin} (NIN: ${labeledReasonNin}) after verification`,
    }),
  });
  assert.equal(corrRes.status, 200);

  const allAuditText = JSON.stringify(await service.getAuditLogs(100));
  const allActivityText = JSON.stringify(await sharedStore.listActivityLogs());
  for (const rawSeq of ["71727374750", bareReasonNin, labeledReasonNin, newTargetNin]) {
    assert.ok(!allAuditText.includes(rawSeq), `Audit logs leaked ${rawSeq}`);
    assert.ok(!allActivityText.includes(rawSeq), `Activity logs leaked ${rawSeq}`);
  }
  assert.ok(allAuditText.includes("[REDACTED]"));
  assert.ok(allActivityText.includes("[REDACTED]"));
});

test("TEST 20: Enforces >= 32-char non-placeholder secrets and rejects NIN_HMAC_SECRET == ADMIN_SESSION_SECRET", async () => {
  const { computeNinHmac, validateNinHmacSecret, validateAdminSessionSecret } = require("./crypto-utils");

  assert.throws(() => computeNinHmac("12345678901", "too_short_24_characters!"), /32 characters/);
  assert.throws(() => computeNinHmac("12345678901", "REPLACE_WITH_SEPARATE_64_HEX_CHAR_NIN_HMAC_SECRET"), /placeholder/i);
  assert.ok(validateNinHmacSecret(TEST_SECRET, TEST_SECRET)?.includes("distinct"));
  assert.ok(validateAdminSessionSecret("short_session_secret_under_32")?.includes("32"));

  const weakOrSharedConfigs = [
    { sessionSecret: TEST_SECRET, ninHmacSecret: "short_secret_24_chars_ab" },
    { sessionSecret: TEST_SECRET, ninHmacSecret: "REPLACE_WITH_64_HEX_CHAR_NIN_HMAC_SECRET" },
    { sessionSecret: TEST_SECRET, ninHmacSecret: TEST_SECRET },
  ];

  for (const cfg of weakOrSharedConfigs) {
    const svc = createAdminAuthService({
      ...cfg,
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
    const srv = svc.createHttpServer();
    await new Promise((resolve) => srv.listen(0, "127.0.0.1", resolve));
    const url = `http://127.0.0.1:${srv.address().port}`;
    try {
      const health = await (await fetch(`${url}/health`)).json();
      assert.equal(health.configured, true);
      assert.equal(health.ninVerificationConfigured, false);

      const adminLogin = await fetch(`${url}/admin/login`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
      });
      assert.equal(adminLogin.status, 200);

      for (const path of ["/students/register-nin", "/students/verify-legacy-nin", "/admin/students/nin-correction"]) {
        const res = await fetch(`${url}${path}`, {
          method: "POST",
          headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
          body: JSON.stringify(buildStudentPayload()),
        });
        assert.equal(res.status, 503, `Expected 503 for ${path}`);
        const json = await res.json();
        assert.equal(json.code, "NIN_SERVICE_UNAVAILABLE");
      }
    } finally {
      srv.closeAllConnections?.();
      await new Promise((resolve) => srv.close(resolve));
    }
  }

  // Weak ADMIN_SESSION_SECRET (< 32 chars) fails closed on /admin/login
  const weakSessionSvc = createAdminAuthService({
    sessionSecret: "weak_session_secret_16chars",
    ninHmacSecret: TEST_NIN_HMAC_SECRET,
    store: sharedStore,
    idTokenVerifier: makeVerifier(),
    async customTokenCreator() {
      return "tok";
    },
    firebaseBridge: {
      mode: "test-stub",
      verifyIdToken: makeVerifier(),
      async ensureOwnerAdminClaims() {},
      async revokeRefreshTokens() {},
    },
  });
  const weakSrv = weakSessionSvc.createHttpServer();
  await new Promise((resolve) => weakSrv.listen(0, "127.0.0.1", resolve));
  try {
    const loginRes = await fetch(`http://127.0.0.1:${weakSrv.address().port}/admin/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD }),
    });
    assert.equal(loginRes.status, 503);
  } finally {
    weakSrv.closeAllConnections?.();
    await new Promise((resolve) => weakSrv.close(resolve));
  }
});

test("TEST 21: /students/register-nin persists extended training/academic/guardian metadata without exposing raw NIN", async () => {
  const rawNin = "55443322119";
  const res = await fetch(`${baseUrl}/students/register-nin`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer student_token" },
    body: JSON.stringify(
      buildStudentPayload({
        nin: rawNin,
        whatsappNumber: "08031112222",
        nationality: "Nigerian",
        highestQualification: "OND / NCE",
        institutionName: "Federal Polytechnic Nasarawa",
        academicStatus: "Active Student",
        areaOfSpecialization: "Software Engineering",
        computerKnowledgeLevel: "Intermediate",
        nextOfKinRelationship: "Guardian",
        nextOfKinAltPhone: "08037776655",
        guardianName: "Suleiman Ibrahim",
        guardianPhone: "08037776655",
        courseCategory: "Software",
        trainingDuration: "6 Months",
        startDate: "2026-12-20",
        expectedEndDate: "2027-06-20",
        trainingSessionId: "abuja_morning",
        trainingSessionLabel: "MORNING SESSION (9:00 AM – 11:00 AM)",
        trainingLocation: "Head Office – FCT Abuja",
        trainingMode: "Physical Training (On-Site)",
        declarationAccepted: true,
      })
    ),
  });
  assert.equal(res.status, 201);
  const profile = await sharedStore.getUserProfile("student_uid_123");
  assert.equal(profile.whatsappNumber, "08031112222");
  assert.equal(profile.highestQualification, "OND / NCE");
  assert.equal(profile.trainingLocation, "Head Office – FCT Abuja");
  assert.equal(profile.trainingSessionId, "abuja_morning");
  assert.equal(profile.startDate, "2026-12-20");
  assert.equal(profile.expectedEndDate, "2027-06-20");
  assert.equal(profile.trainingStatus, "upcoming");
  assert.equal(profile.declarationAccepted, true);
  assert.equal(profile.ninVerified, true);
  assert.equal(profile.ninLast4, "2119");
  assert.ok(!JSON.stringify(profile).includes(rawNin));
});



