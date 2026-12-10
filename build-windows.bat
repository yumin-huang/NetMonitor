@echo off
chcp 65001 >nul
rem ============================================================
rem  在 Windows 本機建置 NetMonitor（需要 JDK 17+ 與 Maven）
rem  產生：target\NetMonitor.jar 與 build\dist\NetMonitor\（免安裝版）
rem  若已安裝 WiX Toolset 3，可加上參數 msi 產生安裝程式：build-windows.bat msi
rem ============================================================
call mvn -B package || goto :error
if exist build rmdir /s /q build
mkdir build\input
copy target\NetMonitor.jar build\input\ >nul
set COMMON=--name NetMonitor --app-version 1.0.0 --vendor NetMonitor --input build\input --main-jar NetMonitor.jar --main-class netmon.App --icon packaging\netmonitor.ico --java-options --enable-native-access=ALL-UNNAMED --java-options -Dfile.encoding=UTF-8 --dest build\dist
jpackage --type app-image %COMMON% || goto :error
if /i "%1"=="msi" jpackage --type msi %COMMON% --win-menu --win-menu-group NetMonitor --win-shortcut --win-dir-chooser --win-per-user-install --win-upgrade-uuid 6f1c4a8e-2d3b-4f5a-9c7e-8b1d2e3f4a5b || goto :error
echo.
echo 完成！免安裝版：build\dist\NetMonitor\NetMonitor.exe
exit /b 0
:error
echo 建置失敗
exit /b 1
