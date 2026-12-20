package com.jrl.config.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** ModelRouterProperties 纯单元测试：供应商解析的容错性。 */
class ModelRouterPropertiesTest {

    @Test
    @DisplayName("默认值：dashscope")
    void defaults() {
        ModelRouterProperties p = new ModelRouterProperties();
        assertEquals("dashscope", p.getAiProvider());
        assertEquals(ModelRouterProperties.Provider.DASHSCOPE, p.provider());
        assertTrue(p.isRerankEnabled());
    }

    @Test
    @DisplayName("parse：大小写不敏感")
    void parse_caseInsensitive() {
        assertEquals(ModelRouterProperties.Provider.OPENAI,
                ModelRouterProperties.Provider.parse("OpenAI"));
        assertEquals(ModelRouterProperties.Provider.OLLAMA,
                ModelRouterProperties.Provider.parse("OLLAMA"));
        assertEquals(ModelRouterProperties.Provider.DASHSCOPE,
                ModelRouterProperties.Provider.parse("DashScope"));
    }

    @Test
    @DisplayName("parse：null/空白/未知值一律回退 dashscope")
    void parse_fallback() {
        assertEquals(ModelRouterProperties.Provider.DASHSCOPE,
                ModelRouterProperties.Provider.parse(null));
        assertEquals(ModelRouterProperties.Provider.DASHSCOPE,
                ModelRouterProperties.Provider.parse("   "));
        assertEquals(ModelRouterProperties.Provider.DASHSCOPE,
                ModelRouterProperties.Provider.parse("unknown-provider"));
    }

    @Test
    @DisplayName("provider() 跟随 aiProvider 变更")
    void providerFollowsProperty() {
        ModelRouterProperties p = new ModelRouterProperties();
        p.setAiProvider("openai");
        assertEquals(ModelRouterProperties.Provider.OPENAI, p.provider());
        p.setAiProvider("ollama");
        assertEquals(ModelRouterProperties.Provider.OLLAMA, p.provider());
    }

    @Test
    @DisplayName("rerankEnabled 可关闭")
    void rerankToggle() {
        ModelRouterProperties p = new ModelRouterProperties();
        p.setRerankEnabled(false);
        assertFalse(p.isRerankEnabled());
    }
}
