package com.jrl.service.impl;

import com.alibaba.cloud.ai.advisor.RetrievalRerankAdvisor;
import com.alibaba.cloud.ai.model.RerankModel;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.common.AnswerResponse;
import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.common.StreamResponse;
import com.jrl.service.AdvancedRagService;
import com.jrl.util.AiErrorResolver;
import com.jrl.util.CategoryUtil;
import com.jrl.util.HashUtil;
import com.jrl.util.PdfErrorUtil;
import com.jrl.util.TenantValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.core.io.InputStreamResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class AdvancedRagServiceImpl implements AdvancedRagService {

    private static final Logger logger = LoggerFactory.getLogger(AdvancedRagServiceImpl.class);
    private static final int MAX_HISTORY_TURNS = 10;
    private static final long MAX_DOCUMENT_SIZE = 10L * 1024 * 1024;
    private static final String RETRIEVED_DOCS_KEY = "qa_retrieved_documents";
    private static final String FILTER_PARAM = QuestionAnswerAdvisor.FILTER_EXPRESSION;

    private final ChatClient chatClient;
    private final VectorStore vectorStore;
    private final ModelOptionsFactory optionsFactory;

    /** 应用侧额度统计；new 构造时为 null，埋点空值保护，不改构造签名。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.observability.AiUsageMeter usageMeter;

    /** RAG 答案缓存；new 构造时为 null，缓存逻辑空值保护，不改构造签名。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.cache.AnswerCache answerCache;

    /** 语义答案缓存：问法相近时复用答案，默认关闭，仅单轮无历史时启用。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.cache.SemanticAnswerCache semanticAnswerCache;

    /** 已入库切片的内容指纹（租户+内容哈希），用于跨上传去重，避免重复 embedding。 */
    private final java.util.Set<String> embeddedChunkHashes = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** 通用视觉服务：扫描件 PDF 文本层为空时做 OCR；new 构造时为 null，做空值保护。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.service.VisionService visionService;

    /** 可选：删除文档时同步清理 RAG2 的 BM25 索引与文档注册表，保持两边一致。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.rag2.Bm25Index bm25Index;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.rag2.Bm25Persistence bm25Persistence;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.rag2.DocumentRegistry documentRegistry;

    /** 可选：切片去重指纹持久化（MySQL）；单测未装配时为纯内存。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.store.KeyValueStore keyValueStore;

    private static final String NS_DEDUPE = "rag-dedupe";
    private static final ObjectMapper DEDUPE_MAPPER = new ObjectMapper();
    private final java.util.Set<String> loadedDedupeScopes = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @org.springframework.beans.factory.annotation.Value("${app.vision.ocr-max-pages:10}")
    private int ocrMaxPages;

    /** 判定为扫描件的最小有效文本长度：全文 strip 后低于此值即触发 OCR。 */
    private static final int SCANNED_TEXT_THRESHOLD = 20;

    public AdvancedRagServiceImpl(ChatClient.Builder builder,
                                  VectorStore vectorStore,
                                  com.jrl.config.model.ModelRouterProperties routerProperties,
                                  org.springframework.beans.factory.ObjectProvider<RerankModel> rerankProvider,
                                  ModelOptionsFactory optionsFactory) {
        this.vectorStore = vectorStore;
        this.optionsFactory = optionsFactory;

        SearchRequest searchRequest = SearchRequest.builder()
                .similarityThreshold(0.45)
                .topK(15)
                .build();

        // Rerank 是 DashScope（Alibaba）专有能力，其他供应商一律降级
        boolean rerankApplicable = routerProperties.isRerankEnabled()
                && routerProperties.provider() == com.jrl.config.model.ModelRouterProperties.Provider.DASHSCOPE;
        RerankModel rerankModel = rerankApplicable ? rerankProvider.getIfAvailable() : null;

        ChatClient.Builder clientBuilder = builder
                .defaultSystem("你是一个专业的知识库问答助手。请严格基于检索到的上下文回答，如果上下文中没有相关信息，直接回答“根据已知信息无法回答”。");

        if (rerankModel != null) {
            // DashScope 等提供 RerankModel 的供应商：使用检索重排增强
            clientBuilder.defaultAdvisors(new RetrievalRerankAdvisor(vectorStore, rerankModel, searchRequest));
            logger.info("[高级RAG] 使用 RetrievalRerankAdvisor（Rerank 可用）");
        } else {
            // 其他供应商无 RerankModel：降级为普通向量检索问答，功能不中断
            clientBuilder.defaultAdvisors(QuestionAnswerAdvisor.builder(vectorStore)
                    .searchRequest(searchRequest).build());
            logger.info("[高级RAG] 降级为 QuestionAnswerAdvisor（无 RerankModel）");
        }

        this.chatClient = clientBuilder.build();
    }

    private List<Message> buildMessages(String question, List<Map<String, String>> history) {
        List<Message> messages = new ArrayList<>();
        if (history != null && !history.isEmpty()) {
            for (Map<String, String> turn : history) {
                if (turn == null) continue;
                if ("user".equalsIgnoreCase(turn.get("role"))) {
                    messages.add(new UserMessage(turn.get("content")));
                } else if ("assistant".equalsIgnoreCase(turn.get("role"))) {
                    messages.add(new AssistantMessage(turn.get("content")));
                }
            }
        }
        messages = trimHistory(messages);
        messages.add(new UserMessage(question));
        return messages;
    }

    /**
     * 流式与非流式共用同一套提示词、历史和租户/资料分类过滤，避免两条链路行为分叉。
     */
    private ChatClient.ChatClientRequestSpec buildSpec(String question, String organId,
                                                       List<Map<String, String>> history,
                                                       List<String> categories) {
        String tenant = TenantValidator.validateOrEmpty(organId);
        ChatClient.ChatClientRequestSpec spec = chatClient.prompt().messages(buildMessages(question, history));

        String filter = buildFilterExpression(tenant, categories);
        if (filter != null) {
            if (logger.isDebugEnabled()) {
                logger.debug("[高级RAG] 检索过滤表达式={}", filter);
            }
            spec = spec.advisors(a -> a.param(FILTER_PARAM, filter));
        }

        return spec.options(optionsFactory.chatOptions(null, 0.5).mutate());
    }

    /**
     * 组合租户与资料分类过滤表达式；分类值已通过 CategoryUtil 校验，不含引号/反斜杠。
     * 注意：使用 IN 语法而不是括号分组——Qdrant 过滤表达式转换器会把括号 Group 操作数静默丢弃。
     */
    static String buildFilterExpression(String tenant, List<String> categories) {
        List<String> conditions = new ArrayList<>();
        if (tenant != null && !tenant.isBlank()) {
            conditions.add("organId == '" + tenant + "'");
        }
        List<String> cats = CategoryUtil.normalizeList(categories);
        if (!cats.isEmpty()) {
            StringBuilder in = new StringBuilder("category in [");
            for (int i = 0; i < cats.size(); i++) {
                if (i > 0) {
                    in.append(",");
                }
                in.append("'").append(cats.get(i)).append("'");
            }
            in.append("]");
            conditions.add(in.toString());
        }
        return conditions.isEmpty() ? null : String.join(" && ", conditions);
    }

    private List<Map<String, Object>> extractReferences(ChatResponse response) {
        if (response == null || response.getMetadata() == null
                || !response.getMetadata().containsKey(RETRIEVED_DOCS_KEY)) {
            return List.of();
        }

        @SuppressWarnings("unchecked")
        List<Document> documents = response.getMetadata().get(RETRIEVED_DOCS_KEY);
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }

        return documents.stream().map(doc -> {
            Map<String, Object> map = new HashMap<>();
            map.put("filename", doc.getMetadata().getOrDefault("filename", "未知文档"));
            map.put("content", doc.getText());
            if (doc.getMetadata().get("page") != null) {
                map.put("page", doc.getMetadata().get("page"));
            }
            if (doc.getMetadata().get("category") != null) {
                map.put("category", doc.getMetadata().get("category"));
            }
            return map;
        }).distinct().toList();
    }

    @Override
    public AnswerResponse askWithOrgan(String question, String organId, List<Map<String, String>> history) {
        return askWithOrgan(question, organId, history, null);
    }

    @Override
    public AnswerResponse askWithOrgan(String question, String organId, List<Map<String, String>> history,
                                       List<String> categories) {
        String tenant = TenantValidator.validateOrEmpty(organId);
        List<String> cats = CategoryUtil.normalizeList(categories);
        String cacheKey = buildCacheKey(question, tenant, history, cats);
        if (answerCache != null) {
            AnswerResponse cached = answerCache.get(cacheKey);
            if (cached != null) {
                logger.info("[高级RAG] 答案缓存命中 key={}", cacheKey.substring(0, Math.min(12, cacheKey.length())));
                return cached;
            }
        }
        // 语义缓存仅在无多轮历史且未按分类过滤时启用：分类范围不同答案也不同，不能复用。
        boolean noHistory = history == null || history.isEmpty();
        boolean noCategoryFilter = cats.isEmpty();
        if (noHistory && noCategoryFilter && semanticAnswerCache != null && semanticAnswerCache.isEnabled()) {
            AnswerResponse semantic = semanticAnswerCache.get(question, tenant);
            if (semantic != null) {
                return semantic;
            }
        }
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }

        ChatResponse response = null;
        try {
            response = buildSpec(question, organId, history, cats).call().chatResponse();
            if (usageMeter != null) {
                usageMeter.recordChat("rag", question, true);
            }
        } catch (Exception e) {
            if (usageMeter != null) {
                usageMeter.recordChat("rag", question, false);
            }
            throw e;
        }
        String answer = response != null && response.getResult() != null && response.getResult().getOutput() != null
                ? response.getResult().getOutput().getText() : "";
        if (answer == null || answer.isBlank()) {
            answer = "根据已知信息无法回答";
        }
        AnswerResponse result = new AnswerResponse(answer, extractReferences(response));
        if (answerCache != null && com.jrl.cache.AnswerCache.cacheable(result)) {
            answerCache.put(cacheKey, result);
        }
        if (noHistory && noCategoryFilter && semanticAnswerCache != null) {
            semanticAnswerCache.put(question, tenant, result);
        }
        return result;
    }

    /** 缓存键：租户 + 资料分类 + 问题 + 最近若干轮历史，避免多轮上下文/分类串台。 */
    private String buildCacheKey(String question, String tenant, List<Map<String, String>> history,
                                 List<String> categories) {
        StringBuilder sb = new StringBuilder(tenant).append('|').append(question);
        if (categories != null && !categories.isEmpty()) {
            sb.append("|cats=").append(String.join(",", categories));
        }
        if (history != null) {
            int from = Math.max(0, history.size() - 4);
            for (int i = from; i < history.size(); i++) {
                Map<String, String> turn = history.get(i);
                if (turn != null) {
                    sb.append('|').append(turn.get("role")).append(':').append(turn.get("content"));
                }
            }
        }
        return HashUtil.sha256(sb.toString());
    }

    @Override
    public AnswerResponse askWithOrgan(String question, String organId) {
        return askWithOrgan(question, organId, new ArrayList<>(), null);
    }

    @Override
    public Flux<StreamResponse> askWithOrganStream(String question, String organId,
                                                   List<Map<String, String>> history) {
        return askWithOrganStream(question, organId, history, null);
    }

    @Override
    public Flux<StreamResponse> askWithOrganStream(String question, String organId,
                                                   List<Map<String, String>> history,
                                                   List<String> categories) {
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }
        List<String> cats = CategoryUtil.normalizeList(categories);
        // 引用只发一次：此前每个 chunk 都提取并发送 references，前端会收到大量重复引用帧。
        final java.util.concurrent.atomic.AtomicBoolean refsSent =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.concurrent.atomic.AtomicBoolean usageRecorded =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.concurrent.atomic.AtomicBoolean emitted =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        return reactor.core.publisher.Flux.defer(() -> buildSpec(question, organId, history, cats)
                        .stream().chatResponse())
                // 检索 + 建链放到弹性线程池，不阻塞 Netty 事件循环；
                // 多用户同时流式问答时首字延迟不再被同步检索拖累。
                .subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic())
                .flatMap(response -> {
                    String content = response.getResult() != null && response.getResult().getOutput() != null
                            ? response.getResult().getOutput().getText() : "";
                    List<StreamResponse> frames = new ArrayList<>();
                    // 引用信息挂在首个有内容的 chunk 上，后续 chunk 只发正文。
                    if (!refsSent.get()) {
                        List<Map<String, Object>> references = extractReferences(response);
                        if (!references.isEmpty()) {
                            frames.add(new StreamResponse(references));
                            refsSent.set(true);
                        }
                    }
                    if (content != null && !content.isEmpty()) {
                        frames.add(new StreamResponse(content));
                    }
                    if (!frames.isEmpty()) {
                        emitted.set(true);
                    }
                    return frames.isEmpty() ? Flux.empty() : Flux.fromIterable(frames);
                })
                .doOnComplete(() -> {
                    if (usageMeter != null && usageRecorded.compareAndSet(false, true)) {
                        usageMeter.recordChat("rag", question, true);
                    }
                })
                .doOnError(e -> {
                    if (usageMeter != null && usageRecorded.compareAndSet(false, true)) {
                        usageMeter.recordChat("rag", question, false);
                    }
                })
                // 尚未输出任何内容前遇到网络重置等瞬时错误，自动重试一次再放弃
                .retryWhen(reactor.util.retry.Retry.max(1).filter(e -> !emitted.get()))
                .onErrorResume(e -> {
                    logger.warn("[高级RAG] 流式问答失败: {}", AiErrorResolver.describeStreamFailure(e));
                    return Flux.just(new StreamResponse("生成回答时发生错误："
                            + AiErrorResolver.describeStreamFailure(e)));
                });
    }

    @Override
    public int ingestDocument(MultipartFile file, String organId) throws IOException {
        return ingestDocument(file, organId, null);
    }

    @Override
    public int ingestDocument(MultipartFile file, String organId, String categoryParam) throws IOException {
        String tenant = TenantValidator.validate(organId);
        String category = CategoryUtil.normalize(categoryParam);
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("上传的文件为空");
        }
        if (file.getSize() > MAX_DOCUMENT_SIZE) {
            throw new IllegalArgumentException("文件不能超过 10MB");
        }

        String filename = file.getOriginalFilename();
        if (filename == null || !filename.matches("(?i).*\\.(pdf|doc|docx|txt|md|html|htm)$")) {
            throw new IllegalArgumentException("仅支持 PDF、Word、TXT、MD、HTML 文档");
        }

        List<Document> documents;
        boolean isPdf = filename.toLowerCase().endsWith(".pdf");
        if (isPdf) {
            try {
                documents = new org.springframework.ai.reader.pdf.PagePdfDocumentReader(
                        new InputStreamResource(file.getInputStream())).get();
            } catch (RuntimeException e) {
                if (PdfErrorUtil.isEncrypted(e)) {
                    throw new IllegalArgumentException("PDF 文件已加密，需要密码才能解析，暂无法入库");
                }
                throw e;
            }
            // M5 扫描件兜底：文本层几乎为空时，用视觉模型 OCR 重新提取文字。
            // PDF 输入流已被 reader 读取，这里重新取一次流（MultipartFile 可重复读）。
            if (isScanned(documents) && visionService != null) {
                logger.info("[高级RAG] 检测到扫描件 PDF（文本层为空），启用视觉 OCR: {}", filename);
                try {
                    String ocrText = visionService.ocrPdf(file.getBytes(), ocrMaxPages);
                    if (ocrText != null && !ocrText.isBlank()) {
                        Document ocrDoc = new Document(ocrText, Map.of("source", "ocr", "filename", filename));
                        documents = new ArrayList<>();
                        documents.add(ocrDoc);
                        if (usageMeter != null) {
                            usageMeter.recordVision("ocr", filename, true);
                        }
                        logger.info("[高级RAG] 扫描件 OCR 完成，识别 {} 字符", ocrText.length());
                    } else {
                        logger.warn("[高级RAG] 扫描件 OCR 未识别出文字: {}", filename);
                    }
                } catch (Exception e) {
                    // OCR 失败不阻断入库流程，降级为空文本层的原始解析结果，由下游切片逻辑提示。
                    logger.warn("[高级RAG] 扫描件 OCR 失败，降级处理: {}", e.getMessage());
                    if (usageMeter != null) {
                        usageMeter.recordVision("ocr", filename, false);
                    }
                }
            }
        } else {
            documents = new org.springframework.ai.reader.tika.TikaDocumentReader(
                    new InputStreamResource(file.getInputStream())).get();
        }

        if (documents == null || documents.isEmpty()) {
            throw new IllegalStateException("文档解析结果为空");
        }
        String contentHash = com.jrl.rag2.DocumentRegistry.hash(
                documents.stream().map(d -> d.getText() == null ? "" : d.getText()).reduce("", String::concat));
        if (documentRegistry != null) {
            String existing = documentRegistry.findDuplicate(tenant, contentHash);
            if (existing != null) {
                throw new IllegalArgumentException("该文档内容已入库（docId=" + existing
                        + "），无需重复上传；如需重新入库请先删除原文档");
            }
        }

        for (Document doc : documents) {
            doc.getMetadata().put("organId", tenant);
            doc.getMetadata().put("filename", filename);
            doc.getMetadata().put("category", category);
        }

        org.springframework.ai.transformer.splitter.TokenTextSplitter splitter =
                org.springframework.ai.transformer.splitter.TokenTextSplitter.builder().build();
        List<Document> splitDocuments = splitter.apply(documents);

        if (splitDocuments.isEmpty()) {
            throw new IllegalStateException("文档切片后数量为 0");
        }

        // 文档切片去重：同一租户+分类下内容相同的切片只入库一次，避免重复上传导致重复 embedding 消耗。
        ensureDedupeLoaded(tenant, category);
        java.util.List<Document> freshChunks = new java.util.ArrayList<>();
        java.util.List<String> freshKeys = new java.util.ArrayList<>();
        int totalChars = 0;
        for (Document doc : splitDocuments) {
            String text = doc.getText();
            String dedupKey = tenant + ":" + category + ":" + HashUtil.sha256((text == null ? "" : text).trim());
            if (embeddedChunkHashes.add(dedupKey)) {
                freshChunks.add(doc);
                freshKeys.add(dedupKey);
                if (text != null) {
                    totalChars += text.length();
                }
            }
        }
        int skipped = splitDocuments.size() - freshChunks.size();
        if (skipped > 0) {
            logger.info("[高级RAG] 文档切片去重：跳过 {} 个重复切片（机构 {}）", skipped, tenant);
        }

        int batchSize = 10;
        try {
            for (int i = 0; i < freshChunks.size(); i += batchSize) {
                int end = Math.min(i + batchSize, freshChunks.size());
                vectorStore.add(freshChunks.subList(i, end));
            }
        } catch (RuntimeException e) {
            // 入库失败时回滚去重指纹，避免重试时这些切片被误判为重复而永远跳过
            embeddedChunkHashes.removeAll(freshKeys);
            if (usageMeter != null && !freshChunks.isEmpty()) {
                usageMeter.recordEmbedding("embedding", totalChars, false);
            }
            throw e;
        }
        if (usageMeter != null && !freshChunks.isEmpty()) {
            usageMeter.recordEmbedding("embedding", totalChars, true);
        }
        persistDedupeScope(tenant, category);
        if (documentRegistry != null) {
            documentRegistry.register(tenant, filename, contentHash, freshChunks.size(), category);
        }
        return freshChunks.size();
    }

    @Override
    public void deleteDocuments(String organId) {
        String tenant = TenantValidator.validate(organId);
        FilterExpressionBuilder builder = new FilterExpressionBuilder();
        vectorStore.delete(builder.eq("organId", tenant).build());
        // 同步清理去重指纹，否则删除后重新上传会被误判为重复而跳过 embedding
        clearEmbeddingDedupe(tenant);
        // 同步清理 RAG2 的 BM25 索引与文档注册表，避免删除后仍被搜到或列表残留
        if (bm25Index != null) {
            bm25Index.clear(tenant);
        }
        if (bm25Persistence != null) {
            bm25Persistence.remove(tenant);
        }
        if (documentRegistry != null) {
            documentRegistry.unregisterAll(tenant);
        }
        logger.info("已删除机构 {} 的全部知识库文档", tenant);
    }

    @Override
    public void clearEmbeddingDedupe(String organId) {
        String tenant = TenantValidator.validate(organId);
        embeddedChunkHashes.removeIf(key -> key.startsWith(tenant + ":"));
        loadedDedupeScopes.removeIf(scope -> scope.startsWith(tenant + ":"));
        if (keyValueStore != null) {
            try {
                for (String key : new java.util.ArrayList<>(keyValueStore.entries(NS_DEDUPE).keySet())) {
                    if (key.startsWith(tenant + ":")) {
                        keyValueStore.delete(NS_DEDUPE, key);
                    }
                }
            } catch (RuntimeException e) {
                logger.warn("[高级RAG] 清理去重指纹持久化失败: {}", e.getMessage());
            }
        }
    }

    @Override
    public void clearEmbeddingDedupe(String organId, String category) {
        String tenant = TenantValidator.validate(organId);
        String cat = CategoryUtil.normalize(category);
        String scope = tenant + ":" + cat;
        embeddedChunkHashes.removeIf(key -> key.startsWith(scope + ":"));
        loadedDedupeScopes.remove(scope);
        if (keyValueStore != null) {
            try {
                keyValueStore.delete(NS_DEDUPE, scope);
            } catch (RuntimeException e) {
                logger.warn("[高级RAG] 清理去重指纹持久化失败: {}", e.getMessage());
            }
        }
    }

    private void ensureDedupeLoaded(String tenant, String category) {
        if (keyValueStore == null) {
            return;
        }
        String scope = tenant + ":" + category;
        if (!loadedDedupeScopes.add(scope)) {
            return;
        }
        try {
            keyValueStore.get(NS_DEDUPE, scope).ifPresent(raw -> {
                try {
                    java.util.List<String> hashes = DEDUPE_MAPPER.readValue(raw, new TypeReference<>() {});
                    for (String hash : hashes) {
                        embeddedChunkHashes.add(scope + ":" + hash);
                    }
                } catch (Exception e) {
                    logger.warn("[高级RAG] 去重指纹解析失败: {}", e.getMessage());
                }
            });
        } catch (RuntimeException e) {
            logger.warn("[高级RAG] 读取去重指纹失败: {}", e.getMessage());
        }
    }

    private void persistDedupeScope(String tenant, String category) {
        if (keyValueStore == null) {
            return;
        }
        String scope = tenant + ":" + category;
        String prefix = scope + ":";
        java.util.List<String> hashes = embeddedChunkHashes.stream()
                .filter(key -> key.startsWith(prefix))
                .map(key -> key.substring(prefix.length()))
                .toList();
        try {
            keyValueStore.put(NS_DEDUPE, scope, DEDUPE_MAPPER.writeValueAsString(hashes));
        } catch (Exception e) {
            logger.warn("[高级RAG] 保存去重指纹失败: {}", e.getMessage());
        }
    }

    /** 判断 PDF 是否为扫描件：所有页文本 strip 后合计低于阈值。 */
    private boolean isScanned(List<Document> documents) {
        if (documents == null || documents.isEmpty()) {
            return true;
        }
        int total = 0;
        for (Document doc : documents) {
            String text = doc.getText();
            if (text != null) {
                total += text.strip().length();
            }
        }
        return total < SCANNED_TEXT_THRESHOLD;
    }

    private List<Message> trimHistory(List<Message> messages) {
        int maxMessages = MAX_HISTORY_TURNS * 2;
        if (messages.size() <= maxMessages) return messages;
        return new ArrayList<>(messages.subList(messages.size() - maxMessages, messages.size()));
    }
}
