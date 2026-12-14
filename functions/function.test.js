"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const Module = require("node:module");
const { PassThrough } = require("node:stream");

const {
  OWNER_ADMIN_UID,
  OWNER_ADMIN_EMAIL,
  ADMIN_CLAIM_KEY,
  REQUIRED_ADMIN_ROLE,
  OWNER_ADMIN_PHONE_LOCAL,
  OWNER_ADMIN_PHONE_E164,
  hashSecret,
} = require("./crypto-utils");
const { createMemoryBackedStore } = require("./firestore-store");

const TEST_SECRET = "0123456789abcdef0123456789abcdef0123456789abcdef";
const TEST_ADMIN_PASSWORD = "JyOwner#2026!CloudFn";

function createMockExpressRes() {
  let resolveDone;
  const done = new Promise((resolve) => {
    resolveDone = resolve;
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

function createExpressRequest({ method, path: reqPath, headers = {}, body = undefined }) {
  const rawBuffer = body !== undefined ? Buffer.from(JSON.stringify(body), "utf8") : undefined;
  const req = Object.assign(new PassThrough(), {
    method,
    url: reqPath,
    path: reqPath,
    headers: {
      "content-type": "application/json",
      "x-forwarded-for": "198.51.100.44",
      ...headers,
    },
    socket: { remoteAddress: "10.0.0.1" },
    rawBody: rawBuffer,
    body,
  });
  req.end();
  return req;
}

test("CLOUD FN 1: functions/ bundled runtime modules match admin-auth-server/ sources", () => {
  const modules = ["crypto-utils.js", "audit-logger.js", "firestore-store.js", "server.js"];
  for (const file of modules) {
    const fnContent = fs.readFileSync(path.join(__dirname, file), "utf8");
    const srvContent = fs.readFileSync(path.join(__dirname, "..", "admin-auth-server", file), "utf8");
    assert.equal(fnContent, srvContent, `Mismatch between functions/${file} and admin-auth-server/${file}`);
  }
});

test("CLOUD FN 2: index.js registers Cloud Function v2 adminAuth with pinned security options", () => {
  const captured = [];
  const originalLoad = Module._load;
  Module._load = function (request, parent, isMain) {
    if (request === "firebase-functions/v2/https") {
      return {
        onRequest(opts, handler) {
          captured.push({ opts, handler });
          return Object.assign(handler, { __triggerOptions: opts });
        },
      };
    }
    return originalLoad.apply(this, arguments);
  };

  delete require.cache[require.resolve("./index.js")];
  let fnModule;
  try {
    fnModule = require("./index.js");
  } finally {
    Module._load = originalLoad;
  }

  assert.equal(captured.length, 1);
  assert.equal(captured[0].opts.region, "us-central1");
  assert.equal(captured[0].opts.invoker, "public");
  assert.equal(captured[0].opts.cors, false);
  assert.equal(typeof fnModule.adminAuth, "function");
  assert.equal(typeof fnModule.createCloudFunctionHandler, "function");
});

test("CLOUD FN 3: createCloudFunctionHandler fails closed (503) when ADMIN_SESSION_SECRET is missing", async () => {
  const { createCloudFunctionHandler } = require("./index.js");
  const prevSecret = process.env.ADMIN_SESSION_SECRET;
  delete process.env.ADMIN_SESSION_SECRET;
  try {
    const store = createMemoryBackedStore({
      adminCredentials: {
        phoneNumber: OWNER_ADMIN_PHONE_E164,
        uid: OWNER_ADMIN_UID,
        ownerEmail: OWNER_ADMIN_EMAIL,
        passwordHash: hashSecret(TEST_ADMIN_PASSWORD),
        enabled: true,
      },
    });
    const handler = createCloudFunctionHandler({
      sessionSecret: "",
      store,
      idTokenVerifier: async () => ({ uid: OWNER_ADMIN_UID }),
      customTokenCreator: async () => "token",
    });

    const req = createExpressRequest({
      method: "POST",
      path: "/admin/login",
      body: { phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD },
    });
    const mock = createMockExpressRes();
    await handler(req, mock.res);
    const out = await mock.done;
    assert.equal(out.statusCode, 503);
    const json = JSON.parse(out.bodyText);
    assert.match(json.error, /ADMIN_SESSION_SECRET/);
  } finally {
    if (prevSecret !== undefined) process.env.ADMIN_SESSION_SECRET = prevSecret;
  }
});

test("CLOUD FN 4: Cloud Function handles /health, /admin/login (phone OTP & password), /admin/verify, rejects other phones/jyadmin, and blocks /admin/register", async () => {
  const { createCloudFunctionHandler } = require("./index.js");
  const store = createMemoryBackedStore({
    adminCredentials: {
      phoneNumber: OWNER_ADMIN_PHONE_E164,
      uid: OWNER_ADMIN_UID,
      ownerEmail: OWNER_ADMIN_EMAIL,
      passwordHash: hashSecret(TEST_ADMIN_PASSWORD),
      enabled: true,
    },
  });

  const handler = createCloudFunctionHandler({
    sessionSecret: TEST_SECRET,
    firebaseProjectId: "gen-lang-client-0200990761",
    store,
    idTokenVerifier: async (token) => {
      if (token === "valid_custom_token") {
        return {
          uid: OWNER_ADMIN_UID,
          email: OWNER_ADMIN_EMAIL,
          email_verified: true,
          [ADMIN_CLAIM_KEY]: true,
          role: REQUIRED_ADMIN_ROLE,
          firebase: { sign_in_provider: "custom" },
        };
      }
      if (token === "valid_owner_phone_otp_token") {
        return {
          uid: "temp_phone_uid",
          phone_number: OWNER_ADMIN_PHONE_E164,
          firebase: { sign_in_provider: "phone" },
        };
      }
      throw new Error("Invalid token");
    },
    customTokenCreator: async (uid, claims) =>
      `fn_jwt.${Buffer.from(JSON.stringify({ uid, claims })).toString("base64url")}.sig`,
  });

  // 1. Health check
  {
    const req = createExpressRequest({ method: "GET", path: "/health" });
    const mock = createMockExpressRes();
    await handler(req, mock.res);
    const out = await mock.done;
    assert.equal(out.statusCode, 200);
    const json = JSON.parse(out.bodyText);
    assert.equal(json.ok, true);
    assert.equal(json.configured, true);
    assert.equal(json.ownerPhonePinned, true);
    assert.equal(json.supportsPhoneOtp, true);
    assert.equal(json.credentialsConfigured, true);
    assert.equal(json.projectId, "gen-lang-client-0200990761");
    assert.equal(json.databaseId, "ai-studio-android-jycomput-682cf32f-41f3-47bf-a6b2-6ad57154d3a5");
  }

  // 2A. Owner login via 07031677024 + password returns customToken with { jySingleAdmin: true, role: "admin" }
  {
    const req = createExpressRequest({
      method: "POST",
      path: "/adminAuth/admin/login",
      body: { phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD },
    });
    const mock = createMockExpressRes();
    await handler(req, mock.res);
    const out = await mock.done;
    assert.equal(out.statusCode, 200);
    const json = JSON.parse(out.bodyText);
    assert.equal(json.authenticated, true);
    assert.equal(json.uid, OWNER_ADMIN_UID);
    assert.equal(json.phoneNumber, OWNER_ADMIN_PHONE_LOCAL);
    assert.equal(json.jySingleAdmin, true);
    assert.equal(json.role, "admin");
    assert.ok(json.customToken.startsWith("fn_jwt."));
  }

  // 2B. Owner login via +2347031677024 + Firebase Phone OTP ID token
  {
    const req = createExpressRequest({
      method: "POST",
      path: "/adminAuth/admin/login",
      body: { phoneNumber: "+234 703 167 7024", phoneIdToken: "valid_owner_phone_otp_token" },
    });
    const mock = createMockExpressRes();
    await handler(req, mock.res);
    const out = await mock.done;
    assert.equal(out.statusCode, 200);
    const json = JSON.parse(out.bodyText);
    assert.equal(json.authenticated, true);
    assert.equal(json.authMethod, "phone_otp");
    assert.equal(json.uid, OWNER_ADMIN_UID);
  }

  // 2C. Reject unauthorized phone and legacy jyadmin username
  for (const badBody of [
    { username: "jyadmin", password: TEST_ADMIN_PASSWORD },
    { phoneNumber: "08031234567", password: TEST_ADMIN_PASSWORD },
    { phoneNumber: OWNER_ADMIN_PHONE_LOCAL },
  ]) {
    const req = createExpressRequest({
      method: "POST",
      path: "/adminAuth/admin/login",
      headers: { "x-forwarded-for": "198.51.100.77" },
      body: badBody,
    });
    const mock = createMockExpressRes();
    await handler(req, mock.res);
    const out = await mock.done;
    assert.equal(out.statusCode, 401);
  }

  // 3. Verify custom token session
  {
    const req = createExpressRequest({
      method: "POST",
      path: "/admin/verify",
      headers: { authorization: "Bearer valid_custom_token" },
      body: {},
    });
    const mock = createMockExpressRes();
    await handler(req, mock.res);
    const out = await mock.done;
    assert.equal(out.statusCode, 200);
    const json = JSON.parse(out.bodyText);
    assert.equal(json.authenticated, true);
    assert.equal(json.jySingleAdmin, true);
  }

  // 4. Public registration blocked
  {
    const req = createExpressRequest({
      method: "POST",
      path: "/admin/register",
      body: { phoneNumber: "+2348031234567", password: "Password123!" },
    });
    const mock = createMockExpressRes();
    await handler(req, mock.res);
    const out = await mock.done;
    assert.equal(out.statusCode, 403);
  }
});

test("CLOUD FN 5: Emulator end-to-end phone OTP + password login, custom token exchange, and /admin/verify", async (t) => {
  const authHost = process.env.FIREBASE_AUTH_EMULATOR_HOST;
  const firestoreHost = process.env.FIRESTORE_EMULATOR_HOST;
  if (!authHost || !firestoreHost) {
    t.skip("Run under `firebase emulators:exec --only auth,firestore` to verify real emulator custom-token exchange.");
    return;
  }

  const { createCloudFunctionHandler } = require("./index.js");
  const handler = createCloudFunctionHandler({
    sessionSecret: TEST_SECRET,
    firebaseProjectId: "demo-no-project",
    firestoreDatabaseId: "ai-studio-android-jycomput-682cf32f-41f3-47bf-a6b2-6ad57154d3a5",
  });

  // Seed owner account in Auth Emulator
  const createOwnerResp = await fetch(
    `http://${authHost}/identitytoolkit.googleapis.com/v1/projects/demo-no-project/accounts`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer owner" },
      body: JSON.stringify({
        localId: OWNER_ADMIN_UID,
        email: OWNER_ADMIN_EMAIL,
        emailVerified: true,
        phoneNumber: OWNER_ADMIN_PHONE_E164,
        displayName: "Dr. Joshua Dangana",
      }),
    }
  );
  assert.ok(createOwnerResp.ok);

  // Set password directly in emulator store via service, then login & exchange customToken with Auth Emulator
  const { createFirestoreEmulatorStore } = require("./firestore-store");
  const emuStore = createFirestoreEmulatorStore({
    emulatorHost: firestoreHost,
    projectId: "demo-no-project",
    databaseId: "ai-studio-android-jycomput-682cf32f-41f3-47bf-a6b2-6ad57154d3a5",
  });
  await emuStore.setAdminCredentials({
    phoneNumber: OWNER_ADMIN_PHONE_E164,
    uid: OWNER_ADMIN_UID,
    ownerEmail: OWNER_ADMIN_EMAIL,
    passwordHash: hashSecret(TEST_ADMIN_PASSWORD),
    recoveryKeyHash: hashSecret("EmuRecoveryKey#2026!"),
    enabled: true,
    updatedAtMs: Date.now(),
  });

  const loginReq = createExpressRequest({
    method: "POST",
    path: "/admin/login",
    body: { phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD },
  });
  const loginMock = createMockExpressRes();
  await handler(loginReq, loginMock.res);
  const loginOut = await loginMock.done;
  assert.equal(loginOut.statusCode, 200);
  const loginJson = JSON.parse(loginOut.bodyText);
  assert.ok(loginJson.customToken);

  const exchangeResp = await fetch(
    `http://${authHost}/identitytoolkit.googleapis.com/v1/accounts:signInWithCustomToken?key=fake-api-key`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ token: loginJson.customToken, returnSecureToken: true }),
    }
  );
  assert.equal(exchangeResp.status, 200);
  const exchangeJson = await exchangeResp.json();
  assert.ok(exchangeJson.idToken);
  const idTokenPayload = JSON.parse(
    Buffer.from(exchangeJson.idToken.split(".")[1], "base64url").toString("utf8")
  );
  assert.equal(idTokenPayload.user_id || idTokenPayload.sub, OWNER_ADMIN_UID);
  assert.equal(idTokenPayload[ADMIN_CLAIM_KEY], true);
  assert.equal(idTokenPayload.role, "admin");

  const verifyReq = createExpressRequest({
    method: "POST",
    path: "/admin/verify",
    headers: { authorization: `Bearer ${exchangeJson.idToken}` },
    body: {},
  });
  const verifyMock = createMockExpressRes();
  await handler(verifyReq, verifyMock.res);
  const verifyOut = await verifyMock.done;
  assert.equal(verifyOut.statusCode, 200);
  const verifyJson = JSON.parse(verifyOut.bodyText);
  assert.equal(verifyJson.authenticated, true);
  assert.equal(verifyJson.uid, OWNER_ADMIN_UID);
  assert.equal(verifyJson.phoneNumber, OWNER_ADMIN_PHONE_LOCAL);
  assert.equal(verifyJson.jySingleAdmin, true);
  assert.equal(verifyJson.role, "admin");
});

