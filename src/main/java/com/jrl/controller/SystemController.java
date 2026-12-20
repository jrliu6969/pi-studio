package com.jrl.controller;

import com.jrl.common.Result;
import com.jrl.config.model.ModelRouterProperties;
import com.jrl.rag2.DocumentRegistry;
import com.jrl.store.KeyValueStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 首次使用就绪状态：只暴露安全的配置结论（是否已配置模型 Key、存储模式、文档数量），
 * 不返回任何 Key/密码内容。工作台用它给出“还差一步”的友好引导。
 */
@Tag(name = "系统就绪", description = "首次使用引导所需的只读状态")
@RestController
@RequestMapping("/system")
public class SystemController {

    private final ModelRouterProperties router;
    private final KeyValueStore store;
    private final DocumentRegistry registry;
    private final Environment env;

    public SystemController(
            ModelRouterProperties router, KeyValueStore store, DocumentRegistry registry, Environment env) {
        this.router = router;
        this.store = store;
        this.registry = registry;
        this.env = env;
    }

    @GetMapping("/readiness")
    @Operation(summary = "获取首次使用就绪状态（公开只读，不含任何密钥）")
    public Result<Map<String, Object>> readiness() {
        ModelRouterProperties.Provider provider = router.provider();
        boolean configured;
        String hint = null;
        switch (provider) {
            case OPENAI -> {
                configured = hasRealKey(env.getProperty("spring.ai.openai.api-key"));
                if (!configured) {
                    hint = "还没有配置模型 Key：在项目根目录 .env 中填写 OPENAI_API_KEY（以及 OPENAI_BASE_URL），"
                            + "保存后重新启动应用即可开始问答（Docker Compose 环境请执行 docker compose up -d 重启）。";
                }
            }
            case OLLAMA -> configured = true;
            default -> {
                configured = hasRealKey(env.getProperty("spring.ai.dashscope.api-key"));
                if (!configured) {
                    hint = "还没有配置模型 Key：在项目根目录 .env 中填写 DASHSCOPE_API_KEY，"
                            + "保存后重新启动应用即可开始问答（Docker Compose 环境请执行 docker compose up -d 重启）。";
                }
            }
        }

        List<Map<String, Object>> categories = registry.categories(null);
        int documentCount = categories.stream()
                .mapToInt(m -> m.get("documents") instanceof Number n ? n.intValue() : 0)
                .sum();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("aiProvider", provider.name().toLowerCase());
        out.put("aiModel", router.getChatModel());
        out.put("modelConfigured", configured);
        if (hint != null) {
            out.put("setupHint", hint);
        }
        out.put("storeBackend", store.backend());
        out.put("storeDurable", "mysql".equals(store.backend()));
        out.put("documentCount", documentCount);
        return Result.success(out);
    }

    /** 占位 Key（如 sk-placeholder-change-me、sk-xxx）不算已配置；只做判断，不返回 Key 本身。 */
    static boolean hasRealKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        String k = key.trim();
        return !k.contains("placeholder") && !k.contains("你的") && !k.equalsIgnoreCase("sk-xxx");
    }
}
