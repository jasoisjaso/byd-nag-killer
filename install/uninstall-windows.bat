@echo off
rem Nag Killer remover for Windows: double-click this file.
rem It runs uninstall-windows.ps1 from the same folder.
title Nag Killer remover
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0uninstall-windows.ps1"
if errorlevel 1 pause
