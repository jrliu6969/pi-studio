#!/usr/bin/env bash
# PI Studio 本机一键启动（macOS / Linux / Git Bash）
# 用法：./start.sh            默认 http://localhost:8080
#       SERVER_PORT=18080 ./start.sh
set -euo pipefail
cd "$(dirname "$0")"

PORT="${SERVER_PORT:-8080}"

# 1. 找 Java 并检查版本（需要 JDK 21）
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
  JAVA_BIN="$JAVA_HOME/bin/java"
elif command -v java >/dev/null 2>&1; then
  JAVA_BIN="$(command -v java)"
  unset JAVA_HOME
else
  echo "[错误] 没有找到 Java。请安装 JDK 21，或改用 Docker：docker compose up -d --build"
  exit 1
fi

JAVA_VER="$("$JAVA_BIN" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')"
JAVA_MAJOR="${JAVA_VER%%.*}"
if [ "$JAVA_MAJOR" = "1" ]; then
  JAVA_MAJOR="$(printf '%s' "$JAVA_VER" | cut -d. -f2)"
fi
if [ "${JAVA_MAJOR:-0}" -lt 21 ]; then
  echo "[错误] 需要 JDK 21，当前检测到 Java ${JAVA_VER:-未知}。"
  echo "       请安装 JDK 21 并把 JAVA_HOME 指向它，或改用 Docker：docker compose up -d --build"
  exit 1
fi

# 2. 首次运行自动生成 .env（可选填写 Key；不填也能启动预览界面）
if [ ! -f .env ]; then
  cp .env.example .env
  echo "[提示] 已根据 .env.example 创建 .env。"
fi
if grep -qE '^DASHSCOPE_API_KEY=(sk-placeholder-change-me)?$' .env \
   && ! grep -qE '^AI_PROVIDER=(openai|ollama)' .env; then
  echo "[提示] DASHSCOPE_API_KEY 尚未填写：应用仍会启动，页面会提示你补全配置；填写 .env 后重新运行即可问答。"
fi

# 3. 启动：优先 Maven，其次在 target/ 下动态查找可执行 jar（不写死版本名）
if command -v mvn >/dev/null 2>&1; then
  echo "[PI Studio] 正在启动（首次构建可能需要 1-2 分钟），启动后访问 http://localhost:${PORT}/"
  exec mvn -q spring-boot:run "-Dspring-boot.run.arguments=--server.port=${PORT}"
fi
# 动态查找：匹配 target/*.jar，排除 sources / javadoc / original 等非可执行包
JAR=""
for candidate in target/*.jar; do
  [ -f "$candidate" ] || continue
  case "$candidate" in
    *-sources.jar|*-javadoc.jar|*.original) continue ;;
  esac
  JAR="$candidate"
  break
done
if [ -n "$JAR" ]; then
  echo "[PI Studio] 正在启动 $JAR，访问 http://localhost:${PORT}/"
  exec "$JAVA_BIN" -jar "$JAR" "--server.port=${PORT}"
fi
echo "[错误] 未找到 Maven，target/ 下也没有可执行 jar。"
echo "       请先执行 mvn clean package 生成 jar，或安装 Maven，或使用 Docker：docker compose up -d --build"
exit 1