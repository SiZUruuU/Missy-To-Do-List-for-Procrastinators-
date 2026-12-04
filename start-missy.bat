@echo off
setlocal
cd /d "%~dp0"

echo [1/4] Stopping any old MISSY Server on port 7070...
for /f "tokens=5" %%p in ('netstat -aon ^| findstr ":7070 " ^| findstr "LISTENING"') do (
    if not "%%p"=="0" taskkill /F /PID %%p >nul 2>&1
)

echo [2/4] Compiling latest MISSY Server and Client...
call mvn compile
if errorlevel 1 (
    echo Build failed! Check the error above.
    pause
    exit /b 1
)

echo [3/4] Starting fresh MISSY Server in background (Port 7070)...
start "MISSY Server (Port 7070)" /min cmd /c mvn -pl server exec:java

echo [4/4] Waiting for server at http://localhost:7070/api/health...
set /a tries=0
:wait_loop
curl -sf http://localhost:7070/api/health >nul 2>&1
if not errorlevel 1 goto launch_client
set /a tries+=1
if %tries% GEQ 25 (
    echo Server did not respond in time. Check the minimized MISSY Server window.
    pause
    exit /b 1
)
timeout /t 1 /nobreak >nul
goto wait_loop

:launch_client
echo Server is ready! Launching MISSY Client...
set MISSY_API_URL=http://localhost:7070
call mvn -pl client exec:java
