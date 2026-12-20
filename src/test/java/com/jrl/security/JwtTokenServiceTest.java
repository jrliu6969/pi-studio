package com.jrl.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** JWT 签发 / 校验纯单测：零 Spring 上下文、零网络。 */
class JwtTokenServiceTest {

    private static JwtTokenService service(long expirationHours) {
        SecurityProperties properties = new SecurityProperties();
        properties.setTokenExpirationHours(expirationHours);
        return new JwtTokenService(properties, new ObjectMapper());
    }

    @Test
    @DisplayName("签发后可解析出 subject / roles / 过期时间")
    void createAndVerify() {
        JwtTokenService service = service(2);
        String token = service.createToken("alice", List.of("ROLE_USER", "ROLE_ADMIN"));
        assertTrue(token.split("\\.").length == 3, "应为标准三段式 JWT");

        JwtTokenService.JwtClaims claims = service.verify(token);
        assertEquals("alice", claims.subject());
        assertEquals(List.of("ROLE_USER", "ROLE_ADMIN"), claims.roles());
        assertTrue(claims.expiresAt().isAfter(java.time.Instant.now()));
    }

    @Test
    @DisplayName("篡改签名的 Token 被拒绝")
    void tamperedTokenRejected() {
        JwtTokenService service = service(2);
        String token = service.createToken("alice", List.of("ROLE_USER"));
        assertThrows(JwtTokenService.JwtTokenException.class,
                () -> service.verify(token.substring(0, token.length() - 2) + "xx"));
    }

    @Test
    @DisplayName("过期 Token 被拒绝")
    void expiredTokenRejected() {
        JwtTokenService service = service(-1);
        String token = service.createToken("alice", List.of("ROLE_USER"));
        JwtTokenService.JwtTokenException ex = assertThrows(JwtTokenService.JwtTokenException.class,
                () -> service.verify(token));
        assertTrue(ex.getMessage().contains("过期"));
    }

    @Test
    @DisplayName("退出登录后 Token 进入黑名单，立即失效")
    void revokedTokenRejected() {
        JwtTokenService service = service(2);
        String token = service.createToken("alice", List.of("ROLE_USER"));
        service.revoke(token);
        JwtTokenService.JwtTokenException ex = assertThrows(JwtTokenService.JwtTokenException.class,
                () -> service.verify(token));
        assertTrue(ex.getMessage().contains("失效"));
    }

    @Test
    @DisplayName("同一秒多次登录的 Token 必须不同，退出一个不影响另一个会话")
    void tokensAreUniqueAndRevocationIsolated() {
        JwtTokenService service = service(2);
        String first = service.createToken("admin", List.of("ROLE_ADMIN"));
        String second = service.createToken("admin", List.of("ROLE_ADMIN"));
        assertNotEquals(first, second, "同一秒签发的 Token 不应相同");
        service.revoke(first);
        assertThrows(JwtTokenService.JwtTokenException.class, () -> service.verify(first));
        assertEquals("admin", service.verify(second).subject(), "退出一个会话不应影响另一个会话");
    }

    @Test
    @DisplayName("空 Token / 格式错误给出明确提示")
    void malformedTokenRejected() {
        JwtTokenService service = service(2);
        assertThrows(JwtTokenService.JwtTokenException.class, () -> service.verify(""));
        assertThrows(JwtTokenService.JwtTokenException.class, () -> service.verify("not-a-jwt"));
    }
}
