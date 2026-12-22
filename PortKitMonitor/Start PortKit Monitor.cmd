@echo off
setlocal
pushd "%~dp0" || exit /b 1
java -jar target\monitor-1.0.jar --launch %*
if errorlevel 1 (
  echo Check Java 21 and the PortKit Monitor JAR.
  if /i not "%~1"=="--no-browser" pause
  popd
  exit /b 1
)
popd
