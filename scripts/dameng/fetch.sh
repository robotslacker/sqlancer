#!/usr/bin/env bash
# Pull results back: the run summary, each run's metadata and stdout tail, and the bug logs SQLancer wrote. Skips the
# large per-statement *-cur.log files and the full stdout.log. Resumable; retried with backoff.
# Usage: fetch.sh [RUN_ID ...]   (default: all runs)
. "$(dirname "$0")/common.sh"
mkdir -p "$LOCAL_REPORT_DIR/runs"

ARGS=""
for a in "$@"; do ARGS="$ARGS $(shq "$a")"; done
SUMMARY="$(rsh_retry "$(shq "$REMOTE_DIR")/bin/summary.sh $ARGS")"
printf '%s\n' "$SUMMARY" > "$LOCAL_REPORT_DIR/summary.txt"

FILTER=(--exclude='*-cur.log' --exclude='stdout.log' --exclude='run-inner.sh' --max-size=200m)
if [ $# -eq 0 ]; then
    rsync_retry "${FILTER[@]}" "$REMOTE:$REMOTE_DIR/runs/" "$LOCAL_REPORT_DIR/runs/"
else
    for r in "$@"; do
        mkdir -p "$LOCAL_REPORT_DIR/runs/$r"
        rsync_retry "${FILTER[@]}" "$REMOTE:$REMOTE_DIR/runs/$r/" "$LOCAL_REPORT_DIR/runs/$r/"
    done
fi
log "fetched into $LOCAL_REPORT_DIR"
