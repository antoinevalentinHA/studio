#!/usr/bin/env bash
# Adds a Java to the distribution archive, so that nothing has to be installed to run STUdio.
#
#   bundle-java.sh <studio-web-ui-x-dist.zip> <name of the platform>
#
# Java is taken from the JDK running this, hence for the platform running this. The launcher scripts
# use it when it is there. Prints the path of the archive it creates, next to the original.
set -euo pipefail

archive="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
result="${archive%-dist.zip}-$2.zip"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
cd "$work"

case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*) windows=yes; archive="$(cygpath -w "$archive")" ;;
    *) windows= ;;
esac

# jar would lose the permission to execute, which matters everywhere but on Windows
if [ -n "$windows" ]; then jar xf "$archive"; else unzip -q "$archive"; fi
folder="$(ls)"

# All of standard Java: guessing which parts the libraries reach by reflection would save 20 MB and
# fail at a user's. Then sun.misc.Unsafe, TLS with elliptic curves, archives as filesystems, and the
# encodings a pack may use.
jlink --add-modules java.se,jdk.unsupported,jdk.crypto.ec,jdk.zipfs,jdk.charsets \
    --strip-debug --no-header-files --no-man-pages --compress=2 --output "$folder/java" >&2

rm -f "$result"
if [ -n "$windows" ]; then jar cMf "$(cygpath -w "$result")" "$folder"; else zip -q -r -y "$result" "$folder"; fi
echo "$result"
