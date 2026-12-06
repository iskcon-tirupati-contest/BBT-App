#!/usr/bin/env bash
# Proves a backup can be restored: loads the newest (or given) dump into a scratch database, counts key rows,
# checks the stock ledger invariant, then drops the scratch database. Never touches the live database.
#   usage: scripts/restore-check.sh [path/to/bbt-*.dump]
# env: ADMIN_URL (a postgres URL allowed to CREATE/DROP DATABASE, e.g. postgresql://postgres@localhost/postgres),
#      BACKUP_DIR (default /var/backups/bbt)
set -euo pipefail
: "${ADMIN_URL:?ADMIN_URL required (superuser connection to the postgres database)}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/bbt}"
FILE="${1:-$(ls -1t "$BACKUP_DIR"/bbt-*.dump | head -n1)}"
SCRATCH="bbt_restore_check_$(date +%s)"
BASE="${ADMIN_URL%/*}"

cleanup() { psql "$ADMIN_URL" -q -c "DROP DATABASE IF EXISTS $SCRATCH" >/dev/null 2>&1 || true; }
trap cleanup EXIT

echo "[restore-check] restoring $FILE into $SCRATCH"
psql "$ADMIN_URL" -q -v ON_ERROR_STOP=1 -c "CREATE DATABASE $SCRATCH"
pg_restore --no-owner --no-privileges --dbname="$BASE/$SCRATCH" "$FILE"

psql "$BASE/$SCRATCH" -v ON_ERROR_STOP=1 -At -c "
  SELECT 'sales='||count(*) FROM sales UNION ALL
  SELECT 'books='||count(*) FROM books UNION ALL
  SELECT 'staff='||count(*) FROM staff UNION ALL
  SELECT 'stock_units='||COALESCE(sum(quantity),0) FROM stock UNION ALL
  SELECT 'last_sale='||COALESCE(max(created_at)::text,'none') FROM sales"

BAD=$(psql "$BASE/$SCRATCH" -v ON_ERROR_STOP=1 -At -c "
  SELECT count(*) FROM (SELECT s.location_id, s.book_id, s.quantity, COALESCE(SUM(m.delta),0) AS ledger
    FROM stock s LEFT JOIN inventory_movements m USING(location_id, book_id) GROUP BY 1,2,3) x WHERE quantity<>ledger")
if [[ "$BAD" != "0" ]]; then echo "[restore-check] FAILED: $BAD stock rows disagree with the ledger"; exit 1; fi
echo "[restore-check] OK: backup restores and the stock ledger balances"
