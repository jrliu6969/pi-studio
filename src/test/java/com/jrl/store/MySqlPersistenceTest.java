package com.jrl.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jrl.auth.UserAccount;
import com.jrl.auth.UserStore;
import com.jrl.security.SecurityProperties;
import com.jrl.store.impl.MysqlKeyValueStore;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Testcontainers 集成测试：用真实 MySQL 容器验证业务存储与账号存储。
 *
 * <p>验证点：建表脚本可执行、CRUD / 自增 / 命名空间、TTL 过期、关闭连接池后重新连接数据仍在、
 * BCrypt 账号读写。本机没有 Docker 时整个测试类自动跳过（CI 的 ubuntu-latest 会自动执行）。
 */
@Testcontainers(disabledWithoutDocker = true)
class MySqlPersistenceTest {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withDatabaseName("pi_studio")
            .withUsername("pi_studio")
            .withPassword("test-password-123");

    private static MysqlKeyValueStore store;

    @BeforeAll
    static void startStore() {
        store = new MysqlKeyValueStore(storeProperties());
    }

    @AfterAll
    static void stopStore() {
        if (store != null) {
            store.close();
        }
    }

    private static StoreProperties storeProperties() {
        StoreProperties props = new StoreProperties();
        props.setType("mysql");
        props.setHost(MYSQL.getHost());
        props.setPort(MYSQL.getMappedPort(3306));
        props.setDatabase(MYSQL.getDatabaseName());
        props.setUsername(MYSQL.getUsername());
        props.setPassword(MYSQL.getPassword());
        props.setMaxPoolSize(4);
        return props;
    }

    @Test
    @DisplayName("真实 MySQL：KV 增删改查、自增与命名空间隔离")
    void keyValueCrudAgainstRealMySql() {
        store.put("it_crud", "k1", "v1");
        store.put("it_crud", "k2", "v2");
        assertEquals(Optional.of("v1"), store.get("it_crud", "k1"));
        assertEquals(Map.of("k1", "v1", "k2", "v2"), store.entries("it_crud"));
        assertEquals(2L, store.count("it_crud"));
        assertEquals(0L, store.count("it_other"), "命名空间之间应相互隔离");

        assertEquals(1L, store.increment("it_crud", "counter", 1));
        assertEquals(4L, store.increment("it_crud", "counter", 3));
        assertEquals(Optional.of("4"), store.get("it_crud", "counter"));

        store.delete("it_crud", "k1");
        assertFalse(store.get("it_crud", "k1").isPresent());
        // k1 已删除，此时命名空间内还剩 k2 与 counter 两个键
        assertEquals(2, store.deleteNamespace("it_crud"));
        assertEquals(0L, store.count("it_crud"));
    }

    @Test
    @DisplayName("真实 MySQL：带 TTL 的键过期后不可见")
    void ttlExpiresInRealMySql() {
        store.put("it_ttl", "short", "value", Duration.ofMillis(80));
        assertEquals(Optional.of("value"), store.get("it_ttl", "short"));
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        assertFalse(store.get("it_ttl", "short").isPresent());
        assertEquals(0L, store.count("it_ttl"));
    }

    @Test
    @DisplayName("真实 MySQL：重建连接池后数据仍在，账号 BCrypt 存储可读")
    void dataAndUsersSurviveReconnect() {
        store.put("it_restart", "persisted", "still-here");

        MysqlKeyValueStore reopened = new MysqlKeyValueStore(storeProperties());
        try {
            assertEquals(Optional.of("still-here"), reopened.get("it_restart", "persisted"));

            UserStore users = new UserStore(reopened, new BCryptPasswordEncoder(), new SecurityProperties());
            users.createUser("alice", "alice-secret-123", List.of("ROLE_ADMIN", "ROLE_USER"));

            Optional<UserAccount> loaded = users.find("alice");
            assertTrue(loaded.isPresent(), "重连后账号应可读取");
            assertEquals("alice", loaded.get().username());
            assertTrue(loaded.get().passwordHash().startsWith("$2"), "密码必须以 BCrypt 哈希存储");
            assertTrue(users.listUsernames().contains("alice"));
            assertTrue(users.exists("alice"));

            users.delete("alice");
            assertFalse(users.exists("alice"));
        } finally {
            reopened.close();
        }
    }
}
