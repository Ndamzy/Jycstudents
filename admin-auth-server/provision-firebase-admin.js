#!/usr/bin/env node
"use strict";

/**
 * Safely inspects or assigns exclusive JY-COMPUTERS administrator Firebase Custom Claims
 * (`{ jySingleAdmin: true, role: "admin" }`) to the single owner Firebase user
 * (`joshua.dangana@gmail.com`, UID `msUb7EcbUye0HyBqCNMe7FCIKvA3`),
 * while preserving all unrelated existing custom claims.
 *
 * Read-only is ALWAYS the default. No Firebase Auth mutations occur unless `--apply`
 * is explicitly passed.
 *
 * Usage:
 *   # Read-only verification (default):
 *   GOOGLE_CLOUD_PROJECT=gen-lang-client-0200990761 node provision-firebase-admin.js
 *   GOOGLE_CLOUD_PROJECT=gen-lang-client-0200990761 node provision-firebase-admin.js --verify-only
 *
 *   # Mutating actions (require explicit --apply):
 *   GOOGLE_CLOUD_PROJECT=gen-lang-client-0200990761 node provision-firebase-admin.js --apply
 *   GOOGLE_CLOUD_PROJECT=gen-lang-client-0200990761 node provision-firebase-admin.js --apply --clean-legacy --revoke-others
 *   GOOGLE_CLOUD_PROJECT=gen-lang-client-0200990761 node provision-firebase-admin.js --apply --revoke-sessions
 */

const {
  OWNER_ADMIN_UID,
  OWNER_ADMIN_EMAIL,
  EXPECTED_PROJECT_ID,
  ADMIN_CLAIM_KEY,
  REQUIRED_ADMIN_ROLE,
} = require("./crypto-utils");
const { DEFAULT_FIRESTORE_DATABASE_ID } = require("./audit-logger");
const {
  createFirestoreEmulatorStore,
  createFirebaseAdminFirestoreStore,
} = require("./firestore-store");

function resolveProjectId(explicitProjectId) {
  return (
    explicitProjectId ||
    process.env.GOOGLE_CLOUD_PROJECT ||
    process.env.GCLOUD_PROJECT ||
    process.env.GCP_PROJECT ||
    ""
  ).trim();
}

