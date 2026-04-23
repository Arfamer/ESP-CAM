@echo off
setlocal
call "%~dp0install_windows_dependencies.bat" %*
exit /b %ERRORLEVEL%
