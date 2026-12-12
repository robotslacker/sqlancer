#!/usr/bin/env bash
# Put a SQLancer build and everything a run needs on the remote host.
#
# Default (remote build): sync the sources (src, test, pom.xml, configs, .settings; rsync sends only what changed, a few KB per
# edit) and build on the remote host with its Maven, which downloads dependencies over the remote's own network.
# --local-build: build here and push the jar (~4 MB; slow on a slow link).
#
# Either way the jar is stored content-addressed (sqlancer-<sha256>.jar) so that running jobs keep their jar, and
# app/current.jar points at the new one. Also pushed: the remote helper scripts, the DM connection settings, and the
# DM JDBC driver (or copied on the remote host from REMOTE_DM_JDBC_JAR).
# Usage: deploy.sh [--local-build]
. "$(dirname "$0")/common.sh"

MODE=remote
[ "${1:-}" = "--local-build" ] && MODE=local
SKIP_CHECKS="-DskipTests -Dspotbugs.skip=true -Dpmd.skip=true -Dcheckstyle.skip=true -Dformatter.skip=true"

# the driver: either already on the remote host (REMOTE_DM_JDBC_JAR, copied there, nothing sent) or pushed from here
DM_JDBC_JAR="${DM_JDBC_JAR:-}"
DM_JDBC_JAR="${DM_JDBC_JAR/#\~/$HOME}"
if [ -z "${REMOTE_DM_JDBC_JAR:-}" ]; then
    [ -f "$DM_JDBC_JAR" ] || { log "DM JDBC driver not found: '$DM_JDBC_JAR' (set DM_JDBC_JAR or REMOTE_DM_JDBC_JAR)"; exit 1; }
fi

STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT
mkdir -p "$STAGE/app/driver" "$STAGE/bin" "$STAGE/conf" "$STAGE/runs"
cp "$HERE"/remote/*.sh "$HERE"/remote/*.java "$STAGE/bin/"
[ -n "${REMOTE_DM_JDBC_JAR:-}" ] || cp "$DM_JDBC_JAR" "$STAGE/app/driver/"
umask 077
{
    printf 'JAVA=%q\n' "$REMOTE_JAVA"
    printf 'DM_HOST=%q\nDM_PORT=%q\n' "${DM_HOST:-127.0.0.1}" "${DM_PORT:-5236}"
    printf 'DM_USER=%q\nDM_PASSWORD=%q\n' "${DM_USER:?}" "${DM_PASSWORD:?}"
    printf 'DM_URL=%q\n' "${DM_URL:-}"
    printf 'JAVA_OPTS=%q\n' "${REMOTE_JAVA_OPTS:--Xmx6g}"
} > "$STAGE/conf/dm.env"
umask 022

if [ "$MODE" = local ]; then
    log "building locally"
    (cd "$REPO_ROOT" && mvn -q -B package $SKIP_CHECKS)
    JAR="$(ls "$REPO_ROOT"/target/sqlancer-*.jar | head -n 1)"
    HASH="$(shasum -a 256 "$JAR" | cut -c1-12)"
    cp "$JAR" "$STAGE/app/sqlancer-$HASH.jar"
fi

log "pushing scripts and settings to $REMOTE:$REMOTE_DIR"
rsh_retry "mkdir -p $(shq "$REMOTE_DIR/build")"
rsync_retry "$STAGE/" "$REMOTE:$REMOTE_DIR/"
rsh_retry "cd $(shq "$REMOTE_DIR") && chmod 600 conf/dm.env && chmod +x bin/*.sh"
if [ -n "${REMOTE_DM_JDBC_JAR:-}" ]; then
    rsh_retry "rm -f $(shq "$REMOTE_DIR")/app/driver/*.jar && cp $(shq "$REMOTE_DM_JDBC_JAR") $(shq "$REMOTE_DIR")/app/driver/"
fi

if [ "$MODE" = remote ]; then
    log "syncing sources"
    (cd "$REPO_ROOT" && rsync_retry --delete src test pom.xml configs .settings "$REMOTE:$REMOTE_DIR/build/")
    log "building on the remote host"
    # mdep.skip: the run needs only the jar (and the driver), not target/lib
    rsh "cd $(shq "$REMOTE_DIR/build") && mvn -B package $SKIP_CHECKS -Dmdep.skip=true -Daether.connector.requestTimeout=60000 -Daether.connector.connectTimeout=20000 > build.log 2>&1 || { grep -E 'ERROR|BUILD' build.log | head -n 30; exit 1; }
        J=\$(ls target/sqlancer-*.jar | head -n 1); H=\$(sha256sum \"\$J\" | cut -c1-12)
        cp \"\$J\" ../app/sqlancer-\$H.jar && ln -sfn sqlancer-\$H.jar ../app/current.jar && echo \"deployed sqlancer-\$H.jar\""
else
    rsh_retry "cd $(shq "$REMOTE_DIR") && ln -sfn sqlancer-$HASH.jar app/current.jar && echo deployed sqlancer-$HASH.jar"
fi
