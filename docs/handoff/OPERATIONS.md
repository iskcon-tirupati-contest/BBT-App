# BBT operations: server, backups, app build

Checked on the server on 27 Dec 2026. Names and paths only: never write a password, key or setting value here.

## Login
- `ubuntu@13.205.45.65` (Lightsail; only BBT runs there). Key: `/home/radha/Documents/BBT-App.pem`. **No other key without the user's permission.**
- Always use exactly this, so no other key or agent is tried:
  `ssh -F /dev/null -i /home/radha/Documents/BBT-App.pem -o IdentitiesOnly=yes -o IdentityAgent=none -o BatchMode=yes ubuntu@13.205.45.65`
- Never open the key file itself.

## What runs
| pm2 name | Start script | Folder | Port |
|---|---|---|---|
| `bbt-api` | `/usr/local/bin/bbt-api-start.sh` | `apps/bbt-app/backend` (`dist/main.js`) | 4000 |
| `bbt-web` (store and `/admin`) | `/usr/local/bin/bbt-web-start.sh` | `apps/bbt-app/web` (`server.cjs`) | 3000 |

- Settings: `/etc/bbt-app/backend.env`. The API reads it at start, so `pm2 restart bbt-api` is enough after a change.
- nginx: `/etc/nginx/sites-enabled/` (`client_max_body_size 4m`). SSL renews by certbot's timer.

## Deploy
The server's git checkout is old and is not used. Files are copied with rsync. Run from this computer, after commit and push:
1. Database backup: `sudo /usr/local/bin/bbt-app-db-backup.sh`, then check that a new non-empty file is in `/var/backups/bbt-app/`.
2. Dry run first (`-n`), read the list, then copy:
   - `backend/` with `--delete --exclude=node_modules --exclude=dist --exclude=uploads --exclude=.env`
   - `web/` and `shop/` with `--delete --exclude=fonts` (the font files exist only on the server)
   - Never copy `data/` (private).
3. In `backend/`: load `/etc/bbt-app/backend.env`, then `npm ci`, `npm run build`, `npm run migrate`.
4. `pm2 restart bbt-api bbt-web`.
5. `https://api.brihatmridangavidyalaya.com/health` must be ok and show the newest migration.

**Roll back:** copy the previous commit's files the same way, build and restart. Migrations only add things, so older code normally
runs on the newer database. Restore a database only with the user's yes: it loses every sale made after the backup.

## Folders that must never be deleted
`/home/ubuntu/bbt-documents` (`DOC_DIR`), `/home/ubuntu/bbt-photos` (`PHOTO_DIR`), `/home/ubuntu/bbt-covers` (`COVER_DIR`).

## Backups
| When | What | Where | Kept |
|---|---|---|---|
| 02:00 | Database and staff documents | `/var/backups/bbt-app/` | 7 days |
| 02:15 | Database (`backend/scripts/backup.sh`) | `/var/backups/bbt/` | 14 days |

- Both are in PostgreSQL custom format, read with `pg_restore`. The 02:00 file is named `.sql.gz` but is a gzipped custom dump:
  unpack it with `zcat` first.
- **Copy outside the server:** `tools/pull-backup.sh` copies the 02:15 dumps, staff documents, attendance photos and book covers to
  the user's computer, `/home/radha/bbt-backups`, every day at 10:00 (or soon after the computer is next switched on). It never deletes.
  Schedule: `systemctl --user list-timers bbt-backup.timer`. Log: `journalctl --user -u bbt-backup`. A failure shows a desktop message.
- A staff document removed in the app stays in that folder until it is deleted there by hand.
- `/usr/local/bin/bbt-app-offsite-backup.sh` on the server is not used.
- The 02:15 job logged "table sales missing" every night until 27 Dec although the files were good (fault in its own check, fixed
  in the repo; live after the next deploy).

## Login code by WhatsApp
- Exotel account settings: `EXOTEL_*` in `/etc/bbt-app/backend.env` (same Exotel account and number as the contest).
  Remove `EXOTEL_OTP_TEMPLATE` and restart `bbt-api` to hide this login.
- Template in use: `bbt_login_code_auto` (zero-tap, 5 minutes): the code reaches the app without a tap (`OtpReceiver`). The user accepted
  WhatsApp's zero-tap terms on 27 Dec 2026; they require telling people that the code fills in by itself (line on the number page: keep it).
  It needs WhatsApp on the same phone with its notifications on; otherwise the message shows "Autofill" or "Copy code".
