#!/usr/bin/env bash
# Runs on the REMOTE host. Usage: repro.sh RUN_ID DATABASE [--show]
# Replays a bug log (runs/RUN_ID/logs/dameng/DATABASE.log) in disql: its statements in a fresh schema REPRO_<DATABASE>,
# then each query the oracle compared, as SELECT COUNT(*) FROM (query), so that mismatching counts show directly.
# --show prints the generated script instead of running it.
set -uo pipefail
BASE="$(cd "$(dirname "$0")/.." && pwd)"
. "$BASE/conf/dm.env"
DM_HOME="${DM_HOME:-/home/dmdba/dmdbms}"
LOG="$BASE/runs/${1:?RUN_ID}/logs/dameng/${2:?DATABASE}.log"
[ -f "$LOG" ] || { echo "no such log: $LOG" >&2; exit 1; }
SCHEMA="REPRO_$(echo "$2" | tr a-z A-Z)"
OLD_SCHEMA="$(echo "$2" | tr a-z A-Z)"
SQL="/tmp/repro-$1-$2.sql"
{
    echo "WHENEVER SQLERROR CONTINUE;"
    echo "DROP SCHEMA $SCHEMA CASCADE;"
    echo "CREATE SCHEMA $SCHEMA;"
    echo "/"
    echo "SET SCHEMA $SCHEMA;"
    # the statements: non-comment lines after the header, minus SQLancer's "-- 12ms;" suffix and its own schema setup
    sed -n '/^-- DM schema/,/^-- On the database/p' "$LOG" | grep -v '^--' \
        | grep -v -E "^(CREATE SCHEMA|SET SCHEMA) " | sed -E 's/ -- [0-9]+ms;$//'
    # the oracle's queries ("-- SELECT ...;" or "-- optimized: SELECT ...;"); they may hold literal \n escapes
    sed -n '/^-- On the database/,$p' "$LOG" | sed 1d | grep -E '^-- (optimized: |unoptimized: )?SELECT' \
        | sed -E 's/^-- (optimized: |unoptimized: )?//; s/\\n.*$//; s/;$//' | sort -u \
        | while read -r q; do echo "SELECT COUNT(*) FROM ($q);"; done
    echo "EXIT"
} > "$SQL"
if [ "${3:-}" = "--show" ]; then cat "$SQL"; exit 0; fi
cd "$DM_HOME/bin" && timeout 600 ./disql -S "$DM_USER/$DM_PASSWORD@$DM_HOST:$DM_PORT" \`"$SQL" 2>&1 \
    | grep -v -E '^$|^used time|^affected rows|^executed successfully|^SQL>'
