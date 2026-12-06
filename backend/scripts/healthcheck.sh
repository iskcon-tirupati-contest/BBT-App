#!/usr/bin/env bash
# Uptime monitor: checks /health every run; alerts once when it goes down and once when it recovers.
#   cron:  */5 * * * *  /path/to/backend/scripts/healthcheck.sh >> /var/log/bbt-health.log 2>&1
# env: HEALTH_URL (default http://127.0.0.1:4000/health), ALERT_WEBHOOK_URL (Slack/Discord/Google Chat style JSON {text}),
#      STATE_FILE (default /tmp/bbt-health.state)
set -uo pipefail
HEALTH_URL="${HEALTH_URL:-http://127.0.0.1:4000/health}"
STATE_FILE="${STATE_FILE:-/tmp/bbt-health.state}"
notify() {
  echo "[health] $(date -Is) $1"
  [[ -n "${ALERT_WEBHOOK_URL:-}" ]] && curl -s -m 10 -H 'content-type: application/json' --data "{\"text\":\"$1\"}" "$ALERT_WEBHOOK_URL" >/dev/null
  return 0
}
BODY="$(curl -s -m 10 "$HEALTH_URL")"; CODE=$?
PREV="$(cat "$STATE_FILE" 2>/dev/null || echo up)"
if [[ $CODE -ne 0 ]] || ! grep -q '"status":"ok"' <<<"$BODY"; then
  [[ "$PREV" == "up" ]] && notify "BBT server DOWN: $HEALTH_URL (curl $CODE) $BODY"
  echo down > "$STATE_FILE"; exit 1
fi
[[ "$PREV" == "down" ]] && notify "BBT server back UP: $BODY"
echo up > "$STATE_FILE"
# Razorpay off (missing keys, or test keys in production): warn once until it changes.
RZP="$(grep -o '"razorpay":"[a-z]*"' <<<"$BODY" | cut -d'"' -f4)"
if [[ "$RZP" != "$(cat "$STATE_FILE.rzp" 2>/dev/null)" ]]; then
  [[ "$RZP" == "off" ]] && notify "BBT warning: Razorpay is OFF (check keys). UPI falls back to the stall QR."
  echo "$RZP" > "$STATE_FILE.rzp"
fi
