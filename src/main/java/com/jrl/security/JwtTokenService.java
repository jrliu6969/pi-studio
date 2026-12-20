package com.jrl.security;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.PersistentState;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 轻量 JWT 签发与校验（HMAC-SHA256 + JDK 自带 crypto，零第三方依赖）。
 *
 * <p>不引入 jjwt 的原因：项目曾因离线拉不到 springdoc 依赖而降级；保持零新增第三方依赖，
 * 离线构建更稳。实现只覆盖本场景所需的 sub/iat/exp/roles 四个声明与签名校验。
 */
@Service
public class JwtTokenService {

    private static final Logger logger = LoggerFactory.getLogger(JwtTokenService.class);
    private static final String ALGORITHM = "HmacSHA256";
    private static final int MIN_SECRET_BYTES = 32;
    private static final int GENERATED_SECRET_BYTES = 48;
    private static final String HEADER_JSON = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};
    private static final String NS_REVOKED = "jwt-revoked";

    private final SecurityProperties properties;
    private final ObjectMapper objectMapper;
    private final SecretKeySpec secretKey;
    /** 退出登录的令牌黑名单，避免同一 Token 在过期前继续可用。 */
    private final ConcurrentHashMap<String, Long> revokedTokens = new ConcurrentHashMap<>();

    /** 可选持久化：容器注入时退出状态跨重启保留；单测直接 new 时为 null，保持纯内存行为。 */
    private PersistentState state;

    @Autowired(required = false)
    public void setState(PersistentState state) {
        this.state = state;
    }

    public JwtTokenService(SecurityProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.secretKey = new SecretKeySpec(resolveSecret(properties), ALGORITHM);
    }

    /**
     * 解析签名密钥：显式配置优先；未配置时生成进程级随机密钥。
     * 随机密钥避免仓库中出现人人皆知的默认密钥，但重启后已签发 Token 会全部失效，
     * 因此多实例或需要会话跨重启存活的部署必须显式配置 SECURITY_JWT_SECRET。
     * 仅在开启鉴权时提示，避免默认关闭鉴权时用无关警告干扰首次启动。
     */
    private static byte[] resolveSecret(SecurityProperties properties) {
        String configured = properties.getJwtSecret();
        if (configured == null || configured.isBlank()) {
            byte[] random = new byte[GENERATED_SECRET_BYTES];
            new SecureRandom().nextBytes(random);
            if (properties.isEnabled()) {
                logger.warn(
                        "[安全] 未配置 SECURITY_JWT_SECRET：本次进程使用随机临时签名密钥，重启后已签发 Token 全部失效；"
                                + "生产环境/多实例部署请显式配置至少 {} 字节的随机串。",
                        MIN_SECRET_BYTES);
            }
            return random;
        }
        byte[] bytes = configured.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES && properties.isEnabled()) {
            logger.warn("[安全] SECURITY_JWT_SECRET 长度不足 {} 字节（当前 {} 字节），建议更换为更长的随机串。", MIN_SECRET_BYTES, bytes.length);
        }
        return bytes;
    }

    /** 签发 Token。roles 传入 getAuthority() 形式（如 ROLE_ADMIN）。 */
    public String createToken(String subject, Collection<String> roles) {
        long nowSeconds = System.currentTimeMillis() / 1000;
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", subject);
        // 唯一令牌 ID：避免同一秒内多次登录签发出相同 Token，导致退出登录误伤其他会话
        claims.put("jti", UUID.randomUUID().toString());
        claims.put("iat", nowSeconds);
        claims.put("exp", nowSeconds + properties.getTokenExpirationHours() * 3600);
        claims.put("roles", roles);
        try {
            String head = encode(HEADER_JSON.getBytes(StandardCharsets.UTF_8));
            String body = encode(objectMapper.writeValueAsBytes(claims));
            String content = head + "." + body;
            return content + "." + encode(sign(content));
        } catch (Exception e) {
            throw new IllegalStateException("签发登录令牌失败", e);
        }
    }

    /** 校验签名、过期时间与黑名单；任一项不通过抛 {@link JwtTokenException}。 */
    public JwtClaims verify(String token) {
        if (token == null || token.isBlank()) {
            throw new JwtTokenException("令牌为空");
        }
        if (isRevoked(token)) {
            throw new JwtTokenException("令牌已失效，请重新登录");
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3) {
            throw new JwtTokenException("令牌格式不正确");
        }
        String content = parts[0] + "." + parts[1];
        byte[] provided = decode(parts[2]);
        byte[] expected = sign(content);
        if (!MessageDigest.isEqual(provided, expected)) {
            throw new JwtTokenException("令牌签名校验失败");
        }
        try {
            Map<String, Object> claims = objectMapper.readValue(decode(parts[1]), MAP_TYPE);
            Object exp = claims.get("exp");
            if (!(exp instanceof Number expNumber)) {
                throw new JwtTokenException("令牌缺少过期时间");
            }
            if (System.currentTimeMillis() / 1000 > expNumber.longValue()) {
                throw new JwtTokenException("令牌已过期，请重新登录");
            }
            Object sub = claims.get("sub");
            if (!(sub instanceof String subject) || subject.isBlank()) {
                throw new JwtTokenException("令牌缺少用户标识");
            }
            Object roles = claims.get("roles");
            List<String> roleList = roles instanceof List<?> list
                    ? list.stream().map(String::valueOf).toList()
                    : List.of();
            return new JwtClaims(subject, roleList, Instant.ofEpochSecond(expNumber.longValue()));
        } catch (JwtTokenException e) {
            throw e;
        } catch (Exception e) {
            throw new JwtTokenException("令牌内容解析失败");
        }
    }

    /** 退出登录：把 Token 加入黑名单，直到其自然过期。 */
    public void revoke(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        revokedTokens.putIfAbsent(token, System.currentTimeMillis());
        // 顺手清理已过期的黑名单条目，避免长跑进程无限增长
        long now = System.currentTimeMillis();
        long maxAge = properties.getTokenExpirationHours() * 3600_000L;
        revokedTokens.entrySet().removeIf(e -> now - e.getValue() > maxAge);

        // 持久化：TTL 直接对齐 Token 剩余有效期，到期自动失效，无需额外清理任务
        if (state != null && state.isPersistent()) {
            long remaining = remainingSeconds(token);
            Duration ttl = remaining > 0 ? Duration.ofSeconds(remaining) : Duration.ofHours(1);
            state.put(NS_REVOKED, token, "revoked", ttl);
        }
    }

    /** 黑名单判定：内存优先，持久化兜底（覆盖重启后内存丢失的场景）。 */
    private boolean isRevoked(String token) {
        if (revokedTokens.containsKey(token)) {
            return true;
        }
        return state != null && state.get(NS_REVOKED, token).isPresent();
    }

    /** 从 Token 的 exp 声明算剩余秒数；解析失败回退为配置的完整有效期。 */
    private long remainingSeconds(String token) {
        try {
            String[] parts = token.split("\\.", -1);
            if (parts.length != 3) {
                return properties.getTokenExpirationHours() * 3600L;
            }
            Map<String, Object> claims = objectMapper.readValue(decode(parts[1]), MAP_TYPE);
            Object exp = claims.get("exp");
            if (exp instanceof Number expNumber) {
                return Math.max(1, expNumber.longValue() - System.currentTimeMillis() / 1000);
            }
        } catch (Exception ignored) {
            // 校验阶段会给出更准确的错误，这里只求一个保守 TTL
        }
        return properties.getTokenExpirationHours() * 3600L;
    }

    public long expiresInSeconds() {
        return properties.getTokenExpirationHours() * 3600;
    }

    private byte[] sign(String content) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(secretKey);
            return mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("令牌签名计算失败", e);
        }
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] decode(String segment) {
        try {
            return Base64.getUrlDecoder().decode(segment);
        } catch (IllegalArgumentException e) {
            throw new JwtTokenException("令牌编码不合法");
        }
    }

    /** 校验失败（过期 / 签名错 / 格式错 / 已退出）统一异常。 */
    public static class JwtTokenException extends RuntimeException {
        public JwtTokenException(String message) {
            super(message);
        }
    }

    public record JwtClaims(String subject, List<String> roles, Instant expiresAt) {}
}
