package com.jrl.store;

import com.jrl.store.impl.InMemoryKeyValueStore;
import com.jrl.store.impl.MysqlKeyValueStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * 存储装配：支持 MySQL 与本地内存。
 * - type=auto（默认）：有 MYSQL_PASSWORD 且 MySQL 可用则使用 MySQL；否则临时降级本地内存并 WARN 提醒
 * - type=mysql：优先 MySQL；fallback-to-memory=true 时连接失败仍临时降级内存，false 则启动失败
 * - type=memory：始终使用本地内存（仅体验/开发用，重启数据丢失）
 */
@Configuration
@Profile("!test")
@EnableConfigurationProperties(StoreProperties.class)
public class StoreConfig {

    private static final Logger logger = LoggerFactory.getLogger(StoreConfig.class);

    @Bean(destroyMethod = "close")
    public KeyValueStore keyValueStore(StoreProperties properties) {
        String type = properties.getType() == null
                ? "auto"
                : properties.getType().trim().toLowerCase();
        if ("memory".equals(type)) {
            logMemoryWarning(properties, "已显式配置 STORE_TYPE=memory");
            return new InMemoryKeyValueStore();
        }
        if (!"mysql".equals(type) && !"auto".equals(type)) {
            logger.warn("[存储] 未知 STORE_TYPE={}，按 auto 处理", type);
        }
        String fallbackReason;
        if (properties.getPassword() == null || properties.getPassword().isBlank()) {
            fallbackReason = "未配置环境变量 MYSQL_PASSWORD";
        } else {
            try {
                KeyValueStore mysql = new MysqlKeyValueStore(properties);
                logger.info(
                        "[存储] 当前使用 MySQL 持久化存储：{}:{}/{}（用户 {}）",
                        properties.getHost(),
                        properties.getPort(),
                        properties.getDatabase(),
                        properties.getUsername());
                return mysql;
            } catch (RuntimeException e) {
                fallbackReason = redact(e.getMessage(), properties.getPassword());
            }
        }
        if (!properties.isFallbackToMemory()) {
            throw new IllegalStateException("MySQL 存储不可用且未允许降级本地内存：" + fallbackReason);
        }
        logMemoryWarning(properties, fallbackReason);
        return new InMemoryKeyValueStore();
    }

    private static void logMemoryWarning(StoreProperties properties, String reason) {
        logger.warn("============================================================");
        logger.warn("[存储] 当前使用【本地内存存储】{}", reason == null || reason.isBlank() ? "" : "（原因：" + reason + "）");
        logger.warn("[存储] 重启应用后会话、账号、反馈、文档元数据等业务数据将全部丢失！");
        logger.warn(
                "[存储] 如需持久化，请准备 MySQL 数据库 {}（建库脚本 src/main/resources/db/create_database.sql，",
                properties.getDatabase());
        logger.warn("[存储] 表结构 src/main/resources/db/schema.sql 会自动执行），然后设置环境变量 MYSQL_PASSWORD 后重启。");
        logger.warn("[存储] 完整说明见 docs/MYSQL.md；密码只从环境变量/.env 读取，不会写入日志。");
        logger.warn("============================================================");
    }

    /** 兜底脱敏：任何外部异常消息在打印/抛出前，若意外包含密码则替换为 ***。 */
    static String redact(String message, String password) {
        if (message == null) {
            return null;
        }
        if (password == null || password.isBlank()) {
            return message;
        }
        return message.replace(password, "***");
    }
}
