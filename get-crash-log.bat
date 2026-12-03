@echo off
rem Saves the phone's recent crash log to logs\crash-log.txt so Claude can read it. Read-only: changes nothing on the phone.
cd /d "%~dp0"
if not exist logs mkdir logs
set ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe
"%ADB%" devices
"%ADB%" -s RFCW320KJWE logcat -b crash -d > logs\crash-log.txt 2>&1
"%ADB%" -s RFCW320KJWE logcat -d -t 3000 *:E >> logs\crash-log.txt 2>&1
echo Saved to logs\crash-log.txt
timeout /t 10
