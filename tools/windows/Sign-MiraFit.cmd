@echo off
setlocal
pushd "%~dp0"
set "J=java.exe"
if exist "%JAVA_HOME%\bin\java.exe" set "J=%JAVA_HOME%\bin\java.exe"
if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "J=%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe"
"%J%" -cp "apksig-8.9.2.jar" SignMiraFit.java
if errorlevel 1 echo Signing failed. Check JDK 17 or newer, the original key, and your password.
popd
pause
