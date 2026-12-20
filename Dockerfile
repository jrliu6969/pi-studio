# ============================================================
# PI Studio 多阶段构建
# 阶段1 构建：带 Maven 的 JDK 21 镜像拉取依赖并打 fat jar
# 阶段2 运行：仅 JRE 21，体积更小、攻击面更小
# 说明：
#   - eclipse-temurin 镜像只含 JDK/JRE，不含 Maven，因此构建阶段使用官方 maven 镜像；
#   - 拷贝 jar 用通配符，升级 pom 版本号后无需改动本文件。
# ============================================================
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /build

# 先只拷贝 pom，利用 Docker 层缓存：依赖不变时不重复下载
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q -DskipTests package

# ---------------- 运行阶段 ----------------
FROM eclipse-temurin:21-jre
WORKDIR /app

# 非 root 用户运行，提升安全性
RUN useradd -m -u 10001 appuser || true

COPY --from=builder /build/target/*.jar /app/app.jar
RUN chown -R appuser:appuser /app
USER appuser

EXPOSE 8080

# 环境变量由 docker run / compose 注入：
#   AI_PROVIDER, DASHSCOPE_API_KEY, QDRANT_HOST, QDRANT_PORT, DAILY_BUDGET_REQUESTS 等
ENV JAVA_OPTS=""
# 应用本体默认只监听 127.0.0.1；容器内必须监听所有网卡才能被端口映射访问
ENV SERVER_ADDRESS=0.0.0.0

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
