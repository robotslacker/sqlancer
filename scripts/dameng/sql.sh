#!/usr/bin/env bash
# Run SQL on the remote DM with disql as the admin user (DM_ADMIN_USER), e.g. for setup and for checking a bug
# reproducer by hand. Reads SQL from FILE or stdin; EXIT is appended and disql is killed after SQL_TIMEOUT seconds.
# Usage: sql.sh [FILE]      echo 'SELECT 1 FROM DUAL;' | sql.sh
. "$(dirname "$0")/common.sh"
: "${DM_HOME:?set DM_HOME in remote.env}" "${DM_ADMIN_USER:?}" "${DM_ADMIN_PASSWORD:?}"
SQL_TIMEOUT="${SQL_TIMEOUT:-300}"
SQL="$(cat "${1:-/dev/stdin}")"
TMP="/tmp/sqlancer-sql.$$.sql"
# the SQL and the login go through stdin, so neither shows up in the remote process list
{
    # run every statement and report its error, instead of stopping at the first one (SQL_STOP_ON_ERROR=1 to stop)
    [ "${SQL_STOP_ON_ERROR:-0}" = 1 ] || printf 'WHENEVER SQLERROR CONTINUE;\n'
    printf '%s\n' "$SQL"
    printf '\nEXIT\n'
} | rsh_retry "cat > $TMP && cd $(shq "$DM_HOME/bin") && timeout $SQL_TIMEOUT ./disql -S \
$(shq "$DM_ADMIN_USER/$DM_ADMIN_PASSWORD@${DM_HOST:-127.0.0.1}:${DM_PORT:-5236}") \\\`$TMP; rc=\$?; rm -f $TMP; exit \$rc"
