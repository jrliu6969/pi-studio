package com.jrl.auth;

import com.jrl.security.SecurityProperties;
import com.jrl.store.KeyValueStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 用户账户存储：基于 KeyValueStore 抽象，持久化到 MySQL。
 *
 * <p>密码用 BCrypt 存储，绝不落明文；默认账号只在首次启动（库为空）时初始化，
 * 之后以库中数据为准，避免每次启动覆盖用户改过的密码。
 */
@Component
public class UserStore {

    private static final Logger logger = LoggerFactory.getLogger(UserStore.class);
    private static final String NS = "users";

    private final KeyValueStore store;
    private final PasswordEncoder passwordEncoder;
    private final SecurityProperties securityProperties;

    public UserStore(KeyValueStore store, PasswordEncoder passwordEncoder, SecurityProperties securityProperties) {
        this.store = store;
        this.passwordEncoder = passwordEncoder;
        this.securityProperties = securityProperties;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initDefaults() {
        if (store.count(NS) > 0) {
            logger.info("[账号] 已有 {} 个用户，跳过默认账号初始化", store.count(NS));
            return;
        }
        // 兼容旧版单账号配置：SECURITY_USER/PASSWORD 作为初始管理员
        String admin = securityProperties.getUser();
        String password = securityProperties.getPassword();
        createUser(admin, password, List.of("ROLE_ADMIN", "ROLE_USER"));
        createUser("viewer", "viewer123", List.of("ROLE_USER"));
        logger.warn("[账号] 已初始化默认账号 {} 与 viewer，请在上线前修改密码（/api/auth/users 可管理）", admin);
    }

    public void createUser(String username, String rawPassword, List<String> roles) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("用户名不能为空");
        }
        if (rawPassword == null || rawPassword.length() < 6) {
            throw new IllegalArgumentException("密码至少 6 位");
        }
        UserAccount account = UserAccount.of(username, passwordEncoder.encode(rawPassword), roles);
        store.put(NS, key(username), serialize(account));
    }

    public Optional<UserAccount> find(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        return store.get(NS, key(username)).map(UserStore::deserialize);
    }

    public List<String> listUsernames() {
        return new ArrayList<>(store.entries(NS).keySet());
    }

    public void delete(String username) {
        store.delete(NS, key(username));
    }

    public boolean exists(String username) {
        return find(username).isPresent();
    }

    /** 用户名直接作存储键，使 listUsernames 返回原始用户名；创建时已校验非空。 */
    private static String key(String username) {
        return username;
    }

    private static String serialize(UserAccount account) {
        return String.join("|", account.username(), account.passwordHash(),
                String.join(",", account.roles()));
    }

    private static UserAccount deserialize(String raw) {
        String[] parts = raw.split("\\|", -1);
        if (parts.length != 3) {
            throw new IllegalStateException("用户记录格式损坏");
        }
        List<String> roles = parts[2].isBlank() ? List.of() : List.of(parts[2].split(","));
        return new UserAccount(parts[0], parts[1], roles, true);
    }
}
