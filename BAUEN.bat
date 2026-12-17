@echo off
title GameRewind bauen
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0werkzeuge_bauen.ps1"
echo.
pause
