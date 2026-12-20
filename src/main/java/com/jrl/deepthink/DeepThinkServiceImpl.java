package com.jrl.deepthink;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.conversation.ChatStreamEvent;
import com.jrl.observability.AiUsageMeter;
import com.jrl.rag2.HybridRetriever;
import com.jrl.util.CategoryUtil;
import com.jrl.util.HashUtil;
import com.jrl.util.TenantValidator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * 深度思考实现（不执行任何系统命令）：
 * 拆解问题 → 检索知识库 → 撰写初稿 → 自我检查/修正 → 输出最终答案。
 * 每一步通过 ChatStreamEvent.step 实时告知前端，便于展示思考过程。
 */
@Service
public class DeepThinkServiceImpl implements DeepThinkService {

    private static final Logger logger = LoggerFactory.getLogger(DeepThinkServiceImpl.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String PLAN_SYSTEM = """
            你是严谨的问题分析助手。请把用户问题拆解成 2-4 个需要依次弄清楚的小问题或思考角度，
            用来指导后续查资料与回答。小问题要具体、可回答，不要重复。
            如果问题需要精确计算或数据处理，可以附带一段简短 Python 代码（只输出计算结果，不要读写外部文件或访问网络），
            不需要则 python 字段留空字符串。
            如果问题需要查询本机环境信息（如操作系统、Java/Python 版本、磁盘/目录、进程等只读命令），
            可以附带一段简短 Shell 命令；禁止任何删除、格式化、网络下载、提权或破坏性操作，
            不需要则 shell 字段留空字符串。
            只输出一个 JSON 对象，不要 markdown 代码块、不要解释：
            {"steps":["第一个小问题","第二个小问题"],"python":"","shell":""}
            """;

    private static final String DRAFT_SYSTEM = """
            你是严谨的中文问答助手。请结合提供的检索资料回答用户问题。
            要求：
            1. 先直接给出结论，再分点说明理由或步骤；
            2. 使用资料中的信息时在句末标注【1】【2】对应编号；
            3. 资料不足或不确定时明确说明，不要编造；
            4. 语言自然、简洁，不要出现“作为AI”之类的套话；
            5. 如果提供了最近对话，结合上下文理解指代（如“它”“那冬天呢”）。
            """;

    private static final String VERIFY_SYSTEM = """
            你是严格的审稿人。请检查“初稿”是否准确回答了用户问题、是否与检索资料一致、是否存在编造或无依据断言。
            只输出一个 JSON 对象，不要 markdown 代码块、不要解释：
            {"issues":["发现的问题（没有则为空数组）"],"answer":"修正后的完整答案（初稿没问题则留空）"}
            只有在确实需要修改时才填写 answer；不要因为措辞偏好重写。
            """;

    private static final String REVISE_SYSTEM = """
            你是严谨的中文问答助手。请根据审稿意见和检索资料修订答案：
            1. 直接输出修订后的完整答案，不要解释修改过程；
            2. 使用资料中的信息时标注【1】【2】对应编号；
            3. 资料仍不足以支撑结论时明确说明，不要编造。
            """;

    private final ChatClient chatClient;
    private final ModelOptionsFactory optionsFactory;
    private final HybridRetriever retriever;
    private final ExecutorService executor;

    @Autowired(required = false)
    private AiUsageMeter usageMeter;

    @Autowired(required = false)
    private CodeExecutionService codeExecutionService;

    @Autowired(required = false)
    private ShellCommandService shellCommandService;

    @Value("${app.deep-think.max-plan-steps:4}")
    private int maxPlanSteps;

    @Value("${app.deep-think.max-evidence:6}")
    private int maxEvidence;

    /** 自我检查发现问题且未直接给出修正版时的最大补充查证/修订轮数。 */
    @Value("${app.deep-think.max-revision-rounds:1}")
    private int maxRevisionRounds;

    public DeepThinkServiceImpl(
            ChatClient.Builder builder,
            ModelOptionsFactory optionsFactory,
            HybridRetriever retriever,
            @Qualifier("aiCallExecutor") ExecutorService executor) {
        this.chatClient = builder.build();
        this.optionsFactory = optionsFactory;
        this.retriever = retriever;
        this.executor = executor;
    }

    @Override
    public Flux<ChatStreamEvent> think(String question, String organId, List<String> categories) {
        return think(question, organId, categories, List.of());
    }

    @Override
    public Flux<ChatStreamEvent> think(
            String question, String organId, List<String> categories, List<Map<String, String>> history) {
        return Flux.defer(() -> {
            if (question == null || question.isBlank()) {
                return Flux.just(ChatStreamEvent.error(null, "问题不能为空"));
            }
            final String tenant;
            final List<String> cats;
            try {
                tenant = TenantValidator.validateOrEmpty(organId);
                cats = CategoryUtil.normalizeList(categories);
            } catch (IllegalArgumentException e) {
                return Flux.just(ChatStreamEvent.error(null, e.getMessage()));
            }
            List<Map<String, String>> safeHistory = history == null ? List.of() : new ArrayList<>(history);
            Sinks.Many<ChatStreamEvent> sink = Sinks.many().unicast().onBackpressureBuffer();
            AtomicBoolean cancelled = new AtomicBoolean(false);
            Runnable task = () -> runThink(question.trim(), tenant, cats, safeHistory, sink, cancelled);
            try {
                ExecutorService ex = executor;
                if (ex != null) {
                    ex.execute(task);
                } else {
                    ForkJoinPool.commonPool().execute(task);
                }
            } catch (RuntimeException e) {
                return Flux.just(ChatStreamEvent.error(null, "深度思考服务繁忙，请稍后重试"));
            }
            return sink.asFlux().doOnCancel(() -> cancelled.set(true));
        });
    }

    private void runThink(
            String question,
            String tenant,
            List<String> categories,
            List<Map<String, String>> history,
            Sinks.Many<ChatStreamEvent> sink,
            AtomicBoolean cancelled) {
        try {
            if (usageMeter != null) {
                usageMeter.ensureAllowed();
            }
            // ① 拆解问题（携带最近对话，保证“那冬天呢”这类追问能正确理解）
            emit(sink, cancelled, ChatStreamEvent.step("plan", "拆解问题", "running", null));
            PlanResult planResult = plan(question, history);
            List<String> subQuestions = planResult.steps();
            String planDetail = subQuestions.size() > 1
                    ? "拆成 " + subQuestions.size() + " 个思考角度：" + String.join("；", subQuestions)
                    : "按原问题继续思考";
            emit(sink, cancelled, ChatStreamEvent.step("plan", "拆解问题", "done", clip(planDetail, 240)));

            // ①b 可选：执行本地 Python 计算（需显式开启，默认关闭）
            String codeOutput = "";
            if (planResult.python() != null && !planResult.python().isBlank()) {
                if (codeExecutionService == null || !codeExecutionService.isEnabled()) {
                    emit(
                            sink,
                            cancelled,
                            ChatStreamEvent.step(
                                    "code", "代码计算", "done", "检测到需要计算，但代码工具未启用（设置 CODE_TOOL_ENABLED=true 可开启）"));
                } else {
                    emit(sink, cancelled, ChatStreamEvent.step("code", "代码计算", "running", null));
                    CodeExecutionService.CodeResult codeResult = codeExecutionService.execute(planResult.python());
                    if (codeResult.success()) {
                        codeOutput = "\n\n【代码执行结果】\n" + clip(codeResult.output(), 2000) + "\n";
                        emit(
                                sink,
                                cancelled,
                                ChatStreamEvent.step("code", "代码计算", "done", "计算完成：" + clip(codeResult.output(), 160)));
                    } else {
                        emit(
                                sink,
                                cancelled,
                                ChatStreamEvent.step("code", "代码计算", "done", "计算失败：" + clip(codeResult.error(), 160)));
                    }
                }
            }

            // ①c 可选：执行本地 Shell 命令（需显式开启，默认关闭）
            String shellOutput = "";
            if (planResult.shell() != null && !planResult.shell().isBlank()) {
                if (shellCommandService == null || !shellCommandService.isEnabled()) {
                    emit(
                            sink,
                            cancelled,
                            ChatStreamEvent.step(
                                    "shell", "命令执行", "done", "检测到需要执行命令，但命令工具未启用（设置 SHELL_TOOL_ENABLED=true 可开启）"));
                } else {
                    emit(sink, cancelled, ChatStreamEvent.step("shell", "命令执行", "running", null));
                    ShellCommandService.CommandResult cmdResult = shellCommandService.execute(planResult.shell());
                    if (cmdResult.success()) {
                        shellOutput = "\n\n【命令执行结果】$ " + clip(cmdResult.command(), 160) + "\n"
                                + clip(cmdResult.output(), 1500) + "\n";
                        emit(
                                sink,
                                cancelled,
                                ChatStreamEvent.step("shell", "命令执行", "done", "执行完成：" + clip(cmdResult.output(), 160)));
                    } else {
                        emit(
                                sink,
                                cancelled,
                                ChatStreamEvent.step("shell", "命令执行", "done", "执行失败：" + clip(cmdResult.error(), 160)));
                    }
                }
            }

            // ② 检索知识库
            emit(sink, cancelled, ChatStreamEvent.step("retrieve", "检索知识库", "running", null));
            List<HybridRetriever.Hit> hits = retrieve(subQuestions, tenant, categories);
            List<Map<String, Object>> references = buildReferences(hits);
            String evidence = buildEvidence(hits) + codeOutput + shellOutput;
            String retrieveDetail = hits.isEmpty() ? "知识库暂无直接相关资料，将基于已有知识谨慎回答" : "找到 " + hits.size() + " 条相关资料";
            emit(sink, cancelled, ChatStreamEvent.step("retrieve", "检索知识库", "done", retrieveDetail));
            if (!references.isEmpty()) {
                emit(sink, cancelled, ChatStreamEvent.references(null, references));
            }
            if (cancelled.get()) {
                sink.tryEmitComplete();
                return;
            }

            // ③ 撰写初稿
            emit(sink, cancelled, ChatStreamEvent.step("draft", "撰写初稿", "running", null));
            String draft = draft(question, subQuestions, evidence, history);
            if (draft.isBlank()) {
                draft = "根据已知信息无法回答";
            }
            emit(sink, cancelled, ChatStreamEvent.step("draft", "撰写初稿", "done", "初稿 " + draft.length() + " 字"));
            if (cancelled.get()) {
                sink.tryEmitComplete();
                return;
            }

            // ④ 自我检查与修正
            emit(sink, cancelled, ChatStreamEvent.step("verify", "自我检查", "running", null));
            VerifyResult verify = verify(question, draft, evidence, history);
            String finalAnswer = (verify.answer() != null && !verify.answer().isBlank())
                    ? verify.answer().trim()
                    : null;
            String verifyDetail = verify.issues().isEmpty()
                    ? "未发现明显问题"
                    : "发现 " + verify.issues().size() + " 处可改进"
                            + (finalAnswer != null ? "并已修正：" : "，将补充查证后修订：")
                            + clip(String.join("；", verify.issues()), 180);
            emit(sink, cancelled, ChatStreamEvent.step("verify", "自我检查", "done", verifyDetail));
            if (cancelled.get()) {
                sink.tryEmitComplete();
                return;
            }

            // ④b 任务流：审稿发现问题且未直接给出修正版时，补充检索并修订答案
            if (finalAnswer == null && !verify.issues().isEmpty()) {
                int rounds = maxRevisionRounds > 0 ? maxRevisionRounds : 1;
                String currentDraft = draft;
                String currentEvidence = evidence;
                List<HybridRetriever.Hit> currentHits = new ArrayList<>(hits);
                for (int round = 1; round <= rounds; round++) {
                    if (cancelled.get()) {
                        sink.tryEmitComplete();
                        return;
                    }
                    String stepKey = rounds > 1 ? "revise-" + round : "revise";
                    String stepTitle = rounds > 1 ? "补充查证与修订（第" + round + "轮）" : "补充查证与修订";
                    emit(sink, cancelled, ChatStreamEvent.step(stepKey, stepTitle, "running", null));

                    String followQuery = (lastUserMessage(history) == null ? "" : lastUserMessage(history) + " ")
                            + question + " " + String.join(" ", verify.issues());
                    List<HybridRetriever.Hit> extra = retrieve(List.of(followQuery), tenant, categories);
                    int before = currentHits.size();
                    currentHits = mergeHits(currentHits, extra);
                    int added = currentHits.size() - before;
                    if (added > 0) {
                        currentEvidence = buildEvidence(currentHits);
                        List<Map<String, Object>> updatedRefs = buildReferences(currentHits);
                        emit(sink, cancelled, ChatStreamEvent.references(null, updatedRefs));
                    }
                    String revised = revise(question, currentDraft, currentEvidence, verify.issues(), history);
                    if (!revised.isBlank()) {
                        currentDraft = revised.trim();
                    }
                    String detail = added > 0 ? "补充 " + added + " 条资料并完成修订" : "已根据审稿意见完成修订";
                    emit(sink, cancelled, ChatStreamEvent.step(stepKey, stepTitle, "done", detail));
                    finalAnswer = currentDraft;
                }
            }
            if (finalAnswer == null || finalAnswer.isBlank()) {
                finalAnswer = draft;
            }
            if (cancelled.get()) {
                sink.tryEmitComplete();
                return;
            }

            // ⑤ 输出最终答案
            emit(sink, cancelled, ChatStreamEvent.delta(null, finalAnswer));
            sink.tryEmitComplete();
        } catch (Exception e) {
            if (cancelled.get()) {
                sink.tryEmitComplete();
                return;
            }
            logger.warn("[深度思考] 执行失败: {}", e.getMessage());
            sink.tryEmitNext(ChatStreamEvent.error(null, friendly(e)));
            sink.tryEmitComplete();
        }
    }

    private void emit(Sinks.Many<ChatStreamEvent> sink, AtomicBoolean cancelled, ChatStreamEvent event) {
        if (!cancelled.get()) {
            sink.tryEmitNext(event);
        }
    }

    private PlanResult plan(String question, List<Map<String, String>> history) {
        String raw = callChat(PLAN_SYSTEM, withHistory(history, "用户问题：" + question), 0.2, "deep-plan");
        PlanResult parsed = parsePlan(raw);
        List<String> steps = parsed.steps();
        if (steps.isEmpty()) {
            steps = List.of(question);
        }
        int max = maxPlanSteps > 0 ? maxPlanSteps : 4;
        if (steps.size() > max) {
            steps = new ArrayList<>(steps.subList(0, max));
        }
        return new PlanResult(steps, parsed.python(), parsed.shell());
    }

    private PlanResult parsePlan(String raw) {
        if (raw == null || raw.isBlank()) {
            return new PlanResult(List.of(), null, null);
        }
        String json = extractJson(raw);
        if (json == null) {
            return new PlanResult(List.of(), null, null);
        }
        try {
            JsonNode root = MAPPER.readTree(json);
            JsonNode arr = root.isArray() ? root : root.path("steps");
            List<String> out = new ArrayList<>();
            if (arr.isArray()) {
                for (JsonNode node : arr) {
                    String text = node.isTextual()
                            ? node.asText()
                            : node.path("question").asText("");
                    text = text.trim();
                    if (!text.isEmpty() && text.length() <= 200 && !out.contains(text)) {
                        out.add(text);
                    }
                }
            }
            String python =
                    root.isObject() && root.has("python") ? root.path("python").asText("") : "";
            if (python.length() > 4000) {
                python = python.substring(0, 4000);
            }
            String shell =
                    root.isObject() && root.has("shell") ? root.path("shell").asText("") : "";
            if (shell.length() > 2000) {
                shell = shell.substring(0, 2000);
            }
            return new PlanResult(out, python.isBlank() ? null : python.trim(), shell.isBlank() ? null : shell.trim());
        } catch (Exception e) {
            return new PlanResult(List.of(), null, null);
        }
    }

    private List<HybridRetriever.Hit> retrieve(List<String> queries, String tenant, List<String> categories) {
        int max = maxEvidence > 0 ? maxEvidence : 6;
        Map<String, HybridRetriever.Hit> seen = new LinkedHashMap<>();
        for (String query : queries) {
            if (query == null || query.isBlank() || seen.size() >= max) {
                continue;
            }
            try {
                List<HybridRetriever.Hit> hits = retriever.retrieve(query, tenant, categories);
                if (hits == null) {
                    continue;
                }
                for (HybridRetriever.Hit hit : hits) {
                    if (hit == null || hit.document() == null) {
                        continue;
                    }
                    Document d = hit.document();
                    String id = d.getId() != null ? d.getId() : HashUtil.sha256(d.getText());
                    seen.putIfAbsent(id, hit);
                    if (seen.size() >= max) {
                        break;
                    }
                }
            } catch (Exception e) {
                logger.warn("[深度思考] 检索角度「{}」失败，继续执行: {}", query, e.getMessage());
            }
        }
        return new ArrayList<>(seen.values());
    }

    private List<Map<String, Object>> buildReferences(List<HybridRetriever.Hit> hits) {
        List<Map<String, Object>> refs = new ArrayList<>();
        for (HybridRetriever.Hit hit : hits) {
            Document d = hit.document();
            Map<String, Object> meta = d.getMetadata() == null ? Map.of() : d.getMetadata();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("filename", meta.getOrDefault("filename", "未知文档"));
            if (meta.get("page") != null) {
                m.put("page", meta.get("page"));
            }
            if (meta.get("category") != null) {
                m.put("category", meta.get("category"));
            }
            m.put("content", clip(d.getText(), 200));
            m.put("relevance", Math.round(hit.rrfScore() * 10000.0) / 10000.0);
            m.put("source", "deep-" + hit.source());
            if (meta.get("parentId") != null) {
                m.put("parentId", meta.get("parentId"));
            }
            refs.add(m);
        }
        return refs;
    }

    private String buildEvidence(List<HybridRetriever.Hit> hits) {
        if (hits.isEmpty()) {
            return "（知识库中未检索到相关资料）";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < hits.size(); i++) {
            Document d = hits.get(i).document();
            Map<String, Object> meta = d.getMetadata() == null ? Map.of() : d.getMetadata();
            sb.append("【").append(i + 1).append("】").append(meta.getOrDefault("filename", "未知文档"));
            if (meta.get("page") != null) {
                sb.append(" 第").append(meta.get("page")).append("页");
            }
            sb.append("：\n").append(clip(d.getText(), 1200)).append("\n\n");
            if (sb.length() > 8000) {
                break;
            }
        }
        return sb.toString();
    }

    private List<HybridRetriever.Hit> mergeHits(List<HybridRetriever.Hit> existing, List<HybridRetriever.Hit> extra) {
        int max = maxEvidence > 0 ? maxEvidence : 6;
        Map<String, HybridRetriever.Hit> merged = new LinkedHashMap<>();
        for (HybridRetriever.Hit hit : existing) {
            String id = hitId(hit);
            if (id != null) {
                merged.putIfAbsent(id, hit);
            }
        }
        for (HybridRetriever.Hit hit : extra) {
            if (merged.size() >= max) {
                break;
            }
            String id = hitId(hit);
            if (id != null) {
                merged.putIfAbsent(id, hit);
            }
        }
        return new ArrayList<>(merged.values());
    }

    private static String hitId(HybridRetriever.Hit hit) {
        if (hit == null || hit.document() == null) {
            return null;
        }
        Document d = hit.document();
        return d.getId() != null ? d.getId() : HashUtil.sha256(d.getText());
    }

    private String revise(
            String question, String draft, String evidence, List<String> issues, List<Map<String, String>> history) {
        String user = withHistory(history, "【用户问题】\n" + question)
                + "\n\n【审稿意见】\n- " + String.join("\n- ", issues)
                + "\n\n【检索资料】\n" + clip(evidence, 6000)
                + "\n\n【原初稿】\n" + clip(draft, 4000)
                + "\n\n请根据审稿意见和资料修订答案，直接输出修订后的完整答案。";
        return callChat(REVISE_SYSTEM, user, 0.3, "deep-revise");
    }

    private String draft(
            String question, List<String> subQuestions, String evidence, List<Map<String, String>> history) {
        StringBuilder user = new StringBuilder();
        String hist = formatHistory(history);
        if (!hist.isEmpty()) {
            user.append("【最近对话】\n").append(hist).append("\n");
        }
        user.append("【用户问题】\n").append(question).append("\n\n");
        if (subQuestions.size() > 1) {
            user.append("【思考角度】\n");
            for (String s : subQuestions) {
                user.append("- ").append(s).append("\n");
            }
            user.append("\n");
        }
        user.append("【检索资料】\n").append(evidence);
        return callChat(DRAFT_SYSTEM, user.toString(), 0.3, "deep-draft");
    }

    private VerifyResult verify(String question, String draft, String evidence, List<Map<String, String>> history) {
        String user = withHistory(history, "【用户问题】\n" + question)
                + "\n\n【检索资料】\n" + clip(evidence, 6000)
                + "\n\n【初稿】\n" + clip(draft, 4000);
        String raw = callChat(VERIFY_SYSTEM, user, 0.1, "deep-verify");
        String json = extractJson(raw);
        if (json == null) {
            return new VerifyResult(List.of(), null);
        }
        try {
            JsonNode root = MAPPER.readTree(json);
            List<String> issues = new ArrayList<>();
            JsonNode arr = root.path("issues");
            if (arr.isArray()) {
                for (JsonNode n : arr) {
                    String s = n.asText("").trim();
                    if (!s.isEmpty()) {
                        issues.add(s);
                    }
                }
            }
            String answer = root.path("answer").isTextual()
                    ? root.path("answer").asText().trim()
                    : null;
            if (answer != null && answer.isBlank()) {
                answer = null;
            }
            return new VerifyResult(issues, answer);
        } catch (Exception e) {
            return new VerifyResult(List.of(), null);
        }
    }

    private String callChat(String system, String user, double temperature, String usageTag) {
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }
        try {
            String out = chatClient
                    .prompt()
                    .system(system)
                    .user(user)
                    .options(optionsFactory.chatOptions(null, temperature).mutate())
                    .call()
                    .content();
            if (usageMeter != null) {
                usageMeter.recordChat(usageTag, user, true);
            }
            return out == null ? "" : out;
        } catch (RuntimeException e) {
            if (usageMeter != null) {
                usageMeter.recordChat(usageTag, user, false);
            }
            throw e;
        }
    }

