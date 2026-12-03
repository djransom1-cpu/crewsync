@echo off
rem Build check only: runs the shared + desktop tests and compiles the Android and web (JS) apps. Deploys nothing, installs nothing. Log: logs\build-check.log
cd /d "%~dp0"
if not exist logs mkdir logs
if not defined JAVA_HOME (
  if exist "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
)
echo Checking the build... this takes a few minutes.
call gradlew.bat :composeApp:desktopTest :composeApp:assembleDebug :composeApp:compileKotlinJs --continue --console=plain > logs\build-check.log 2>&1
echo EXIT CODE %ERRORLEVEL% >> logs\build-check.log
echo Done. Exit code %ERRORLEVEL%. This window closes in 10 seconds.
timeout /t 10 >nul
