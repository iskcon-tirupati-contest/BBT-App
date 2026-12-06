# Phase 16 handoff: Play Store readiness and public policy pages (app 2.3.0 / 16)

The backend type-checks (`npx tsc --noEmit`). Tests and the Android build have **not** been run.

## Changes
- **Android SDK level:**
  - `compileSdk` and `targetSdk` go from 35 to **36** (Google Play requires API 36 for new apps and updates).
  - AGP goes from 8.7.3 to **8.11.1** in `gradle/libs.versions.toml`. Gradle 8.13 is already in the wrapper and is AGP 8.11's minimum.
- Version **2.3.0 (16)**.
- **Login screen:** a "Privacy policy · Terms" link opens `https://api.krishnacontest.org/privacy`.
- **New backend file `backend/src/policies.ts` (`PoliciesApi`, registered in `main.ts`):** public HTML pages, no login needed:
  - `/policies` (index)
  - `/privacy`
  - `/terms`
  - `/refund` (refund and cancellation)
  - `/shipping` (delivery: in-person only)
  - `/contact`
- **Policy page settings:** the organisation details come from env:
  - `POLICY_ORG` (default "ISKCON Tirupati")
  - `POLICY_ADDRESS`
  - `POLICY_EMAIL`
  - `POLICY_PHONE`
  - `POLICY_UPDATED`
- **New test file:** `backend/test/policies.test.mjs`.

## Please (Cursor)
1. **Backend tests:** run `cd backend && npm test`. Everything must pass, including the 7 new policy tests.
2. **Deploy the backend:**
   - build, then `pm2 restart` (there's no migration)
   - **ask the user** for the official temple **address, email and phone**, and set `POLICY_ADDRESS`, `POLICY_EMAIL` and `POLICY_PHONE` in the server env
   - don't use any personal email unless the user says so
3. **Check the pages:** open `https://api.krishnacontest.org/policies` and each linked page and check they render (send screenshots).
   If nginx only proxies certain paths, add `/policies`, `/privacy`, `/terms`, `/refund`, `/shipping` and `/contact`.
4. **Android build:**
   - Run `./gradlew assembleRelease` **and** `./gradlew bundleRelease`; the Play Store needs the AAB.
   - Fix AGP 8.11 / SDK 36 issues and list them. Possible ones:
     - Kotlin plugin compatibility warnings with AGP 8.11 and Kotlin 2.0.21; only bump Kotlin if the build fails
     - lint `targetSdk` checks
   - Install 2.3.0 on the phone (Android 16 behaviour) and check:
     - login, sale, scan, offline sync and receipt share still work
     - status and navigation bars don't overlap content (edge-to-edge is enforced on SDK 36)
     - the Privacy link opens in the browser
   - Copy the AAB to `/home/radha/Desktop/BBT-Launch/BBT-Tirupati-2.3.0.aab`.
5. **Commit on `main`:** `Phase 16: SDK 36, policy pages, Play Store readiness (2.3.0)`. Push only if the user asks.

## Play Console answers (for the user)
- **App type:** an app for the organisation's own staff. Prefer the **Internal testing** track (up to 100 testers, no wait for review).
- **Privacy policy URL:** `https://api.krishnacontest.org/privacy`
- **Data safety:**
  - **Collected:**
    - Personal info: name and user IDs (staff accounts) — for app functionality, not shared
    - Financial info: purchase history (sale records) — for app functionality
  - **Not collected:** location, contacts, photos (the camera is used on the phone only, for barcodes), or customer personal data
  - **Encrypted in transit:** yes
  - **Deletion:** staff can ask the admin to deactivate their account
- **App access:** the app needs a login. Give the reviewers a **demo seller account** on a demo stall; don't give them an admin account.
- **Content rating:** Utility/productivity, no user-generated content. **Ads:** no.
- **Account:**
  - An **organisation** developer account needs a D-U-N-S number.
  - A new **personal** account must run a closed test (12 testers for 14 days) before production.
