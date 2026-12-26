# BBT release routine (Cursor)

One release = server + web admin + app, all from the same commit. The user starts it with one of two words.

Work only in `/home/radha/BBT-Application`, branch `main`.

**Stop rule:** if a step fails, stop there and show the output. Fix only small compile errors (imports, types) yourself
and list them. Do not change how a feature works.

## "release" (after each change)
1. **Check.** Run all backend tests on the temporary test database (`backend/test/run-local.sh`), then
   `./gradlew assembleDailyRelease`. Both must pass before anything goes live.
2. **Commit** every change under `backend/src backend/migrations backend/test web app docs/handoff`.
   Always leave alone: `CLAUDE.md`, `.kotlin/`, `backend/uploads/`, `docs/meeting/`, `docs/blessing/`, `data/`.
3. **Push** `main` to `iskcon-tirupati-contest/BBT-App`. No force push. First check the unpushed commits for keys,
   passwords, keystores, `.env` files, database dumps and supplier data. If any are found, stop and give the file name only.
4. **Server.** Skip only if nothing under `backend/` or `web/` changed since the last deployed commit.
   Back up the production database, deploy the backend and web admin from the pushed commit, then
   `npm ci && npm run build && npm run migrate && pm2 restart bbt-api`.
   `/health` must be ok and show the newest file in `backend/migrations/`.
5. **Phone.** Always after the server: `adb install -r app/build/outputs/apk/daily/release/app-daily-release.apk`
   ("BBT Daily", `com.iskcon.bbt.daily`, live server). Open it and confirm it starts.
   Never uninstall or clear any BBT app: it may hold sales that are not synced.
6. **Report:** tests, commit id, server deployed or skipped, migration, health, app on phone, any problem.

## "end of day" (once, for the Play Store)
1. Do the full "release" above if anything is not live yet.
2. Raise `versionCode` by 1 in `app/build.gradle.kts` (and `versionName` if the user gives one). Commit and push.
3. `./gradlew bundleProdRelease`. Check the signature and give the user the `.aab` path. The user uploads it.

## For whoever writes the code
The Play Store app is updated only at the end of the day, so sellers can be one version behind the server.
Every server change must keep working with the app version that is on the Play Store.
