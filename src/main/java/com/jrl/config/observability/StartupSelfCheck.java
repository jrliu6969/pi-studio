package com.jrl.config.observability;

import com.jrl.config.QdrantConnectivity;
import com.jrl.config.model.ModelRouterProperties;
import com.jrl.security.SecurityProperties;
import com.jrl.store.KeyValueStore;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * 启动自检：打印关键配置摘要与风险提示，不因配置缺失而崩溃。
 * 目标是"启动后一眼看清当前用的是谁、缺什么、现在能做什么"，而不是拦截启动。
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class StartupSelfCheck implements ApplicationRunner {

    private static final Logger logger = LoggerFactory.getLogger(StartupSelfCheck.class);

    private final ModelRouterProperties routerProperties;
    private final ConfigAudit configAudit;
    private final KeyValueStore store;
    private final SecurityProperties securityProperties;
    private final Environment env;
    private final QdrantConnectivity qdrantConnectivity;

    public StartupSelfCheck(
            ModelRouterProperties routerProperties,
            ConfigAudit configAudit,
            KeyValueStore store,
            SecurityProperties securityProperties,
            Environment env,
            QdrantConnectivity qdrantConnectivity) {
        this.routerProperties = routerProperties;
        this.configAudit = configAudit;
        this.store = store;
        this.securityProperties = securityProperties;
        this.env = env;
        this.qdrantConnectivity = qdrantConnectivity;
    }

    @Override
    public void run(ApplicationArguments args) {
        String provider = String.valueOf(routerProperties.getAiProvider());
        logger.info("========== PI Studio 启动自检 ==========");
        logger.info(
                "供应商={} | 会话模型={} | 视觉模型={} | 向量模型={}",
                provider,
                routerProperties.getChatModel(),
                routerProperties.getVisionModel(),
                routerProperties.getEmbeddingModel());
        logger.info("Rerank={}", routerProperties.isRerankEnabled());
        boolean durable = "mysql".equals(store.backend());
        logger.info("业务存储={}（{}）", store.backend(), durable ? "持久化，重启不丢数据" : "本地内存，重启后数据会丢失");

        String normalizedProvider = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        String keyName = "openai".equals(normalizedProvider) ? "OPENAI_API_KEY" : "DASHSCOPE_API_KEY";
        boolean keyReady =
                "ollama".equals(normalizedProvider) || hasRealKey(env.getProperty(keyProperty(normalizedProvider)));
        if ("ollama".equals(normalizedProvider)) {
            logger.info(
                    "[自检] 当前使用本地 Ollama（{}），无需 API Key。",
                    env.getProperty("spring.ai.ollama.base-url", "http://localhost:11434"));
        } else if (!keyReady) {
            logger.warn("[自检] {} 未配置或为占位值：调用模型时会提示“尚未配置模型 API Key”，" + "请在项目根目录 .env 填写后重启应用（或改用本地 Ollama）。", keyName);
        } else {
            logger.info("[自检] {} 已配置。", keyName);
        }
        Map<String, String> findings = configAudit.audit();
        if (findings.isEmpty()) {
            logger.info("[自检] 配置体检通过，未发现风险项。");
        } else {
            logger.warn("[自检] 发现 {} 项配置风险（仅提示，不阻塞启动）：", findings.size());
            findings.forEach((key, risk) -> logger.warn("  - {}：{}", key, risk));
        }
        if (securityProperties.isEnabled()) {
            logger.info("[自检][安全] 鉴权已开启：白名单外接口需 Bearer Token 登录（strict={}）。", securityProperties.isStrict());
        } else {
            logger.warn("[自检][安全] 鉴权已关闭（SECURITY_ENABLED=false）：所有接口放行，仅适用于本机可信环境；"
                    + "对外提供服务前请设 SECURITY_ENABLED=true 并配置强密码与 JWT 密钥。");
        }

        // 最后输出一段“现在可以做什么”，让首次启动的用户直接知道下一步
        String port = env.getProperty("server.port", "8080");
        boolean qdrantUp = qdrantConnectivity.isReachable();
        String qdrantEndpoint = qdrantConnectivity.endpoint();
        logger.info("========== 现在可以做什么 ==========");
        logger.info("1. 打开浏览器访问 http://localhost:{}/（任务流 /task.html，控制台 /console.html，接口文档 /swagger-ui.html）", port);
        if ("ollama".equals(normalizedProvider) || keyReady) {
            logger.info("2. 模型 Key：{} 已配置（{} / {}）", keyName, normalizedProvider, routerProperties.getChatModel());
        } else {
            logger.info("2. 模型 Key：未配置 → 在项目根目录 .env 填写 {} 并重启应用（Docker Compose 执行 docker compose up -d）", keyName);
        }
        if (qdrantUp) {
            logger.info("3. 向量库 Qdrant（{}）：已连接，知识库上传与查资料可用", qdrantEndpoint);
        } else {
            logger.info(
                    "3. 向量库 Qdrant（{}）：未连接 → 上传/查资料不可用，“直接回答”不受影响；需要时启动："
                            + "docker run -d --name qdrant -p 6333:6333 -p 6334:6334 qdrant/qdrant:v1.18.3",
                    qdrantEndpoint);
        }
        logger.info(
                "4. 业务存储：{}", durable ? "MySQL 持久化（" + store.backend() + "）" : "本地内存（重启后数据丢失；MySQL 配置见 docs/MYSQL.md）");
        if (securityProperties.isEnabled()) {
            logger.info("5. 登录鉴权：已开启，打开页面需先登录（账号 {}）", securityProperties.getUser());
        } else {
            logger.info("5. 登录鉴权：未开启，直接打开页面即可使用（仅建议本机使用）");
        }
        logger.info("========================================");
    }

    private String keyProperty(String provider) {
        return "openai".equals(provider) ? "spring.ai.openai.api-key" : "spring.ai.dashscope.api-key";
    }

    /** 占位 Key（如 sk-placeholder-change-me、sk-xxx）不算已配置；只判断，不打印 Key 本身。 */
    private static boolean hasRealKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        String k = key.trim();
        return !k.contains("placeholder") && !k.contains("你的") && !k.equalsIgnoreCase("sk-xxx");
    }
}
