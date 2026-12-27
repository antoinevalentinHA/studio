@echo off

set "STUDIO_PATH=%~dp0"
:: Without its trailing backslash: "...\" at the end of a quoted argument escapes the quote
if "%STUDIO_PATH:~-1%"=="\" set "STUDIO_PATH=%STUDIO_PATH:~0,-1%"

:: The first Java that runs and is recent enough: the one that comes with STUdio if there is one, then
:: the one pointed at by JAVA_HOME, then the one in the PATH. JAVA_HOME often still points at an older one, and Java 8 does not know --version.
set "STUDIO_JAVA="
for %%J in ("%STUDIO_PATH%\java\bin\java.exe" "%JAVA_HOME%\bin\java.exe" "java") do (
    if not defined STUDIO_JAVA %%J --version > nul 2>&1 && set "STUDIO_JAVA=%%~J"
)
if not defined STUDIO_JAVA set "STUDIO_JAVA=java"

:: STUDIO_OPTS holds any number of options, such as -Dstudio.port=9090
"%STUDIO_JAVA%" %STUDIO_OPTS% -Dvertx.disableDnsResolver=true -Djava.util.logging.manager=org.apache.logging.log4j.jul.LogManager -Dvertx.logger-delegate-factory-class-name=io.vertx.core.logging.Log4j2LogDelegateFactory -Dfile.encoding=UTF-8 -cp "%STUDIO_PATH%/${project.build.finalName}.jar";"%STUDIO_PATH%/lib/*";. studio.webui.StudioLauncher

:: Already running: its page has just been opened, and there is nothing to explain
if %ERRORLEVEL% equ 3 exit /b 3

:: Started by a double-click, the window closes with the script: without this the reason is never seen
if errorlevel 1 (
    echo.
    echo STUdio is not running. The reason is above. It needs Java 11 or later: https://adoptium.net
    echo STUdio n'est pas lance. La raison est ci-dessus. Java 11 ou plus est necessaire : https://adoptium.net
    pause
    exit /b 1
)
