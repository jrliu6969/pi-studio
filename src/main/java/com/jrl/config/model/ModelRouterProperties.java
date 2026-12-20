package com.jrl.config.model;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 统一的多供应商路由配置。业务与各 Service 只读这里，屏蔽底层各 starter 的属性差异。
 *
 * <p>切换供应商只需改 {@code app.ai-provider}（或在启动参数里 -Dapp.ai-provider=openai），
 * 无需改任何 Java 代码。各供应商自身的连接参数仍放在标准的 spring.ai.* 命名空间下。</p>
 */
@Component
@ConfigurationProperties(prefix = "app")
public class ModelRouterProperties {

    /** 当前启用的供应商：dashscope | openai | ollama。 */
    private String aiProvider = "dashscope";

    /** 聊天/文本生成模型名（RAG 问答使用）。 */
    private String chatModel = "qwen-plus";

    /** 视觉模型名（拍照识花使用）。 */
    private String visionModel = "qwen3-vl-plus";

    /** 向量化模型名（文档入库/检索使用）。 */
    private String embeddingModel = "text-embedding-v3";

    /** 是否启用 Rerank（仅 dashscope 支持，其他供应商自动忽略）。 */
    private boolean rerankEnabled = true;

    public String getAiProvider() {
        return aiProvider;
    }

    public void setAiProvider(String aiProvider) {
        this.aiProvider = aiProvider;
    }

    public String getChatModel() {
        return chatModel;
    }

    public void setChatModel(String chatModel) {
        this.chatModel = chatModel;
    }

    public String getVisionModel() {
        return visionModel;
    }

    public void setVisionModel(String visionModel) {
        this.visionModel = visionModel;
    }

    public String getEmbeddingModel() {
        return embeddingModel;
    }

    public void setEmbeddingModel(String embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    public boolean isRerankEnabled() {
        return rerankEnabled;
    }

    public void setRerankEnabled(boolean rerankEnabled) {
        this.rerankEnabled = rerankEnabled;
    }

    public enum Provider {
        DASHSCOPE,
        OPENAI,
        OLLAMA;

        public static Provider parse(String value) {
            if (value == null || value.isBlank()) {
                return DASHSCOPE;
            }
            return switch (value.toLowerCase()) {
                case "openai" -> OPENAI;
                case "ollama" -> OLLAMA;
                default -> DASHSCOPE;
            };
        }
    }

    public Provider provider() {
        return Provider.parse(aiProvider);
    }
}
