@echo off
setlocal
cd /d "%SystemRoot%"
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0Setup-LiveTraductor.ps1"
if errorlevel 1 echo Setup did not complete. Check the message above.
pause
