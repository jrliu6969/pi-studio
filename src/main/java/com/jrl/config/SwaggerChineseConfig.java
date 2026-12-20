package com.jrl.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.tags.Tag;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger / OpenAPI 中文说明：为所有接口补充中文分组、标题、描述与参数说明，
 * 避免 Swagger UI 直接展示英文方法名造成理解成本。
 */
@Configuration
public class SwaggerChineseConfig {

    private record Doc(String tag, String summary, String description) {}

    private static final List<String> TAG_ORDER = List.of(
            "统一问答",
            "会话管理",
            "反馈与评测",
            "知识库",
            "RAG 问答",
            "RAG 2.0",
            "AI Agent",
            "拍照识别",
            "多模态",
            "文档管理",
            "异步入库",
            "缓存与用量",
            "登录鉴权",
            "用户管理",
            "系统信息");

    private static final Map<String, String> TAG_DESCRIPTIONS = Map.ofEntries(
            Map.entry("统一问答", "对话工作台使用：支持直接回答、查资料回答、仔细查资料、深度思考四种模式，自动保存会话与引用"),
            Map.entry("会话管理", "问答会话的新建、列表、详情、重命名与删除"),
            Map.entry("反馈与评测", "收集对回答的“有用 / 不太准”反馈，并运行评测集量化检索命中率、答案相关性、忠实度与耗时"),
            Map.entry("知识库", "资料分类与知识范围查询，用于问答时选择参考资料"),
            Map.entry("RAG 问答", "传统检索增强问答：上传文档入库、检索并基于资料回答（支持按资料分类过滤）"),
            Map.entry("RAG 2.0", "新一代检索问答：向量 + BM25 混合召回、RRF 融合、父子切片、引用溯源与重排"),
            Map.entry("AI Agent", "模型自主调用识花、知识库检索、系统状态等工具并返回调用轨迹"),
            Map.entry("拍照识别", "花卉植物 / 动物 / 物品三大领域 30 个细化分支的结构化图像识别"),
            Map.entry("多模态", "识花联动知识库、图片问答、多图病害诊断与视觉场景模板"),
            Map.entry("文档管理", "知识库文档上传入库、资料分类管理与文档治理"),
            Map.entry("异步入库", "大文档/扫描件解析与向量化耗时较长，可提交异步入库任务后轮询进度"),
            Map.entry("缓存与用量", "答案缓存、识花缓存统计与清理，以及应用侧 AI 调用额度统计"),
            Map.entry("登录鉴权", "登录签发 Bearer Token、查询当前用户与退出登录"),
            Map.entry("用户管理", "管理员维护平台账号（需要管理员权限）"),
            Map.entry("系统信息", "服务健康检查、花卉百科与语音能力说明"),
            Map.entry("其他接口", "其他辅助接口"));

    private static final Map<String, String> PARAM_DESCRIPTIONS = Map.ofEntries(
            Map.entry("question", "用户提出的问题"),
            Map.entry("sessionId", "会话 ID；不传则自动创建新会话"),
            Map.entry("organId", "知识库/机构标识（可选，用于机构隔离）"),
            Map.entry("categories", "只在这些资料分类中检索（可多选；不传表示全部资料）"),
            Map.entry("category", "资料分类名称，如：通用、养护手册、制度流程（不传默认“通用”）"),
            Map.entry("mode", "问答模式：basic 直接回答 / advanced 查资料回答 / rag2 仔细查资料 / deep 深度思考"),
            Map.entry("history", "历史对话数组，元素格式：{\"role\":\"user|assistant\",\"content\":\"...\"}"),
            Map.entry("file", "上传的图片或文档文件"),
            Map.entry("files", "多张图片（最多 6 张）"),
            Map.entry("path", "服务端本地图片路径"),
            Map.entry("name", "名称（花名等）"),
            Map.entry("domain", "识别领域：flower 花卉植物 / animal 动物 / object 物品"),
            Map.entry("branch", "识别细化分支标识（可通过 /recognition/catalog 查询）"),
            Map.entry("docId", "文档 ID"),
            Map.entry("page", "页码，从 1 开始"),
            Map.entry("size", "每页条数，范围 1~100"),
            Map.entry("limit", "返回条数上限或评测题目数量上限"),
            Map.entry("rating", "反馈类型：up 表示有用，down 表示不太准"),
            Map.entry("reason", "反馈原因（可选）"),
            Map.entry("title", "会话标题"),
            Map.entry("jobId", "异步入库任务 ID"),
            Map.entry("id", "会话 ID"),
            Map.entry("topK", "返回条数"),
            Map.entry("scene", "视觉场景：flower / disease / general"),
            Map.entry("username", "用户名"),
            Map.entry("password", "密码"),
            Map.entry("roles", "角色列表，如 ROLE_ADMIN、ROLE_USER"));