test("CLOUD FN 6: Cloud Function NIN endpoints enforce unique 11-digit NIN, legacy link, and Owner-Admin correction", async () => {
  const { createCloudFunctionHandler } = require("./index.js");
  const handler = createCloudFunctionHandler({
    sessionSecret: TEST_SECRET,
    ninHmacSecret: "nin_hmac_cf_test_secret_0123456789abcdef0123456789",
    store: createMemoryBackedStore(),
    firebaseBridge: {
      mode: "test-stub",
      async verifyIdToken(token) {
        if (token === "stu_token_1") {
          return { uid: "cf_stu_1", email: "cf1@example.com", email_verified: true, firebase: { sign_in_provider: "google.com" } };
        }
        if (token === "stu_token_2") {
          return { uid: "cf_stu_2", email: "cf2@example.com", email_verified: true, firebase: { sign_in_provider: "google.com" } };
        }
        if (token === "owner_admin_token") {
          return {
            uid: OWNER_ADMIN_UID,
            email: OWNER_ADMIN_EMAIL,
            email_verified: true,
            [ADMIN_CLAIM_KEY]: true,
            role: REQUIRED_ADMIN_ROLE,
            firebase: { sign_in_provider: "custom" },
          };
        }
        throw new Error("Invalid token");
      },
      async createCustomToken() {
        return "custom_tok";
      },
      async ensureOwnerAdminClaims() {},
      async revokeRefreshTokens() {},
    },
  });

  const payload = {
    nin: "65432109876",
    fullName: "Chinedu Okafor",
    gender: "Male",
    dateOfBirth: "2001-01-01",
    phoneNumber: "08030001111",
    email: "cf1@example.com",
    residentialAddress: "Old Dagbadna, Karu, Nasarawa State",
    stateOfOrigin: "Nasarawa",
    localGovernmentArea: "Karu",
    nextOfKin: "Ngozi Okafor",
    nextOfKinPhone: "08030002222",
    passportPhotoBase64: "data:image/jpeg;base64,AAAA",
    selectedProgrammeId: "coding_programme",
    selectedProgrammeTitle: "Coding Programme",
    trainingLevel: "Beginner",
    studentIdNumber: "JYC-2026-7001",
    registrationDate: "2026-12-13",
  };

  // First student registers cleanly
  const req1 = createExpressRequest({
    method: "POST",
    path: "/adminAuth/students/register-nin",
    headers: { authorization: "Bearer stu_token_1" },
    body: payload,
  });
  const mock1 = createMockExpressRes();
  await handler(req1, mock1.res);
  const out1 = await mock1.done;
  assert.equal(out1.statusCode, 201);
  assert.equal(JSON.parse(out1.bodyText).ninLast4, "9876");

  // Second student with same NIN is blocked with 409
  const req2 = createExpressRequest({
    method: "POST",
    path: "/adminAuth/students/register-nin",
    headers: { authorization: "Bearer stu_token_2" },
    body: { ...payload, email: "cf2@example.com", studentIdNumber: "JYC-2026-7002" },
  });
  const mock2 = createMockExpressRes();
  await handler(req2, mock2.res);
  const out2 = await mock2.done;
  assert.equal(out2.statusCode, 409);

  // Owner Admin corrects Student 1 NIN
  const corrReq = createExpressRequest({
    method: "POST",
    path: "/adminAuth/admin/students/nin-correction",
    headers: { authorization: "Bearer owner_admin_token" },
    body: {
      targetUid: "cf_stu_1",
      newNin: "65432109999",
      reason: "NIMC verification update",
    },
  });
  const mockCorr = createMockExpressRes();
  await handler(corrReq, mockCorr.res);
  const outCorr = await mockCorr.done;
  assert.equal(outCorr.statusCode, 200);
  assert.equal(JSON.parse(outCorr.bodyText).ninLast4, "9999");
});

