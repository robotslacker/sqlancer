#!/usr/bin/env bash
# Show the state of remote runs (small output; safe to call often). Usage: status.sh [RUN_ID ...]
. "$(dirname "$0")/common.sh"
ARGS=""
for a in "$@"; do ARGS="$ARGS $(shq "$a")"; done
rsh_retry "$(shq "$REMOTE_DIR")/bin/summary.sh $ARGS"
