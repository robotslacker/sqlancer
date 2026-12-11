#!/usr/bin/env bash
# Start a SQLancer run on the remote host, detached; returns at once. Connection options are added on the remote side.
# Usage: run.sh [--id RUN_ID] SQLANCER_ARGS... [dameng DAMENG_ARGS...]
# e.g.   run.sh --num-threads 4 --timeout-seconds 3600 dameng --oracle NOREC
. "$(dirname "$0")/common.sh"

RUN_ID=""
if [ "${1:-}" = "--id" ]; then
    RUN_ID="$2"; shift 2
fi
[ -n "$RUN_ID" ] || RUN_ID="$(date +%Y%m%d-%H%M%S)-$(LC_ALL=C tr -dc a-z0-9 < /dev/urandom | head -c 4)"
case "$RUN_ID" in *[!A-Za-z0-9._-]*) log "bad run id: $RUN_ID"; exit 2 ;; esac

ARGS=""
for a in "$@"; do ARGS="$ARGS $(shq "$a")"; done
# launch.sh is idempotent per RUN_ID, so retrying after a dropped connection cannot start the run twice
rsh_retry "$(shq "$REMOTE_DIR")/bin/launch.sh $RUN_ID $ARGS"
echo "$RUN_ID"
