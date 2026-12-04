@echo off
setlocal
cd /d "%~dp0"

echo [1/3] Building shaded MISSY client JAR...
call mvn -pl client package -DskipTests
if errorlevel 1 (
    echo Maven build failed!
    pause
    exit /b 1
)

echo [2/3] Staging clean input folder for jpackage...
if exist "client\target\jpackage-input" rmdir /s /q "client\target\jpackage-input"
mkdir "client\target\jpackage-input"
copy /Y "client\target\missy-client-2.0.0-SNAPSHOT.jar" "client\target\jpackage-input\" >nul

if exist "dist\MISSY-TODO" rmdir /s /q "dist\MISSY-TODO"

echo [3/3] Packaging standalone Windows app (MISSY-TODO.exe)...
jpackage ^
  --type app-image ^
  --name "MISSY-TODO" ^
  --app-version "2.0.0" ^
  --vendor "MISSY TO-DO" ^
  --input "client\target\jpackage-input" ^
  --main-jar "missy-client-2.0.0-SNAPSHOT.jar" ^
  --main-class "com.missy.client.MissyClient" ^
  --dest "dist"

if errorlevel 1 (
    echo jpackage failed!
    pause
    exit /b 1
)

echo.
echo Built standalone Windows app at:
echo   dist\MISSY-TODO\MISSY-TODO.exe
echo Zip the whole "dist\MISSY-TODO" folder to share with anyone!
