package com.jrl.config.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * 多供应商向量模型路由。
 *
 * <p>通过 ApplicationContext 按 Bean 名懒解析当前供应商的 EmbeddingModel：
 * 配置哪个供应商就委托给谁，选中的 Bean 缺失时给出明确错误而非空指针。</p>
 */
@Component
@Primary
public class RoutingEmbeddingModel implements EmbeddingModel {

    private static final Logger logger = LoggerFactory.getLogger(RoutingEmbeddingModel.class);

    private final ModelRouterProperties properties;
    private final ApplicationContext context;

    public RoutingEmbeddingModel(ModelRouterProperties properties, ApplicationContext context) {
        this.properties = properties;
        this.context = context;
        logger.info("[模型路由] EmbeddingModel 已就绪，当前供应商={}", properties.getAiProvider());
    }

    private String beanName() {
        return switch (properties.provider()) {
            case OPENAI -> "openAiEmbeddingModel";
            case OLLAMA -> "ollamaEmbeddingModel";
            default -> "dashscopeEmbeddingModel";
        };
    }

    private EmbeddingModel delegate() {
        String name = beanName();
        try {
            return context.getBean(name, EmbeddingModel.class);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "当前供应商 " + properties.getAiProvider() + " 的向量模型未装配（Bean: " + name + "），请检查配置或改用 dashscope", e);
        }
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        return delegate().call(request);
    }

    @Override
    public float[] embed(Document document) {
        return delegate().embed(document);
    }

    @Override
    public int dimensions() {
        try {
            return delegate().dimensions();
        } catch (Exception e) {
            logger.warn("[模型路由] 无法获取向量维度：{}", e.getMessage());
            return 0;
        }
    }
}
