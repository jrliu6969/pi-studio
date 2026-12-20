package com.jrl.config.model;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Component;

/**
 * 按当前供应商生成对应的 ChatOptions，屏蔽各 starter 的 API 差异。
 *
 * <p>关键：DashScope 识花必须带 {@code multiModel(true)}，否则多模态图片输入会被拒绝；
 * OpenAI/Ollama 原生支持图片输入，无需该开关。用通用 ChatOptions.builder() 会丢失这个能力，
 * 所以这里按供应商分别构造。</p>
 *
 * <p>Spring AI 2.x 起各供应商 Options 统一使用标准 builder 方法（model/temperature/maxTokens），
 * 旧的 {@code withXxx} 方法已移除。</p>
 */
@Component
public class ModelOptionsFactory {

    private final ModelRouterProperties properties;

    public ModelOptionsFactory(ModelRouterProperties properties) {
        this.properties = properties;
    }

    /**
     * 通用聊天选项（RAG 问答等纯文本场景）。
     * <p>model 为空时：非 dashscope 供应商直接使用其 starter 配置的模型（不覆盖），
     * 避免把 dashscope 的模型名错误传给 OpenAI/Ollama；dashscope 用 app.chat-model。</p>
     */
    public ChatOptions chatOptions(String model, double temperature) {
        boolean explicit = model != null && !model.isBlank();
        return switch (properties.provider()) {
            case OPENAI -> {
                var b = OpenAiChatOptions.builder().temperature(temperature);
                yield (explicit ? b.model(model) : b).build();
            }
            case OLLAMA -> {
                var b = OllamaChatOptions.builder().temperature(temperature);
                yield (explicit ? b.model(model) : b).build();
            }
            default ->
                DashScopeChatOptions.builder()
                        .model(explicit ? model : properties.getChatModel())
                        .temperature(temperature)
                        .build();
        };
    }

    /**
     * 视觉选项（拍照识花），temperature 更低以保证识别稳定。
     * <p>非 dashscope 供应商不使用 flower.model（那是 dashscope 模型名），
     * 改用各自 starter 的 chat.options.model（切换时把该模型配成视觉模型即可）。</p>
     */
    public ChatOptions visionOptions(String model, double temperature, int maxTokens) {
        return switch (properties.provider()) {
            case OPENAI ->
                OpenAiChatOptions.builder()
                        .temperature(temperature)
                        .maxTokens(maxTokens)
                        .build();
            case OLLAMA -> OllamaChatOptions.builder().temperature(temperature).build();
            default ->
                DashScopeChatOptions.builder()
                        .model((model == null || model.isBlank()) ? properties.getVisionModel() : model)
                        .multiModel(true) // DashScope 多模态开关，不可省略
                        .temperature(temperature)
                        .maxTokens(maxTokens)
                        .build();
        };
    }
}
