@echo off
setlocal
set "JAVA_HOME=F:\BuildTools\jdk-17.0.20.1+1"
set "ANDROID_HOME=F:\AndroidSdk"
set "ANDROID_SDK_ROOT=F:\AndroidSdk"
set "PATH=%JAVA_HOME%\bin;%ANDROID_HOME%\platform-tools;%PATH%"
cd /d "%~dp0"
call F:\BuildTools\gradle-8.7\bin\gradle.bat assembleDebug %*
endlocal
