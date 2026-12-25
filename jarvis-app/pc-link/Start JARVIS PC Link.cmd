@echo off
title JARVIS PC Link
rem Starts JARVIS PC Link for this session only. It doesn't change any system settings.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0JARVIS-PC-Link.ps1"
pause
