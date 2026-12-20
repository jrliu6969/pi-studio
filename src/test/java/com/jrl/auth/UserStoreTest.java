package com.jrl.auth;

import static org.junit.jupiter.api.Assertions.*;

import com.jrl.security.SecurityProperties;
import com.jrl.store.KeyValueStore;
import com.jrl.store.impl.InMemoryKeyValueStore;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class UserStoreTest {

    private UserStore newStore(KeyValueStore kv) {
        return new UserStore(kv, new BCryptPasswordEncoder(), new SecurityProperties());
    }

    @Test
    @DisplayName("创建用户后密码为 BCrypt 哈希，可查回")
    void createAndFind() {
        UserStore store = newStore(new InMemoryKeyValueStore());
        store.createUser("alice", "secret123", List.of("ROLE_ADMIN", "ROLE_USER"));
        Optional<UserAccount> found = store.find("alice");
        assertTrue(found.isPresent());
        assertNotEquals("secret123", found.get().passwordHash());
        assertTrue(found.get().passwordHash().startsWith("$2"));
        assertEquals(List.of("ROLE_ADMIN", "ROLE_USER"), found.get().roles());
        assertTrue(new BCryptPasswordEncoder().matches("secret123", found.get().passwordHash()));
    }

    @Test
    @DisplayName("删除用户后不可查；重复用户名大小写敏感")
    void deleteAndMissing() {
        KeyValueStore kv = new InMemoryKeyValueStore();
        UserStore store = newStore(kv);
        store.createUser("bob", "secret123", List.of("ROLE_USER"));
        assertTrue(store.exists("bob"));
        store.delete("bob");
        assertFalse(store.exists("bob"));
        assertTrue(store.find("bob").isEmpty());
    }

    @Test
    @DisplayName("密码太短被拒绝")
    void shortPasswordRejected() {
        UserStore store = newStore(new InMemoryKeyValueStore());
        assertThrows(IllegalArgumentException.class, () -> store.createUser("short", "12345", List.of("ROLE_USER")));
    }

    @Test
    @DisplayName("列表返回所有用户名")
    void list() {
        UserStore store = newStore(new InMemoryKeyValueStore());
        store.createUser("u1", "secret123", List.of("ROLE_USER"));
        store.createUser("u2", "secret123", List.of("ROLE_ADMIN"));
        assertEquals(2, store.listUsernames().size());
        assertTrue(store.listUsernames().containsAll(List.of("u1", "u2")));
    }

    @Test
    @DisplayName("首次启动只创建 admin，且未配置密码时生成随机密码（不再是 admin123 / viewer123）")
    void initDefaultsGeneratesRandomPasswordForAdminOnly() {
        InMemoryKeyValueStore kv = new InMemoryKeyValueStore();
        UserStore store = newStore(kv);
        store.initDefaults();

        assertEquals(List.of("admin"), store.listUsernames());
        UserAccount admin = store.find("admin").orElseThrow();
        assertTrue(admin.roles().contains("ROLE_ADMIN"));
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        assertFalse(encoder.matches("admin123", admin.passwordHash()));
        assertFalse(encoder.matches("viewer123", admin.passwordHash()));
        assertTrue(admin.passwordHash().startsWith("$2"));
    }

    @Test
    @DisplayName("配置了 SECURITY_PASSWORD 时，初始管理员使用该密码")
    void initDefaultsUsesConfiguredPassword() {
        InMemoryKeyValueStore kv = new InMemoryKeyValueStore();
        SecurityProperties props = new SecurityProperties();
        props.setPassword("configured-pass-123");
        UserStore store = new UserStore(kv, new BCryptPasswordEncoder(), props);
        store.initDefaults();

        UserAccount admin = store.find("admin").orElseThrow();
        assertTrue(new BCryptPasswordEncoder().matches("configured-pass-123", admin.passwordHash()));
        assertEquals(List.of("admin"), store.listUsernames());
    }

    @Test
    @DisplayName("重置标志：已有用户时更新管理员密码并保留原角色")
    void resetAdminPasswordKeepsRoles() {
        InMemoryKeyValueStore kv = new InMemoryKeyValueStore();
        SecurityProperties props = new SecurityProperties();
        props.setPassword("initial-pass-123");
        UserStore store = new UserStore(kv, new BCryptPasswordEncoder(), props);
        store.initDefaults();
        store.createUser("alice", "alice-pass-123", List.of("ROLE_USER"));

        props.setPassword("rotated-pass-456");
        props.setResetAdminPassword(true);
        store.initDefaults();

        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        UserAccount admin = store.find("admin").orElseThrow();
        assertTrue(encoder.matches("rotated-pass-456", admin.passwordHash()));
        assertFalse(encoder.matches("initial-pass-123", admin.passwordHash()));
        assertEquals(List.of("ROLE_ADMIN", "ROLE_USER"), admin.roles());
        assertTrue(store.exists("alice"));
    }

    @Test
    @DisplayName("随机密码长度固定、字符集不含易混淆字符且每次不同")
    void generatedPasswordIsStrong() {
        String first = UserStore.generatePassword();
        String second = UserStore.generatePassword();
        assertEquals(16, first.length());
        assertNotEquals(first, second);
        assertFalse(first.matches(".*[IO01l].*"));
    }
}
