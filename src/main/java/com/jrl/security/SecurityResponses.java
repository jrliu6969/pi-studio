package com.jrl.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.common.Result;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 安全过滤器提前返回时，仍使用项目统一的 {@link Result} JSON 契约（带 traceId）。 */
final class SecurityResponses {

    private SecurityResponses() {}

    static void writeError(HttpServletResponse response, ObjectMapper objectMapper,
                           HttpStatus status, String message) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Result.error(status.value(), message));
    }
}
