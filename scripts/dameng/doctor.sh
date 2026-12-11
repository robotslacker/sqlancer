#!/usr/bin/env bash
# Check the remote side: ssh, rsync, Java version, deployed jar and driver, and that the DM port answers.
. "$(dirname "$0")/common.sh"
log "ssh to $REMOTE ..."
rsh_retry "set -u
echo \"host: \$(hostname)  disk free: \$(df -h $(shq "$(dirname "$REMOTE_DIR")") 2>/dev/null | tail -n1 | awk '{print \$4}')\"
command -v rsync >/dev/null && echo 'rsync: ok' || echo 'rsync: MISSING (needed by deploy/fetch)'
$(shq "$REMOTE_JAVA") -version 2>&1 | head -n1 | sed 's/^/java: /'
ls -l $(shq "$REMOTE_DIR")/app/current.jar 2>/dev/null | sed 's/^/jar: /' || echo 'jar: not deployed'
ls $(shq "$REMOTE_DIR")/app/driver/ 2>/dev/null | sed 's/^/driver: /' || echo 'driver: not deployed'
(exec 3<>/dev/tcp/${DM_HOST:-127.0.0.1}/${DM_PORT:-5236}) 2>/dev/null && echo 'DM port: open' || echo 'DM port: CLOSED'"
