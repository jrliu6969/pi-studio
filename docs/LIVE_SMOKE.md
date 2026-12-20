# 真实 Key 端到端联调清单

前置：在 IDEA 里把 `DASHSCOPE_API_KEY` 配到 VM options（你已配置），启动应用。
下面命令假设 Key 已在应用进程环境变量里，curl 只调本地接口，不再传 Key。

> 会消耗真实模型额度（约 4~6 次调用），请确认账号可用。

## 0. 2026-12-18 实测结果（已用真实 Key 跑通）

联调发现并修复了两个**只在真实调用时才暴露**的致命问题：
1. **文本模型名失效**：`qwen4-35b-a3b` 在 DashScope 原生端点报 `url error`（仅兼容端点支持），
   已全部改为 `qwen-plus`（原生端点可用）。
2. **视觉链路失效**：`qwen-vl-max-latest` 无权限、`qwen-vl-plus` 已下线；且 Spring AI Alibaba 1.0.0.2
   合并 options 时会丢失 `multiModel=true`，识花错走文本端点。已改用 `qwen3-vl-plus` 并新增
   `DashScopeVisionClient` 直连多模态端点，绕开 SDK 缺陷。修复后识花耗时从 8s 超时降到 0.8s。

端到端实测（纯色测试图，用真实图片会得到真实花名）：

| 接口 | 结果 | 耗时 |
|---|---|---|
| `POST /flower/upload` | 200，"未知花卉"（纯色图符合预期） | 0.8s |
| `POST /profile/flower?name=月季` | 200，百科卡片字段齐全 | 4.2s |
| `POST /agent/chat` | 200，`getSystemStatus` 工具轨迹正确 | 3.6s |
| `GET /agent/sessions` | 会话已落库 | - |
| `POST /multimodal/flower-rag` | 200，联动结构正确 | 0.9s |
| `POST /multimodal/image-chat` | 200，正确识别图片主色 | 1.6s |
| `POST /multimodal/diagnose` | 200，纯色图正确提示无法诊断 | 3.9s |

> RAG2 问答需 Qdrant 在线（当前离线，按设计降级）；rerank 模型 `gte-rerank-v2` 已验证可用。

## 1. 端到端接口验证

```bash
BASE=http://localhost:8080

# 1) 识花（准备一张真实花卉图片；用纯色图会返回"未知/无法识别"，属预期）
curl -s "$BASE/flower/health"
curl -s -F "file=@/path/to/rose.jpg" -F "question=这是什么花？" "$BASE/flower/upload"

# 2) 知识库问答（需先入库一篇文档；organId=demo）
curl -s -F "file=@/path/to/rose-care.pdf" -F "organId=demo" "$BASE/rag/v2/ingest"
curl -s -H "Content-Type: application/json" \
  -d '{"question":"玫瑰如何养护？","organId":"demo"}' "$BASE/rag/v2/ask"

# 3) Agent 工具调用（带 sessionId 验证服务端记忆）
curl -s -H "Content-Type: application/json" \
  -d '{"question":"现在服务正常吗？","sessionId":"smoke-1"}' "$BASE/agent/chat"
curl -s "$BASE/agent/sessions"

# 4) 多模态识花联动（一次识花 + 一次知识库问答）
curl -s -F "file=@/path/to/rose.jpg" -F "organId=demo" "$BASE/multimodal/flower-rag"

# 5) 结构化百科卡片（新增）
curl -s "$BASE/profile/flower?name=%E6%9C%88%E5%AD%A3"
```

## 2. 检查点

| 检查项 | 期望 |
|---|---|
| 识花返回 `code=200`，data 含花名 | 真实图片能识别；纯色图返回"未知花卉"也算通过 |
| RAG2 返回 `answer` + `references` + `stages` | 引用带 filename/page/relevance |
| Agent 返回 `toolCalls` 轨迹 | 问"服务正常吗"应触发 `getSystemStatus` 工具 |
| `/agent/sessions` 出现 `smoke-1` | 服务端记忆已落库（内存模式重启后清空属预期） |
| 多模态返回 `flowerName` + `combinedAnswer` | 知识库未命中时应提示补充资料 |
| 百科卡片返回 JSON 字段 | name/latinName/family/toxicity/careTips 等字段齐全 |
| 所有响应 `traceId` 非空 | 全链路追踪贯通 |

## 3. 重启后复验持久化

业务数据统一落在 MySQL（启动前设置 `MYSQL_PASSWORD`），重启应用后验证：

```bash
curl -s "$BASE/agent/sessions"     # 会话应保留
curl -s "$BASE/rag/docs?page=1&size=10"  # 入库文档元数据应保留
```

## 4. 常见问题

- 识花 401/403：Key 无效或无视觉模型权限。默认 `FLOWER_MODEL=qwen3-vl-plus`（已验证可用）；无权限时到百炼控制台开通该模型，或换成账号有权限的其他视觉模型。
- RAG 空引用：Qdrant 离线或文档未入库；`/rag/v2/status` 看状态。
- 百科卡片解析失败：日志会有 `[百科卡片] JSON 解析失败`，返回文本摘要降级，不影响服务。
