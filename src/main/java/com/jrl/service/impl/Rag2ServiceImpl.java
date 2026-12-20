package com.jrl.service.impl;

import com.alibaba.cloud.ai.model.RerankModel;
import com.alibaba.cloud.ai.model.RerankRequest;
import com.alibaba.cloud.ai.model.RerankResponse;
import com.jrl.common.Rag2Response;
import com.jrl.common.StreamResponse;
import com.jrl.common.TraceContext;
import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.config.model.ModelRouterProperties;
import com.jrl.rag2.*;
import com.jrl.service.Rag2Service;
import com.jrl.util.AiErrorResolver;
import com.jrl.util.CategoryUtil;
import com.jrl.util.HashUtil;
import com.jrl.util.PdfErrorUtil;
import com.jrl.util.TenantValidator;
import io.qdrant.client.ConditionFactory;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.grpc.Common;
import io.qdrant.client.grpc.JsonWithInt;
import io.qdrant.client.grpc.Points;
import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.qdrant.autoconfigure.QdrantVectorStoreProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

/**
 * RAG 2.0 编排：Query 改写 → 混合检索 → 父子上下文 → 答案生成 → 增强引用。
 *
 * <p>完全独立于现有 AdvancedRagServiceImpl（Advisor 黑盒链路），不改动其构造签名，
 * 因此不影响已通过的测试。所有增强均可开关、可降级。</p>
 */
@Service
public class Rag2ServiceImpl implements Rag2Service {

    private static final Logger logger = LoggerFactory.getLogger(Rag2ServiceImpl.class);
    private static final String ANSWER_SYSTEM =
            "你是知识库问答助手。严格基于提供的检索上下文回答，使用资料时在句末标注对应编号（如【1】【2】）；若上下文不足以回答，直接说“根据已知信息无法回答”，不要编造。";

    private final ChatClient answerClient;
    private final HybridRetriever retriever;
    private final Bm25Index bm25Index;
    private final ParentChildSplitter splitter;
    private final QueryRewriter rewriter;
    private final ModelOptionsFactory optionsFactory;
    private final ModelRouterProperties routerProperties;
    private final org.springframework.ai.vectorstore.VectorStore vectorStore;
    private final ObjectProvider<RerankModel> rerankProvider;

    @Value("${app.rag2.query-rewrite:false}")
    private boolean queryRewriteEnabled;

    @Value("${app.rag2.parent-child:true}")
    private boolean parentChildEnabled;

    @Value("${app.rag2.rerank:true}")
    private boolean rerankEnabled;

    /** Rerank 硬超时：Rerank 模型异常重试时不能把用户请求拖住几分钟，超时即退回 RRF 排序。 */
    @Value("${app.rag2.rerank-timeout-seconds:15}")
    private long rerankTimeoutSeconds;

    /** 送给 Rerank 的单条文本上限（字符），防止超长切片触发 DashScope 参数错误。 */
    private static final int RERANK_MAX_DOC_CHARS = 2000;

    @Value("${app.rag2.child-size:300}")
    private int childSize;

    @Value("${app.rag2.parent-size:1200}")
    private int parentSize;

    @Value("${app.rag2.overlap:60}")
    private int overlap;

    /** 索引重建硬超时：离线向量库不阻断端点，超时即返回 0。 */
    @Value("${app.rag2.reindex-timeout-seconds:5}")
    private long reindexTimeoutSeconds;

    /** 内容重复入库是否拦截；默认只登记不拦截，避免破坏既有调用。 */
    @Value("${app.rag2.dedupe:false}")
    private boolean dedupeEnabled;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.observability.AiUsageMeter usageMeter;

    /** 可选：索引持久化（纯单测时未装配，业务行为不变）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.rag2.Bm25Persistence bm25Persistence;

    /** 可选：文档元数据注册表（重复检测 / 治理列表）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.rag2.DocumentRegistry documentRegistry;

    /** 可选：直接使用 Qdrant scroll 做全量索引重建（单测未装配时回退旧逻辑）。 */
    @Autowired(required = false)
    private QdrantClient qdrantClient;

    @Autowired(required = false)
    private QdrantVectorStoreProperties qdrantProperties;

