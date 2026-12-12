@echo off
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\vscode-maven.ps1" Run
set result=%errorlevel%
if not %result%==0 pause
exit /b %result%
