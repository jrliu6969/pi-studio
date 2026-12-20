package com.jrl.store;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.annotation.RateLimit;
import com.jrl.interceptor.RateLimitInterceptor;
import com.jrl.observability.AiUsageMeter;
import com.jrl.security.JwtTokenService;
import com.jrl.security.SecurityProperties;
import com.jrl.store.impl.InMemoryKeyValueStore;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.method.HandlerMethod;

/**
 * 有状态组件持久化语义测试：用一个共享 store 模拟重启，
 * 验证「新实例注入同一 store 后能恢复旧实例写入的状态」。
 *
 * <p>用内存 store 而非 H2，保证测试零外部依赖、可重复运行；
 * store 抽象本身另有契约测试覆盖，两者组合即可证明 H2 场景行为一致。</p>
 */
class StatePersistenceTest {

    private PersistentState state() {
        PersistentState ps = new PersistentState();
        ps.setStore(new InMemoryKeyValueStore());
        return ps;
    }

    @Test
    @DisplayName("额度统计：重启后当日累计次数不丢失")
    void usageSurvivesRestart() {
        PersistentState shared = state();

        AiUsageMeter before = new AiUsageMeter();
        before.setState(shared);
        ReflectionTestUtils.setField(before, "dailyRequests", 100);
        reflectionBudget(before);
        before.recordChat("m", "你好", true);
        before.recordChat("m", "世界", true);
        assertEquals(2, before.getTodaySnapshot().totalRequests);

        AiUsageMeter after = new AiUsageMeter();
        after.setState(shared);
        reflectionBudget(after);
        after.restore();
        assertEquals(2, after.getTodaySnapshot().totalRequests, "重启后应恢复 2 次调用");
        assertEquals(2, after.getTodaySnapshot().byType.get("CHAT"));
    }

    @Test
    @DisplayName("额度统计：resetToday 同时清除持久化镜像")
    void usageResetClearsStore() {
        PersistentState shared = state();
        AiUsageMeter meter = new AiUsageMeter();
        meter.setState(shared);
        reflectionBudget(meter);
        meter.recordChat("m", "x", true);
        meter.resetToday();

        AiUsageMeter after = new AiUsageMeter();
        after.setState(shared);
        reflectionBudget(after);
        after.restore();
        assertEquals(0, after.getTodaySnapshot().totalRequests, "重置后重启应为 0");
    }

    @Test
    @DisplayName("JWT 黑名单：重启后已退出 Token 仍然失效")
    void revokedTokenSurvivesRestart() {
        PersistentState shared = state();
        SecurityProperties props = new SecurityProperties();
        props.setTokenExpirationHours(2);
        props.setJwtSecret("persistence-test-secret-0123456789abcdef0123456789");

        JwtTokenService before = new JwtTokenService(props, new ObjectMapper());
        before.setState(shared);
        String token = before.createToken("alice", List.of("ROLE_USER"));
        before.revoke(token);

        JwtTokenService after = new JwtTokenService(props, new ObjectMapper());
        after.setState(shared);
        assertThrows(JwtTokenService.JwtTokenException.class, () -> after.verify(token), "重启后已退出 Token 应保持失效");
    }

    @Test
    @DisplayName("JWT 黑名单：未退出 Token 重启后仍可用")
    void validTokenSurvivesRestart() {
        PersistentState shared = state();
        SecurityProperties props = new SecurityProperties();
        props.setTokenExpirationHours(2);
        props.setJwtSecret("persistence-test-secret-0123456789abcdef0123456789");

        JwtTokenService before = new JwtTokenService(props, new ObjectMapper());
        before.setState(shared);
        String token = before.createToken("bob", List.of("ROLE_USER"));

        JwtTokenService after = new JwtTokenService(props, new ObjectMapper());
        after.setState(shared);
        assertEquals("bob", after.verify(token).subject());
    }

    @RateLimit(key = "persist", timeWindow = 60, maxRequests = 2, byTenant = true)
    public void persistHandler() {}

    @Test
    @DisplayName("限流计数：重启后同租户配额继续累计")
    void rateLimitSurvivesRestart() throws Exception {
        PersistentState shared = state();
        HandlerMethod handler = new HandlerMethod(this, getClass().getMethod("persistHandler"));

        RateLimitInterceptor before = new RateLimitInterceptor();
        before.setState(shared);
        MockHttpServletRequest req = requestWithTenant("orgPersist");
        assertTrue(before.preHandle(req, new MockHttpServletResponse(), handler));
        assertTrue(before.preHandle(req, new MockHttpServletResponse(), handler));

        RateLimitInterceptor after = new RateLimitInterceptor();
        after.setState(shared);
        assertFalse(after.preHandle(req, new MockHttpServletResponse(), handler), "重启后已用 2 次配额，第 3 次应被拒");
    }

    @Test
    @DisplayName("存储不可用降级：store 为 null 时各组件保持内存行为")
    void nullStoreKeepsMemoryBehavior() throws Exception {
        AiUsageMeter meter = new AiUsageMeter();
        reflectionBudget(meter);
        meter.recordChat("m", "x", true);
        assertEquals(1, meter.getTodaySnapshot().totalRequests);

        JwtTokenService svc = new JwtTokenService(new SecurityProperties(), new ObjectMapper());
        String token = svc.createToken("carol", List.of("ROLE_USER"));
        svc.revoke(token);
        assertThrows(JwtTokenService.JwtTokenException.class, () -> svc.verify(token));
    }

    private static void reflectionBudget(AiUsageMeter meter) {
        ReflectionTestUtils.setField(meter, "dailyRequests", 100);
        ReflectionTestUtils.setField(meter, "dailyTokens", 100000);
        ReflectionTestUtils.setField(meter, "warnPercent", 70);
        ReflectionTestUtils.setField(meter, "enforceBudget", false);
    }

    private MockHttpServletRequest requestWithTenant(String tenant) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setParameter("organId", tenant);
        req.setRequestURI("/rag/ask");
        return req;
    }
}
