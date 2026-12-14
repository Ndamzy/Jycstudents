# JY-COMPUTERS Firebase Cloud Function (`adminAuth`)

Self-contained Firebase Cloud Functions (Gen 2) deployment package for the JY-COMPUTERS single-owner administrator authentication, unique NIN student registration (`/students/register-nin`, `/students/verify-legacy-nin`, `/admin/students/nin-correction`), and payment verification service.

## Pinned Firebase Identity

- **Project ID:** `gen-lang-client-0200990761`
- **Firestore Database:** `ai-studio-android-jycomput-682cf32f-41f3-47bf-a6b2-6ad57154d3a5`
- **Owner UID:** `msUb7EcbUye0HyBqCNMe7FCIKvA3` (`joshua.dangana@gmail.com`)
- **Admin Phone:** `07031677024` (`+2347031677024`)
- **Claims Enforced:** `{ jySingleAdmin: true, role: "admin" }` + `firebase.sign_in_provider == "custom"`

## Deployment Steps (Run with Authorized Firebase / GCP Owner Account)

1. **Install dependencies:**
   ```bash
   cd functions && npm install && cd ..
   ```

2. **Create `functions/.env` with two separate, strong random secrets (minimum 32 chars each; 64 hex chars recommended):**
   ```bash
   cp functions/.env.example functions/.env
   node -e "console.log('ADMIN_SESSION_SECRET=' + require('crypto').randomBytes(32).toString('hex'))"
   node -e "console.log('NIN_HMAC_SECRET=' + require('crypto').randomBytes(32).toString('hex'))"
   # Put both distinct values into functions/.env (never reuse ADMIN_SESSION_SECRET for NIN_HMAC_SECRET)
   ```

3. **Enable Firebase Phone Authentication (for SMS OTP) and/or provision owner password hash (`07031677024`) and custom claims:**
   ```bash
   GOOGLE_CLOUD_PROJECT=gen-lang-client-0200990761 node admin-auth-server/provision-firebase-admin.js --apply --clean-legacy --revoke-others
   GOOGLE_CLOUD_PROJECT=gen-lang-client-0200990761 node admin-auth-server/provision-admin.js --write-firestore
   ```

4. **Ensure the Cloud Functions service account can mint Firebase Custom Tokens:**
   Grant `roles/iam.serviceAccountTokenCreator` to the Cloud Functions runtime service account (`<project-number>-compute@developer.gserviceaccount.com`) so `firebase-admin` can call `createCustomToken()`.

5. **Deploy Cloud Function and Firestore Rules:**
   ```bash
   firebase deploy --only functions,firestore:rules --project gen-lang-client-0200990761
   ```
   Copy the HTTPS URL printed for `adminAuth` (for example `https://adminauth-<hash>-uc.a.run.app`).

6. **Configure AI Studio Secret & Rebuild APK:**
   - Open **Secrets** in Google AI Studio and set:
     `ADMIN_AUTH_ENDPOINT_URL=<the deployed HTTPS URL>` (without trailing `/admin/login`).
   - Rebuild the Android APK so `BuildConfig.ADMIN_AUTH_ENDPOINT_URL` contains the deployed HTTPS endpoint.
