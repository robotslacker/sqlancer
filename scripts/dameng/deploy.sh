#!/usr/bin/env bash
# Build SQLancer locally and push what a run needs to the remote host: the sqlancer jar (~4 MB, content-addressed so
# running jobs keep their own jar), the DM JDBC driver, the remote helper scripts and the DM connection settings.
# Usage: deploy.sh [--no-build]
. "$(dirname "$0")/common.sh"

if [ "${1:-}" != "--no-build" ]; then
    log "building (mvn package -DskipTests)"
    (cd "$REPO_ROOT" && mvn -q -B package -DskipTests -Dspotbugs.skip=true -Dpmd.skip=true -Dcheckstyle.skip=true \
        -Dformatter.skip=true)
fi
JAR="$(ls "$REPO_ROOT"/target/sqlancer-*.jar | head -n 1)"
[ -f "$JAR" ] || { log "no jar in target/"; exit 1; }
HASH="$(shasum -a 256 "$JAR" | cut -c1-12)"
REMOTE_JAR="sqlancer-$HASH.jar"
: "${DM_JDBC_JAR:?set DM_JDBC_JAR in remote.env}"
DM_JDBC_JAR="${DM_JDBC_JAR/#\~/$HOME}"
[ -f "$DM_JDBC_JAR" ] || { log "DM JDBC driver not found: $DM_JDBC_JAR"; exit 1; }

STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT
mkdir -p "$STAGE/app/driver" "$STAGE/bin" "$STAGE/conf" "$STAGE/runs"
cp "$JAR" "$STAGE/app/$REMOTE_JAR"
cp "$DM_JDBC_JAR" "$STAGE/app/driver/"
cp "$HERE"/remote/*.sh "$STAGE/bin/"
umask 077
{
    printf 'JAVA=%q\n' "$REMOTE_JAVA"
    printf 'DM_HOST=%q\nDM_PORT=%q\n' "${DM_HOST:-127.0.0.1}" "${DM_PORT:-5236}"
    printf 'DM_USER=%q\nDM_PASSWORD=%q\n' "${DM_USER:?}" "${DM_PASSWORD:?}"
    printf 'DM_URL=%q\n' "${DM_URL:-}"
    printf 'JAVA_OPTS=%q\n' "${REMOTE_JAVA_OPTS:--Xmx2g}"
} > "$STAGE/conf/dm.env"

log "pushing $REMOTE_JAR and $(basename "$DM_JDBC_JAR") to $REMOTE:$REMOTE_DIR"
rsh_retry "mkdir -p $(shq "$REMOTE_DIR")"
rsync_retry "$STAGE/" "$REMOTE:$REMOTE_DIR/"
rsh_retry "cd $(shq "$REMOTE_DIR") && chmod 600 conf/dm.env && chmod +x bin/*.sh && ln -sfn $REMOTE_JAR app/current.jar"
log "deployed $REMOTE_JAR"
