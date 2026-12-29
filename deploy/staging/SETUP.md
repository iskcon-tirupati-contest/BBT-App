# Staging server setup (same Lightsail box as production, fully separate)

| | Production | Staging |
|---|---|---|
| URL | api.brihatmridangavidyalaya.com | staging-api.brihatmridangavidyalaya.com |
| Folder | (existing) | /home/ubuntu/bbt-staging |
| Port | 4000 | 4100 |
| Database | existing | `bbt_staging` |
| pm2 name | bbt-api | bbt-api-staging |
| Photos | existing PHOTO_DIR | /home/ubuntu/bbt-staging-photos |
| Razorpay | live (later) | **test keys only** |

## One-time steps
1. **DNS (owner)**: add an `A` record `staging-api.brihatmridangavidyalaya.com` → the server IP.
2. **Database**: `sudo -u postgres createdb -O postgres bbt_staging` (same `bbt_app_user` role; grants come from the migrations).
3. **Code**: copy the repo `backend/` to `/home/ubuntu/bbt-staging/backend` (rsync, excluding `node_modules` and `.env`), then
   `npm ci && npm run build`.
4. **Env**: create `/home/ubuntu/bbt-staging/backend/.env` from `deploy/staging/env.staging.example` (real values, `BBT_ENV=staging`, port 4100). `mkdir -p /home/ubuntu/bbt-staging-photos`.
5. **Migrate + first admin**: `cd /home/ubuntu/bbt-staging/backend && node --env-file=.env dist/migrate.js && node --env-file=.env dist/bootstrap-admin.js`.
6. **Run**: `pm2 start /home/ubuntu/bbt-staging/deploy/staging/ecosystem.staging.cjs && pm2 save` (copy `deploy/` alongside, or point at the repo copy).
7. **nginx + HTTPS**: install `nginx-staging-api.conf`, `sudo nginx -t && sudo systemctl reload nginx`, then `sudo certbot --nginx -d staging-api.brihatmridangavidyalaya.com`.
8. **Check**: `curl https://staging-api.brihatmridangavidyalaya.com/health` → `"environment":"staging"` and the latest migration.
9. **Seed test data**: `API_URL=https://staging-api.brihatmridangavidyalaya.com ADMIN_USER=staging_admin ADMIN_PASS=... SEED_PASSWORD=... node scripts/seed-staging.mjs`
   (refuses production and non-empty databases). Share the test usernames + SEED_PASSWORD with testers privately.
10. **Backups/health** (optional on staging): `scripts/healthcheck.sh` with `HEALTH_URL=http://127.0.0.1:4100/health`.

## Every staging deploy
rsync `backend/` (no `.env`, no `node_modules`) → `npm ci && npm run build && node --env-file=.env dist/migrate.js && pm2 restart bbt-api-staging` → curl /health.

## Reset staging (start testing again from clean data)
`pm2 stop bbt-api-staging && dropdb bbt_staging && createdb bbt_staging` → steps 5, 6 (restart), 9. Photos folder can be emptied.
