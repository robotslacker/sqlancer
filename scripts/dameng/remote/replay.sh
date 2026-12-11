#!/usr/bin/env bash
# Runs on the REMOTE host. Usage: replay.sh RUN_ID DATABASE [q]
# Replays a bug log (runs/RUN_ID/logs/dameng/DATABASE.log) through JDBC (Replay.java), as SQLancer ran it: its
# statements in a fresh schema REPLAY_<DATABASE>, then each query the oracle compared, with its row count. With "q",
# only the queries are run again. Unlike repro.sh (disql), strings reach DM exactly as SQLancer sent them.
set -uo pipefail
BASE="$(cd "$(dirname "$0")/.." && pwd)"
. "$BASE/conf/dm.env"
LOG="$BASE/runs/${1:?RUN_ID}/logs/dameng/${2:?DATABASE}.log"
[ -f "$LOG" ] || { echo "no such log: $LOG" >&2; exit 1; }
SCHEMA="REPLAY_$(echo "$2" | tr a-z A-Z)"
URL="${DM_URL:-jdbc:dm://$DM_HOST:$DM_PORT}"
DRIVER="$(ls "$BASE"/app/driver/*.jar | head -n 1)"
exec timeout 900 "${JAVA:-java}" -cp "$DRIVER" "$BASE/bin/Replay.java" "$URL" "$DM_USER" "$DM_PASSWORD" "$SCHEMA" "$LOG" \
    "${3:-}"
