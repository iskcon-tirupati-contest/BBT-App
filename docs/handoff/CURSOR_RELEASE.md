# BBT release routine

Run by Claude Code since 27 Dec 2026 (Cursor before that).

One release = server + web admin + app, all from the same commit. The user starts it with one of two words.

Work only in `/home/radha/BBT-Application`, branch `main`.

**Stop rule:** if a step fails, stop there and show the output. Fix only small compile errors (imports, types) yourself
and list them. Do not change how a feature works.

## "release" (after each change)
1. **Check.** Run all backend tests on the temporary test database (`backend/test/run-local.sh`), then
   `./gradlew assembleProdRelease`. Both must pass before anything goes live.
2. **Commit** every change under `backend/src backend/migrations backend/test web app docs/handoff docs/testing`.
   Always leave alone: `CLAUDE.md`, `.kotlin/`, `backend/uploads/`, `docs/meeting/`, `docs/blessing/`, `data/`.
3. **Push** `main` to `iskcon-tirupati-contest/BBT-App`. No force push. First check the unpushed commits for keys,
   passwords, keystores, `.env` files, database dumps and supplier data. If any are found, stop and give the file name only.
4. **Server.** Skip only if nothing under `backend/` or `web/` changed since the last deployed commit.
   Back up the production database, deploy the backend and web admin from the pushed commit, then
   `npm ci && npm run build && npm run migrate && pm2 restart bbt-api`.
   `/health` must be ok and show the newest file in `backend/migrations/`.
5. **Phone.** Always after the server: `adb install -r app/build/outputs/apk/prod/release/app-prod-release.apk`
   (`com.iskcon.bbt`, the only BBT app). Open it and confirm it starts and shows the new version.
   If it is refused with a signature mismatch, the phone still has the Play Store copy: stop and tell the user to
   uninstall it by hand. Never uninstall or clear the app yourself: it may hold sales that are not synced.
6. **Report:** tests, commit id, server deployed or skipped, migration, health, app on phone, any problem.

## "end of day" (once, for the Play Store)
1. Do the full "release" above if anything is not live yet.
2. Raise `versionCode` by 1 in `app/build.gradle.kts` (and `versionName` if the user gives one). Commit and push.
3. `./gradlew bundleProdRelease`. Check the signature and give the user the `.aab` path. The user uploads it.

## Extra checks for the release with migration 022 (staff documents and mobile login)
Remove this section once it is live.
- **Documents folder:** set `DOC_DIR` in the server's environment to a folder outside the deployed code, readable only by the
  API user, never served by nginx, and add it to the server backup. If a deploy uses `rsync --delete`, it must not touch it.
- **Upload size:** nginx `client_max_body_size` must be at least 3 MB for the API and for `/admin` (the web admin sends
  uploads through `/api/`).
- **Mobile login stays off:** leave `OTP_SMS_URL` unset until the user has an SMS provider. `/auth/options` must answer
  `{"password":true,"otp":false}`. Later it needs `OTP_SMS_URL`, `OTP_SMS_METHOD`, `OTP_SMS_HEADERS`, `OTP_SMS_BODY`
  (`{mobile}` and `{otp}` are filled in). They hold keys: only in the server's environment, never in the repo.
- **Web admin in a browser:** open one uploaded photo and one uploaded PDF from a staff profile. Both must show.

## One app only
There is one app, `com.iskcon.bbt`. The user's own phone runs the directly installed build (upload-key signature), so the
Play Store cannot update it; every other phone gets the app from the Play Store. The short-lived "BBT Daily" app
(`com.iskcon.bbt.daily`) is gone and must not be built again.

## For whoever writes the code
The Play Store app is updated only at the end of the day, so sellers can be one version behind the server.
Every server change must keep working with the app version that is on the Play Store.
