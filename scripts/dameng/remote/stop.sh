#!/usr/bin/env bash
# Runs on the REMOTE host. Usage: stop.sh RUN_ID
set -uo pipefail
BASE="$(cd "$(dirname "$0")/.." && pwd)"
R="$BASE/runs/$1"
[ -f "$R/pid" ] || { echo "no such run: $1"; exit 1; }
PID=$(cat "$R/pid")
# setsid made the launcher a process-group leader: stop the whole group (bash + java)
kill -TERM -- "-$PID" 2>/dev/null || kill -TERM "$PID" 2>/dev/null
for _ in $(seq 1 30); do kill -0 "$PID" 2>/dev/null || break; sleep 1; done
kill -KILL -- "-$PID" 2>/dev/null
[ -f "$R/exit_code" ] || { echo stopped > "$R/exit_code"; date '+%F %T' > "$R/finished_at"; }
echo "stopped $1"
