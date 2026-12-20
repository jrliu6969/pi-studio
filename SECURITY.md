# Security Policy

## Reporting a Vulnerability

请通过 GitHub Security Advisory 私下报告安全问题，不要直接在公开 Issue 中披露利用细节。

## 默认安全策略

PI Studio 采用“本地开箱即用、对外部署必须加固”的策略：

- **默认关闭登录鉴权，默认只监听本机回环地址**（`SECURITY_ENABLED=false` + `SERVER_ADDRESS=127.0.0.1`）：本机开箱即用，不会无意暴露到局域网或公网。
- **开启鉴权后强制校验**（`SECURITY_ENABLED=true` 或 `SPRING_PROFILES_ACTIVE=prod`）：除登录、状态、健康检查和静态页面外，所有接口都需要 `Authorization: Bearer <token>`。
- **无内置弱口令/固定密钥**：仓库中不再有 `admin123` 或固定的 JWT 开发密钥。
  - 未设置 `SECURITY_PASSWORD` 时，首次启动随机生成 16 位管理员密码，并仅在启动日志中打印一次。
  - 未设置 `SECURITY_JWT_SECRET` 时，进程启动随机生成签名密钥；重启后已签发 Token 全部失效。
  - 不再自动创建 `viewer / viewer123` 账号，默认只创建管理员账号。
- 密码使用 BCrypt 存储；新用户密码至少 8 位。

## 对外部署清单

对外（局域网 / 公网 / 容器）提供访问前：

- `SECURITY_ENABLED=true`（`SPRING_PROFILES_ACTIVE=prod` 会自动开启鉴权与严格模式）
- `SERVER_ADDRESS=0.0.0.0`（容器部署由 `docker-compose.yml` 显式设置）
- `SPRING_PROFILES_ACTIVE=prod`（默认开启 `SECURITY_STRICT=true`）
- 显式设置 `SECURITY_PASSWORD`（至少 8 位强密码，且不能是 `admin123`）
- 显式设置 `SECURITY_JWT_SECRET`（至少 32 字节随机串）
- 按需设置 `SECURITY_ALLOWED_ORIGINS`（明确的前端来源）

严格模式下缺失或使用弱密码 / 开发密钥会直接拒绝启动。

## 其他默认关闭项

- `/flower/recognize?path=` 本地路径读取默认关闭；确需使用再设置 `FLOWER_ALLOW_LOCAL_PATH=true`
- `CODE_TOOL_ENABLED` 本地 Python 执行默认关闭；它不是安全沙箱，仅在可信环境开启
- `SHELL_TOOL_ENABLED` 本地 Shell 命令执行默认关闭；它不是安全沙箱，仅在可信环境开启
- 反向代理部署且确需识别客户端真实 IP 时，再设置 `RATE_LIMIT_TRUST_PROXY=true`

## 运维提示

- **本机调试不想登录**：保持默认 `SECURITY_ENABLED=false`（服务默认只监听 `127.0.0.1`）即可；若已开启鉴权，请勿在对外监听时关闭。
- **忘记管理员密码**：已有用户时设置 `SECURITY_RESET_PASSWORD=true` 重启，会重置为 `SECURITY_PASSWORD`（未设置则随机生成并在日志打印一次），重置后请关闭该开关。
- **多实例部署**：必须显式配置相同的 `SECURITY_JWT_SECRET`，否则各实例签发的 Token 不能互认。
