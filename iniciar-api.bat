@echo off
setlocal EnableExtensions DisableDelayedExpansion
start "Tasy Storage - Desenvolvimento Local" powershell.exe -NoExit -ExecutionPolicy Bypass -File "%~dp0scripts\iniciar-dev.ps1"
exit /b 0