    private static String extractJson(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.startsWith("```")) {
            int first = text.indexOf('\n');
            int last = text.lastIndexOf("```");
            if (first > 0 && last > first) {
                text = text.substring(first + 1, last).trim();
            }
        }
        int objStart = text.indexOf('{');
        int arrStart = text.indexOf('[');
        int start;
        char close;
        if (objStart < 0 && arrStart < 0) {
            return null;
        }
        if (objStart >= 0 && (arrStart < 0 || objStart < arrStart)) {
            start = objStart;
            close = '}';
        } else {
            start = arrStart;
            close = ']';
        }
        int end = text.lastIndexOf(close);
        if (end <= start) {
            return null;
        }
        return text.substring(start, end + 1);
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    /** 最近对话压缩为“用户/助手：内容”，用于多轮追问的意图理解；最多 8 条、单条 800 字。 */
    private static String formatHistory(List<Map<String, String>> history) {
        if (history == null || history.isEmpty()) {
            return "";
        }
        int from = Math.max(0, history.size() - 8);
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < history.size(); i++) {
            Map<String, String> turn = history.get(i);
            if (turn == null) {
                continue;
            }
            String content = turn.get("content");
            if (content == null || content.isBlank()) {
                continue;
            }
            String role = "assistant".equalsIgnoreCase(turn.get("role")) ? "助手" : "用户";
            sb.append(role).append("：").append(clip(content.trim(), 800)).append("\n");
        }
        return sb.toString();
    }

    private static String withHistory(List<Map<String, String>> history, String current) {
        String h = formatHistory(history);
        return h.isEmpty() ? current : "【最近对话】\n" + h + "【当前问题】\n" + current;
    }

    private static String lastUserMessage(List<Map<String, String>> history) {
        if (history == null) {
            return null;
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            Map<String, String> turn = history.get(i);
            if (turn != null && "user".equalsIgnoreCase(turn.get("role"))) {
                String content = turn.get("content");
                if (content != null && !content.isBlank()) {
                    return content.trim();
                }
            }
        }
        return null;
    }

    private static String friendly(Throwable e) {
        String m = e.getMessage();
        if (m == null || m.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return m.length() > 300 ? m.substring(0, 300) + "…" : m;
    }

    private record VerifyResult(List<String> issues, String answer) {}

    private record PlanResult(List<String> steps, String python, String shell) {}
}