    public Rag2ServiceImpl(
            ChatClient.Builder builder,
            HybridRetriever retriever,
            Bm25Index bm25Index,
            ParentChildSplitter splitter,
            QueryRewriter rewriter,
            ModelOptionsFactory optionsFactory,
            ModelRouterProperties routerProperties,
            org.springframework.ai.vectorstore.VectorStore vectorStore,
            ObjectProvider<RerankModel> rerankProvider) {
        this.answerClient = builder.build();
        this.retriever = retriever;
        this.bm25Index = bm25Index;
        this.splitter = splitter;
        this.rewriter = rewriter;
        this.optionsFactory = optionsFactory;
        this.routerProperties = routerProperties;
        this.vectorStore = vectorStore;
        this.rerankProvider = rerankProvider;
    }

    @Override
    public Rag2Response ask(String question, String organId, List<Map<String, String>> history) {
        return ask(question, organId, history, null);
    }

    @Override
    public Rag2Response ask(
            String question, String organId, List<Map<String, String>> history, List<String> categories) {
        long start = System.currentTimeMillis();
        Rag2Response out = new Rag2Response();
        out.setTraceId(TraceContext.current());
        out.setQueryRewriteEnabled(queryRewriteEnabled);
        out.setParentChildEnabled(parentChildEnabled);
        String tenant = TenantValidator.validateOrEmpty(organId);
        List<String> cats = CategoryUtil.normalizeList(categories);
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }

        List<Map<String, Object>> stages = new ArrayList<>();

        RetrievalResult retrieval = retrieveForQuestion(question, tenant, cats);
        out.setQueries(retrieval.queries());
        out.setRetrievalTraces(retrieval.traces());
        stage(stages, "Query改写", retrieval.queryMs());
        stage(stages, "混合检索", retrieval.retrieveMs());
        stage(stages, "Rerank", retrieval.rerankMs());
        List<HybridRetriever.Hit> finalHits = retrieval.hits();
        String context = buildContext(tenant, finalHits);

        // ④ 生成答案（不用 Advisor，上下文显式注入）
        long t3 = System.currentTimeMillis();
        String answer;
        try {
            String userText = buildUserText(context, question, history);
            answer = answerClient
                    .prompt()
                    .system(ANSWER_SYSTEM)
                    .user(userText)
                    .options(optionsFactory.chatOptions(null, 0.5).mutate())
                    .call()
                    .content();
            if (usageMeter != null) {
                usageMeter.recordChat("rag2", question, true);
            }
        } catch (Exception e) {
            if (usageMeter != null) {
                usageMeter.recordChat("rag2", question, false);
            }
            logger.warn("[RAG2] 答案生成失败: {}", e.getMessage());
            answer = "生成回答时发生错误：" + AiErrorResolver.resolveMessage(e);
        }
        if (answer == null || answer.isBlank()) {
            answer = "根据已知信息无法回答";
        }
        out.setAnswer(answer.trim());
        stage(stages, "答案生成", System.currentTimeMillis() - t3);

