@echo off
rem Deploys the Claude connector (crewsyncMcp) and the phone-photo filer (fileUploadedPhotos). Output goes to logs\deploy-gallery-log.txt
cd /d "%~dp0"
if not exist logs mkdir logs
call :main > logs\deploy-gallery-log.txt 2>&1
type logs\deploy-gallery-log.txt
timeout /t 15
exit /b

:main
pushd functions
call npm.cmd install --no-audit --no-fund
popd
call firebase deploy --only functions:crewsyncMcp,functions:fileUploadedPhotos --non-interactive
echo DEPLOY EXIT CODE %ERRORLEVEL%
exit /b 0
