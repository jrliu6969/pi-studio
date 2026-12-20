package com.jrl.config.observability;

import com.jrl.security.SecurityProperties;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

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
            // 以 Spring 解析后的配置为准（已合并环境变量、.env 与默认值），避免与其它自检项判断不一致
            String key = env.getProperty("spring.ai.dashscope.api-key");
            if (key == null || key.isBlank() || key.startsWith("sk-placeholder")) {
                findings.put("DASHSCOPE_API_KEY", "未配置或为占位值：对话/识花/入库会提示先配置模型 Key，在 .env 填写后重启应用");
            } else if (key.length() < 16) {
                findings.put("DASHSCOPE_API_KEY", "长度异常（" + key.length() + "），请确认是否复制完整");
            }
        }

        String password = security.getPassword();
        String jwtSecret = security.getJwtSecret();
        if (security.isEnabled()) {
            if (isBlank(password)) {
                findings.put("SECURITY_PASSWORD", "未设置：首次启动将生成随机初始密码并在日志中打印一次，请及时保存并修改");
            } else if ("admin123".equals(password) || password.length() < 8) {
                findings.put("SECURITY_PASSWORD", "为弱密码（默认值或少于 8 位），请改用强密码");
            }
            if (isBlank(jwtSecret)) {
                findings.put("SECURITY_JWT_SECRET", "未设置：使用进程级随机密钥，重启后已签发 Token 全部失效；多实例/生产请显式配置");
            } else if (jwtSecret.startsWith("pi-studio-dev-secret")
                    || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
                findings.put("SECURITY_JWT_SECRET", "为开发密钥或强度不足（需至少 32 字节随机串）");
            }
        } else {
            String address = env.getProperty("server.address", "127.0.0.1");
            if (!isLoopback(address)) {
                findings.put("SECURITY_ENABLED", "鉴权已关闭且服务监听非回环地址 " + address + "，同网段任何人都可调用接口并消耗模型额度");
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

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean isLoopback(String address) {
        if (isBlank(address)) {
            return true;
        }
        String normalized = address.trim().toLowerCase();
        return "127.0.0.1".equals(normalized)
                || "localhost".equals(normalized)
                || "::1".equals(normalized)
                || "[::1]".equals(normalized);
    }
}
