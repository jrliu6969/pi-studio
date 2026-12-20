package com.jrl.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 登录鉴权配置。
 *
 * <p>设计取舍：默认 {@code enabled=false}，即引入 Spring Security 后所有接口仍然放行，
 * 不改变现有识花 / 知识库 / Agent 等调用方式；只有显式设置
 * {@code SECURITY_ENABLED=true} 才会对非白名单接口强制鉴权。
 * 这样既能提前把登录能力准备好，又不会在升级过程中把已有前端和脚本挡在门外。
 */
@ConfigurationProperties(prefix = "app.security")
public class SecurityProperties {

    /** 是否强制鉴权。false = 全部放行（默认），true = 白名单外需 Bearer Token。 */
    private boolean enabled = false;

    /** 初始用户名，可用 SECURITY_USER 覆盖。 */
    private String user = "admin";

    /** 初始密码，可用 SECURITY_PASSWORD 覆盖；生产环境务必修改。 */
    private String password = "admin123";

    /** HMAC-SHA256 签名密钥，可用 SECURITY_JWT_SECRET 覆盖。 */
    private String jwtSecret = "pi-studio-dev-secret-change-me-please-32bytes-min";

    /** Token 有效期（小时）。 */
    private long tokenExpirationHours = 12;

    /** 允许跨域的来源模式；空列表时使用本地开发默认值。 */
    private List<String> allowedOrigins = new ArrayList<>();

    /** 严格模式：开启鉴权时禁止使用默认密码与开发 JWT 密钥，不满足则拒绝启动。 */
    private boolean strict = false;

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
