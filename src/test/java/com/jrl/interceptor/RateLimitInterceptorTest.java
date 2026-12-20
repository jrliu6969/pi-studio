package com.jrl.interceptor;

import static org.junit.jupiter.api.Assertions.*;

import com.jrl.annotation.RateLimit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

class RateLimitInterceptorTest {

    private RateLimitInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new RateLimitInterceptor();
    }

    /** 造一个带 @RateLimit 注解的 handler 方法。 */
    @RateLimit(key = "t", timeWindow = 60, maxRequests = 2, byTenant = true)
    public void tenantHandler() {}

    @RateLimit(key = "i", timeWindow = 60, maxRequests = 1)
    public void ipHandler() {}

    private HandlerMethod handler(String method) throws Exception {
        return new HandlerMethod(this, getClass().getMethod(method));
    }

    @Test
    @DisplayName("byTenant：不同租户独立配额，同租户超限返回 false")
    void tenantQuota() throws Exception {
        MockHttpServletRequest reqA = requestWithTenant("orgA");
        MockHttpServletResponse resA = new MockHttpServletResponse();
        assertTrue(interceptor.preHandle(reqA, resA, handler("tenantHandler")));
        assertTrue(interceptor.preHandle(reqA, resA, handler("tenantHandler")));
        assertFalse(interceptor.preHandle(reqA, resA, handler("tenantHandler")), "同租户第 3 次应被拒");
        assertEquals(429, resA.getStatus());

        MockHttpServletRequest reqB = requestWithTenant("orgB");
        assertTrue(interceptor.preHandle(reqB, new MockHttpServletResponse(), handler("tenantHandler")), "另一租户应有独立配额");
    }

    @Test
    @DisplayName("byTenant：organId 参数与请求头都能识别租户")
    void tenantSources() throws Exception {
        MockHttpServletRequest byParam = new MockHttpServletRequest();
        byParam.setParameter("organId", "orgParam");
        assertTrue(interceptor.preHandle(byParam, new MockHttpServletResponse(), handler("tenantHandler")));

        MockHttpServletRequest byHeader = new MockHttpServletRequest();
        byHeader.addHeader("X-Organ-Id", "orgHeader");
        assertTrue(interceptor.preHandle(byHeader, new MockHttpServletResponse(), handler("tenantHandler")));
    }

    @Test
    @DisplayName("默认按 IP：无注解或非 HandlerMethod 直接放行")
    void passThrough() throws Exception {
        assertTrue(interceptor.preHandle(new MockHttpServletRequest(), new MockHttpServletResponse(), new Object()));
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("1.2.3.4");
        assertTrue(interceptor.preHandle(req, new MockHttpServletResponse(), handler("ipHandler")));
        assertFalse(interceptor.preHandle(req, new MockHttpServletResponse(), handler("ipHandler")));
    }

    @Test
    @DisplayName("默认不信任 X-Forwarded-For：伪造头不能绕过 IP 限流")
    void spoofedXForwardedForIgnored() throws Exception {
        MockHttpServletRequest first = new MockHttpServletRequest();
        first.setRemoteAddr("5.6.7.8");
        first.addHeader("X-Forwarded-For", "9.9.9.9");
        assertTrue(interceptor.preHandle(first, new MockHttpServletResponse(), handler("ipHandler")));

        MockHttpServletRequest second = new MockHttpServletRequest();
        second.setRemoteAddr("5.6.7.8");
        second.addHeader("X-Forwarded-For", "8.8.8.8");
        assertFalse(
                interceptor.preHandle(second, new MockHttpServletResponse(), handler("ipHandler")),
                "同一真实 IP 伪造不同 XFF 仍应命中同一限流桶");
    }

    private MockHttpServletRequest requestWithTenant(String tenant) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setParameter("organId", tenant);
        req.setRequestURI("/rag/ask");
        return req;
    }
}
