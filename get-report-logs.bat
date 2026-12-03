@echo off
rem Saves the recent Cloud Function logs for the report PDFs and the connector to logs\report-logs.txt so Claude can read them.
cd /d "%~dp0"
if not exist logs mkdir logs
call firebase functions:log --only dailyReportPdf,weeklyReport,crewsyncMcp -n 300 > logs\report-logs.txt 2>&1
echo Saved to logs\report-logs.txt
timeout /t 10
