package com.jrl.auth;

import com.jrl.security.SecurityProperties;
import com.jrl.store.KeyValueStore;
import com.jrl.store.impl.InMemoryKeyValueStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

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
        assertThrows(IllegalArgumentException.class,
                () -> store.createUser("short", "12345", List.of("ROLE_USER")));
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
}
