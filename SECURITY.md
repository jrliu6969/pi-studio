# Security Policy

## Reporting a Vulnerability

请通过 GitHub Security Advisory 私下报告安全问题，不要直接公开 Issue 中包含利用细节。

## 部署安全建议

- 默认 `SECURITY_ENABLED=false` 仅用于本地开发体验，**不要直接暴露到公网**
- 公网部署推荐 `SPRING_PROFILES_ACTIVE=prod`，并设置：
  - `SECURITY_PASSWORD`（强密码）
  - `SECURITY_JWT_SECRET`（至少 32 字节随机串）
  - `SECURITY_ALLOWED_ORIGINS`（明确的前端来源）
- `/flower/recognize?path=` 本地路径读取默认关闭；确需使用再设置 `FLOWER_ALLOW_LOCAL_PATH=true`
- `CODE_TOOL_ENABLED` 本地 Python 执行默认关闭；它不是安全沙箱，仅在可信环境开启
- 反向代理部署且确需识别客户端真实 IP 时再设置 `RATE_LIMIT_TRUST_PROXY=true`