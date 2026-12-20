package com.jrl.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 默认放行模式：引入 Spring Security 后业务接口行为必须保持不变。 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class SecurityPermissiveIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private SecurityProperties properties;

    @Test
    @DisplayName("默认未开启鉴权，业务接口无需 Token 即可访问")
    void allEndpointsOpenByDefault() throws Exception {
        assertFalse(properties.isEnabled());

        mockMvc.perform(get("/api/auth/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andExpect(jsonPath("$.data.mode").value("PERMISSIVE"))
                .andExpect(jsonPath("$.data.authenticated").value(false));

        // 受保护端点在放行模式下依然可访问
        mockMvc.perform(get("/cache/stats")).andExpect(status().isOk());

        // 未登录查询当前用户：业务错误码 401，但 HTTP 仍 200（不阻断接口）
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(401));
    }
}
