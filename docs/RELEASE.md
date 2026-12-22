# 发布清单（GitHub）

## 发布前检查

- [ ] `mvn test` 全部通过（JDK 21；318 用例，0 失败；无 Docker 时 4 个环境相关用例跳过）
- [ ] `start.bat` / `./start.sh` 可一键启动并打开工作台（未配置 Key 时首屏出现配置引导）
- [ ] 真实环境冒烟：启动 Qdrant + 应用，执行 `node scripts/e2e-qdrant.mjs` 全部通过
- [ ] `docker compose up -d --build` 可一键启动（应用 + MySQL + Qdrant）并访问工作台
- [ ] Swagger `/swagger-ui.html` 中文说明完整
- [ ] 不包含任何真实 API Key、数据库密码、`.env`、日志、`target`、`data`、`.idea`
- [ ] `git ls-files` 中无 `.idea/`、`.env`、`logs/`、`target/`；仓库历史中无真实密钥
- [ ] 公开文档与默认配置中不含个人本机路径或内网地址
- [ ] 不设置 `MYSQL_PASSWORD` 可直接启动（内存降级 + 启动 WARN 提醒）；配置 MySQL 后重启数据仍在
- [ ] 公网部署使用 `SPRING_PROFILES_ACTIVE=prod` 并配置强密码与 JWT 密钥
- [ ] README / README_EN 与实际功能一致

## 截图与演示物料

已放在 `docs/images/` 并在 README 引用：

- [x] 对话工作台首页（暖色欢迎页 + 示例问题）
- [x] 开发者控制台总览
- [x] 控制台「反馈与评测」页面
- [x] Swagger 中文接口文档
- [x] 查资料回答（带引用卡片，当前使用示例数据渲染，可用真实 Key 重新截图替换）
- [ ] 深度思考（思考步骤时间线，需要真实 Key 截图）
- [ ] 知识库资料弹窗（上传 + 分类）
- [x] 52 秒演示录屏（`docs/images/demo.gif` + 高清 `docs/images/demo.mp4`，真实前端交互 + 示例数据，可运行 `python scripts/record-demo.py` 重录）

## 仓库设置（GitHub）

- 公开仓库，选择 **MIT** 许可证（仓库已含 `LICENSE`）
- 发布前在本地执行 `git status` 确认没有待提交的 `target/`、`logs/`、`.env`、`.idea/`
- 新建远程仓库时**不要**勾选“Add a README / .gitignore / License”，避免首次推送冲突
- 首次推送前确认提交作者邮箱不是个人隐私邮箱（可用 GitHub noreply 邮箱）
- 仓库描述：`开源可自托管的中文 AI 问答与知识库工作台：RAG 2.0、深度思考任务流、拍照识别、多模型路由`
- Topics：`spring-boot` `spring-ai` `rag` `qdrant` `llm` `ai-agent` `knowledge-base` `chinese` `self-hosted` `java`
- 开启 Issues、Discussions；在 Settings → Security 中开启 Private vulnerability reporting
- 创建 Release：`v1.0.1`（当前推荐；`v1.0.0` 保留为最早的初始提交标签，不再移动），附更新说明与截图（可用 `CHANGELOG.md`）
- 推送后在 README 顶部补上 CI 与 Docker 工作流状态徽章（使用仓库实际 URL）
- 建议在 Settings → Branches 为 `main` 开启分支保护，要求 CI 通过后再合并

## 首发内容建议

- 标题方向：`开源一个可自托管的中文 AI 问答工作台：带引用、可深度思考、30 个拍照识别分支`
- 重点演示：一键本地启动、2 分钟示例资料体验、资料分类问答、深度思考步骤、评测看板
- 发布渠道：GitHub、V2EX、掘金、知乎、小红书 / B 站演示、Reddit r/LocalLLaMA、Hacker News
- 可附一张首屏引导图（未填 Key 时的“还差一步”提示），突出“上手就能用”

## 版本节奏

- `v1.0.0`：问答 / 知识库 / 深度思考 / 识别 / 反馈评测 / 控制台 / MySQL-内存双存储 / 一键启动
- `v1.0.1`：Spring Boot 4.2.1 / Spring AI 2.1.1 升级、开箱即用与安全默认改进、Spotless / JaCoCo / Testcontainers、技术文档与使用文档、启动脚本自动打开浏览器、CI 修复与 `latest` 镜像更新
- 后续：更多任务流工具、多用户权限增强、默认安全策略进一步收紧
