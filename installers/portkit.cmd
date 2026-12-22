@echo off
setlocal
"%~dp0..\runtime\bin\java.exe" "-Dportkit.data=%LOCALAPPDATA%\PortKit\Data" -jar "%~dp0..\portkit.jar" %*
exit /b %errorlevel%