    private static final Map<String, Doc> DOCS = buildDocs();

    private static Map<String, Doc> buildDocs() {
        Map<String, Doc> m = new LinkedHashMap<>();
        // 统一问答
        m.put(
                "POST /chat/ask",
                new Doc(
                        "统一问答",
                        "统一问答（非流式）",
                        "按模式回答问题并自动保存会话。mode=basic 直接回答（不查资料）；advanced 查资料回答；rag2 仔细查资料；deep 深度思考。可通过 categories 限定参考资料分类。"));
        m.put(
                "POST /chat/stream",
                new Doc(
                        "统一问答",
                        "统一流式问答（SSE）",
                        "流式输出事件流：meta 元信息、step 思考步骤、references 参考资料、delta 文本增量、done 完成、error 错误。"));
        // 会话
        m.put("GET /conversations", new Doc("会话管理", "会话列表", "按最近更新时间倒序返回会话摘要。"));
        m.put("POST /conversations", new Doc("会话管理", "新建会话", "创建一个空会话，可传入标题。"));
        m.put("GET /conversations/{id}", new Doc("会话管理", "获取会话详情", "返回会话全部消息、引用与模式信息。"));
        m.put("POST /conversations/{id}/title", new Doc("会话管理", "重命名会话", "修改会话标题。"));
        m.put("DELETE /conversations/{id}", new Doc("会话管理", "删除会话", "删除指定会话，不可恢复。"));
        // 反馈
        m.put("POST /feedback", new Doc("反馈与评测", "提交反馈与评测", "对某条回答点赞（up）或点踩（down），可附带原因、会话与消息定位。"));
        m.put("GET /feedback/stats", new Doc("反馈与评测", "反馈统计", "返回总反馈数、点赞/点踩数、好评率与按问答模式分布。"));
        m.put("GET /feedback/list", new Doc("反馈与评测", "反馈明细", "按时间倒序返回反馈记录。"));

        m.put(
                "POST /eval/run",
                new Doc("反馈与评测", "运行质量评测", "用内置或自定义题目运行真实检索+问答链路，统计检索命中率、答案相关性、忠实度代理指标与平均耗时。每题会消耗一次模型调用，默认只跑 3 题。"));
        m.put("GET /eval/latest", new Doc("反馈与评测", "最近一次评测报告", "返回最近一次评测的汇总指标与逐题结果。"));
        m.put("GET /eval/candidates", new Doc("反馈与评测", "差评转评测候选", "把用户点踩的反馈问题整理成评测候选题，便于沉淀为回归评测集。"));
        // 知识库
        m.put("GET /knowledge/categories", new Doc("知识库", "资料分类列表", "按分类聚合已入库文档数量与切片数量，供问答时选择要参考的资料范围。"));
        // RAG 问答
        m.put("POST /rag/ask", new Doc("RAG 问答", "基础 RAG 问答", "基于知识库向量检索回答问题，按租户限流。"));
        m.put("POST /rag/advanced/ask", new Doc("RAG 问答", "高级 RAG 问答", "检索知识库并由模型结合资料回答，答案与引用分离，可按资料分类过滤。"));
        m.put("POST /rag/advanced/ask/stream", new Doc("RAG 问答", "高级 RAG 流式问答（SSE）", "流式返回引用帧与逐段回答文本。"));
        m.put(
                "POST /rag/advanced/ingest",
                new Doc("RAG 问答", "上传文档入库", "解析 PDF/Word/TXT/MD/HTML 文档并切片向量化；扫描件 PDF 自动 OCR；可指定资料分类。"));
        m.put("DELETE /rag/advanced/documents", new Doc("RAG 问答", "删除机构全部文档", "删除指定机构下的全部知识库文档、索引与登记信息。"));
        // RAG2
        m.put(
                "POST /rag/v2/ask",
                new Doc("RAG 2.0", "RAG 2.0 混合检索问答", "向量 + BM25 双路召回、RRF 融合、父子切片回填与 Rerank 重排，返回引用与检索轨迹。"));
        m.put("POST /rag/v2/ingest", new Doc("RAG 2.0", "RAG 2.0 父子切片入库", "将文档切分为子切片（精准命中）与父切片（提供完整上下文），可指定资料分类。"));
        m.put("POST /rag/v2/reindex", new Doc("RAG 2.0", "重建 BM25 索引", "从向量库重新构建指定租户或全部租户的关键词索引。"));
        m.put("GET /rag/v2/status", new Doc("RAG 2.0", "RAG 2.0 能力状态", "查看查询改写、父子切片、重排等开关与索引规模。"));
        // Agent
        m.put("POST /agent/chat", new Doc("AI Agent", "Agent 对话", "模型自主判断并调用工具完成请求，返回答案与工具调用轨迹。"));
        m.put("POST /agent/chat/stream", new Doc("AI Agent", "Agent 流式对话（SSE）", "流式返回模型回答文本。"));
        m.put("GET /agent/sessions", new Doc("AI Agent", "Agent 会话列表", "列出服务端记忆的 Agent 会话及轮数。"));
        m.put("DELETE /agent/sessions", new Doc("AI Agent", "清空 Agent 会话", "删除指定 sessionId 的会话记忆。"));
        m.put("GET /agent/sessions/history", new Doc("AI Agent", "Agent 会话历史", "读取指定会话的历史消息。"));
        m.put("GET /agent/status", new Doc("AI Agent", "Agent 开关状态", "查看 Agent 是否启用。"));
        // 拍照识别
        m.put("GET /recognition/catalog", new Doc("拍照识别", "识别领域与细化分支目录", "返回花卉植物 / 动物 / 物品三大领域及 30 个细化分支。"));
        m.put(
                "POST /recognition/{domain}",
                new Doc("拍照识别", "拍照识别（分支可选）", "按领域识别图片，可通过 branch 参数指定细化分支；结果优先返回结构化 JSON 字段。"));
        m.put("POST /recognition/{domain}/{branch}", new Doc("拍照识别", "拍照识别（指定分支）", "按领域与细化分支识别图片，并返回结构化字段、原始答案与缓存标记。"));
        // 多模态
        m.put("POST /multimodal/flower-rag", new Doc("多模态", "识花联动知识库", "识别花名后自动检索知识库，一次返回花卉识别结果、养护/毒性说明与引用来源。"));
        m.put("POST /multimodal/image-chat", new Doc("多模态", "单图通用问答", "按场景模板（识花/病害/通用）对单张图片进行问答。"));
        m.put("POST /multimodal/diagnose", new Doc("多模态", "多图对比与病害诊断", "上传多张图片进行对比诊断，最多 6 张，成本随图片数量增加。"));
        m.put("GET /multimodal/scenes", new Doc("多模态", "视觉场景模板清单", "查看可用的视觉场景模板、默认问题与系统提示。"));
        // 文档管理/异步
        m.put("GET /rag/docs", new Doc("文档管理", "文档列表", "分页查看已入库文档的元数据，可按机构与资料分类过滤。"));
        m.put("DELETE /rag/docs", new Doc("文档管理", "删除单篇文档", "按文档 ID 删除向量切片、元数据与对应的关键词索引。"));
        m.put("POST /rag/ingest/async", new Doc("异步入库", "提交异步文档入库任务", "立即返回任务 ID，后台完成解析、OCR 与向量化；可指定资料分类。"));
        m.put(
                "GET /rag/ingest/jobs/{jobId}",
                new Doc("异步入库", "查询入库任务状态", "查看任务状态（QUEUED/RUNNING/SUCCESS/FAILED）、结果与错误信息。"));
        m.put("GET /rag/ingest/jobs", new Doc("异步入库", "入库任务列表", "按创建时间倒序查看最近的入库任务。"));
        // 缓存与用量
        m.put("GET /cache/stats", new Doc("缓存与用量", "缓存统计", "查看答案缓存、语义缓存与识花缓存的容量与命中率。"));
        m.put("DELETE /cache/clear", new Doc("缓存与用量", "清空缓存", "清空答案缓存、语义缓存与识花缓存。"));
        m.put("GET /usage/today", new Doc("缓存与用量", "今日用量统计", "查看今日 AI 调用次数、估算 token、失败次数与预算占用（应用侧估算）。"));
        m.put("GET /usage/status", new Doc("缓存与用量", "额度告警状态", "查看今日预算使用百分比、是否告警或超限。"));
        m.put("DELETE /usage/reset", new Doc("缓存与用量", "重置今日统计", "清空当日调用计数（运维/测试用）。"));
        // 登录鉴权
        m.put("POST /api/auth/login", new Doc("登录鉴权", "登录", "用户名密码校验通过后签发 Bearer Token。"));
        m.put("GET /api/auth/me", new Doc("登录鉴权", "当前登录用户", "返回当前 Token 对应的用户名与角色；未登录返回业务码 401。"));
        m.put("POST /api/auth/logout", new Doc("登录鉴权", "退出登录", "将当前 Token 加入黑名单，使其立即失效。"));
        m.put("GET /api/auth/status", new Doc("登录鉴权", "鉴权模式与登录态", "查看当前是强制鉴权还是显式关闭放行，以及是否已登录（始终公开）。"));
        m.put("GET /api/auth/users", new Doc("用户管理", "用户列表", "列出平台用户名与账号数量。"));
        m.put("POST /api/auth/users", new Doc("用户管理", "创建用户（需管理员）", "创建新账号，可指定角色列表（默认 ROLE_USER）。"));
        m.put("DELETE /api/auth/users", new Doc("用户管理", "删除用户（需管理员）", "按用户名删除账号。"));
        // 其他
        m.put("GET /flower/recognize", new Doc("拍照识别", "本地路径识花", "让服务端读取指定路径的图片并识别花卉品种（开发者/本地调试用）。"));
        m.put("POST /flower/upload", new Doc("拍照识别", "上传图片识花", "上传花卉图片识别品种，支持附加问题、结果缓存与失败熔断。"));
        m.put("GET /flower/health", new Doc("系统信息", "服务健康检查", "返回 OK 表示服务可用。"));
        m.put("GET /flower/cache/stats", new Doc("缓存与用量", "识花缓存条目数", "查看识花结果缓存当前条目数量。"));
        m.put("DELETE /flower/cache/clear", new Doc("缓存与用量", "清空识花缓存", "清空识花结果缓存。"));
        m.put("GET /profile/flower", new Doc("系统信息", "花卉百科卡片", "根据花名生成结构化百科卡片（学名、科属、毒性、养护建议等），消耗一次文本模型调用。"));
        m.put("GET /profile/speech/status", new Doc("系统信息", "语音能力状态", "返回浏览器语音输入/朗读能力说明，服务端 ASR/TTS 默认未启用。"));
        m.put("GET /api-docs", new Doc("系统信息", "轻量接口目录 JSON", "返回按分组整理的结构化接口清单（Swagger 不在离线环境时的备用目录）。"));
        m.put(
                "GET /system/readiness",
                new Doc("系统信息", "首次使用就绪状态", "返回是否已配置模型 Key、当前存储模式（MySQL/内存）与文档数量，用于工作台首次使用引导；不返回任何密钥内容。"));
        return m;
    }

