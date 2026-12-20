package com.jrl.auth;

import com.jrl.security.SecurityProperties;
import com.jrl.store.KeyValueStore;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 用户账户存储：基于 KeyValueStore 抽象，持久化到 MySQL。
 *
 * <p>密码用 BCrypt 存储，绝不落明文。默认只初始化一个管理员账号，不再内置
 * viewer/viewer123 之类的弱账号：未显式配置 SECURITY_PASSWORD 时随机生成初始密码，
 * 并且只在首次启动日志中打印一次；之后以库中数据为准，避免每次启动覆盖用户改过的密码。
 */
@Component
public class UserStore {

    private static final Logger logger = LoggerFactory.getLogger(UserStore.class);
    private static final String NS = "users";
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int GENERATED_PASSWORD_LENGTH = 16;
    /** 去除 I/O/0/1/l 等易混淆字符，方便从启动日志抄写。 */
    private static final String PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";

    private static final List<String> ADMIN_ROLES = List.of("ROLE_ADMIN", "ROLE_USER");
    private static final SecureRandom RANDOM = new SecureRandom();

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
        String admin = securityProperties.getUser();
        if (store.count(NS) > 0) {
            if (securityProperties.isResetAdminPassword()) {
                resetAdminPassword(admin);
            } else {
                logger.info("[账号] 已有 {} 个用户，跳过默认账号初始化", store.count(NS));
            }
            return;
        }
        String configured = securityProperties.getPassword();
        boolean generated = configured == null || configured.isBlank();
        String password = generated ? generatePassword() : configured;
        createUser(admin, password, ADMIN_ROLES);
        if (!securityProperties.isEnabled()) {
            // 鉴权关闭时随机密码不打印，避免首次启动日志出现"要不要登录/记密码"的困惑
            logger.info(
                    "[账号] 已初始化管理员账号 {}；当前未开启登录鉴权（SECURITY_ENABLED=false），无需登录。"
                            + "之后开启鉴权前请设置 SECURITY_PASSWORD，或设 SECURITY_RESET_PASSWORD=true 重启生成/重置密码。",
                    admin);
            return;
        }
        if (generated) {
            logger.warn("""

                    ============================================================
                    [账号] 已创建初始管理员账号：{}
                    [账号] 随机初始密码：{}（仅本次日志显示一次，请登录后尽快修改）
                    [账号] 如需固定密码，可设置 SECURITY_PASSWORD 后重启；
                           已有用户时设置 SECURITY_RESET_PASSWORD=true 可重置为指定/随机密码
                    ============================================================""", admin, password);
        } else {
            logger.warn("[账号] 已按 SECURITY_PASSWORD 创建初始管理员账号 {}，请妥善保管密码（/api/auth/users 可管理用户）", admin);
        }
    }

    /** 通过 SECURITY_RESET_PASSWORD=true 触发：重置管理员密码（或创建管理员）。 */
    private void resetAdminPassword(String admin) {
        String configured = securityProperties.getPassword();
        boolean generated = configured == null || configured.isBlank();
        String password = generated ? generatePassword() : configured;
        List<String> roles = find(admin)
                .map(UserAccount::roles)
                .filter(existing -> existing != null && !existing.isEmpty())
                .orElse(ADMIN_ROLES);
        createUser(admin, password, roles);
        if (!securityProperties.isEnabled()) {
            logger.info("[账号] 已重置管理员 {} 的密码（当前未开启登录鉴权，不打印密码）", admin);
            return;
        }
        if (generated) {
            logger.warn("""

                    ============================================================
                    [账号] 已重置管理员 {} 的密码
                    [账号] 新的随机密码：{}（仅本次日志显示一次，请登录后尽快修改）
                    ============================================================""", admin, password);
        } else {
            logger.warn("[账号] 已按 SECURITY_PASSWORD 重置管理员 {} 的密码", admin);
        }
    }

    /** 生成高熵随机密码（大小写字母 + 数字，16 位，约 94 bit）。 */
    static String generatePassword() {
        StringBuilder sb = new StringBuilder(GENERATED_PASSWORD_LENGTH);
        for (int i = 0; i < GENERATED_PASSWORD_LENGTH; i++) {
            sb.append(PASSWORD_ALPHABET.charAt(RANDOM.nextInt(PASSWORD_ALPHABET.length())));
        }
        return sb.toString();
    }

    public void createUser(String username, String rawPassword, List<String> roles) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("用户名不能为空");
        }
        if (rawPassword == null || rawPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("密码至少 " + MIN_PASSWORD_LENGTH + " 位");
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
        return String.join("|", account.username(), account.passwordHash(), String.join(",", account.roles()));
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
