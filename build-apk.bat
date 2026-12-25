@echo off
chcp 65001 >nul
echo ========================================================
echo   贴纸小窝 (Sticker Pocket) - OPPO Reno 12 APK 本地一键打包
echo ========================================================

set "TOOLS_ROOT=%~dp0..\.android-tools"
if exist "%TOOLS_ROOT%\jdk17\bin\java.exe" (
    set "JAVA_HOME=%TOOLS_ROOT%\jdk17"
    set "ANDROID_HOME=%TOOLS_ROOT%\android-sdk"
    set "ANDROID_SDK_ROOT=%TOOLS_ROOT%\android-sdk"
    set "PATH=%TOOLS_ROOT%\jdk17\bin;%TOOLS_ROOT%\gr_tmp\gradle-8.7\bin;%PATH%"
)

where gradle >nul 2>nul
if %ERRORLEVEL% NEQ 0 (
    echo [提示] 未在 PATH 中检测到 gradle 命令。
    pause
    exit /b 1
)

echo 正在编译可安装的 Release APK...
call gradle assembleRelease --no-daemon
if %ERRORLEVEL% NEQ 0 (
    echo [错误] APK 编译失败，请检查 JDK 17 与 Android SDK 配置。
    pause
    exit /b 1
)

copy /Y "app\build\outputs\apk\release\app-release.apk" "贴纸小窝-OPPO版.apk" >nul
echo.
echo [成功] 已生成安装包：贴纸小窝-OPPO版.apk
echo 通过微信文件传输助手或数据线发到 OPPO Reno 12 点击即可安装！
pause
