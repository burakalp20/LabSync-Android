@echo off
setlocal
set "ROOT=%~dp0"
if not exist "%ROOT%build\ekipman.jar" (
  call "%ROOT%derle.bat" 1>&2
  if errorlevel 1 exit /b 1
)
if not defined STUDIO_HOME set "STUDIO_HOME=%ProgramFiles%\Android\Android Studio"
set "RUNJAVA=java"
if exist "%STUDIO_HOME%\jbr\bin\java.exe" set "RUNJAVA=%STUDIO_HOME%\jbr\bin\java.exe"
"%RUNJAVA%" -Dfile.encoding=UTF-8 -cp "%ROOT%build\ekipman.jar;%ROOT%build\gson.jar" lab.MainKt %*
exit /b %ERRORLEVEL%
