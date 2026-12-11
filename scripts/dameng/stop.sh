#!/usr/bin/env bash
# Stop a remote run. Usage: stop.sh RUN_ID
. "$(dirname "$0")/common.sh"
rsh_retry "$(shq "$REMOTE_DIR")/bin/stop.sh $(shq "${1:?RUN_ID}")"