- To go back to one tap: `EXOTEL_OTP_TEMPLATE=bbt_login_code`, then restart `bbt-api`.
- Both templates name the app and its signature, and know only the directly installed build (`yzaRUoLdwy9`). The Play Store copy is signed by
  Google with another key, so there the message offers "Copy code", which also works. To get auto-fetch there: make a new template that lists
  both signatures (needs Google's app signing certificate from Play Console).
- Spare template that also works: `contest_otp` (Copy code only).
- Not delivered? `pm2 logs bbt-api` shows `[otp] code not sent` with Exotel's reason.

## Phone notifications (Firebase)
- Firebase project `bbt-tirupati` (Spark plan, free). Two files, both kept out of git:
  - `app/google-services.json` on the build computer: goes into the app. Without it the build works but has no phone notifications (Gradle prints a warning).
  - the service account key on the server, `/etc/bbt-app/firebase.json` (setting `FCM_KEY_FILE`): lets the server send. To replace it: Firebase console,
    Project settings, Service accounts, Generate new private key; copy it over, restart `bbt-api`, then delete the old key in the Google Cloud console.
- Server code: `backend/src/notifications.ts`. Each action writes its message in its own transaction (table `notifications`, kept 60 days); a sender runs every
  5 seconds and waits 15 seconds, so a week of shifts arrives as one message. Reminders run every minute.
- A phone (`push_devices`) belongs to a login: logout or an ended session removes it. `pm2 logs bbt-api` shows `[notify]` when something fails.
- Nothing on a phone? Bell list has the message = the server is fine: check that notifications are allowed for the app, and the battery setting of the phone
  (Xiaomi, Redmi, Vivo, Oppo, Realme: App info, Battery, No restrictions; and Autostart on).

## Staff registration page
- `https://brihatmridangavidyalaya.com/staff_registration` (files in `web/staff`, served by `bbt-web`; API in `backend/src/staff-registration.ts`).
  The number is confirmed by a WhatsApp code first (same template as the login code; at most 200 such codes a day for the whole page).
- Approvals: app and web admin, Staff, Pending approvals (super admin only). Approve = account, verified and locked. Decline = details and papers deleted.
- Messages, both optional (without the setting everything else still works; restart `bbt-api` after a change):
  `EXOTEL_STAFF_NEW_TEMPLATE` tells the super admins, on the mobile in their profile, about a new form (parameters: name, mobile);
  `EXOTEL_STAFF_OK_TEMPLATE` tells the person after approval (parameters: name, username; with `EXOTEL_STAFF_OK_PARAMS=name` only the name).
  In use: `bbt_staff_new` and `bbt_staff_update_b` (name only). `bbt_staff_update_a` has the username too: if WhatsApp approves it, use it and remove `EXOTEL_STAFF_OK_PARAMS`.
- WhatsApp rejects wording about passwords and login codes in such messages. Not sent? `pm2 logs bbt-api` shows `[registration]` with the reason.
- One mobile belongs to one person, also when that account is inactive (index `staff_profiles_mobile_unique`). To free a number, change it on the old profile.

## Tests
Whole suite: `npm test` in `backend/` (about 2 minutes). Faster (about 40 seconds): build once, then run 4 parts side by side as
explained at the top of `backend/test/run-local.sh`. Every `*.test.mjs` file must be in exactly one part.

## App
- Build: `./gradlew assembleProdRelease`, output `app/build/outputs/apk/prod/release/app-prod-release.apk`.
- Play Store: `./gradlew bundleProdRelease`, output `app/build/outputs/bundle/prodRelease/`.
- Signing is read from `keystore.properties` (git-ignored).
- Phone: `adb install -r <apk>`. If USB drops, reconnect and run it again. Never uninstall or clear the app.

## Two web addresses (since 29 Dec 2026)
- Main: `brihatmridangavidyalaya.com` (store, `/admin`, `/staff_registration`) and `api.brihatmridangavidyalaya.com`. DNS in Cloudflare, DNS only.
- Old: the website `krishnacontest.org` forwards to the new one (only `/api/` still answers). `api.krishnacontest.org` serves the same program and data. App versions up to 2.13.x and the Razorpay webhook use them:
  keep the domain and its certificate until the nginx log `api.krishnacontest.access.log` shows no app traffic and the webhook is moved.
- nginx: `/etc/nginx/sites-available/brihatmridangavidyalaya.com`; certificate `brihatmridangavidyalaya.com` renews by itself and reloads nginx.
