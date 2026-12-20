package com.jrl.store.impl;

import com.jrl.store.KeyValueStore;
import com.jrl.store.StoreProperties;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;

/**
 * MySQL 业务存储实现：所有业务组件通过 KeyValueStore 接口统一读写 MySQL。
 * 启动时自动执行 classpath:db/schema.sql（幂等建表）；使用 HikariCP 连接池。
 */
public class MysqlKeyValueStore implements KeyValueStore, AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger(MysqlKeyValueStore.class);

    private final HikariDataSource dataSource;
    private final String host;
    private final int port;
    private final String database;
    private final String username;

    public MysqlKeyValueStore(StoreProperties properties) {
        this.host = properties.getHost();
        this.port = properties.getPort();
        this.database = properties.getDatabase();
        this.username = properties.getUsername();
        if (properties.getPassword() == null || properties.getPassword().isBlank()) {
            throw new IllegalStateException("MySQL 密码未配置：请设置环境变量 MYSQL_PASSWORD 后重启应用");
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(properties.jdbcUrl());
        config.setUsername(properties.getUsername());
        config.setPassword(properties.getPassword());
        config.setMaximumPoolSize(Math.max(2, properties.getMaxPoolSize()));
        config.setMinimumIdle(1);
        config.setConnectionTimeout(10_000);
        config.setPoolName("pistudio-mysql");
        try {
            this.dataSource = new HikariDataSource(config);
            initSchema();
            logger.info(
                    "[存储] MySQL 已连接：{}:{}/{}（用户 {}，连接池上限 {}）",
                    host,
                    port,
                    database,
                    username,
                    dataSource.getMaximumPoolSize());
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "MySQL 初始化失败（" + host + ":" + port + "/" + database + "）：" + rootMessage(e), e);
        }
    }

    private Connection connection() throws SQLException {
        return dataSource.getConnection();
    }

    private void initSchema() {
        String script;
        try (InputStream in = new ClassPathResource("db/schema.sql").getInputStream()) {
            script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取建表脚本 db/schema.sql 失败", e);
        }
        String cleaned = script.replaceAll("(?m)^\\s*--.*$", "");
        try (Connection conn = connection();
                Statement stmt = conn.createStatement()) {
            for (String raw : cleaned.split(";")) {
                String sql = raw.trim();
                if (!sql.isEmpty()) {
                    stmt.execute(sql);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("执行建表脚本失败: " + e.getMessage(), e);
        }
    }

    @PreDestroy
    @Override
    public void close() {
        if (dataSource != null) {
            dataSource.close();
        }
    }

    private static String ns(String namespace) {
        return namespace == null || namespace.isBlank() ? "default" : namespace;
    }

    @Override
    public void put(String namespace, String key, String value) {
        put(namespace, key, value, Duration.ZERO);
    }

    @Override
    public void put(String namespace, String key, String value, Duration ttl) {
        long expireAt =
                ttl == null || ttl.isZero() || ttl.isNegative() ? 0 : System.currentTimeMillis() + ttl.toMillis();
        String sql = "INSERT INTO kv_store (namespace, k, v, expire_at) VALUES (?, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE v = VALUES(v), expire_at = VALUES(expire_at)";
        try (Connection conn = connection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ns(namespace));
            ps.setString(2, key);
            ps.setString(3, value);
            ps.setLong(4, expireAt);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("写入 MySQL 失败", e);
        }
    }

    @Override
    public Optional<String> get(String namespace, String key) {
        String sql = "SELECT v, expire_at FROM kv_store WHERE namespace=? AND k=?";
        boolean expired = false;
        try (Connection conn = connection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ns(namespace));
            ps.setString(2, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                long expireAt = rs.getLong("expire_at");
                if (expireAt > 0 && System.currentTimeMillis() >= expireAt) {
                    expired = true;
                } else {
                    return Optional.ofNullable(rs.getString("v"));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取 MySQL 失败", e);
        }
        if (expired) {
            // 先释放当前连接再删除，避免池小时并发读过期键互相等待连接
            delete(namespace, key);
        }
        return Optional.empty();
    }

    @Override
    public void delete(String namespace, String key) {
        try (Connection conn = connection();
                PreparedStatement ps = conn.prepareStatement("DELETE FROM kv_store WHERE namespace=? AND k=?")) {
            ps.setString(1, ns(namespace));
            ps.setString(2, key);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("删除 MySQL 记录失败", e);
        }
    }

    @Override
    public int deleteNamespace(String namespace) {
        try (Connection conn = connection();
                PreparedStatement ps = conn.prepareStatement("DELETE FROM kv_store WHERE namespace=?")) {
            ps.setString(1, ns(namespace));
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("清空 MySQL 命名空间失败", e);
        }
    }

    @Override
    public long count(String namespace) {
        cleanExpired();
        try (Connection conn = connection();
                PreparedStatement ps = conn.prepareStatement(
                        "SELECT COUNT(*) FROM kv_store WHERE namespace=? AND (expire_at=0 OR expire_at>?)")) {
            ps.setString(1, ns(namespace));
            ps.setLong(2, System.currentTimeMillis());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("统计 MySQL 记录失败", e);
        }
    }

    @Override
    public long increment(String namespace, String key, long delta) {
        String ns = ns(namespace);
        // 已过期的旧值不能继续累加：过期时重置为 delta，同时清除过期时间
        String upsert = "INSERT INTO kv_store (namespace, k, v, expire_at) VALUES (?, ?, ?, 0) "
                + "ON DUPLICATE KEY UPDATE "
                + "v = IF(expire_at > 0 AND expire_at <= ?, CAST(? AS CHAR), CAST(CAST(v AS SIGNED) + ? AS CHAR)), "
                + "expire_at = 0";
        try (Connection conn = connection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(upsert)) {
                    ps.setString(1, ns);
                    ps.setString(2, key);
                    ps.setString(3, String.valueOf(delta));
                    ps.setLong(4, System.currentTimeMillis());
                    ps.setString(5, String.valueOf(delta));
                    ps.setLong(6, delta);
                    ps.executeUpdate();
                }
                long next;
                try (PreparedStatement sel =
                        conn.prepareStatement("SELECT v FROM kv_store WHERE namespace=? AND k=? FOR UPDATE")) {
                    sel.setString(1, ns);
                    sel.setString(2, key);
                    try (ResultSet rs = sel.executeQuery()) {
                        next = rs.next() ? Long.parseLong(rs.getString(1)) : delta;
                    }
                }
                conn.commit();
                return next;
            } catch (Exception e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("MySQL 自增失败", e);
        }
    }

    @Override
    public Map<String, String> entries(String namespace) {
        cleanExpired();
        Map<String, String> result = new LinkedHashMap<>();
        String sql = "SELECT k, v FROM kv_store WHERE namespace=? AND (expire_at=0 OR expire_at>?)";
        try (Connection conn = connection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ns(namespace));
            ps.setLong(2, System.currentTimeMillis());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.put(rs.getString("k"), rs.getString("v"));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new IllegalStateException("遍历 MySQL 记录失败", e);
        }
    }

    @Override
    public String backend() {
        return "mysql";
    }

    private void cleanExpired() {
        try (Connection conn = connection();
                PreparedStatement ps =
                        conn.prepareStatement("DELETE FROM kv_store WHERE expire_at > 0 AND expire_at < ?")) {
            ps.setLong(1, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException ignored) {
            // 清理失败不影响读取正确性（读取时会单独判定过期）
        }
    }

    private static String rootMessage(Throwable e) {
        Throwable cur = e;
        while (cur.getCause() != null) {
            cur = cur.getCause();
        }
        return cur.getClass().getSimpleName() + ": " + cur.getMessage();
    }
}
