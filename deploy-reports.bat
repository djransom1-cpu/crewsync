@echo off
rem Deploys the report PDF fix (photos shrunk before going into the PDF) - daily, weekly and the Claude connector.
rem Output goes to logs\deploy-reports-log.txt
cd /d "%~dp0"
if not exist logs mkdir logs
call :main > logs\deploy-reports-log.txt 2>&1
type logs\deploy-reports-log.txt
timeout /t 15
exit /b

:main
pushd functions
call npm.cmd install --no-audit --no-fund
popd
call firebase deploy --only functions:dailyReportPdf,functions:weeklyReport,functions:buildWeeklyReports,functions:crewsyncMcp --non-interactive
echo DEPLOY EXIT CODE %ERRORLEVEL%
exit /b 0