test("CLOUD FN 7: Enforces USER_ALREADY_REGISTERED (409), standalone 11-digit redaction, and >=32-char distinct secrets", async () => {
  const { createCloudFunctionHandler } = require("./index.js");
  const store = createMemoryBackedStore({
    adminCredentials: {
      phoneNumber: OWNER_ADMIN_PHONE_E164,
      uid: OWNER_ADMIN_UID,
      ownerEmail: OWNER_ADMIN_EMAIL,
      passwordHash: hashSecret(TEST_ADMIN_PASSWORD),
      enabled: true,
    },
  });
  store.seedUserProfile("cf_legacy_1", {
    userId: "cf_legacy_1",
    role: "student",
    studentIdNumber: "JYC-2024-LEGACY-CF",
    fullName: "Tunde Ade",
    ninVerified: false,
    approvalStatus: "approved",
    paymentStatus: "paid",
    courseProgressPercent: 90,
  });

  const verifier = async (token) => {
    if (token === "cf_legacy_tok") {
      return { uid: "cf_legacy_1", email: "tunde@example.com", email_verified: true, firebase: { sign_in_provider: "google.com" } };
    }
    if (token === "cf_admin_tok") {
      return {
        uid: OWNER_ADMIN_UID,
        email: OWNER_ADMIN_EMAIL,
        email_verified: true,
        [ADMIN_CLAIM_KEY]: true,
        role: REQUIRED_ADMIN_ROLE,
        firebase: { sign_in_provider: "custom" },
      };
    }
    throw new Error("Invalid token");
  };

  const handler = createCloudFunctionHandler({
    sessionSecret: TEST_SECRET,
    ninHmacSecret: "nin_hmac_cf_test_secret_0123456789abcdef0123456789",
    store,
    firebaseBridge: {
      mode: "test-stub",
      verifyIdToken: verifier,
      async createCustomToken() {
        return "custom_tok";
      },
      async ensureOwnerAdminClaims() {},
      async revokeRefreshTokens() {},
    },
  });

  // 1. Existing unverified /users/{uid} cannot overwrite via /students/register-nin
  const regReq = createExpressRequest({
    method: "POST",
    path: "/adminAuth/students/register-nin",
    headers: { authorization: "Bearer cf_legacy_tok" },
    body: {
      nin: "31323334350",
      fullName: "Overwrite",
      gender: "Male",
      dateOfBirth: "2000-01-01",
      phoneNumber: "08031110000",
      email: "tunde@example.com",
      residentialAddress: "Abuja",
      stateOfOrigin: "FCT Abuja",
      localGovernmentArea: "AMAC",
      nextOfKin: "Ade",
      nextOfKinPhone: "08032220000",
      selectedProgrammeId: "coding_programme",
      selectedProgrammeTitle: "Coding Programme",
      trainingLevel: "Beginner",
      studentIdNumber: "JYC-2026-NEW",
      registrationDate: "2026-12-13",
    },
  });
  const regMock = createMockExpressRes();
  await handler(regReq, regMock.res);
  const regOut = await regMock.done;
  assert.equal(regOut.statusCode, 409);
  assert.equal(JSON.parse(regOut.bodyText).code, "USER_ALREADY_REGISTERED");

  // 2. Legacy link works non-destructively, then admin corrects NIN with bare 11-digit number in reason
  const linkReq = createExpressRequest({
    method: "POST",
    path: "/adminAuth/students/verify-legacy-nin",
    headers: { authorization: "Bearer cf_legacy_tok" },
    body: { nin: "31323334350" },
  });
  const linkMock = createMockExpressRes();
  await handler(linkReq, linkMock.res);
  assert.equal((await linkMock.done).statusCode, 200);

  const corrReq = createExpressRequest({
    method: "POST",
    path: "/adminAuth/admin/students/nin-correction",
    headers: { authorization: "Bearer cf_admin_tok" },
    body: {
      targetUid: "cf_legacy_1",
      newNin: "31323334359",
      reason: "Replacing 31323334350 with verified slip",
    },
  });
  const corrMock = createMockExpressRes();
  await handler(corrReq, corrMock.res);
  assert.equal((await corrMock.done).statusCode, 200);

  const logsDump = JSON.stringify({
    auditLogs: await store.listAuditLogs(100),
    activityLogs: await store.listActivityLogs(),
  });
  assert.ok(!logsDump.includes("31323334350"));
  assert.ok(!logsDump.includes("31323334359"));
  assert.ok(logsDump.includes("[REDACTED]"));

  // 3. Shared secret between NIN_HMAC_SECRET and ADMIN_SESSION_SECRET fails closed on NIN endpoints (503) while /admin/login works (200)
  const sharedSecretHandler = createCloudFunctionHandler({
    sessionSecret: TEST_SECRET,
    ninHmacSecret: TEST_SECRET,
    store,
    firebaseBridge: {
      mode: "test-stub",
      verifyIdToken: verifier,
      async createCustomToken() {
        return "custom_tok";
      },
      async ensureOwnerAdminClaims() {},
      async revokeRefreshTokens() {},
    },
  });
  const sharedNinReq = createExpressRequest({
    method: "POST",
    path: "/adminAuth/students/verify-legacy-nin",
    headers: { authorization: "Bearer cf_legacy_tok" },
    body: { nin: "41424344450" },
  });
  const sharedNinMock = createMockExpressRes();
  await sharedSecretHandler(sharedNinReq, sharedNinMock.res);
  const sharedNinOut = await sharedNinMock.done;
  assert.equal(sharedNinOut.statusCode, 503);
  assert.equal(JSON.parse(sharedNinOut.bodyText).code, "NIN_SERVICE_UNAVAILABLE");

  const sharedLoginReq = createExpressRequest({
    method: "POST",
    path: "/adminAuth/admin/login",
    body: { phoneNumber: OWNER_ADMIN_PHONE_LOCAL, password: TEST_ADMIN_PASSWORD },
  });
  const sharedLoginMock = createMockExpressRes();
  await sharedSecretHandler(sharedLoginReq, sharedLoginMock.res);
  assert.equal((await sharedLoginMock.done).statusCode, 200);
});

