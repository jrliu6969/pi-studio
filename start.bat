@echo off
chcp 65001 >nul
setlocal enabledelayedexpansion
if "%~1"=="--open-browser" goto open_browser
cd /d "%~dp0"
title PI Studio

if not defined SERVER_PORT set "SERVER_PORT=8080"

:: 1. 检查端口是否已被占用
netstat -ano | findstr /R /C:":!SERVER_PORT! .*LISTENING" >nul 2>nul
if not errorlevel 1 (
  echo [错误] 端口 !SERVER_PORT! 已被占用（可能应用已在运行，或别的程序占用了该端口）。
  echo        请关闭占用端口的程序，或换一个端口重试：
  echo          set SERVER_PORT=18080
  echo        然后再重新运行 start.bat
  pause
  exit /b 1
)

:: 2. 首次运行自动从 .env.example 创建 .env
if not exist ".env" (
  copy /Y ".env.example" ".env" >nul
  echo [PI Studio] 已根据 .env.example 创建 .env。
  echo             请用记事本打开 .env，填写 DASHSCOPE_API_KEY 保存后重新双击 start.bat 即可问答。
  echo             （.env 是无扩展名的文本文件；未填写也能启动，页面会提示“还差一步”）
)

:: 3. 查找 Java 并检查 JDK 21+
set "JAVA_CMD=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_CMD=%JAVA_HOME%\bin\java.exe"
set "JVER="
set "JVERFILE=%TEMP%\pi-studio-java-version.txt"
"%JAVA_CMD%" -version 2>"%JVERFILE%" >nul
if exist "%JVERFILE%" (
  for /f "tokens=3" %%v in ('findstr /i "version" "%JVERFILE%"') do if not defined JVER set "JVER=%%~v"
  del "%JVERFILE%" >nul 2>nul
)
if not defined JVER (
  echo [错误] 没有找到 Java。请安装 JDK 21，或改用 Docker：docker compose up -d --build
  pause
  exit /b 1
)
set "JMAJOR="
for /f "tokens=1 delims=._-" %%m in ("!JVER!") do set "JMAJOR=%%m"
if "!JMAJOR!"=="1" for /f "tokens=2 delims=._-" %%m in ("!JVER!") do set "JMAJOR=%%m"
if !JMAJOR! LSS 21 (
  echo [错误] 需要 JDK 21，当前检测到 Java !JVER!。
  echo        请安装 JDK 21 并把 JAVA_HOME 指向它，或改用 Docker：docker compose up -d --build
  pause
  exit /b 1
)

:: 4. 服务就绪后在后台自动打开浏览器（OPEN_BROWSER=0 可关闭）
if /i "%OPEN_BROWSER%"=="0" goto skip_open_browser
start "" /b cmd /c ""%~f0" --open-browser !SERVER_PORT!"
:skip_open_browser

:: 5. 启动：优先 Maven，其次在 target\ 下查找已打包的可执行 jar
where mvn >nul 2>nul
if errorlevel 1 goto try_jar
echo [PI Studio] 正在使用 Maven 启动（首次构建需联网下载依赖，约 1-3 分钟）...
echo            服务就绪后会自动打开 http://localhost:!SERVER_PORT!/（也可手动打开；OPEN_BROWSER=0 可关闭自动打开）
call mvn -q spring-boot:run "-Dspring-boot.run.arguments=--server.port=!SERVER_PORT!"
goto end

:try_jar
set "JAR="
for %%f in (target\*.jar) do (
  echo %%~nf | findstr /i /c:"-sources" /c:"-javadoc" /c:".original" >nul
  if errorlevel 1 if not defined JAR set "JAR=%%f"
)
if defined JAR (
  echo [PI Studio] 正在启动 !JAR! ...
  echo            服务就绪后会自动打开 http://localhost:!SERVER_PORT!/（也可手动打开；OPEN_BROWSER=0 可关闭自动打开）
  "!JAVA_CMD!" -jar "!JAR!" "--server.port=!SERVER_PORT!"
  goto end
)
echo [错误] 未找到 Maven，target\ 下也没有可执行 jar。
echo        请先执行 "mvn clean package"，或安装 Maven，或改用 Docker：docker compose up -d --build
pause
exit /b 1

:end
if errorlevel 1 pause
exit /b 0

:open_browser
:: 后台等待端口可连接（最多约 5 分钟，覆盖首次构建），再打开默认浏览器
set "WAIT_PORT=%~2"
if not defined WAIT_PORT set "WAIT_PORT=8080"
set "WAIT_COUNT=0"
:wait_port
netstat -ano | findstr /R /C:":%WAIT_PORT% .*LISTENING" >nul 2>nul
if not errorlevel 1 goto open_url
set /a WAIT_COUNT+=1
if %WAIT_COUNT% GEQ 300 exit /b 0
ping -n 2 127.0.0.1 >nul
goto wait_port

:open_url
start "" "http://localhost:%WAIT_PORT%/"
exit /b 0
