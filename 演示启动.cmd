@echo off
chcp 65001 >nul
title 森知平台 - 演示启动
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0演示启动.ps1"
if errorlevel 1 (
    echo.
    echo 启动失败，请截图上面的错误信息。
    pause
)
