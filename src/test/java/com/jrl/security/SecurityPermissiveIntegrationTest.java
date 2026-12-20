package com.jrl.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 默认配置（SECURITY_ENABLED=false）：所有业务接口放行，本地开箱即用。 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class SecurityPermissiveIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SecurityProperties properties;

    @Test
    @DisplayName("默认未开启鉴权：业务接口无需 Token 即可访问")
    void allEndpointsOpenByDefault() throws Exception {
        assertFalse(properties.isEnabled(), "app.security.enabled 默认应为 false");
        assertFalse(properties.isStrict(), "默认环境不启用严格模式");

        mockMvc.perform(get("/api/auth/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andExpect(jsonPath("$.data.mode").value("PERMISSIVE"))
                .andExpect(jsonPath("$.data.authenticated").value(false));

        // 受保护端点在放行模式下可访问
        mockMvc.perform(get("/cache/stats")).andExpect(status().isOk());

        // 未登录查询当前用户：业务错误码 401，但 HTTP 仍 200（不阻断接口）
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    @DisplayName("工作台页面与公开探针在默认配置下可直接访问")
    void publicPagesAndProbesOpen() throws Exception {
        mockMvc.perform(get("/")).andExpect(status().isOk());
        mockMvc.perform(get("/index.html")).andExpect(status().isOk());
        mockMvc.perform(get("/task.html")).andExpect(status().isOk());
        mockMvc.perform(get("/console.html")).andExpect(status().isOk());
        mockMvc.perform(get("/js/auth.js")).andExpect(status().isOk());
        mockMvc.perform(get("/flower/health")).andExpect(status().isOk());
        mockMvc.perform(get("/system/readiness")).andExpect(status().isOk());
    }
}
