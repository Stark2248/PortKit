@echo off
java -jar "%~dp0build\portkit.jar" %*
exit /b %errorlevel%
