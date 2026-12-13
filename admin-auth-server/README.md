# JY-COMPUTERS Owner-Only Administrator Auth & Payment Server

JY-COMPUTERS uses **Exclusive Owner Phone Authentication (`07031677024` / `+2347031677024`)** via Firebase Phone OTP ID token or server-verified password (`scrypt`) + **Firebase Custom Token (`{ jySingleAdmin: true, role: "admin" }`)** for the single owner administrator (`joshua.dangana@gmail.com`, UID `msUb7EcbUye0HyBqCNMe7FCIKvA3`) on Firebase project `gen-lang-client-0200990761` (Firestore database `ai-studio-android-jycomput-682cf32f-41f3-47bf-a6b2-6ad57154d3a5`), while preserving **Google Sign-In** for students and customers.

## Security Guarantees

- **Single Owner Identity**: Only normalized Nigerian phone `07031677024` (`+2347031677024`) mapped exclusively to UID `msUb7EcbUye0HyBqCNMe7FCIKvA3` (`joshua.dangana@gmail.com`) with Firebase custom token (`firebase.sign_in_provider == 'custom'`) and `{ jySingleAdmin: true, role: "admin" }` is authorized across `firestore.rules`, Android, and `admin-auth-server/server.js`.
- **No Public Admin Registration**: `/admin/register`, `/admin/create`, `/admin/signup`, and `/admin/grant` always return `403`.
- **Protected Server Credentials (`admin_security/credentials`)**: Admin password and recovery key are stored exclusively as salted `scrypt` hashes in `admin_security` (completely blocked from all client reads/writes in `firestore.rules`) or server environment variables (`ADMIN_PASSWORD_HASH`, `ADMIN_RECOVERY_KEY_HASH`). No plaintext password or hash is ever stored in the APK or Android source code.
- **Persistent Multi-Instance Storage**: Sessions (`admin_sessions`), per-IP rate limiting (`admin_login_throttle`), and redacted audit logs (`admin_auth_audit`) are stored in Cloud Firestore (all locked from client reads/writes in `firestore.rules`).

## Initial Password & Claims Setup

1. **Assign Custom Claims (`{ jySingleAdmin: true, role: "admin" }`)**:
   ```bash
   GOOGLE_CLOUD_PROJECT=gen-lang-client-0200990761 node admin-auth-server/provision-firebase-admin.js
   GOOGLE_CLOUD_PROJECT=gen-lang-client-0200990761 node admin-auth-server/provision-firebase-admin.js --apply --clean-legacy --revoke-others
   ```

2. **Provision Owner Password Hash (`07031677024`) & Session Secret**:
   ```bash
   GOOGLE_CLOUD_PROJECT=gen-lang-client-0200990761 node admin-auth-server/provision-admin.js --write-firestore
   ```
   Or configure `ADMIN_PHONE_NUMBER=+2347031677024`, `ADMIN_PASSWORD_HASH`, `ADMIN_RECOVERY_KEY_HASH`, and `ADMIN_SESSION_SECRET` in Cloud Run Secret Manager / environment variables.

## Owner Password Recovery

- In the Android app under **Account & Support Help → Owner Administrator Password Recovery**, sign in with the verified owner Google account (`joshua.dangana@gmail.com`) or enter the offline `OWNER_RECOVERY_KEY` alongside a new strong password (`>= 12` characters with upper, lower, digit, and symbol).
- The server (`POST /admin/recover`) updates the `scrypt` password hash in `admin_security/credentials`, revokes Firebase refresh tokens, and invalidates all active `admin_sessions`.

## Endpoints

- `GET /health`
- `POST /admin/login` — Verifies exclusive owner phone (`07031677024` / `+2347031677024`) with Firebase Phone OTP ID token or `scrypt` password, per-IP rate-limits failures, mints a Firebase Custom Token (`{ jySingleAdmin: true, role: "admin" }`), and issues a server session.
- `POST /admin/verify` — Verifies a Firebase Custom-Token ID token on app launch/session resume and re-issues a backend session.
- `POST /admin/setup` — Owner-Google-verified write-once initial password setup (returns `403` once configured).
- `POST /admin/recover` — Owner-verified password reset (revokes all sessions).
- `POST /admin/refresh`, `GET /admin/session`, `GET /admin/audit-logs`, `POST /admin/logout`
- `POST /payments/verify` — Authenticated Paystack verification reconciled with Firestore `payments`.

## Firebase Cloud Functions Deployment (`functions/`)

This service is also packaged as a self-contained Firebase Cloud Function (`adminAuth`) under `/functions/` (`firebase.json`):

```bash
cd functions && npm install && cd ..
cp functions/.env.example functions/.env
# Set a strong random ADMIN_SESSION_SECRET inside functions/.env
firebase deploy --only functions,firestore:rules --project gen-lang-client-0200990761
```

Copy the deployed HTTPS endpoint printed for `adminAuth` into Google AI Studio **Secrets** as `ADMIN_AUTH_ENDPOINT_URL`, then rebuild the APK.

## Run Tests Locally

```bash
node --test admin-auth-server/server.test.js
node --test functions/function.test.js
```

