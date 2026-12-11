#!/usr/bin/env bash
# Runs on the REMOTE host. Usage: summary.sh [RUN_ID ...]   (default: all runs)
# Prints one block per run, small enough to fetch over a slow link, and writes stdout.tail next to each run.
set -uo pipefail
BASE="$(cd "$(dirname "$0")/.." && pwd)"
cd "$BASE/runs" 2>/dev/null || exit 0
RUNS=("$@")
[ ${#RUNS[@]} -gt 0 ] || RUNS=($(ls -1 2>/dev/null))
for r in "${RUNS[@]}"; do
    [ -d "$r" ] || continue
    state=UNKNOWN
    if [ -f "$r/exit_code" ]; then
        state="DONE(exit=$(cat "$r/exit_code"))"
    elif [ -f "$r/pid" ] && kill -0 "$(cat "$r/pid")" 2>/dev/null; then
        state=RUNNING
    elif [ -f "$r/pid" ]; then
        state=DEAD
    fi
    bugs=$(find "$r/logs" -name '*.log' ! -name '*-cur.log' 2>/dev/null | wc -l | tr -d ' ')
    [ -f "$r/stdout.log" ] && tail -n 200 "$r/stdout.log" > "$r/stdout.tail"
    progress=$(grep -E 'Executed [0-9]+ queries' "$r/stdout.log" 2>/dev/null | tail -n 1)
    echo "run=$r state=$state bug_logs=$bugs started=$(cat "$r/started_at" 2>/dev/null) finished=$(cat "$r/finished_at" 2>/dev/null)"
    echo "  cmd: $(cat "$r/cmd.txt" 2>/dev/null)"
    echo "  progress: ${progress:-n/a}"
    echo "  disk: $(du -sh "$r" 2>/dev/null | cut -f1)"
done
