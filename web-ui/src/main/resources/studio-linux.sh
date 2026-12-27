#!/bin/sh

# Every path is quoted: an unquoted one breaks as soon as STUdio is unzipped in a folder whose name
# contains a space.
SCRIPT="$0"
while [ -h "$SCRIPT" ]; do
    LINK="$(readlink "$SCRIPT")"
    case "$LINK" in
        /*) SCRIPT="$LINK" ;;
        *) SCRIPT="$(dirname "$SCRIPT")/$LINK" ;;
    esac
done
STUDIO_PATH="$(CDPATH= cd -- "$(dirname -- "$SCRIPT")" && pwd)"

# The first Java that runs and is recent enough: the one that comes with STUdio if there is one, then
# the one pointed at by JAVA_HOME, then the one in the PATH. JAVA_HOME often still points at an older
# one, and the one that comes with STUdio only runs on the machines the archive was made for.
JAVA=
JAVA_VERSION=
for CANDIDATE in "$STUDIO_PATH/java/bin/java" "${JAVA_HOME:+$JAVA_HOME/bin/java}" java; do
    [ -n "$CANDIDATE" ] || continue
    VERSION="$("$CANDIDATE" -version 2>&1 | sed -n 's/.* version "\([0-9]*\).*/\1/p' | head -n 1)"
    if [ -n "$VERSION" ] && [ "$VERSION" -ge 11 ]; then
        JAVA="$CANDIDATE"
        break
    fi
    if [ "$CANDIDATE" = "$STUDIO_PATH/java/bin/java" ] && [ -e "$CANDIDATE" ]; then
        echo "The Java that comes with this archive does not run on this machine. Looking for another one." >&2
        echo "Le Java fourni dans cette archive ne fonctionne pas sur cette machine. Recherche d'un autre." >&2
    fi
    JAVA_VERSION="${JAVA_VERSION:-$VERSION}"
done
if [ -z "$JAVA" ]; then
    echo "STUdio needs Java 11 or later (found: ${JAVA_VERSION:-none}). See https://adoptium.net" >&2
    echo "STUdio a besoin de Java 11 ou plus (version actuelle : ${JAVA_VERSION:-aucune}). Voir https://adoptium.net" >&2
    exit 1
fi

# STUDIO_OPTS is left unquoted on purpose: it holds any number of options, such as -Dstudio.port=9090
exec "$JAVA" $STUDIO_OPTS -Dvertx.disableDnsResolver=true -Djava.util.logging.manager=org.apache.logging.log4j.jul.LogManager -Dvertx.logger-delegate-factory-class-name=io.vertx.core.logging.Log4j2LogDelegateFactory -Dfile.encoding=UTF-8 -cp "$STUDIO_PATH/${project.build.finalName}.jar:$STUDIO_PATH/lib/*:." studio.webui.StudioLauncher
