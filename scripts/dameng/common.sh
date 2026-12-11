#!/usr/bin/env bash
# Shared helpers: config loading, ssh/rsync wrappers that survive a flaky, slow link. Bash 3.2 compatible (macOS).
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$HERE/../.." && pwd)"
ENV_FILE="${DAMENG_REMOTE_ENV:-$HERE/remote.env}"

if [ ! -f "$ENV_FILE" ]; then
    echo "missing $ENV_FILE (copy remote.env.example and fill it in)" >&2
    exit 2
fi
# shellcheck disable=SC1090
. "$ENV_FILE"

: "${SSH_HOST:?}" "${SSH_USER:?}" "${REMOTE_DIR:?}"
SSH_PORT="${SSH_PORT:-22}"
REMOTE_JAVA="${REMOTE_JAVA:-java}"
LOCAL_REPORT_DIR="${LOCAL_REPORT_DIR:-$REPO_ROOT/reports/dameng}"
RETRY_MAX="${RETRY_MAX:-8}"
RETRY_BACKOFF_MAX="${RETRY_BACKOFF_MAX:-300}"
RSYNC_TIMEOUT="${RSYNC_TIMEOUT:-180}"

mkdir -p "$HOME/.ssh/cm"
SSH_OPTS=(-p "$SSH_PORT"
    -o ConnectTimeout=30
    -o ServerAliveInterval=15 -o ServerAliveCountMax=8
    -o ControlMaster=auto -o "ControlPath=$HOME/.ssh/cm/%r@%h:%p" -o ControlPersist=30m
    -o BatchMode=yes)
if [ -n "${SSH_KEY:-}" ]; then
    SSH_OPTS+=(-i "${SSH_KEY/#\~/$HOME}")
fi
REMOTE="$SSH_USER@$SSH_HOST"

log() { printf '[%s] %s\n' "$(date '+%F %T')" "$*" >&2; }

# retry CODES CMD...: run CMD until it succeeds, with exponential backoff, but only while it fails with one of the
# space-separated exit CODES (network failures); any other failure is returned at once, since repeating it cannot
# help. Fails after RETRY_MAX attempts.
retry() {
    local codes=" $1 " attempt=1 delay=5 rc
    shift
    while true; do
        set +e
        "$@"
        rc=$?
        set -e
        [ $rc -eq 0 ] && return 0
        case "$codes" in
        *" $rc "*) ;;
        *) return $rc ;;
        esac
        if [ $attempt -ge "$RETRY_MAX" ]; then
            log "giving up after $attempt attempts (exit $rc): $*"
            return $rc
        fi
        log "attempt $attempt failed (exit $rc), retrying in ${delay}s"
        sleep "$delay"
        attempt=$((attempt + 1))
        delay=$((delay * 2))
        [ $delay -gt "$RETRY_BACKOFF_MAX" ] && delay=$RETRY_BACKOFF_MAX
    done
}

# ssh exits 255 on connection errors; rsync uses 10/12 (socket, stream), 30/35 (timeouts) and 255 (from ssh).
SSH_RETRY_CODES="255"
RSYNC_RETRY_CODES="10 12 30 35 255"

# rsh 'command': run a command on the remote host once (no retry).
rsh() { ssh "${SSH_OPTS[@]}" "$REMOTE" "$@"; }

# rsh_retry 'command': only for idempotent commands.
rsh_retry() { retry "$SSH_RETRY_CODES" ssh "${SSH_OPTS[@]}" "$REMOTE" "$@"; }

# rsync_retry SRC... DEST: resumable copy; partial files are kept and continued on the next attempt.
rsync_retry() {
    retry "$RSYNC_RETRY_CODES" rsync -rtz --partial --timeout="$RSYNC_TIMEOUT" -e "ssh ${SSH_OPTS[*]}" "$@"
}

# Quote one argument for a remote shell.
shq() { printf "'%s'" "$(printf '%s' "$1" | sed "s/'/'\\\\''/g")"; }