async function provisionOwnerAdminClaims({
  auth,
  projectId,
  apply = false,
  verifyOnly = false,
  cleanLegacy = false,
  revokeOthers = false,
  revokeSessions = false,
  sessionStore = null,
  allowEmulatorProject = Boolean(process.env.FIREBASE_AUTH_EMULATOR_HOST),
  logger = console,
}) {
  if (!auth) {
    throw new Error("Firebase Admin Auth instance is required.");
  }

  const effectiveProjectId = resolveProjectId(projectId);
  if (!allowEmulatorProject && effectiveProjectId !== EXPECTED_PROJECT_ID) {
    throw new Error(
      `Firebase project ID mismatch: expected '${EXPECTED_PROJECT_ID}', got '${effectiveProjectId || "(unset)"}'. Set GOOGLE_CLOUD_PROJECT=${EXPECTED_PROJECT_ID}.`
    );
  }

  const hasMutatingFlag = Boolean(cleanLegacy || revokeOthers || revokeSessions);
  const shouldApply = Boolean(apply) && !verifyOnly;

  if (verifyOnly && apply) {
    throw new Error("Conflicting options: --verify-only cannot be combined with --apply.");
  }
  if (hasMutatingFlag && !shouldApply) {
    throw new Error(
      "Refusing to perform mutating operations without explicit --apply flag. Run read-only check first or pass --apply."
    );
  }

  let userRecord = null;
  try {
    userRecord = await auth.getUser(OWNER_ADMIN_UID);
  } catch (err) {
    if (err?.code === "auth/user-not-found") {
      throw new Error(
        `No Firebase Auth account found for pinned owner UID '${OWNER_ADMIN_UID}'.`
      );
    }
    throw err;
  }

  if (userRecord.uid !== OWNER_ADMIN_UID) {
    throw new Error(`UID mismatch: expected '${OWNER_ADMIN_UID}', got '${userRecord.uid}'.`);
  }

  const normalizedEmail = (userRecord.email || "").trim().toLowerCase();
  if (normalizedEmail !== OWNER_ADMIN_EMAIL) {
    throw new Error(
      `Email mismatch for UID '${OWNER_ADMIN_UID}': expected '${OWNER_ADMIN_EMAIL}', got '${userRecord.email}'.`
    );
  }

  const byEmail = await auth.getUserByEmail(OWNER_ADMIN_EMAIL);
  if (byEmail.uid !== OWNER_ADMIN_UID) {
    throw new Error(
      `Email lookup mismatch: '${OWNER_ADMIN_EMAIL}' resolved to '${byEmail.uid}', expected '${OWNER_ADMIN_UID}'.`
    );
  }

  const providers = (userRecord.providerData || []).map((p) => p.providerId);
  if (userRecord.emailVerified !== true) {
    throw new Error(
      `Owner account '${OWNER_ADMIN_EMAIL}' (uid=${userRecord.uid}) does not have emailVerified=true.`
    );
  }

  const existingClaims = userRecord.customClaims && typeof userRecord.customClaims === "object"
    ? { ...userRecord.customClaims }
    : {};

  logger.log?.(
    `Verified owner user: project=${effectiveProjectId || EXPECTED_PROJECT_ID}, uid=${userRecord.uid}, email=${userRecord.email}, emailVerified=${userRecord.emailVerified}, providers=[${providers.join(", ")}]`
  );
  logger.log?.(`Existing customClaims: ${JSON.stringify(existingClaims)}`);

  if (!shouldApply) {
    logger.log?.("Read-only inspection complete (--apply not supplied; no live changes made).");
    return {
      mode: "verify-only",
      projectId: effectiveProjectId || EXPECTED_PROJECT_ID,
      uid: userRecord.uid,
      email: userRecord.email,
      emailVerified: userRecord.emailVerified,
      providers,
      existingClaims,
      hasAdminClaims:
        existingClaims[ADMIN_CLAIM_KEY] === true && existingClaims.role === REQUIRED_ADMIN_ROLE,
    };
  }

  const nextClaims = {
    ...existingClaims,
    [ADMIN_CLAIM_KEY]: true,
    role: REQUIRED_ADMIN_ROLE,
  };
  if (cleanLegacy) {
    delete nextClaims.admin;
  }

  await auth.setCustomUserClaims(OWNER_ADMIN_UID, nextClaims);

  let clearedSessions = false;
  if (revokeSessions) {
    if (typeof auth.revokeRefreshTokens === "function") {
      await auth.revokeRefreshTokens(OWNER_ADMIN_UID);
    }
    if (sessionStore && typeof sessionStore.deleteAllSessions === "function") {
      await sessionStore.deleteAllSessions();
      clearedSessions = true;
    }
    logger.log?.(
      `Revoked Firebase refresh tokens and cleared backend admin sessions for owner UID '${OWNER_ADMIN_UID}'.`
    );
  }

  let revokedCount = 0;
  if (revokeOthers) {
    let pageToken;
    do {
      const page = await auth.listUsers(1000, pageToken);
      for (const u of page.users) {
        const claims = u.customClaims;
        const hasAdminClaim =
          claims &&
          (claims.admin === true ||
            claims.jySingleAdmin === true ||
            claims.role === "admin" ||
            claims.role === "superadmin");
        if (u.uid !== OWNER_ADMIN_UID && hasAdminClaim) {
          const cleaned = { ...claims };
          delete cleaned.admin;
          delete cleaned.jySingleAdmin;
          if (cleaned.role === "admin" || cleaned.role === "superadmin") {
            delete cleaned.role;
          }
          await auth.setCustomUserClaims(u.uid, Object.keys(cleaned).length ? cleaned : null);
          revokedCount += 1;
          logger.log?.(`Revoked stale admin claims from uid=${u.uid} (${u.email || "no-email"})`);
        }
      }
      pageToken = page.pageToken;
    } while (pageToken);
  }

  const verified = await auth.getUser(OWNER_ADMIN_UID);
  const finalClaims = verified.customClaims || {};
  logger.log?.("Updated Firebase Custom Claims:", JSON.stringify(finalClaims));

  return {
    mode: "provisioned",
    projectId: effectiveProjectId || EXPECTED_PROJECT_ID,
    uid: verified.uid,
    email: verified.email,
    customClaims: finalClaims,
    clearedSessions,
    revokedCount,
  };
}

async function main() {
  const admin = require("firebase-admin");
  const args = new Set(process.argv.slice(2));
  const allowEmulatorProject = args.has("--allow-emulator") || Boolean(process.env.FIREBASE_AUTH_EMULATOR_HOST);
  const projectId = resolveProjectId();

  if (!allowEmulatorProject && !projectId) {
    throw new Error(
      `GOOGLE_CLOUD_PROJECT must be explicitly set to '${EXPECTED_PROJECT_ID}'. Refusing to infer target project automatically.`
    );
  }

  if (!admin.apps.length) {
    admin.initializeApp({ projectId: projectId || "demo-no-project" });
  }

  let sessionStore = null;
  if (args.has("--revoke-sessions") && args.has("--apply")) {
    const databaseId = process.env.FIRESTORE_DATABASE_ID || DEFAULT_FIRESTORE_DATABASE_ID;
    if (process.env.FIRESTORE_EMULATOR_HOST) {
      sessionStore = createFirestoreEmulatorStore({
        emulatorHost: process.env.FIRESTORE_EMULATOR_HOST,
        projectId: projectId || "demo-no-project",
        databaseId,
      });
    } else {
      const { getFirestore, FieldValue } = require("firebase-admin/firestore");
      sessionStore = createFirebaseAdminFirestoreStore({
        firestoreDb: getFirestore(admin.app(), databaseId),
        FieldValue,
      });
    }
  }

  await provisionOwnerAdminClaims({
    auth: admin.auth(),
    projectId,
    apply: args.has("--apply"),
    verifyOnly: args.has("--verify-only"),
    cleanLegacy: args.has("--clean-legacy"),
    revokeOthers: args.has("--revoke-others"),
    revokeSessions: args.has("--revoke-sessions"),
    sessionStore,
    allowEmulatorProject,
  });
}

if (require.main === module) {
  main().catch((err) => {
    console.error("Failed to provision Firebase admin claims:", err?.message || err);
    process.exitCode = 1;
  });
}

module.exports = {
  provisionOwnerAdminClaims,
  resolveProjectId,
};