    @Bean
    public OpenApiCustomizer chineseDescriptionCustomizer() {
        return openApi -> applyChineseDescriptions(openApi);
    }

    @SuppressWarnings("unchecked")
    private void applyChineseDescriptions(OpenAPI openApi) {
        if (openApi.getPaths() == null) {
            return;
        }
        Set<String> usedTags = new LinkedHashSet<>();
        openApi.getPaths().forEach((path, pathItem) -> {
            if (pathItem == null) {
                return;
            }
            pathItem.readOperationsMap().forEach((method, operation) -> {
                String key = method.name() + " " + path;
                Doc doc = DOCS.get(key);
                if (doc == null) {
                    doc = DOCS.get(key.replaceAll("/$", ""));
                }
                if (doc != null) {
                    operation.setSummary(doc.summary());
                    operation.setDescription(doc.description());
                    operation.setTags(List.of(doc.tag()));
                    usedTags.add(doc.tag());
                } else {
                    operation.setTags(List.of("其他接口"));
                    usedTags.add("其他接口");
                }
                if (operation.getParameters() != null) {
                    for (Parameter p : operation.getParameters()) {
                        String desc = PARAM_DESCRIPTIONS.get(p.getName());
                        if (desc != null) {
                            p.setDescription(desc);
                        }
                    }
                }
            });
        });
        List<Tag> tags = new ArrayList<>();
        for (String name : TAG_ORDER) {
            if (usedTags.contains(name)) {
                tags.add(new Tag().name(name).description(TAG_DESCRIPTIONS.getOrDefault(name, name)));
            }
        }
        for (String name : usedTags) {
            if (!TAG_ORDER.contains(name)) {
                tags.add(new Tag().name(name).description(TAG_DESCRIPTIONS.getOrDefault(name, name)));
            }
        }
        openApi.setTags(tags);
    }
}
