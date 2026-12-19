@echo off
setlocal
cd /d "%~dp0"
if not defined STUDIO_HOME set "STUDIO_HOME=%ProgramFiles%\Android\Android Studio"
set "JAVA_HOME=%STUDIO_HOME%\jbr"
if not exist build mkdir build
call "%STUDIO_HOME%\plugins\Kotlin\kotlinc\bin\kotlinc.bat" core\src\main\kotlin desktop\src\main\kotlin -classpath "%STUDIO_HOME%\lib\intellij.libraries.gson.jar" -include-runtime -d build\ekipman.tmp.jar
if errorlevel 1 exit /b 1
copy /y "%STUDIO_HOME%\lib\intellij.libraries.gson.jar" build\gson.jar >nul || exit /b 1
move /y build\ekipman.tmp.jar build\ekipman.jar >nul
