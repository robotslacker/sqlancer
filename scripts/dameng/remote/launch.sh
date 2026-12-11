#!/usr/bin/env bash
# Runs on the REMOTE host. Usage: launch.sh RUN_ID [sqlancer args ... dameng [dameng args ...]]
# Starts SQLancer detached in $BASE/runs/RUN_ID. Idempotent: a second call for a started run does nothing, so the
# caller can retry it over a flaky link.
set -euo pipefail
BASE="$(cd "$(dirname "$0")/.." && pwd)"
RUN_ID="$1"; shift
RUN_DIR="$BASE/runs/$RUN_ID"

if [ -f "$RUN_DIR/pid" ]; then
    echo "run $RUN_ID already started (pid $(cat "$RUN_DIR/pid"))"
    exit 0
fi

# shellcheck disable=SC1091
. "$BASE/conf/dm.env"
JAR="$(readlink -f "$BASE/app/current.jar")"
DRIVERS="$(ls "$BASE"/app/driver/*.jar 2>/dev/null | tr '\n' ':')"
[ -n "$DRIVERS" ] || { echo "no DM JDBC driver in $BASE/app/driver" >&2; exit 3; }

ARGS=(--host "$DM_HOST" --port "$DM_PORT" --username "$DM_USER" --password "$DM_PASSWORD")
SEEN_DAMENG=0
for a in "$@"; do
    ARGS+=("$a")
    if [ "$a" = "dameng" ] && [ $SEEN_DAMENG -eq 0 ]; then
        SEEN_DAMENG=1
        if [ -n "${DM_URL:-}" ]; then
            ARGS+=("--connection-url=$DM_URL")
        fi
    fi
done
[ $SEEN_DAMENG -eq 1 ] || ARGS+=(dameng)

mkdir -p "$RUN_DIR"
cd "$RUN_DIR"
# the command line without the password, for the report
printf '%q ' "$@" > cmd.txt
echo "$JAR" > jar.txt
date '+%F %T' > started_at

cat > run-inner.sh <<INNER
#!/usr/bin/env bash
cd "$RUN_DIR"
"$JAVA" ${JAVA_OPTS:-} -cp "$JAR:$DRIVERS" sqlancer.Main $(printf '%q ' "${ARGS[@]}") > stdout.log 2>&1
echo \$? > exit_code
date '+%F %T' > finished_at
INNER
chmod 700 run-inner.sh
nohup setsid bash run-inner.sh > /dev/null 2>&1 < /dev/null &
echo $! > pid
echo "started run $RUN_ID (pid $(cat pid)) in $RUN_DIR"
