@echo off
rem Double-click to launch Karmic directly into the Developer Combat Sandbox.
cd /d "%~dp0"
call gradle :desktop:combatSandbox --console=plain -q
if errorlevel 1 (
    echo.
    echo Karmic Combat Sandbox failed to start. See the messages above.
    pause
)
