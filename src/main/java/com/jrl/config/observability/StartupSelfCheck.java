package com.jrl.config.observability;

import com.jrl.config.model.ModelRouterProperties;
import com.jrl.store.KeyValueStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 启动自检：打印关键配置摘要与风险提示，不因配置缺失而崩溃。
 * 目标是"启动后一眼看清当前用的是谁、缺什么"，而不是拦截启动。
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class StartupSelfCheck implements ApplicationRunner {

    private static final Logger logger = LoggerFactory.getLogger(StartupSelfCheck.class);

    private final ModelRouterProperties routerProperties;
    private final ConfigAudit configAudit;
    private final KeyValueStore store;

    public StartupSelfCheck(ModelRouterProperties routerProperties, ConfigAudit configAudit,
                            KeyValueStore store) {
        this.routerProperties = routerProperties;
        this.configAudit = configAudit;
        this.store = store;
    }

    @Override
    public void run(ApplicationArguments args) {
        String provider = String.valueOf(routerProperties.getAiProvider());
        logger.info("========== PI Studio 启动自检 ==========");
        logger.info("供应商={} | 会话模型={} | 视觉模型={} | 向量模型={}",
                provider, routerProperties.getChatModel(),
                routerProperties.getVisionModel(), routerProperties.getEmbeddingModel());
        logger.info("Rerank={}", routerProperties.isRerankEnabled());
        boolean durable = "mysql".equals(store.backend());
        logger.info("业务存储={}（{}）", store.backend(),
                durable ? "持久化，重启不丢数据" : "本地内存，重启后数据会丢失");

        if ("dashscope".equalsIgnoreCase(provider)) {
            String key = System.getenv("DASHSCOPE_API_KEY");
            if (key == null || key.isBlank() || key.startsWith("sk-placeholder")) {
                logger.warn("[自检] DASHSCOPE_API_KEY 未配置或为占位值：识花/问答调用会返回清晰的 401 提示。");
            } else {
                logger.info("[自检] DASHSCOPE_API_KEY 已配置（长度 {}）", key.length());
            }
        }
        Map<String, String> findings = configAudit.audit();
        if (findings.isEmpty()) {
            logger.info("[自检] 配置体检通过，未发现风险项。");
        } else {
            logger.warn("[自检] 发现 {} 项配置风险（仅提示，不阻塞启动）：", findings.size());
            findings.forEach((key, risk) -> logger.warn("  - {}：{}", key, risk));
        }
        logger.warn("[自检][安全] 当前默认未开启鉴权，且服务监听所有网卡：同一局域网/公网内任何人都可调用接口并消耗模型额度！"
                + "仅本机可信环境可直接使用；对外提供服务前请设置 SECURITY_ENABLED=true（或 SPRING_PROFILES_ACTIVE=prod）"
                + "并配置强 SECURITY_PASSWORD 与至少 32 字节的 SECURITY_JWT_SECRET。");
        logger.info("提示：向量库离线仅告警不阻塞启动；额度统计为应用侧估算，详见 /usage/today。");
        logger.info("========================================");
    }
}