        // ⑤ 增强引用
        out.setReferences(buildReferences(finalHits));
        out.setStages(stages);
        out.setElapsedMs(System.currentTimeMillis() - start);
        logger.info(
                "[RAG2] 问答完成 改写={} 命中={} 耗时={}ms traceId={}",
                retrieval.queries().size() > 1,
                finalHits.size(),
                out.getElapsedMs(),
                out.getTraceId());
        return out;
    }

    @Override
    public Flux<StreamResponse> askStream(
            String question, String organId, List<Map<String, String>> history, List<String> categories) {
        return Flux.defer(() -> {
            String tenant = TenantValidator.validateOrEmpty(organId);
            List<String> cats = CategoryUtil.normalizeList(categories);
            if (usageMeter != null) {
                usageMeter.ensureAllowed();
            }
            RetrievalResult retrieval;
            try {
                retrieval = retrieveForQuestion(question, tenant, cats);
            } catch (Exception e) {
                logger.warn("[RAG2] 流式检索失败: {}", e.getMessage());
                if (usageMeter != null) {
                    usageMeter.recordChat("rag2", question, false);
                }
                return Flux.just(new StreamResponse("检索资料时发生错误：" + AiErrorResolver.describeStreamFailure(e)));
            }
            String context = buildContext(tenant, retrieval.hits());
            List<Map<String, Object>> refs = buildReferences(retrieval.hits());
            String userText = buildUserText(context, question, history);
            AtomicBoolean recorded = new AtomicBoolean(false);
            AtomicBoolean textEmitted = new AtomicBoolean(false);
            Flux<StreamResponse> textFlux = answerClient
                    .prompt()
                    .system(ANSWER_SYSTEM)
                    .user(userText)
                    .options(optionsFactory.chatOptions(null, 0.5).mutate())
                    .stream()
                    .content()
                    .filter(chunk -> chunk != null && !chunk.isEmpty())
                    .map(chunk -> {
                        textEmitted.set(true);
                        return new StreamResponse(chunk);
                    })
                    .doOnComplete(() -> recordRag2Usage(question, true, recorded))
                    .doOnError(e -> recordRag2Usage(question, false, recorded))
                    .doOnCancel(() -> recordRag2Usage(question, false, recorded))
                    // 首个 token 之前连接被重置时自动重试一次
                    .retryWhen(reactor.util.retry.Retry.max(1).filter(e -> !textEmitted.get()));
            Flux<StreamResponse> refsFlux = refs.isEmpty() ? Flux.empty() : Flux.just(new StreamResponse(refs));
            return Flux.concat(refsFlux, textFlux).onErrorResume(e -> {
                logger.warn("[RAG2] 流式答案生成失败: {}", AiErrorResolver.describeStreamFailure(e));
                recordRag2Usage(question, false, recorded);
                return Flux.just(new StreamResponse("生成回答时发生错误：" + AiErrorResolver.describeStreamFailure(e)));
            });
        });
    }

    private void recordRag2Usage(String question, boolean success, AtomicBoolean recorded) {
        if (usageMeter != null && recorded.compareAndSet(false, true)) {
            usageMeter.recordChat("rag2", question, success);
        }
    }

    @Override
    public int ingest(MultipartFile file, String organId) throws IOException {
        return ingest(file, organId, null);
    }

    @Override
    public int ingest(MultipartFile file, String organId, String categoryParam) throws IOException {
        String tenant = TenantValidator.validate(organId);
        String category = CategoryUtil.normalize(categoryParam);
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("上传的文件为空");
        }
        String filename = file.getOriginalFilename();
        List<Document> parsed;
        if (filename != null && filename.toLowerCase().endsWith(".pdf")) {
            try {
                parsed = new org.springframework.ai.reader.pdf.PagePdfDocumentReader(
                                new org.springframework.core.io.InputStreamResource(file.getInputStream()))
                        .get();
            } catch (RuntimeException e) {
                if (PdfErrorUtil.isEncrypted(e)) {
                    throw new IllegalArgumentException("PDF 文件已加密，需要密码才能解析，暂无法入库");
                }
                throw e;
            }
        } else {
            parsed = new org.springframework.ai.reader.tika.TikaDocumentReader(
                            new org.springframework.core.io.InputStreamResource(file.getInputStream()))
                    .get();
        }
        if (parsed == null || parsed.isEmpty()) {
            throw new IllegalStateException("文档解析结果为空");
        }
        // 去重检查必须在任何写入副作用（向量入库 / BM25 / 持久化 / 登记）之前
        String content = parsed.stream().map(Document::getText).reduce("", String::concat);
        String contentHash = com.jrl.rag2.DocumentRegistry.hash(content);
        if (documentRegistry != null) {
            String existing = documentRegistry.findDuplicate(tenant, contentHash);
            if (existing != null && dedupeEnabled) {
                throw new IllegalArgumentException("该文档内容已入库（docId=" + existing + "），如需重新入库请先删除");
            }
        }
        int total = 0;
        List<Document> toStore = new ArrayList<>();
        for (Document doc : parsed) {
            // 部分 PDF 解析出的 metadata 含 null 值，Spring AI 的 Document 不接受 null metadata
            if (doc.getMetadata() != null) {
                doc.getMetadata().entrySet().removeIf(e -> e.getKey() == null || e.getValue() == null);
            }
            doc.getMetadata().put("organId", tenant);
            doc.getMetadata().put("filename", filename);
            doc.getMetadata().put("category", category);
            List<ParentChildSplitter.Family> families = splitter.split(doc, childSize, parentSize, overlap);
            List<Document> flat = splitter.flatten(families);
            toStore.addAll(flat);
            total += flat.size();
        }
        // 入库（父子切片一起）；BM25 只索引子切片，父切片单独登记供命中后回填全文
        for (int i = 0; i < toStore.size(); i += 10) {
            int end = Math.min(i + 10, toStore.size());
            List<Document> batch = toStore.subList(i, end);
            vectorStore.accept(batch);
        }
        for (Document d : toStore) {
            String level = String.valueOf(d.getMetadata().get(ParentChildSplitter.META_LEVEL));
            if ("parent".equals(level)) {
                bm25Index.addParent(tenant, docId(d), d);
            } else if ("child".equals(level)) {
                bm25Index.add(tenant, docId(d), d.getText(), d);
            }
        }
        if (usageMeter != null && !toStore.isEmpty()) {
            int chars = toStore.stream()
                    .mapToInt(d -> d.getText() == null ? 0 : d.getText().length())
                    .sum();
            usageMeter.recordEmbedding("embedding", chars, true);
        }
        logger.info(
                "[RAG2] 父子切片入库 租户={} 切片数={}（子索引={}）",
                tenant,
                total,
                toStore.stream()
                        .filter(d -> "child".equals(d.getMetadata().get(ParentChildSplitter.META_LEVEL)))
                        .count());
        if (bm25Persistence != null) {
            bm25Persistence.save(tenant);
        }
        if (documentRegistry != null) {
            documentRegistry.register(tenant, filename, contentHash, total, category);
        }
        return total;
    }

    @Override
    public int reindex(String organId) {
        String tenant = TenantValidator.validateOrEmpty(organId);
        // 优先使用 Qdrant scroll 全量拉取（不受 topK/相似度影响）；未装配 QdrantClient 时回退旧逻辑
        List<Document> docs;
        if (qdrantClient != null && qdrantProperties != null) {
            try {
                docs = scrollAllDocuments(tenant);
            } catch (Exception e) {
                logger.warn("[RAG2] Qdrant scroll 重建索引失败（向量库离线？）: {}", e.getMessage());
                return 0;
            }
        } else {
            try {
                var b = org.springframework.ai.vectorstore.SearchRequest.builder()
                        .query("知识")
                        .topK(500)
                        .similarityThreshold(0.0);
                if (!tenant.isEmpty()) {
                    b.filterExpression("organId == '" + tenant + "'");
                }
                final var request = b.build();
                var future =
                        java.util.concurrent.CompletableFuture.supplyAsync(() -> vectorStore.similaritySearch(request));
                try {
                    docs = future.get(reindexTimeoutSeconds, java.util.concurrent.TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException e) {
                    future.cancel(true);
                    logger.warn("[RAG2] BM25 索引重建超时（{}s），向量库可能离线，返回 0", reindexTimeoutSeconds);
                    return 0;
                } catch (java.util.concurrent.ExecutionException e) {
                    logger.warn(
                            "[RAG2] BM25 索引重建失败: {}",
                            e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
                    return 0;
                }
            } catch (Exception e) {
                logger.warn("[RAG2] BM25 索引重建失败（向量库离线？）: {}", e.getMessage());
                return 0;
            }
        }
        if (docs == null || docs.isEmpty()) {
            return 0;
        }
        bm25Index.clear(tenant);
        for (Document d : docs) {
            String docTenant = tenant.isEmpty() ? String.valueOf(d.getMetadata().getOrDefault("organId", "")) : tenant;
            String level = String.valueOf(d.getMetadata().get(ParentChildSplitter.META_LEVEL));
            if ("parent".equals(level)) {
                bm25Index.addParent(docTenant, docId(d), d);
            } else {
                bm25Index.add(docTenant, docId(d), d.getText(), d);
            }
        }
        logger.info("[RAG2] BM25 索引重建 租户={} 文档数={}", tenant, docs.size());
        if (bm25Persistence != null) {
            bm25Persistence.save(tenant);
        }
        return docs.size();
    }

    /** 使用 Qdrant scroll 分页拉取全部点（可按租户过滤），返回带文档正文与元数据的 Document。 */
    private List<Document> scrollAllDocuments(String tenant) throws Exception {
        String collection = qdrantProperties.getCollectionName();
        long timeoutSeconds = Math.max(1, reindexTimeoutSeconds);
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        List<Document> out = new ArrayList<>();
        Common.PointId offset = null;
        while (true) {
            long remainingMs = deadline - System.currentTimeMillis();
            if (remainingMs <= 0) {
                throw new java.util.concurrent.TimeoutException("Qdrant scroll 超时（" + timeoutSeconds + "s）");
            }
            Points.ScrollPoints.Builder builder = Points.ScrollPoints.newBuilder()
                    .setCollectionName(collection)
                    .setLimit(256)
                    .setWithPayload(Points.WithPayloadSelector.newBuilder()
                            .setEnable(true)
                            .build());
            if (!tenant.isEmpty()) {
                builder.setFilter(Common.Filter.newBuilder()
                        .addMust(ConditionFactory.matchKeyword("organId", tenant))
                        .build());
            }
            if (offset != null) {
                builder.setOffset(offset);
            }
            Points.ScrollResponse resp = qdrantClient
                    .scrollAsync(builder.build(), Duration.ofMillis(remainingMs))
                    .get(remainingMs, TimeUnit.MILLISECONDS);
            for (Points.RetrievedPoint point : resp.getResultList()) {
                Map<String, JsonWithInt.Value> payload = point.getPayloadMap();
                JsonWithInt.Value content = payload.get("doc_content");
                String text = content == null ? "" : content.getStringValue();
                Map<String, Object> metadata = new LinkedHashMap<>();
                payload.forEach((k, v) -> {
                    if (!"doc_content".equals(k)) {
                        Object value = qdrantValue(v);
                        if (value != null) {
                            metadata.put(k, value);
                        }
                    }
                });
                out.add(Document.builder()
                        .id(point.getId().getUuid())
                        .text(text)
                        .metadata(metadata)
                        .build());
            }
            if (!resp.hasNextPageOffset()) {
                break;
            }
            offset = resp.getNextPageOffset();
        }
        return out;
    }

    private static Object qdrantValue(JsonWithInt.Value value) {
        if (value == null) {
            return null;
        }
        return switch (value.getKindCase()) {
            case STRING_VALUE -> value.getStringValue();
            case INTEGER_VALUE -> value.getIntegerValue();
            case DOUBLE_VALUE -> value.getDoubleValue();
            case BOOL_VALUE -> value.getBoolValue();
            case LIST_VALUE ->
                value.getListValue().getValuesList().stream()
                        .map(Rag2ServiceImpl::qdrantValue)
                        .toList();
            case STRUCT_VALUE -> {
                Map<String, Object> m = new LinkedHashMap<>();
                value.getStructValue().getFieldsMap().forEach((k, v) -> m.put(k, qdrantValue(v)));
                yield m;
            }
            default -> null;
        };
    }

    @Override
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("queryRewriteEnabled", queryRewriteEnabled);
        m.put("parentChildEnabled", parentChildEnabled);
        // 反映真实可用性：配置开启 + dashscope 供应商 + RerankModel bean 存在。
        m.put(
                "rerankEnabled",
                rerankEnabled
                        && routerProperties.provider() == ModelRouterProperties.Provider.DASHSCOPE
                        && rerankProvider.getIfAvailable() != null);
        m.put("childSize", childSize);
        m.put("parentSize", parentSize);
        m.put("bm25Docs", bm25Index.totalSize());
        m.put("provider", routerProperties.getAiProvider());
        return m;
    }

    // ===== 内部辅助 =====

    private RetrievalResult retrieveForQuestion(String question, String tenant, List<String> cats) {
        long t0 = System.currentTimeMillis();
        List<String> queries = rewriter.rewrite(question, queryRewriteEnabled);
        long queryMs = System.currentTimeMillis() - t0;

        long t1 = System.currentTimeMillis();
        LinkedHashMap<String, HybridRetriever.Hit> merged = new LinkedHashMap<>();
        List<Map<String, Object>> traces = new ArrayList<>();
        for (String q : queries) {
            List<HybridRetriever.Hit> hits = retriever.retrieve(q, tenant, cats);
            Map<String, Object> trace = new LinkedHashMap<>();
            trace.put("query", q);
            List<Map<String, Object>> chunkList = new ArrayList<>();
            for (HybridRetriever.Hit h : hits) {
                String id = docId(h.document());
                merged.putIfAbsent(id, h);
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("content", clip(h.document().getText(), 200));
                c.put("relevance", round(h.rrfScore()));
                c.put("source", h.source());
                c.put("filename", h.document().getMetadata().getOrDefault("filename", "未知文档"));
                Object page = h.document().getMetadata().get("page");
                if (page != null) {
                    c.put("page", page);
                }
                chunkList.add(c);
            }
            trace.put("chunks", chunkList);
            traces.add(trace);
        }
        long retrieveMs = System.currentTimeMillis() - t1;

        List<HybridRetriever.Hit> hits = new ArrayList<>(merged.values());
        long t2 = System.currentTimeMillis();
        hits = maybeRerank(question, hits);
        long rerankMs = System.currentTimeMillis() - t2;
        return new RetrievalResult(queries, traces, hits, queryMs, retrieveMs, rerankMs);
    }

    private String buildContext(String tenant, List<HybridRetriever.Hit> finalHits) {
        StringBuilder context = new StringBuilder();
        for (int i = 0; i < finalHits.size(); i++) {
            Document d = finalHits.get(i).document();
            String content = parentChildEnabled ? resolveParentText(tenant, d) : d.getText();
            String filename = String.valueOf(d.getMetadata().getOrDefault("filename", "未知文档"));
            Object page = d.getMetadata().get("page");
            context.append("【")
                    .append(i + 1)
                    .append("】")
                    .append(filename)
                    .append(page == null ? "" : " 第" + page + "页")
                    .append("：\n")
                    .append(content)
                    .append("\n\n");
        }
        return context.toString();
    }

    private record RetrievalResult(
            List<String> queries,
            List<Map<String, Object>> traces,
            List<HybridRetriever.Hit> hits,
            long queryMs,
            long retrieveMs,
            long rerankMs) {}

    private List<HybridRetriever.Hit> maybeRerank(String query, List<HybridRetriever.Hit> hits) {
        if (!rerankEnabled
                || hits.size() <= 1
                || routerProperties.provider() != ModelRouterProperties.Provider.DASHSCOPE) {
            return hits;
        }
        RerankModel model = rerankProvider.getIfAvailable();
        if (model == null) {
            return hits;
        }
        try {
            // DashScope Rerank 对空文档/超长文档会报 400 InvalidParameter；这里过滤空切片并截断超长文本，
            // 同时保留 id → 原始 Hit 的映射，rerank 返回后仍使用原始文档（上下文/父切片不受截断影响）。
            List<Document> docs = new ArrayList<>();
            Map<String, HybridRetriever.Hit> hitById = new LinkedHashMap<>();
            for (HybridRetriever.Hit h : hits) {
                Document d = h.document();
                if (d == null || d.getText() == null || d.getText().isBlank()) {
                    continue;
                }
                String id = docId(d);
                String text = d.getText();
                if (text.length() > RERANK_MAX_DOC_CHARS) {
                    text = text.substring(0, RERANK_MAX_DOC_CHARS);
                }
                Document.Builder copy = Document.builder().id(id).text(text);
                if (d.getMetadata() != null && !d.getMetadata().isEmpty()) {
                    copy.metadata(d.getMetadata());
                }
                docs.add(copy.build());
                hitById.put(id, h);
            }
            if (docs.size() <= 1) {
                return hits;
            }
            long timeout = rerankTimeoutSeconds > 0 ? rerankTimeoutSeconds : 15;
            CompletableFuture<RerankResponse> future =
                    CompletableFuture.supplyAsync(() -> model.call(new RerankRequest(query, docs)));
            RerankResponse resp;
            try {
                resp = future.get(timeout, TimeUnit.SECONDS);
            } catch (TimeoutException te) {
                future.cancel(true);
                logger.warn("[RAG2] Rerank 超时（{}s），使用 RRF 排序", timeout);
                return hits;
            }
            if (resp == null || resp.getResults() == null) {
                return hits;
            }
            List<HybridRetriever.Hit> reranked = new ArrayList<>();
            for (var withScore : resp.getResults()) {
                Document out = withScore.getOutput();
                HybridRetriever.Hit original = out == null ? null : hitById.get(docId(out));
                if (original == null) {
                    continue;
                }
                double score = withScore.getScore() == null ? 0 : withScore.getScore();
                reranked.add(new HybridRetriever.Hit(original.document(), score, original.source()));
            }
            if (reranked.isEmpty()) {
                return hits;
            }
            logger.info("[RAG2] Rerank 完成 {} 条", reranked.size());
            return reranked;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            Throwable cause = e.getCause() == null ? e : e.getCause();
            logger.warn(
                    "[RAG2] Rerank 失败，使用 RRF 排序: {}",
                    cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage());
            return hits;
        }
    }

    /** 命中子切片时回查其父切片全文，避免上下文被截断。 */
    private String resolveParentText(String tenant, Document d) {
        Object level = d.getMetadata().get(ParentChildSplitter.META_LEVEL);
        if (!"child".equals(String.valueOf(level))) {
            return d.getText();
        }
        Object pid = d.getMetadata().get(ParentChildSplitter.META_PARENT_ID);
        if (pid == null) {
            return d.getText();
        }
        String parentId = String.valueOf(pid);
        Document parent = bm25Index.parent(tenant, parentId);
        if (parent == null && (tenant == null || tenant.isBlank())) {
            parent = bm25Index.findParent(parentId);
        }
        if (parent == null) {
            parent = bm25Index.document(tenant, parentId);
        }
        return parent != null && parent.getText() != null ? parent.getText() : d.getText();
    }

    /** 把多轮历史拼进用户消息（保留最近 10 条，单条截断，避免上下文无限膨胀）。 */
    private String buildUserText(String context, String question, List<Map<String, String>> history) {
        StringBuilder sb = new StringBuilder();
        if (history != null && !history.isEmpty()) {
            List<Map<String, String>> turns =
                    history.size() > 10 ? history.subList(history.size() - 10, history.size()) : history;
            StringBuilder h = new StringBuilder();
            for (Map<String, String> turn : turns) {
                if (turn == null) {
                    continue;
                }
                String role = turn.get("role");
                String content = turn.get("content");
                if (content == null || content.isBlank()) {
                    continue;
                }
                String label = "assistant".equalsIgnoreCase(role) ? "助手" : "用户";
                h.append(label).append("：").append(clip(content, 1000)).append("\n");
            }
            if (h.length() > 0) {
                sb.append("历史对话：\n").append(h).append("\n");
            }
        }
        sb.append("检索上下文：\n").append(context).append("\n\n用户问题：").append(question);
        return sb.toString();
    }

    private List<Map<String, Object>> buildReferences(List<HybridRetriever.Hit> hits) {
        List<Map<String, Object>> refs = new ArrayList<>();
        for (HybridRetriever.Hit h : hits) {
            Document d = h.document();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("filename", d.getMetadata().getOrDefault("filename", "未知文档"));
            Object page = d.getMetadata().get("page");
            if (page != null) {
                m.put("page", page);
            }
            Object category = d.getMetadata().get("category");
            if (category != null) {
                m.put("category", category);
            }
            m.put("content", clip(d.getText(), 200));
            m.put("relevance", round(h.rrfScore()));
            m.put("source", h.source());
            Object pid = d.getMetadata().get(ParentChildSplitter.META_PARENT_ID);
            if (pid != null) {
                m.put("parentId", pid);
            }
            refs.add(m);
        }
        return refs;
    }

    private void stage(List<Map<String, Object>> stages, String name, long ms) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("stage", name);
        s.put("ms", ms);
        stages.add(s);
    }

    private String docId(Document d) {
        if (d.getId() != null) {
            return d.getId();
        }
        Object fn = d.getMetadata().get("filename");
        String base = fn == null ? "" : String.valueOf(fn);
        return base + "|" + HashUtil.sha256(d.getText());
    }

    private String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
