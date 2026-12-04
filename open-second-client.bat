@echo off
setlocal
cd /d "%~dp0"
echo Launching an extra MISSY Client window (fresh login)...
call mvn -pl client exec:java "-Dexec.args=--fresh"
