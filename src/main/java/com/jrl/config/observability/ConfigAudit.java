package com.jrl.config.observability;

import com.jrl.security.SecurityProperties;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 启动期配置体检：识别"能启动但会出问题"的配置，输出可操作的提示。
 * 只提示、不拦截启动——保持项目"配置异常不阻塞"的既有承诺。
 */
@Component
public class ConfigAudit {

    private final Environment env;
    private final SecurityProperties security;

    public ConfigAudit(Environment env, SecurityProperties security) {
        this.env = env;
        this.security = security;
    }

    /** 返回配置项 -> 风险描述；为空表示没有需要提醒的项。 */
    public Map<String, String> audit() {
        Map<String, String> findings = new LinkedHashMap<>();
        String provider = env.getProperty("app.ai-provider", "dashscope");

        if ("dashscope".equalsIgnoreCase(provider)) {
            String key = firstNonBlank(
                    System.getenv("DASHSCOPE_API_KEY"),
                    env.getProperty("spring.ai.dashscope.api-key"));
            if (key == null || key.isBlank() || key.startsWith("sk-placeholder")) {
                findings.put("DASHSCOPE_API_KEY", "未配置或为占位值，识花/问答将返回清晰的 401 提示");
            } else if (key.length() < 16) {
                findings.put("DASHSCOPE_API_KEY", "长度异常（" + key.length() + "），请确认是否复制完整");
            }
        }

        if (security.isEnabled()) {
            if ("admin123".equals(security.getPassword())) {
                findings.put("SECURITY_PASSWORD", "仍为默认密码，上线前务必修改");
            }
            if (security.getJwtSecret().startsWith("pi-studio-dev-secret")) {
                findings.put("SECURITY_JWT_SECRET", "仍为开发密钥，请换成至少 32 字节随机串");
            }
        }

        String budget = env.getProperty("app.budget.daily-requests", "200");
        try {
            if (Long.parseLong(budget) <= 0) {
                findings.put("DAILY_BUDGET_REQUESTS", "必须大于 0，当前值会导致额度判断异常");
            }
        } catch (NumberFormatException e) {
            findings.put("DAILY_BUDGET_REQUESTS", "不是合法数字：" + budget);
        }

        return findings;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
