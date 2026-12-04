@echo off
setlocal
echo Stopping MISSY Server on port 7070...
for /f "tokens=5" %%p in ('netstat -aon ^| findstr ":7070 " ^| findstr "LISTENING"') do (
    if not "%%p"=="0" taskkill /F /PID %%p >nul 2>&1
)
echo Done.
