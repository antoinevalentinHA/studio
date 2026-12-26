@echo off

set STUDIO_PATH=%~dp0
:: Without its trailing backslash: "...\" at the end of a quoted argument escapes the quote
if "%STUDIO_PATH:~-1%"=="\" set STUDIO_PATH=%STUDIO_PATH:~0,-1%

:: Use the Java pointed at by JAVA_HOME if there is one, the one in the PATH otherwise
set STUDIO_JAVA=java
if exist "%JAVA_HOME%\bin\java.exe" set STUDIO_JAVA="%JAVA_HOME%\bin\java.exe"

:: STUDIO_OPTS holds any number of options, such as -Dstudio.port=9090
%STUDIO_JAVA% %STUDIO_OPTS% -Dvertx.disableDnsResolver=true -Djava.util.logging.manager=org.apache.logging.log4j.jul.LogManager -Dvertx.logger-delegate-factory-class-name=io.vertx.core.logging.Log4j2LogDelegateFactory -Dfile.encoding=UTF-8 -cp "%STUDIO_PATH%/${project.build.finalName}.jar";"%STUDIO_PATH%/lib/*";. studio.webui.StudioLauncher

:: Started by a double-click, the window closes with the script: without this the reason is never seen
if errorlevel 1 (
    echo.
    echo STUdio is not running. The reason is above. It needs Java 11 or later: https://adoptium.net
    echo STUdio n'est pas lance. La raison est ci-dessus. Java 11 ou plus est necessaire : https://adoptium.net
    pause
    exit /b 1
)
