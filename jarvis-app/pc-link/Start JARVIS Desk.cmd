@echo off
title JARVIS Desk
rem Starts JARVIS Desk (Ctrl+/) for this session only. It doesn't change any system settings.
start "" powershell.exe -NoProfile -STA -WindowStyle Hidden -ExecutionPolicy Bypass -File "%~dp0JARVIS-Desk.ps1"
