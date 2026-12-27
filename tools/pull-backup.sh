#!/usr/bin/env bash
# Daily copy of the BBT server's backups to this computer. Run by the systemd user timer bbt-backup.timer.
#   - every nightly database dump, staff documents, attendance photos and book covers
#   - never deletes here, so files removed on the server (or a wiped server) are still kept
set -euo pipefail
KEY="${BBT_KEY:-/home/radha/Documents/BBT-App.pem}"
HOST="${BBT_HOST:-ubuntu@13.205.45.65}"
DEST="${BBT_BACKUP_DEST:-/home/radha/bbt-backups}"
umask 077
trap 'echo "[pull-backup] FAILED at line $LINENO"; notify-send -u critical "BBT backup failed" "Today'"'"'s copy did not reach this computer" 2>/dev/null || true' ERR

mkdir -p "$DEST"
get() {
  rsync -rt --ignore-missing-args --timeout=60 \
    -e "ssh -F /dev/null -i $KEY -o IdentitiesOnly=yes -o IdentityAgent=none -o BatchMode=yes -o ConnectTimeout=20" "$HOST:$1/" "$DEST/$2/"
}
get /var/backups/bbt db
get /home/ubuntu/bbt-documents documents
get /home/ubuntu/bbt-photos photos
get /home/ubuntu/bbt-covers covers

NEWEST="$(find "$DEST/db" -name 'bbt-*.dump' -mmin -2160 | sort | tail -n 1)" # made in the last 36 hours
[[ -n "$NEWEST" ]]
[[ "$(head -c 5 "$NEWEST")" == "PGDMP" ]]
echo "[pull-backup] ok $(date -Is) newest $(basename "$NEWEST"), $(find "$DEST" -type f | wc -l) files, $(du -sh "$DEST" | cut -f1)"
