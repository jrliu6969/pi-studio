# PI Studio 工程化使用说明

本文件对应工程化批次 A/B/C 的交付物，说明如何用起来。

## 1. 全链路 traceId（A1）

- 每个请求由 `TraceIdFilter` 生成或从请求头 `X-Trace-Id` 透传一个 16 位链路 id。
- 日志格式带 `[traceId]`，同一请求的所有日志可用它串起来；识花的异步线程已显式传递。
- 响应体 `Result` 与响应头都带 `traceId`，前端可直接展示。
- 排障示例：`grep <traceId> logs/app.log`。

## 2. 应用侧额度统计（A2）

端点：

- `GET /usage/today`：今日调用次数、估算 token、按类型分布（VISION/CHAT/EMBEDDING/RERANK）、失败数、预算占比。
- `GET /usage/status`：同上，前端用它渲染额度进度环。
- `DELETE /usage/reset`：重置今日计数。

配置（application.yml 或环境变量）：

| 变量 | 默认 | 含义 |
|---|---|---|
| `DAILY_BUDGET_REQUESTS` | 200 | 每日预算调用次数 |
| `DAILY_BUDGET_TOKENS` | 100000 | 每日估算 token 预算 |
| `BUDGET_WARN_PERCENT` | 70 | 达到该百分比告警 |
| `BUDGET_ENFORCE` | false | 超预算是否强制拒绝（默认只提醒） |

**边界（务必理解）**：这是应用自己数的调用次数 + 字符估算的 token，**读不到百炼账户的真实余额/真实用量**。要做到"免费额度用到 70% 提醒"，请把 `DAILY_BUDGET_REQUESTS` 设成你实际免费额度对应的次数。真实用量以阿里云账单为准。

## 3. 缓存（A3）

- `GET /cache/stats`：答案缓存命中率、识花图片缓存条目数。
- `DELETE /cache/clear`：清空全部缓存。
- 答案缓存 TTL 由 `ANSWER_CACHE_TTL_MINUTES`（默认 5）控制；失败/兜底答案不入缓存。
- 文档切片按内容哈希跨上传去重，避免重复 embedding 消耗。

## 4. 租户限流（B1）

- `/rag/ask` 已启用 `@RateLimit(byTenant=true)`：同一 `organId` 共享 60 秒 30 次的配额，不区分来源 IP。
- 租户从请求头 `X-Organ-Id` 或参数 `organId` 提取，缺失归为 `anonymous`。
- 超限返回 HTTP 429 + `Result{code:429}`。

## 5. 指标与启动自检（B2/B3）

- Micrometer 指标：`flower.cache.entries`、`flower.circuit.open`、`flower.failures.consecutive`、`ai.usage.requests.today`、`ai.usage.percent.today`、`ai.usage.failures.today`，均可从 `/actuator/metrics` 读取。
- 启动时 `StartupSelfCheck` 打印供应商/模型/Rerank 摘要与缺 Key 警告；配置异常不阻塞启动。
- 已开启 `server.shutdown=graceful`，部署时等待在途请求完成。

## 6. 接口目录（C4 降级方案）

- `GET /api-docs` 返回结构化接口清单（按标签分组），前端"接口文档"面板据此渲染，不依赖 Swagger 可用性。
- 同时集成 springdoc-openapi 3.x 提供 `/swagger-ui.html` 与 `/v3/api-docs` 在线调试（需在依赖管理中对齐 swagger-annotations 3.0.0，否则旧版注解会覆盖导致文档接口 500）。

## 7. Docker / CI（C1/C2/C3）

```bash
# 本地一键起（应用 + MySQL + Qdrant）
cp .env.example .env   # 填入 DASHSCOPE_API_KEY 与 MYSQL_PASSWORD
docker compose up -d --build
curl http://localhost:8080/actuator/health
```

