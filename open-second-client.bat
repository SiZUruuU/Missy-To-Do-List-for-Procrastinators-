@echo off
setlocal
cd /d "%~dp0"
echo Launching an extra MISSY Client window (fresh login)...
if "%MISSY_API_URL%"=="" set MISSY_API_URL=http://localhost:7070
call mvn -pl client exec:java "-Dexec.args=--fresh"
