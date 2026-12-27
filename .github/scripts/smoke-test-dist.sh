#!/usr/bin/env bash
# Starts the distribution archive the way a user does, and checks that it answers.
#
#   smoke-test-dist.sh <archive.zip>
#
# Nothing else runs the launcher scripts: the test suites start the application from its classes. The
# archive is unzipped in a folder whose name contains spaces and an ampersand, because that is what broke.
set -euo pipefail

archive="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
work="$(mktemp -d)"
port=18080
# Never the user's own library when this is run by hand. Java asks the system for
# the user's folder and ignores HOME, hence the property.
export HOME="$work/home"
mkdir -p "$HOME"
export STUDIO_OPTS="-Dstudio.open=false -Dstudio.port=$port -Duser.home=$HOME"

target="$work/My Apps & co (test)"
mkdir -p "$target"
if command -v unzip > /dev/null; then
    (cd "$target" && unzip -q "$archive")
else
    # The bash of a Windows runner has no unzip. The JDK does the same, except for the permissions,
    # which mean nothing there.
    (cd "$target" && jar xf "$(cygpath -w "$archive")")
fi
cd "$target"/studio-web-ui-*

case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*)
        export USERPROFILE; USERPROFILE="$(cygpath -w "$HOME")"
        STUDIO_OPTS="-Dstudio.open=false -Dstudio.port=$port -Duser.home=$(cygpath -m "$HOME")"
        launch() { exec cmd //c "studio-windows.bat" < /dev/null; } ;;
    Darwin) launch() { exec ./studio-macos.sh; } ;;
    *)      launch() { exec ./studio-linux.sh; } ;;
esac

stop() {
    # The process holding the port, whatever the shell calls its parent
    case "$(uname -s)" in
        MINGW*|MSYS*|CYGWIN*)
            netstat -ano | awk -v p=":$port" '$2 ~ p"$" && /LISTENING/ {print $5}' | tr -d '\r' | sort -u \
                | while read -r pid; do taskkill //F //PID "$pid" > /dev/null || true; done ;;
        *) [ -z "${first:-}" ] || kill "$first" 2> /dev/null || true ;;
    esac
}
trap stop EXIT

(launch) > first.log 2>&1 &
first=$!

answered=
for _ in $(seq 60); do
    if curl -sf -m 2 "http://localhost:$port/api/evergreen/infos" > infos.json; then answered=yes; break; fi
    kill -0 "$first" 2> /dev/null || break
    sleep 0.5
done
if [ -z "$answered" ]; then
    echo "The application did not answer. Its output:" >&2
    cat first.log >&2
    exit 1
fi
echo "Started from '$PWD': $(cat infos.json)"

curl -sf -m 10 "http://localhost:$port/api/library/packs" > /dev/null
echo "The library answers"
test -f "$HOME/.studio/agent/studio-agent.jar"

# A second launch must give up by itself, say so by its exit code, and leave the first one alone
second=0
(launch) > second.log 2>&1 || second=$?
if [ "$second" -ne 3 ]; then
    echo "The second instance ended with $second. Its output:" >&2
    cat second.log >&2
    exit 1
fi
grep -q "already running" second.log
curl -sf -m 5 "http://localhost:$port/api/evergreen/infos" > /dev/null
echo "A second launch stops and says why"
