#!/usr/bin/env bash
# Daily PostgreSQL backup for the BBT server, with retention and a quick integrity check.
#   cron (as the deploy user):  15 2 * * *  /path/to/backend/scripts/backup.sh >> /var/log/bbt-backup.log 2>&1
# env: DATABASE_URL (required; read from backend/.env if present), BACKUP_DIR (default /var/backups/bbt),
#      KEEP_DAYS (default 14), ALERT_WEBHOOK_URL (optional: POSTed a JSON {text} on failure).
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ -z "${DATABASE_URL:-}" && -f .env ]]; then set -a; . ./.env; set +a; fi
: "${DATABASE_URL:?DATABASE_URL required}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/bbt}"
KEEP_DAYS="${KEEP_DAYS:-14}"
STAMP="$(date +%Y%m%d-%H%M%S)"
FILE="$BACKUP_DIR/bbt-$STAMP.dump"

alert() {
  echo "[backup] FAILED: $1" >&2
  if [[ -n "${ALERT_WEBHOOK_URL:-}" ]]; then
    curl -s -m 10 -H 'content-type: application/json' --data "{\"text\":\"BBT backup failed: $1\"}" "$ALERT_WEBHOOK_URL" >/dev/null || true
  fi
}
trap 'alert "line $LINENO"' ERR

mkdir -p "$BACKUP_DIR"
chmod 700 "$BACKUP_DIR"
pg_dump --format=custom --no-owner --file="$FILE.part" "$DATABASE_URL"
mv "$FILE.part" "$FILE"
chmod 600 "$FILE"

# The dump must list the core tables, or it is useless.
# Read the list once: "pg_restore | grep -q" fails under pipefail, because grep stops reading at the first match.
LIST="$(pg_restore --list "$FILE")"
for t in sales sale_lines sale_payments stock inventory_movements staff; do
  grep -q "TABLE DATA public $t " <<<"$LIST" || { alert "table $t missing from $FILE"; exit 1; }
done

find "$BACKUP_DIR" -name 'bbt-*.dump' -mtime +"$KEEP_DAYS" -delete
echo "[backup] ok $FILE ($(du -h "$FILE" | cut -f1)), kept last $KEEP_DAYS days"
