package com.jrl.config;

import io.qdrant.client.QdrantClient;
import io.qdrant.client.grpc.Collections;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.qdrant.autoconfigure.QdrantVectorStoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Qdrant 容错初始化器。
 *
 * <p>背景：Spring AI 的 {@code QdrantVectorStore} 在 {@code initialize-schema=true} 时，
 * 会在 {@code afterPropertiesSet()} 中同步调用 {@code isCollectionExists()} 探测 Qdrant。
 * 一旦向量库不可达，该异常会冒泡为 Bean 创建失败，直接导致整个应用启动中止
 * （拍照识花等与向量库无关的功能也一起挂掉）。</p>
 *
 * <p>这里把建集合的动作挪到启动完成之后异步执行：
 * <ul>
 *     <li>Qdrant 在线且集合不存在 → 自动按 EmbeddingModel 的维度创建 Cosine 集合；</li>
 *     <li>Qdrant 在线且集合已存在 → 直接跳过；</li>
 *     <li>Qdrant 离线 → 只打印 WARN 日志，应用照常启动，RAG 接口在被调用时再报错。</li>
 * </ul>
 * 需要在启动期就强校验向量库时，把 {@code QDRANT_INITIALIZE_SCHEMA} 设为 true 即可恢复原行为。
 */
@Component
public class QdrantInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(QdrantInitializer.class);
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(3);
    private static final long AWAIT_TIMEOUT_SECONDS = 4;

    private final QdrantClient qdrantClient;
    private final QdrantVectorStoreProperties properties;
    private final EmbeddingModel embeddingModel;
    private final QdrantConnectivity connectivity;

    /**
     * 向量维度兜底值：dimensions() 探测失败时（如 Key 无效/未配置）用它建集合。
     * 默认 1024 对应 text-embedding-v3；换模型时按实际维度调整 EMBEDDING_DIMENSIONS。
     */
    @Value("${app.embedding-dimensions:1024}")
    private int fallbackDimensions;

    public QdrantInitializer(
            QdrantClient qdrantClient,
            QdrantVectorStoreProperties properties,
            @org.springframework.beans.factory.annotation.Qualifier("routingEmbeddingModel")
                    EmbeddingModel embeddingModel,
            QdrantConnectivity connectivity) {
        this.qdrantClient = qdrantClient;
        this.properties = properties;
        this.embeddingModel = embeddingModel;
        this.connectivity = connectivity;
    }

    @Override
    public void run(ApplicationArguments args) {
        String endpoint = connectivity.endpoint();
        // 先做 TCP 预探测：离线时只留一行中文 WARN，不调用 gRPC 客户端打出 ERROR 堆栈
        if (!connectivity.isReachable()) {
            log.warn(
                    "[Qdrant] 未连接 {}：知识库上传/查资料不可用，“直接回答”不受影响。"
                            + "需要知识库时请先启动 Qdrant：docker run -d --name qdrant -p 6333:6333 -p 6334:6334 "
                            + "qdrant/qdrant:v1.18.3（或检查 QDRANT_HOST / QDRANT_PORT），然后重启应用。",
                    endpoint);
            return;
        }
        Thread worker = new Thread(this::ensureCollection, "qdrant-init");
        worker.setDaemon(true);
        worker.start();
    }

    private void ensureCollection() {
        String collection = properties.getCollectionName();
        String endpoint = properties.getHost() + ":" + properties.getPort();
        try {
            boolean exists = qdrantClient
                    .collectionExistsAsync(collection, PROBE_TIMEOUT)
                    .get(AWAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            if (exists) {
                log.info("[Qdrant] 集合 {} 已存在，跳过初始化（{}）", collection, endpoint);
                return;
            }

            // 配置优先：显式配置维度时直接用，不调用 dimensions()——
            // 后者会触发一次真实 embed 探测，占位/失效 Key 时底层 SDK 反复重试会长时间卡住。
            int dimensions = fallbackDimensions > 0 ? fallbackDimensions : embeddingModel.dimensions();
            if (dimensions <= 0) {
                dimensions = 1024;
                log.warn("[Qdrant] 向量维度探测失败，使用默认维度 {} 建集合", dimensions);
            }
            Collections.VectorParams vectorParams = Collections.VectorParams.newBuilder()
                    .setDistance(Collections.Distance.Cosine)
                    .setSize(dimensions)
                    .build();

            qdrantClient
                    .createCollectionAsync(collection, vectorParams, PROBE_TIMEOUT)
                    .get(AWAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            log.info("[Qdrant] 集合 {} 创建成功，维度 {}（{}）", collection, dimensions, endpoint);
        } catch (Exception e) {
            log.warn(
                    "[Qdrant] 连接或初始化失败（{}），向量检索与知识库问答将不可用；"
                            + "应用继续启动，识花等非向量功能不受影响。请检查 Qdrant 服务或调整 QDRANT_HOST / QDRANT_PORT。"
                            + " 原因：{}",
                    endpoint,
                    rootMessage(e));
        }
    }

    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getClass().getSimpleName() + ": " + current.getMessage();
    }
}
