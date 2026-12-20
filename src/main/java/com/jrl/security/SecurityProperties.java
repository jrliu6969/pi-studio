package com.jrl.security;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 登录鉴权配置。
 *
 * <p>默认（{@code enabled=false}）：所有接口放行，保持本地开箱即用与既有脚本兼容。
 * 显式设置 {@code SECURITY_ENABLED=true}（或启用 {@code prod} profile）后，白名单外接口
 * 必须携带有效 Bearer Token。
 *
 * <p>无论开关如何，都不再内置硬编码凭证：未配置 {@code SECURITY_PASSWORD} 时首次启动
 * 随机生成管理员密码并仅在日志中打印一次；未配置 {@code SECURITY_JWT_SECRET} 时使用
 * 进程级随机密钥。
 */
@ConfigurationProperties(prefix = "app.security")
public class SecurityProperties {

    /** 是否强制鉴权。false（默认）= 全部放行，仅适合本机可信环境；true = 白名单外需 Bearer Token。 */
    private boolean enabled = false;

    /** 初始管理员用户名，可用 SECURITY_USER 覆盖。 */
    private String user = "admin";

    /** 初始管理员密码；留空时首次启动随机生成并打印一次。生产环境建议显式配置。 */
    private String password = "";

    /** HMAC-SHA256 签名密钥；留空时进程启动随机生成（重启后已签发 Token 失效）。 */
    private String jwtSecret = "";

    /** Token 有效期（小时）。 */
    private long tokenExpirationHours = 12;

    /** 允许跨域的来源模式；空列表时使用本地开发默认值。 */
    private List<String> allowedOrigins = new ArrayList<>();

    /** 严格模式：开启鉴权时禁止缺省/弱密码与开发密钥，不满足则拒绝启动（prod profile 默认开启）。 */
    private boolean strict = false;

    /** 启动时把管理员密码重置为 SECURITY_PASSWORD，或未配置时重新生成随机密码并打印一次。 */
    private boolean resetAdminPassword = false;

    public boolean isResetAdminPassword() {
        return resetAdminPassword;
    }

    public void setResetAdminPassword(boolean resetAdminPassword) {
        this.resetAdminPassword = resetAdminPassword;
    }

    public List<String> getAllowedOrigins() {
        return allowedOrigins;
    }

    public void setAllowedOrigins(List<String> allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }

    public boolean isStrict() {
        return strict;
    }

    public void setStrict(boolean strict) {
        this.strict = strict;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getUser() {
        return user;
    }

    public void setUser(String user) {
        this.user = user;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getJwtSecret() {
        return jwtSecret;
    }

    public void setJwtSecret(String jwtSecret) {
        this.jwtSecret = jwtSecret;
    }

    public long getTokenExpirationHours() {
        return tokenExpirationHours;
    }

    public void setTokenExpirationHours(long tokenExpirationHours) {
        this.tokenExpirationHours = tokenExpirationHours;
    }
}
