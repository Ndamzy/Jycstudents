#!/usr/bin/env node
"use strict";

/**
 * Private Owner Administrator Credential Provisioning Script for JY-COMPUTERS.
 *
 * Generates strong salted scrypt hashes bound exclusively to owner phone +2347031677024 (`07031677024`):
 *   - ADMIN_PHONE_NUMBER (+2347031677024)
 *   - ADMIN_PASSWORD_HASH
 *   - ADMIN_RECOVERY_KEY_HASH
 *   - ADMIN_SESSION_SECRET
 *
 * Optionally writes the scrypt hashes directly into the server-only Firestore collection
 * (`admin_security/credentials`) when `--write-firestore` is passed alongside
 * `GOOGLE_CLOUD_PROJECT=gen-lang-client-0200990761`.
 *
 * Never stores plaintext credentials in source control, APK, or client code.
 */

const crypto = require("node:crypto");
const readline = require("node:readline");
const {
  hashSecret,
  validateStrongPassword,
  SINGLE_ADMIN_UID,
  OWNER_ADMIN_EMAIL,
  EXPECTED_PROJECT_ID,
  OWNER_ADMIN_PHONE_LOCAL,
  OWNER_ADMIN_PHONE_E164,
  isOwnerAdminPhone,
} = require("./crypto-utils");
const { DEFAULT_FIRESTORE_DATABASE_ID } = require("./audit-logger");
const {
  createFirestoreEmulatorStore,
  createFirebaseAdminFirestoreStore,
} = require("./firestore-store");

function promptHidden(rl, question) {
  return new Promise((resolve) => {
    const stdin = process.stdin;
    const onData = (char) => {
      const ch = String(char);
      if (ch === "\n" || ch === "\r" || ch === "\u0004") {
        stdin.removeListener("data", onData);
      } else {
        process.stdout.clearLine?.(0);
        process.stdout.cursorTo?.(0);
        process.stdout.write(question + "*".repeat(rl.line.length));
      }
    };
    if (stdin.isTTY) {
      stdin.on("data", onData);
    }
    rl.question(question, (answer) => {
      if (stdin.isTTY) process.stdout.write("\n");
      resolve(answer);
    });
  });
}

async function main() {
  const args = new Set(process.argv.slice(2));
  const writeFirestore = args.has("--write-firestore");
  const rl = readline.createInterface({
    input: process.stdin,
    output: process.stdout,
    terminal: Boolean(process.stdin.isTTY),
  });

  try {
    const rawPhone = await new Promise((resolve) => {
      rl.question(`Confirm Owner Admin Phone [default: ${OWNER_ADMIN_PHONE_LOCAL}]: `, (ans) =>
        resolve(ans.trim())
      );
    });
    const phoneInput = rawPhone || OWNER_ADMIN_PHONE_LOCAL;
    if (!isOwnerAdminPhone(phoneInput)) {
      console.error(`Error: Only exclusive owner phone ${OWNER_ADMIN_PHONE_LOCAL} (${OWNER_ADMIN_PHONE_E164}) is permitted.`);
      process.exitCode = 1;
      return;
    }

    const password = await promptHidden(
      rl,
      "Enter strong Admin Password (>=12 chars, upper, lower, digit, symbol): "
    );
    const pwError = validateStrongPassword(password);
    if (pwError) {
      console.error(`Error: ${pwError}`);
      process.exitCode = 1;
      return;
    }

    const confirm = await promptHidden(rl, "Confirm Admin Password: ");
    if (password !== confirm) {
      console.error("Error: Passwords do not match.");
      process.exitCode = 1;
      return;
    }

    const rawRecoveryKey = crypto.randomBytes(24).toString("base64url");
    const passwordHash = hashSecret(password);
    const recoveryKeyHash = hashSecret(rawRecoveryKey);
    const sessionSecret = crypto.randomBytes(48).toString("base64url");

    if (writeFirestore) {
      const projectId = (
        process.env.GOOGLE_CLOUD_PROJECT ||
        process.env.GCLOUD_PROJECT ||
        process.env.GCP_PROJECT ||
        ""
      ).trim();
      const databaseId = process.env.FIRESTORE_DATABASE_ID || DEFAULT_FIRESTORE_DATABASE_ID;
      if (!process.env.FIRESTORE_EMULATOR_HOST && projectId !== EXPECTED_PROJECT_ID) {
        throw new Error(`Set GOOGLE_CLOUD_PROJECT=${EXPECTED_PROJECT_ID} before writing to Firestore.`);
      }
      let store;
      if (process.env.FIRESTORE_EMULATOR_HOST) {
        store = createFirestoreEmulatorStore({
          emulatorHost: process.env.FIRESTORE_EMULATOR_HOST,
          projectId: projectId || "demo-no-project",
          databaseId,
        });
      } else {
        const admin = require("firebase-admin");
        if (!admin.apps.length) admin.initializeApp({ projectId });
        const { getFirestore, FieldValue } = require("firebase-admin/firestore");
        store = createFirebaseAdminFirestoreStore({
          firestoreDb: getFirestore(admin.app(), databaseId),
          FieldValue,
        });
      }
      await store.setAdminCredentials({
        phoneNumber: OWNER_ADMIN_PHONE_E164,
        uid: SINGLE_ADMIN_UID,
        ownerEmail: OWNER_ADMIN_EMAIL,
        passwordHash,
        recoveryKeyHash,
        enabled: true,
        updatedAtMs: Date.now(),
      });
      await store.deleteAllSessions();
      console.log(`\nStored scrypt credentials in protected Firestore doc admin_security/credentials (database=${databaseId}).`);
    }

    console.log("\n=== JY-COMPUTERS SINGLE-ADMINISTRATOR SERVER SECRETS ===");
    console.log(`SINGLE_ADMIN_UID=${SINGLE_ADMIN_UID}`);
    console.log(`ADMIN_PHONE_NUMBER=${OWNER_ADMIN_PHONE_E164}`);
    console.log(`ADMIN_PASSWORD_HASH=${passwordHash}`);
    console.log(`ADMIN_RECOVERY_KEY_HASH=${recoveryKeyHash}`);
    console.log(`ADMIN_SESSION_SECRET=${sessionSecret}`);
    console.log("\n=== SAVE THIS OWNER-ONLY RECOVERY KEY OFFLINE (SHOWN ONCE) ===");
    console.log(`OWNER_RECOVERY_KEY=${rawRecoveryKey}`);
    console.log("Store OWNER_RECOVERY_KEY in an offline password vault. Do NOT commit any of these values to Git.\n");
  } finally {
    rl.close();
  }
}

if (require.main === module) {
  main().catch((err) => {
    console.error(err);
    process.exitCode = 1;
  });
}