- `Dockerfile`：多阶段构建，构建阶段用 `maven:3.9-eclipse-temurin-21`（temurin 镜像不含 Maven），运行用 JRE 21，非 root 用户。
- `.github/workflows/ci.yml`：push/PR 时用 JDK 21 跑 `mvn clean test`（自动排除 integration 组），并校验字节码为 major 65，失败上传测试报告。
- 注意：`maven:3.9-eclipse-temurin-21` / `eclipse-temurin:21-*` 镜像需能访问 Docker Hub；离线环境请改用内网基础镜像。

## 8. 压测基线（C5）

```bash
BASE_URL=http://localhost:8080 CONCURRENCY=5 ROUNDS=20 ./docs/loadtest.sh
```

脚本只用 curl + date + awk，默认打 `/flower/health`（无需 API Key、不消耗模型额度）；并发子进程通过临时文件汇总结果，输出成功率、吞吐与单请求耗时。
注意 `/actuator/health` 在未配置真实 DashScope Key 时会因 `dashScope` 指示灯 DOWN 而返回 503（分组探针 liveness/readiness 仍正常），所以压测默认不用它；要测识花/问答请自换 `PATH_UNDER_TEST` 并自备参数——那会消耗真实额度。

**基线记录**（请按实际机器填写）：

| 日期 | 环境 | 并发 | 总请求 | 吞吐(req/s) | 备注 |
|---|---|---|---|---|---|
| 2026-12-17 | Windows 10 / JDK25（历史记录）/ Spring Boot 内置 Tomcat | 5 | 100 | 27.31 | `/flower/health`，平均 3ms、最大 6ms，成功 100/100；未消耗 AI 额度 |

## 9. Spring Security 登录鉴权（默认放行）

引入 `spring-boot-starter-security` 与 BCrypt 密码加密，但**默认不拦截任何接口**：
`app.security.enabled=false` 时行为与引入安全框架前完全一致，老的前端和脚本无需改动。

**接口**

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/auth/login` | `{"username":"admin","password":"admin123"}` → 返回 `token/tokenType/expiresIn/user` |
| GET | `/api/auth/me` | 当前用户；未登录返回业务码 401（HTTP 仍 200） |
| POST | `/api/auth/logout` | 将当前 Token 加入内存黑名单，立即失效 |
| GET | `/api/auth/status` | 模式（PERMISSIVE / ENFORCED）、是否登录、当前用户；始终公开 |

**开启强制鉴权**

```bash
# IDEA VM options 或环境变量
-DSECURITY_ENABLED=true
-DSECURITY_USER=admin
-DSECURITY_PASSWORD=你的强密码
-DSECURITY_JWT_SECRET=至少32字节的随机密钥
-DSECURITY_TOKEN_HOURS=12
```

开启后，白名单外所有接口要求请求头 `Authorization: Bearer <token>`；
无 Token / Token 无效 / 过期 / 已退出，统一返回 HTTP 401 + `Result{code:401}`（与既有响应契约一致，带 traceId）。
白名单：`/api/auth/login`、`/api/auth/status`、`/actuator/health`、`/actuator/info`、`/flower/health`、`/api-docs` 与静态页面、所有 OPTIONS 预检。

**实现要点**

- JWT 用 JDK 自带 HMAC-SHA256 手写实现（`JwtTokenService`），零第三方依赖、离线可构建；声明含 `sub/iat/exp/roles`。
- `JwtAuthenticationFilter` 不在类上标 `@Component`，由 `SecurityConfig` 手动 new 并加入过滤链，避免被容器重复注册执行两次。
- 放行模式下有效 Token 会识别出当前用户供前端展示，无效 Token 静默忽略、绝不阻断业务；强制模式下无效 Token 立即 401。
- 会话策略 `STATELESS`、CSRF 关闭（无状态 Bearer Token 场景）；单用户内存账号通过 `SECURITY_USER/PASSWORD` 覆盖，生产环境应替换为数据库/SSO。
- 前端「登录鉴权」面板展示模式、当前用户、Token 与四个接口；登录后 Token 存 localStorage 并自动注入所有 fetch 请求。

