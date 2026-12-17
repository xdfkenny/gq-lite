@echo off
rem GlobalQuake in lite mode on this PC: the gq-lite agent (cheap map) plus the Chinese
rem countdown agent, on the usual GlobalQuake and the usual profile. Only this launch is
rem lite; the settings file keeps its own values unless "Apply" is clicked in the
rem settings window of a lite session.
setlocal
set "PLUGINS=%APPDATA%\GlobalQuake\plugins"
set "AGENTS="
if exist "%PLUGINS%\gq-lite.jar" set "AGENTS=-javaagent:%PLUGINS%\gq-lite.jar"
if exist "%PLUGINS%\gq-countdown-cn.jar" set "AGENTS=%AGENTS% -javaagent:%PLUGINS%\gq-countdown-cn.jar"
if not defined AGENTS (
    echo No agent jars in "%PLUGINS%". Run build.ps1 -Install in D:\dev\gq-lite first.
    pause
    exit /b 1
)
if defined JAVA_TOOL_OPTIONS set "AGENTS=%AGENTS% %JAVA_TOOL_OPTIONS%"
set "JAVA_TOOL_OPTIONS=%AGENTS%"
start "" "%LOCALAPPDATA%\Programs\GlobalQuake\GlobalQuake.exe"
endlocal
