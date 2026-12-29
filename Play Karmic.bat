@echo off
rem Double-click to build (if needed) and launch Karmic from this project folder.
cd /d "%~dp0"
call gradle :desktop:run --console=plain -q
if errorlevel 1 (
    echo.
    echo Karmic failed to start. See the messages above.
    pause
)
