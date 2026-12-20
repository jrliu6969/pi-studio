package com.jrl.config.model;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ModelOptionsFactory 纯单元测试：验证按供应商构造正确的 ChatOptions。
 * 这是多供应商路由的核心契约——尤其是 DashScope 识花的 multiModel 开关不能丢。
 */
class ModelOptionsFactoryTest {

    private ModelOptionsFactory factoryFor(String provider) {
        ModelRouterProperties p = new ModelRouterProperties();
        p.setAiProvider(provider);
        p.setChatModel("app-chat-model");
        p.setVisionModel("app-vision-model");
        return new ModelOptionsFactory(p);
    }

    // ---------- chatOptions ----------

    @Test
    @DisplayName("DashScope chatOptions：显式 model 优先，温度透传")
    void dashscope_chat_explicit() {
        ChatOptions o = factoryFor("dashscope").chatOptions("explicit-model", 0.7);
        assertInstanceOf(DashScopeChatOptions.class, o);
        assertEquals("explicit-model", o.getModel());
        assertEquals(0.7, o.getTemperature());
    }

    @Test
    @DisplayName("DashScope chatOptions：model 为空时用 app.chat-model")
    void dashscope_chat_default() {
        ChatOptions o = factoryFor("dashscope").chatOptions(null, 0.5);
        assertEquals("app-chat-model", o.getModel());
        ChatOptions o2 = factoryFor("dashscope").chatOptions("  ", 0.5);
        assertEquals("app-chat-model", o2.getModel());
    }

    @Test
    @DisplayName("OpenAI chatOptions：显式 model 透传，类型正确")
    void openai_chat_explicit() {
        ChatOptions o = factoryFor("openai").chatOptions("gpt-4o", 0.3);
        assertInstanceOf(OpenAiChatOptions.class, o);
        assertEquals("gpt-4o", o.getModel());
        assertEquals(0.3, o.getTemperature());
    }

    @Test
    @DisplayName("OpenAI chatOptions：不传 dashscope 模型名（避免错误覆盖）")
    void openai_chat_noCrossProviderModel() {
        ChatOptions o = factoryFor("openai").chatOptions(null, 0.5);
        assertInstanceOf(OpenAiChatOptions.class, o);
        assertNotEquals("app-chat-model", o.getModel(),
                "非 dashscope 供应商不应使用 app.chat-model 默认值");
    }

    @Test
    @DisplayName("Ollama chatOptions：类型正确、温度透传")
    void ollama_chat() {
        ChatOptions o = factoryFor("ollama").chatOptions("llama3", 0.2);
        assertInstanceOf(OllamaChatOptions.class, o);
        assertEquals("llama3", o.getModel());
        assertEquals(0.2, o.getTemperature());
    }

    // ---------- visionOptions（识花）----------

    @Test
    @DisplayName("DashScope visionOptions：保留 withMultiModel(true)（关键契约）")
    void dashscope_vision_multiModel() {
        ChatOptions o = factoryFor("dashscope").visionOptions("qwen3-vl-plus", 0.1, 200);
        assertInstanceOf(DashScopeChatOptions.class, o);
        DashScopeChatOptions ds = (DashScopeChatOptions) o;
        assertEquals("qwen3-vl-plus", o.getModel());
        assertEquals(Boolean.TRUE, ds.getMultiModel(), "DashScope 识花必须开启 multiModel");
        assertEquals(200, o.getMaxTokens());
        assertEquals(0.1, o.getTemperature());
    }

    @Test
    @DisplayName("DashScope visionOptions：model 为空回退 app.vision-model")
    void dashscope_vision_defaultModel() {
        ChatOptions o = factoryFor("dashscope").visionOptions(null, 0.1, 200);
        assertEquals("app-vision-model", o.getModel());
        assertEquals(Boolean.TRUE, ((DashScopeChatOptions) o).getMultiModel());
    }

    @Test
    @DisplayName("OpenAI visionOptions：原生多模态无需 multiModel，不误传 dashscope 模型名")
    void openai_vision() {
        ChatOptions o = factoryFor("openai").visionOptions("qwen3-vl-plus", 0.1, 200);
        assertInstanceOf(OpenAiChatOptions.class, o);
        assertNotEquals("qwen3-vl-plus", o.getModel(),
                "非 dashscope 不应接收 dashscope 的模型名");
        assertEquals(200, o.getMaxTokens());
    }

    @Test
    @DisplayName("Ollama visionOptions：类型正确")
    void ollama_vision() {
        ChatOptions o = factoryFor("ollama").visionOptions("anything", 0.1, 200);
        assertInstanceOf(OllamaChatOptions.class, o);
        assertEquals(0.1, o.getTemperature());
    }

    @Test
    @DisplayName("未知 provider 回退 DashScope 行为")
    void unknownProviderFallback() {
        ChatOptions o = factoryFor("some-new-provider").visionOptions(null, 0.1, 200);
        assertInstanceOf(DashScopeChatOptions.class, o);
        assertEquals(Boolean.TRUE, ((DashScopeChatOptions) o).getMultiModel());
    }
}
