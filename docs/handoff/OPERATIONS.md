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
5. `https://api.krishnacontest.org/health` must be ok and show the newest migration.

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
- **Outside copy (waiting for the bucket):** `backend/scripts/offsite-backup.mjs` sends the 02:15 dump every day, and every staff
  document, attendance photo and book cover once, to a private Lightsail bucket in `ap-south-1`. No keys: the instance is attached to
  the bucket. Until it is switched on, every copy is on this one server.
  Switch on: put `AWS_S3_BUCKET` and `AWS_REGION` in `/etc/bbt-app/offsite-backup.env` (640, root:ubuntu), run it once by hand, check
  the files in the bucket by downloading a dump and reading it with `pg_restore --list`, then add to the `ubuntu` crontab:
  `45 2 * * * bash -c 'set -a; . /etc/bbt-app/offsite-backup.env; exec node /home/ubuntu/apps/bbt-app/backend/scripts/offsite-backup.mjs' >> /home/ubuntu/bbt-offsite.log 2>&1`
- The outside copy never deletes: a staff document removed in the app stays in the bucket until it is deleted there by hand.
- The old `/usr/local/bin/bbt-app-offsite-backup.sh` is not used.
- The 02:15 job logged "table sales missing" every night until 27 Dec although the files were good (fault in its own check, fixed
  in the repo; live after the next deploy).

## Tests
Whole suite: `npm test` in `backend/` (about 2 minutes). Faster (about 40 seconds): build once, then run 4 parts side by side as
explained at the top of `backend/test/run-local.sh`. Every `*.test.mjs` file must be in exactly one part.

## App
- Build: `./gradlew assembleProdRelease`, output `app/build/outputs/apk/prod/release/app-prod-release.apk`.
- Play Store: `./gradlew bundleProdRelease`, output `app/build/outputs/bundle/prodRelease/`.
- Signing is read from `keystore.properties` (git-ignored).
- Phone: `adb install -r <apk>`. If USB drops, reconnect and run it again. Never uninstall or clear the app.
