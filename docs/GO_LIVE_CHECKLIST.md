# BBT Tirupati: go-live checklist

Work through this list in order on launch day. Each line says who does it: **U** (you), **C** (Cursor on the server or phone) or **A** (admin in the app).

## 1. Server (C)
- [ ] Deploy the backend from `main`, run `npm run migrate` (applies 008), then `pm2 restart`. Afterwards `GET /health` should show `"migration":"008_mixed_returns_receipts"`.
- [ ] Set `NODE_ENV=production` in the server env.
- [ ] Rotate secrets: a new admin password, new staff passwords (or force reset), and a new DB password if it was ever shared. The Razorpay key secret and webhook secret stay out of git.
- [ ] Razorpay:
  - **If live is approved (U confirms KYC and the QR Codes API for live):** set the `rzp_live_…` key, secret and webhook secret, and register the webhook URL `https://api.brihatmridangavidyalaya.com/webhooks/razorpay` for the event `qr_code.credited` in the live dashboard. `/health` should show `"razorpay":"live"`.
  - **If live is not ready:** leave the test keys but don't set `RAZORPAY_ALLOW_TEST`. The server then switches Razorpay off (`"razorpay":"off"`) and UPI uses the stall's fixed QR. That's safe for real customers.
- [ ] Backups:
  - Run `backend/scripts/backup.sh` once by hand and check that a `/var/backups/bbt/bbt-*.dump` file appears.
  - Add a cron line: `15 2 * * * /…/backend/scripts/backup.sh >> /var/log/bbt-backup.log 2>&1`.
  - Prove a restore works with `ADMIN_URL=postgresql://postgres@localhost/postgres backend/scripts/restore-check.sh`. It must print `OK`.
  - Copy backups off the server weekly (download, or `aws s3 cp` if a bucket exists).
- [ ] Monitor: add the cron line `*/5 * * * * /…/backend/scripts/healthcheck.sh >> /var/log/bbt-health.log 2>&1`. Set `ALERT_WEBHOOK_URL` if you have a Slack, Discord or Google Chat webhook; otherwise check the log.

## 2. Data (A)
- [ ] Stalls and godowns exist and are active, with correct names.
- [ ] Every book that will be sold has a price, i.e. Reports → Unpriced stall stock shows none.
- [ ] Opening stock is received at the godown and dispatched and received at the stalls. Stall stock on the phone matches the shelves (do a count if unsure).
- [ ] Staff are created (bulk import) and assigned to stalls, with roles seller / stall_manager / godown_manager.
- [ ] Each stall has its fixed UPI QR added under Payment QR codes, purpose books. This is the fallback when Razorpay is off or the phone is offline.
- [ ] Barcodes are linked for the top 50 sellers (Godown → Barcodes → scan to link). Other books can be sold by typing the name.
- [ ] Incentive rule and rates are set.

## 3. Phones (C / U)
- [ ] Install APK 2.1.0 (versionCode 14) on every stall phone. Turn on automatic date and time.
- [ ] Each seller logs in once while online, so the app saves stall data for offline use.
- [ ] Do a test sale and void it on each phone. Do one scan test.

## 4. Day 1 routine (stall manager)
- **Morning:** open the shift (admin schedules it, the stall manager opens it, and members are added).
- **During the day:** sell. Keep an eye on the yellow "waiting to sync" banner on any phone.
- **Evening:** make sure every phone shows nothing waiting to sync, then count cash and check the UPI app, then close the shift. Admin approves incentives later.

## 5. Rollback
- The app keeps working with the previous server only if migration 008 isn't applied. Don't roll back the database after real sales; fix forward instead.
- If the server is down, sellers keep selling offline (cash and stall QR). Sales sync when the server is back.
