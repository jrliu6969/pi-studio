<div align="center">

# PI Studio

**Turn your documents into a Chinese Q&A assistant that cites its sources**

Open-source, self-hostable AI Q&A and knowledge-base workbench  
Conversational · Streaming · Source citations · Category-scoped retrieval · Deep thinking · Photo recognition

[![Java 21](docs/images/badges/java.svg)](pom.xml)
[![Spring Boot 4.2](docs/images/badges/spring-boot.svg)](pom.xml)
[![License MIT](docs/images/badges/license.svg)](LICENSE)
[![Self-hosted](docs/images/badges/self-hosted.svg)](#quick-start)

[![CI](https://github.com/jrliu6969/pi-studio/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/jrliu6969/pi-studio/actions/workflows/ci.yml)
[![Docker](https://github.com/jrliu6969/pi-studio/actions/workflows/docker.yml/badge.svg?branch=main)](https://github.com/jrliu6969/pi-studio/actions/workflows/docker.yml)
[![CodeQL](https://github.com/jrliu6969/pi-studio/actions/workflows/codeql.yml/badge.svg?branch=main)](https://github.com/jrliu6969/pi-studio/actions/workflows/codeql.yml)

[Quick start](#quick-start) · [Features](#what-you-get) · [Configuration](#configuration) · [FAQ](#faq) · [Docs](#documentation)

</div>

![PI Studio chat workbench](docs/images/workbench-home.png)

> More than a chat wrapper: drop PDF / Word / Markdown files into the knowledge base and get answers **with traceable citations**. It admits when the context is insufficient, and deep thinking shows its plan, retrieval, draft, self-check and revision steps.

## Why PI Studio

- **Traceable answers**: expandable references; RAG 2.0 marks citations with 【1】【2】 that map back to source snippets.
- **Honest when unsure**: says “根据已知信息无法回答” when context is missing; deep thinking self-checks and revises when issues are found.
- **Category-scoped retrieval**: tag documents by category when uploading, then choose which categories to search from the composer.
- **More than chat**: photo recognition (30 branches), OCR for scanned PDFs, tool-calling Agent and multimodal Q&A.
- **Feedback loop**: like / dislike on every answer, turn dislikes into eval cases, and view hit rate, relevance, faithfulness and latency in the console.
- **Easy to self-host**: MySQL is optional (falls back to local memory with a startup WARN); Qdrant can be offline for direct answers; switch between DashScope / OpenAI-compatible endpoints / local Ollama via config.

## Quick Start

You need **JDK 21 (LTS)** and **Maven 3.6+** for local startup. MySQL 8 and Qdrant are optional; Docker Compose is the easiest way if you do not have a JDK.

### Option A: one-command script (no Docker)

- **Windows**: double-click `start.bat`
- **macOS / Linux / Git Bash**: run `./start.sh`

The script checks your JDK version and creates `.env` from `.env.example` on first run. Open <http://localhost:8080/>, fill in `DASHSCOPE_API_KEY` in `.env`, then run it again to chat. The app also starts without an API key and shows a setup hint on the welcome screen.

### Option B: Docker Compose (app + MySQL + Qdrant)

```bash
cp .env.example .env
# edit .env: set DASHSCOPE_API_KEY and MYSQL_PASSWORD
docker compose up -d --build
```

### Storage & dependencies

- **MySQL (optional)**: defaults to `localhost:3306/pi_studio` (user `pi_studio`). Without `MYSQL_PASSWORD` or when MySQL is unreachable, PI Studio temporarily uses local memory and logs a prominent WARN at startup (data is lost on restart; `/actuator/health` shows `storage.backend=memory`). See [docs/MYSQL.md](docs/MYSQL.md) for the full schema SQL (also in `src/main/resources/db/schema.sql`, auto-executed on startup) and setup steps.
- **Qdrant (optional for direct answers)**: run `docker run -d --name qdrant -p 6333:6333 -p 6334:6334 qdrant/qdrant:v1.18.3` or install the Qdrant binary. Retrieval modes need Qdrant; direct answers work without it.
- **Secrets**: keys and DB passwords are read only from environment variables or a local `.env` (ignored by git). They are never written to logs or returned by APIs.

### Two-minute tour

1. Open <http://localhost:8080/> and click “知识库资料” at the bottom-left.
2. Upload `samples/制度流程/差旅报销.md` with category `制度流程`, and `samples/养护手册/月季养护.md` with category `养护手册`.
3. Choose category `制度流程` under “资料范围”, pick “查资料回答”, and ask: `知识库里关于报销流程是怎么规定的？` Expand “参考了 N 份资料” to inspect citations.
4. Switch to “深度思考” and ask a complex question to see the step timeline.
5. Rate an answer and open the developer console → “反馈与评测” to view stats and run an evaluation.

## Entry points

| Entry | URL | Purpose |
|---|---|---|
| Chat workbench (recommended) | <http://localhost:8080/> | Everyday Q&A with citations |
| Task-flow workbench | <http://localhost:8080/task.html> | Plan → retrieve / run tools → draft → self-check → final answer |
| Developer console | <http://localhost:8080/console.html> | Knowledge base, recognition, Agent, multimodal, feedback & evaluation, system status |
| Swagger (Chinese) | <http://localhost:8080/swagger-ui.html> | Browse and try every API |
| Lightweight API catalog | <http://localhost:8080/api-docs> | JSON endpoint list |

## What You Get

| Area | Highlights |
|---|---|
| **Chat workbench** | Persistent multi-turn conversations, streaming with stop, Markdown, collapsible citations, copy, feedback, rename/delete |
| **Four answer modes** | Direct answer (no retrieval), retrieval-augmented answer, deep retrieval (hybrid BM25 + vector + rerank + parent-child chunks), deep thinking (plan → retrieve → draft → self-check → revise) |
| **Knowledge base** | PDF / Word / TXT / MD / HTML upload, OCR for scanned PDFs, async ingest jobs, per-document delete, dedupe, categories and multi-select scope |
| **RAG 2.0** | Vector + BM25 recall, RRF fusion, optional query rewrite, rerank, parent-chunk expansion, citations |
| **Photo recognition** | 30 fine-grained branches across flowers/plants, animals and objects; flower × knowledge-base linking; multi-image Q&A and diagnosis |
| **Agent & multimodal** | Tool calling with full traces; image chat, diagnosis, OCR |
| **Evaluation & feedback** | Built-in 20-case eval set, custom cases and category-scoped eval, dislike-to-eval candidates, hit rate / relevance / faithfulness / latency |
| **Providers & storage** | DashScope (default) / OpenAI-compatible (DeepSeek, Kimi, …) / Ollama; MySQL or local memory |
| **Operations** | traceId, structured logs, Actuator health/metrics, rate limits, answer cache, budget guard, Chinese Swagger, JWT auth (off by default; enable for public deployments) |

## Configuration

See [.env.example](.env.example) for the full list. `.env` in the project root is loaded automatically by both local startup and Docker Compose.

| Variable | Default | Purpose |
|---|---|---|
| `DASHSCOPE_API_KEY` | placeholder | DashScope API key (default provider) |
| `AI_PROVIDER` | `dashscope` | `dashscope` / `openai` / `ollama` |
| `AI_CHAT_MODEL` / `AI_VISION_MODEL` / `AI_EMBEDDING_MODEL` | `qwen-plus` / `qwen3-vl-plus` / `text-embedding-v3` | Model names |
| `OPENAI_API_KEY` / `OPENAI_BASE_URL` | empty / OpenAI | OpenAI-compatible endpoint (e.g. DeepSeek) |
| `OLLAMA_BASE_URL` | `http://localhost:11434` | Local Ollama endpoint |
| `QDRANT_HOST` / `QDRANT_PORT` / `QDRANT_COLLECTION` | `localhost` / `6334` / `pi_studio` | Qdrant connection |
| `STORE_TYPE` / `STORE_FALLBACK_MEMORY` | `auto` / `true` | MySQL first; fall back to local memory when unavailable |
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_DATABASE` / `MYSQL_USERNAME` | `localhost` / `3306` / `pi_studio` / `pi_studio` | MySQL connection |
| `MYSQL_PASSWORD` | unset | DB password (env / local `.env` only, never logged) |
| `SECURITY_ENABLED` / `SECURITY_STRICT` | `false` / `false` | JWT auth; use `SPRING_PROFILES_ACTIVE=prod` for public deployments |
| `CODE_TOOL_ENABLED` | `false` | Optional local Python calculation tool (not a sandbox) |

Switch provider example (DeepSeek): `AI_PROVIDER=openai OPENAI_API_KEY=sk-xxx OPENAI_BASE_URL=https://api.deepseek.com AI_CHAT_MODEL=deepseek-chat`.

## Testing

```bash
# Unit tests (mocked, no external services needed)
mvn test

# Real Qdrant + model end-to-end regression (app + Qdrant running)
node scripts/e2e-qdrant.mjs

# Generic document-folder regression (first-level folders become categories)
DOCS_DIR=./samples node scripts/e2e-docs.mjs
```

## FAQ

**Can I start without an API key?**  
Yes. The app starts and shows a setup hint; fill `DASHSCOPE_API_KEY` in `.env` (or switch to local Ollama with `AI_PROVIDER=ollama`) to start chatting. Direct answers also work without Qdrant.

**What happens without MySQL?**  
PI Studio falls back to local memory and logs a prominent WARN; conversations, accounts and feedback are lost on restart. See [docs/MYSQL.md](docs/MYSQL.md).

**Is it safe to expose to the internet?**  
Not with defaults. Authentication is off by default for local convenience (`SECURITY_ENABLED=false`), and the service listens on all interfaces. For any shared or public deployment use `SPRING_PROFILES_ACTIVE=prod`, set a strong `SECURITY_PASSWORD` and a random `SECURITY_JWT_SECRET` (32+ bytes), and configure `SECURITY_ALLOWED_ORIGINS`. The optional Shell / Python tools are disabled by default and are not sandboxes.

**How do I add my own domain documents?**  
Upload them by category in the knowledge base and pick the categories per question. See [docs/DOMAIN_PACK.md](docs/DOMAIN_PACK.md) for the checklist and [docs/PMP_KB_GUIDE.md](docs/PMP_KB_GUIDE.md) for a worked example (both in Chinese).

**Which Spring Boot / Spring AI versions are used?**  
The current baseline is Spring Boot 4.2.1 / Spring AI 2.1.1 / Spring AI Alibaba 2.1.0.1 (JDK 21 LTS), all within their official open-source support windows; v1.0.0 was based on the now end-of-life Spring Boot 3.4 line. Dependabot tracks patch and minor updates; major upgrades are evaluated manually.

## Roadmap

- [x] Chat workbench, unified Q&A, streaming, citations, conversation memory
- [x] Categories and category-scoped retrieval
- [x] Deep-thinking task flow (plan / retrieve / draft / self-check / revise)
- [x] Feedback & evaluation dashboard, dislike-to-eval-case
- [x] Photo recognition (30 fine-grained branches)
- [x] Task-flow workbench with optional local Python / Shell tools
- [x] MySQL / in-memory dual storage with startup warnings
- [x] Domain pack template and PMP knowledge-base worked example
- [x] Upgraded to a supported baseline (Spring Boot 4.2 / Spring AI 2.1)
- [ ] Demo video and more screenshots

## Contributing

Issues and PRs are welcome. Please run `mvn test` before submitting; see [CONTRIBUTING.md](CONTRIBUTING.md) and [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

## Documentation

- [docs/STARTUP.md](docs/STARTUP.md) — local / IDEA / Docker startup and troubleshooting (Chinese)
- [docs/MYSQL.md](docs/MYSQL.md) — MySQL & memory storage, full schema SQL, backup and troubleshooting (Chinese)
- [docs/ENGINEERING.md](docs/ENGINEERING.md) — observability, caching, rate limits and auth (Chinese)
- [docs/DOMAIN_PACK.md](docs/DOMAIN_PACK.md) — vertical domain pack template (Chinese)
- [docs/PMP_KB_GUIDE.md](docs/PMP_KB_GUIDE.md) — worked example: building a domain knowledge base (Chinese)
- [docs/RELEASE.md](docs/RELEASE.md) — release checklist (Chinese)
- [CHANGELOG.md](CHANGELOG.md) · [SECURITY.md](SECURITY.md) · [CONTRIBUTING.md](CONTRIBUTING.md) · [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)

## License

[MIT](LICENSE)