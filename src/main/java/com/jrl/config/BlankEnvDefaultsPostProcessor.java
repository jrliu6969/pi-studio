package com.jrl.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.HashMap;
import java.util.Map;

/**
 * 兜底处理 .env 中留空的模型 Key：Spring 的占位符默认值只在属性“缺失”时生效，
 * 遇到 `OPENAI_API_KEY=` 这种空值会把 api-key 解析为空串，导致 OpenAI 自动装配直接启动失败。
 * 这里在配置加载完成后检查：仅当对应 Key 为空时补一个占位值，真实值不受影响。
 */
public class BlankEnvDefaultsPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final String DASHSCOPE_KEY = "spring.ai.dashscope.api-key";
    private static final String OPENAI_KEY = "spring.ai.openai.api-key";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> defaults = new HashMap<>();
        if (isBlank(environment.getProperty(OPENAI_KEY))) {
            defaults.put(OPENAI_KEY, "sk-placeholder");
        }
        if (isBlank(environment.getProperty(DASHSCOPE_KEY))) {
            defaults.put(DASHSCOPE_KEY, "sk-placeholder-not-configured");
        }
        if (!defaults.isEmpty()) {
            environment.getPropertySources().addFirst(new MapPropertySource("piStudioBlankKeyDefaults", defaults));
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}