@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\etl.ps1" %*
