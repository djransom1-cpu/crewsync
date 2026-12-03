@echo off
rem Grabs the connected phone's screen into logs\phone-screen.png so Claude can look at it.
cd /d "%~dp0"
if not exist logs mkdir logs
set ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe
"%ADB%" exec-out screencap -p > logs\phone-screen.png
if errorlevel 1 (echo Could not reach the phone. Is it plugged in with USB debugging on? & pause & exit /b 1)
echo Saved logs\phone-screen.png - tell Claude to look.
timeout /t 3
