package com.jrl.controller;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.common.Result;
import com.jrl.config.model.ModelRouterProperties;
import com.jrl.rag2.DocumentRegistry;
import com.jrl.store.impl.InMemoryKeyValueStore;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class SystemControllerTest {

    private SystemController controller(String provider, MockEnvironment env, InMemoryKeyValueStore store) {
        ModelRouterProperties router = new ModelRouterProperties();
        router.setAiProvider(provider);
        router.setChatModel("qwen-plus");
        return new SystemController(router, store, new DocumentRegistry(store, new ObjectMapper()), env);
    }

    @Test
    @DisplayName("DashScope 占位 Key：提示未配置模型并给出 .env 配置指引")
    void dashscopePlaceholder() {
        MockEnvironment env =
                new MockEnvironment().withProperty("spring.ai.dashscope.api-key", "sk-placeholder-not-configured");
        Result<Map<String, Object>> r =
                controller("dashscope", env, new InMemoryKeyValueStore()).readiness();
        assertEquals(200, r.getCode());
        Map<String, Object> data = r.getData();
        assertEquals("dashscope", data.get("aiProvider"));
        assertEquals(false, data.get("modelConfigured"));
        assertTrue(String.valueOf(data.get("setupHint")).contains("DASHSCOPE_API_KEY"));
        assertEquals("memory", data.get("storeBackend"));
        assertEquals(false, data.get("storeDurable"));
        assertEquals(0, data.get("documentCount"));
        assertFalse(String.valueOf(data).contains("sk-placeholder-not-configured"), "响应不能回显 Key");
    }

    @Test
    @DisplayName("已配置真实 Key：modelConfigured=true 且不返回 Key 内容")
    void dashscopeConfigured() {
        MockEnvironment env =
                new MockEnvironment().withProperty("spring.ai.dashscope.api-key", "sk-unit-test-fake-key");
        Result<Map<String, Object>> r =
                controller("dashscope", env, new InMemoryKeyValueStore()).readiness();
        Map<String, Object> data = r.getData();
        assertEquals(true, data.get("modelConfigured"));
        assertNull(data.get("setupHint"));
        assertFalse(String.valueOf(data).contains("sk-unit-test-fake-key"));
    }

    @Test
    @DisplayName("Ollama 本地模型无需 Key；文档数量从注册表统计")
    void ollamaAndDocumentCount() {
        InMemoryKeyValueStore store = new InMemoryKeyValueStore();
        DocumentRegistry registry = new DocumentRegistry(store, new ObjectMapper());
        registry.register("default", "a.md", "h1", 3, "养护手册");
        registry.register("default", "b.md", "h2", 2, "制度流程");
        ModelRouterProperties router = new ModelRouterProperties();
        router.setAiProvider("ollama");
        SystemController c = new SystemController(router, store, registry, new MockEnvironment());
        Map<String, Object> data = c.readiness().getData();
        assertEquals("ollama", data.get("aiProvider"));
        assertEquals(true, data.get("modelConfigured"));
        assertEquals(2, data.get("documentCount"));
    }

    @Test
    @DisplayName("Key 有效性判断：空值/占位值不算已配置")
    void hasRealKey() {
        assertFalse(SystemController.hasRealKey(null));
        assertFalse(SystemController.hasRealKey("  "));
        assertFalse(SystemController.hasRealKey("sk-placeholder"));
        assertFalse(SystemController.hasRealKey("sk-placeholder-change-me"));
        assertFalse(SystemController.hasRealKey("sk-你的真实Key"));
        assertTrue(SystemController.hasRealKey("sk-abc123"));
    }
}
