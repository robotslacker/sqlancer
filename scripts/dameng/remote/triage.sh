#!/usr/bin/env bash
# Runs on the REMOTE host. Usage: triage.sh RUN_ID [EXAMPLES=1]
# Groups a run's bug logs by DM's error message (the last "Caused by"), or by the assertion for oracle mismatches,
# and prints counts with example statements: small output, for a slow link. Also lists the DM server crashes
# (dmhalt_*.dump in $DM_HOME/log) during the run, with the query that crashed it.
set -uo pipefail
BASE="$(cd "$(dirname "$0")/.." && pwd)"
DIR="$BASE/runs/${1:?RUN_ID}/logs"
EX="${2:-1}"
find "$DIR" -name '*.log' ! -name '*-cur.log' 2>/dev/null | while read -r f; do
    # the last "Caused by" holds DM's message; "Error in line 1:" style messages continue on the next line
    cause=$(grep -A1 'Caused by' "$f" | tail -n 2 | sed -e 's/^-*Caused by: //' -e 's/^[a-zA-Z0-9_.]*Exception: //' \
        -e 's/^--//' | awk 'NR == 1 { c = $0 } NR == 2 && c ~ /:$/ { c = c " " $0 } END { print c }')
    first=$(head -n 1 "$f" | sed -e 's/^-*java.lang.AssertionError: //' | cut -c1-160)
    if [ -z "$cause" ]; then
        key="ORACLE: $(echo "$first" | sed -E 's/[0-9]+/N/g' | cut -c1-80)"
    else
        key="$(echo "$cause" | sed -E "s/\[[A-Za-z0-9_]+\]/[X]/g; s/'[^']*'/'?'/g; s/[0-9]+/N/g")"
    fi
    printf '%s\t%s\t%s\n' "$key" "$(basename "$f")" "$first"
done | sort | awk -F'\t' -v ex="$EX" '
    { if ($1 != k) { if (k != "") flush(); k = $1; n = 0; s = "" }
      n++; if (n <= ex) s = s "      " $2 ": " $3 "\n" }
    function flush() { printf "%4d  %s\n%s", n, k, s }
    END { if (k != "") flush() }' | sort -t' ' -k1,1 -rn -s

# server crashes: halt dumps written since the run started
DM_LOG="${DM_HOME:-/home/dmdba/dmdbms}/log"
STARTED="$BASE/runs/$1/started_at"
if [ -f "$STARTED" ] && [ -d "$DM_LOG" ]; then
    find "$DM_LOG" -maxdepth 1 -name 'dmhalt_*.dump' -newer "$STARTED" 2>/dev/null | sort | while read -r d; do
        echo "CRASH $(basename "$d"): $(grep -m1 -E 'receive signal|FATAL' "$d" | cut -c1-80)"
        echo "      $(grep -m1 -E '^[[:space:]]*sql:' "$d" | sed -E 's/^[[:space:]]*sql: //' | cut -c1-300)"
    done
fi
