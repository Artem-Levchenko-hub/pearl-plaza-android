@echo off
setlocal EnableExtensions DisableDelayedExpansion
set "pearlApk=%~dp0Pearl-Plaza-0.7.24-Android.apk"
if not exist "%pearlApk%" set "pearlApk=%~dp0Pearl-Plaza-0.7.23-Android.apk"
if not exist "%pearlApk%" set "pearlApk=%~dp0Pearl-Plaza-0.7.22-Android.apk"
if not exist "%pearlApk%" set "pearlApk=%~dp0Pearl-Plaza-0.7.21-Android.apk"
if not exist "%pearlApk%" set "pearlApk=%~dp0Pearl-Plaza-0.7.20-Android.apk"

if not exist "%pearlApk%" (
  echo Extract this launcher and the game APK to the same folder.
  goto failed
)

set "pearlTools="
if defined ANDROID_HOME if exist "%ANDROID_HOME%\platform-tools\adb.exe" set "pearlTools=%ANDROID_HOME%\platform-tools"
if not defined pearlTools if defined ANDROID_SDK_ROOT if exist "%ANDROID_SDK_ROOT%\platform-tools\adb.exe" set "pearlTools=%ANDROID_SDK_ROOT%\platform-tools"
if not defined pearlTools if defined LOCALAPPDATA if exist "%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" set "pearlTools=%LOCALAPPDATA%\Android\Sdk\platform-tools"
if defined pearlTools set "PATH=%pearlTools%;%PATH%"
where adb.exe >nul 2>&1
if errorlevel 1 (
  echo Android SDK Platform-Tools were not found. See FULL-GAME.txt.
  goto failed
)

set "pearlTarget="
set "pearlMultiple="
for /f "tokens=1,2" %%S in ('adb.exe devices') do if "%%T"=="device" call :recordEmulator "%%S"
if defined pearlMultiple (
  echo More than one Android Studio emulator is running. Leave one open and try again.
  goto failed
)
if not defined pearlTarget (
  echo Start one Android Studio emulator and wait for its home screen.
  goto failed
)

adb.exe -s "%pearlTarget%" install -r "%pearlApk%"
if errorlevel 1 goto failed
adb.exe -s "%pearlTarget%" shell am start -n ru.pearl.walk/.WalkActivity
if errorlevel 1 goto failed
exit /b 0

:recordEmulator
set "pearlCandidate=%~1"
if /i not "%pearlCandidate:~0,9%"=="emulator-" exit /b 0
if defined pearlTarget set "pearlMultiple=1"
set "pearlTarget=%pearlCandidate%"
exit /b 0

:failed
pause
exit /b 1
