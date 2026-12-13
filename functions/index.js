"use strict";

const {
  EXPECTED_PROJECT_ID,
} = require("./crypto-utils");
const {
  DEFAULT_FIRESTORE_DATABASE_ID,
} = require("./audit-logger");
const {
  createAdminAuthService,
} = require("./server");

let cachedService = null;

/**
 * Creates an HTTP handler backed by `createAdminAuthService`.
 * Initializes defaults for the pinned JY-COMPUTERS Firebase project and named Firestore database.
 */
function createCloudFunctionHandler(options = {}) {
  const projectId =
    options.firebaseProjectId ||
    process.env.GOOGLE_CLOUD_PROJECT ||
    process.env.GCLOUD_PROJECT ||
    process.env.GCP_PROJECT ||
    (process.env.FIREBASE_AUTH_EMULATOR_HOST ? "demo-no-project" : EXPECTED_PROJECT_ID);

  const databaseId =
    options.firestoreDatabaseId ||
    process.env.FIRESTORE_DATABASE_ID ||
    DEFAULT_FIRESTORE_DATABASE_ID;

  const service = createAdminAuthService({
    firebaseProjectId: projectId,
    firestoreDatabaseId: databaseId,
    expectedProjectId: projectId,
    ...options,
  });

  return (req, res) => service.handler(req, res);
}

function getOrCreateCachedService() {
  if (!cachedService) {
    const projectId =
      process.env.GOOGLE_CLOUD_PROJECT ||
      process.env.GCLOUD_PROJECT ||
      process.env.GCP_PROJECT ||
      (process.env.FIREBASE_AUTH_EMULATOR_HOST ? "demo-no-project" : EXPECTED_PROJECT_ID);
    const databaseId = process.env.FIRESTORE_DATABASE_ID || DEFAULT_FIRESTORE_DATABASE_ID;

    cachedService = createAdminAuthService({
      firebaseProjectId: projectId,
      firestoreDatabaseId: databaseId,
      expectedProjectId: projectId,
    });
  }
  return cachedService;
}

function registerFirebaseFunctions() {
  let onRequest;
  try {
    ({ onRequest } = require("firebase-functions/v2/https"));
  } catch {
    return null;
  }

  return {
    adminAuth: onRequest(
      {
        region: "us-central1",
        invoker: "public",
        cors: false,
        maxInstances: 10,
        timeoutSeconds: 30,
        memory: "256MiB",
      },
      (req, res) => getOrCreateCachedService().handler(req, res)
    ),
  };
}

const exportedFunctions = registerFirebaseFunctions();

module.exports = {
  ...(exportedFunctions || {}),
  createCloudFunctionHandler,
  resetCachedServiceForTests() {
    cachedService = null;
  },
};
