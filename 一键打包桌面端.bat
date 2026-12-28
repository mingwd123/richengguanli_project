@echo off
cd /d "%~dp0"
powershell.exe -NoProfile -File "%~dp0Build-Desktop.ps1"
if errorlevel 1 echo Build failed. Check the output above.
pause
