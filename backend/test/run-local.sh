#!/usr/bin/env bash
# Spins up a throwaway PostgreSQL cluster, migrates it, starts the API against it,
# runs the node:test suite, then tears everything down. Never touches production.
#   usage: cd backend && npm install && npm test
#          test/run-local.sh test/a.test.mjs test/b.test.mjs   (only these files)
#          Parts may run side by side: build once, then SKIP_BUILD=1 and different PG_PORT, API_PORT, RZP_PORT, SMS_PORT and FCM_PORT.
#          zz-golive-reset needs a file that makes sales (sales.test.mjs) in the same part.
#   env:   PG_BIN (default /usr/lib/postgresql/14/bin), PG_PORT (55432), API_PORT (4199)
set -euo pipefail
cd "$(dirname "$0")/.."

PG_BIN="${PG_BIN:-/usr/lib/postgresql/14/bin}"
PG_PORT="${PG_PORT:-55432}"
API_PORT="${API_PORT:-4199}"
WORK="$(mktemp -d -t bbt-test-XXXXXX)"
API_PID=""

cleanup() {
  [[ -n "$API_PID" ]] && kill "$API_PID" 2>/dev/null || true
  "$PG_BIN/pg_ctl" -D "$WORK/pg" -m immediate stop >/dev/null 2>&1 || true
  rm -rf "$WORK"
}
trap cleanup EXIT

[[ -n "${SKIP_BUILD:-}" ]] || npm run build --silent

"$PG_BIN/initdb" -D "$WORK/pg" -U postgres --auth=trust >/dev/null
"$PG_BIN/pg_ctl" -D "$WORK/pg" -o "-p $PG_PORT -k $WORK -c listen_addresses=127.0.0.1" -l "$WORK/pg.log" -w start >/dev/null

PSQL=(psql -h 127.0.0.1 -p "$PG_PORT" -U postgres -v ON_ERROR_STOP=1 -q)
"${PSQL[@]}" -c "CREATE ROLE bbt_app_user LOGIN" -c "CREATE DATABASE bbt_test"

export DATABASE_URL="postgresql://postgres@127.0.0.1:$PG_PORT/bbt_test"
export BBT_ADMIN_USERNAME="test_admin"
export BBT_ADMIN_PASSWORD="TestAdminPass123!"
node dist/migrate.js
node dist/bootstrap-admin.js >/dev/null

# Fake Razorpay (served by test/checkout.test.mjs on RZP_PORT) so payments are tested without the internet.
export RZP_PORT="${RZP_PORT:-4299}" RAZORPAY_WEBHOOK_SECRET="whsec_test_only"
# Fake Exotel WhatsApp (served by test/staff-profile.test.mjs).
export SMS_PORT="${SMS_PORT:-4298}"
# Fake Firebase (served by test/notifications.test.mjs), with a throwaway key.
export FCM_PORT="${FCM_PORT:-4297}"
node -e 'const k=require("crypto").generateKeyPairSync("rsa",{modulusLength:2048}).privateKey.export({type:"pkcs8",format:"pem"});console.log(JSON.stringify({project_id:"bbt-test",client_email:"test@bbt-test",private_key:k,token_uri:`http://127.0.0.1:${process.env.FCM_PORT}/token`}))' >"$WORK/fcm.json"
# EMI floor is ₹3,000 in production; tests use ₹100 so a single SSR line qualifies.
RAZORPAY_KEY_ID="rzp_test_fake" RAZORPAY_KEY_SECRET="fake_secret" RAZORPAY_API_URL="http://127.0.0.1:$RZP_PORT" \
EXOTEL_API_BASE_URL="http://127.0.0.1:$SMS_PORT" EXOTEL_ACCOUNT_SID="acc" EXOTEL_API_KEY="key" EXOTEL_API_TOKEN="fake_token" \
EXOTEL_WA_FROM="+910000000000" EXOTEL_OTP_TEMPLATE="bbt_login_code" EXOTEL_STAFF_NEW_TEMPLATE="bbt_staff_new" EXOTEL_STAFF_OK_TEMPLATE="bbt_staff_approved" \
EMI_MIN_PAISE=10000 EMI_ENABLED="${EMI_ENABLED:-true}" ATTENDANCE_SWEEP=off FCM_KEY_FILE="$WORK/fcm.json" FCM_URL="http://127.0.0.1:$FCM_PORT" PUSH_DELAY_S=0 PHOTO_DIR="$WORK/photos" BBT_TEST=1 \
PORT="$API_PORT" node dist/main.js >"$WORK/api.log" 2>&1 &
API_PID=$!
for _ in $(seq 1 50); do
  curl -sf "http://127.0.0.1:$API_PORT/health" >/dev/null 2>&1 && break
  sleep 0.2
done

export API_URL="http://127.0.0.1:$API_PORT"
[[ $# -gt 0 ]] || set -- test/*.test.mjs
if ! node --test --test-concurrency=1 "$@"; then
  echo "---- API log (tail) ----"; tail -n 60 "$WORK/api.log"
  exit 1
fi
# Notification problems never fail a request, so they are caught here. (Two are made on purpose by notifications.test.mjs.)
if grep '\[notify\]' "$WORK/api.log" | grep -vE 'Firebase refused a message: (UNAVAILABLE|UNREGISTERED)|relation "notifications" does not exist|not sent: fetch failed'; then
  echo "A notification failed (see above)"; exit 1
fi
