@echo off
setlocal
if "%~1"=="" (
    echo Usage: publish-release.bat v1.0.7 "Release notes"
    exit /b 1
)
set "TAG=%~1"
set "NOTES=%~2"
if "%NOTES%"=="" set "NOTES=FocusGate %TAG% update"

set "JAVA_HOME=F:\BuildTools\jdk-17.0.20.1+1"
set "ANDROID_HOME=F:\AndroidSdk"
set "ANDROID_SDK_ROOT=F:\AndroidSdk"
set "PATH=%JAVA_HOME%\bin;%ANDROID_HOME%\platform-tools;%PATH%"

cd /d "%~dp0"
call F:\BuildTools\gradle-8.7\bin\gradle.bat assembleDebug --console=plain || exit /b 1
copy /y "app\build\outputs\apk\debug\app-debug.apk" "FocusGate-%TAG%.apk" >nul
gh release create "%TAG%" "FocusGate-%TAG%.apk" --title "FocusGate %TAG%" --notes "%NOTES%"
set "RC=%ERRORLEVEL%"
del /f /q "FocusGate-%TAG%.apk" >nul 2>&1
exit /b %RC%
endlocal
