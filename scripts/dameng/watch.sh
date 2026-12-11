#!/usr/bin/env bash
# Poll the remote host forever: fetch results and rebuild REPORT.md every INTERVAL minutes. A failed fetch (network
# down) is logged and retried at the next tick; the loop itself never exits on a network error.
# Usage: watch.sh [INTERVAL_MINUTES=15]      (run it under nohup/tmux, or from Claude Code's /loop)
. "$(dirname "$0")/common.sh"
INTERVAL="${1:-15}"
LAST_BUGS=-1
while true; do
    if "$HERE/fetch.sh"; then
        python3 "$HERE/report.py" "$LOCAL_REPORT_DIR" > /dev/null
        BUGS=$(find "$LOCAL_REPORT_DIR/runs" -path '*/logs/*' -name '*.log' ! -name '*-cur.log' | wc -l | tr -d ' ')
        if [ "$BUGS" != "$LAST_BUGS" ]; then
            log "bug logs: $BUGS (report: $LOCAL_REPORT_DIR/REPORT.md)"
            LAST_BUGS=$BUGS
        fi
    else
        log "fetch failed; will retry in ${INTERVAL}m"
    fi
    sleep $((INTERVAL * 60))
done
