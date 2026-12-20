@echo off
setlocal enabledelayedexpansion
cd /d "%~dp0"
title PI Studio

if not defined SERVER_PORT set "SERVER_PORT=8080"

:: 1. Create .env from .env.example on first run
if not exist ".env" (
  copy /Y ".env.example" ".env" >nul
  echo [PI Studio] Created .env from .env.example.
  echo             Fill DASHSCOPE_API_KEY in .env, then run this script again to chat.
)

:: 2. Locate Java and require JDK 21+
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
  echo [ERROR] Java not found. Please install JDK 21, or use Docker: docker compose up -d --build
  pause
  exit /b 1
)
set "JMAJOR="
for /f "tokens=1 delims=._-" %%m in ("!JVER!") do set "JMAJOR=%%m"
if "!JMAJOR!"=="1" for /f "tokens=2 delims=._-" %%m in ("!JVER!") do set "JMAJOR=%%m"
if !JMAJOR! LSS 21 (
  echo [ERROR] JDK 21 is required, but Java !JVER! was found.
  echo         Install JDK 21 and point JAVA_HOME to it, or use Docker: docker compose up -d --build
  pause
  exit /b 1
)

:: 3. Start with Maven first, then fall back to the packaged jar
where mvn >nul 2>nul
if errorlevel 1 goto try_jar
echo [PI Studio] Starting with Maven ^(first build may take 1-2 minutes^)...
echo             Open http://localhost:!SERVER_PORT!/ after startup.
call mvn -q spring-boot:run "-Dspring-boot.run.arguments=--server.port=!SERVER_PORT!"
goto end

:try_jar
set "JAR="
for %%f in (target\*.jar) do (
  echo %%~nf | findstr /i /c:"-sources" /c:"-javadoc" /c:".original" >nul
  if errorlevel 1 if not defined JAR set "JAR=%%f"
)
if defined JAR (
  echo [PI Studio] Starting from !JAR! ...
  echo             Open http://localhost:!SERVER_PORT!/ after startup.
  "!JAVA_CMD!" -jar "!JAR!" "--server.port=!SERVER_PORT!"
  goto end
)
echo [ERROR] Maven not found and no executable jar found under target\.
echo         Run "mvn clean package" first, install Maven, or use Docker: docker compose up -d --build
pause
exit /b 1

:end
if errorlevel 1 pause