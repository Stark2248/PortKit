@echo off
setlocal
cd /d "%~dp0" || exit /b 1
docker compose version >nul 2>&1
if errorlevel 1 goto docker
docker version --format "{{.Server.Os}}" 2>nul | findstr /b /l linux >nul
if errorlevel 1 goto docker
"runtime\bin\java.exe" "-Dportkit.data=%LOCALAPPDATA%\PortKit\Data" -jar target\monitor-1.0.jar --launch %*
if not errorlevel 1 exit /b 0
echo Check "%LOCALAPPDATA%\PortKit\Data\monitor.log".
goto failed
:docker
echo Start Docker with Linux containers and Docker Compose v2, then reopen PortKit Monitor.
:failed
if /i not "%~1"=="--no-browser" pause
exit /b 1