test("CLOUD FN 8: /students/register-nin persists extended training, academic, and guardian fields while stripping raw NIN", async () => {
  const { createCloudFunctionHandler } = require("./index.js");
  const store = createMemoryBackedStore();
  const handler = createCloudFunctionHandler({
    sessionSecret: TEST_SECRET,
    ninHmacSecret: "nin_hmac_cf_test_secret_0123456789abcdef0123456789",
    store,
    firebaseBridge: {
      mode: "test-stub",
      async verifyIdToken(token) {
        if (token === "stu_ext_tok") {
          return { uid: "cf_stu_ext", email: "ext@example.com", email_verified: true, firebase: { sign_in_provider: "google.com" } };
        }
        throw new Error("Invalid token");
      },
      async createCustomToken() {
        return "custom_tok";
      },
      async ensureOwnerAdminClaims() {},
      async revokeRefreshTokens() {},
    },
  });

  const rawNin = "88776655443";
  const req = createExpressRequest({
    method: "POST",
    path: "/adminAuth/students/register-nin",
    headers: { authorization: "Bearer stu_ext_tok" },
    body: {
      nin: rawNin,
      fullName: "Ibrahim Musa",
      gender: "Male",
      dateOfBirth: "1999-04-10",
      phoneNumber: "08035556677",
      whatsappNumber: "08035556677",
      email: "ext@example.com",
      nationality: "Nigerian",
      residentialAddress: "Shop 4 Area, Jikwoyi Phase 3 Extension, FCT Abuja",
      stateOfOrigin: "FCT Abuja",
      localGovernmentArea: "AMAC",
      highestQualification: "HND / B.Sc.",
      institutionName: "Federal Polytechnic Nasarawa",
      academicStatus: "Graduated",
      areaOfSpecialization: "Information Technology",
      computerKnowledgeLevel: "Intermediate",
      previousTraining: "None",
      existingSkills: "Typing",
      nextOfKin: "Halima Musa",
      nextOfKinRelationship: "Parent",
      nextOfKinPhone: "08035558899",
      nextOfKinAltPhone: "08035550011",
      guardianName: "Musa Audu",
      guardianPhone: "08035558899",
      passportPhotoBase64: "data:image/jpeg;base64,AAAA",
      selectedProgrammeId: "web_design_development",
      selectedProgrammeTitle: "Web Design & Development",
      courseCategory: "Software",
      trainingLevel: "Intermediate",
      trainingDuration: "4 Months",
      startDate: "2026-12-15",
      expectedEndDate: "2027-04-15",
      trainingSessionId: "nasarawa_afternoon",
      trainingSessionLabel: "AFTERNOON SESSION (11:00 AM – 1:00 PM)",
      trainingLocation: "Branch Office – Nasarawa State",
      trainingMode: "Physical Training (On-Site)",
      declarationAccepted: true,
      studentIdNumber: "JYC-2026-7901",
      registrationDate: "2026-12-14",
    },
  });
  const mock = createMockExpressRes();
  await handler(req, mock.res);
  const out = await mock.done;
  assert.equal(out.statusCode, 201);

  const saved = await store.getUserProfile("cf_stu_ext");
  assert.equal(saved.trainingLocation, "Branch Office – Nasarawa State");
  assert.equal(saved.trainingSessionId, "nasarawa_afternoon");
  assert.equal(saved.startDate, "2026-12-15");
  assert.equal(saved.expectedEndDate, "2027-04-15");
  assert.equal(saved.trainingStatus, "upcoming");
  assert.equal(saved.highestQualification, "HND / B.Sc.");
  assert.equal(saved.nextOfKinRelationship, "Parent");
  assert.equal(saved.declarationAccepted, true);
  assert.equal(saved.ninVerified, true);
  assert.equal(saved.ninLast4, "5443");
  assert.ok(!JSON.stringify(saved).includes(rawNin));
});


