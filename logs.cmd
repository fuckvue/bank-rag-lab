@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\logs.ps1" %*
