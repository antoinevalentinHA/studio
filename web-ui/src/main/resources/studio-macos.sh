#!/bin/sh

# Every path is quoted: an unquoted one breaks as soon as STUdio is unzipped in a folder whose name
# contains a space.
STUDIO_PATH="$(cd "$(dirname "$0")" && pwd)"

# Use the Java pointed at by JAVA_HOME if there is one, the one in the PATH otherwise
if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    JAVA="$JAVA_HOME/bin/java"
else
    JAVA="java"
fi

JAVA_VERSION="$("$JAVA" -version 2>&1 | sed -n 's/.* version "\([0-9]*\).*/\1/p' | head -n 1)"
if [ -z "$JAVA_VERSION" ] || [ "$JAVA_VERSION" -lt 11 ]; then
    echo "STUdio needs Java 11 or later (found: ${JAVA_VERSION:-none}). See https://adoptium.net" >&2
    echo "STUdio a besoin de Java 11 ou plus (version actuelle : ${JAVA_VERSION:-aucune}). Voir https://adoptium.net" >&2
    exit 1
fi

# STUDIO_OPTS is left unquoted on purpose: it holds any number of options, such as -Dstudio.port=9090
exec "$JAVA" $STUDIO_OPTS -Dvertx.disableDnsResolver=true -Djava.util.logging.manager=org.apache.logging.log4j.jul.LogManager -Dvertx.logger-delegate-factory-class-name=io.vertx.core.logging.Log4j2LogDelegateFactory -Dfile.encoding=UTF-8 -cp "$STUDIO_PATH/${project.build.finalName}.jar:$STUDIO_PATH/lib/*:." studio.webui.StudioLauncher
