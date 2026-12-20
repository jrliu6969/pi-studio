package com.jrl.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryListener;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.ResponseErrorHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * 覆盖 Spring AI 默认的重试策略，修复"403/401 权限错误被反复重试、接口慢、日志刷屏"的问题。
 *
 * <p>Spring AI 2.x 起，{@code SpringAiRetryAutoConfiguration} 中的 retryTemplate 和 responseErrorHandler
 * 都标注了 {@code @ConditionalOnMissingBean}，因此这里声明同名 Bean 即可让其自动让位。
 * 注意重试模板类型已从 Spring Retry 的 {@code org.springframework.retry.support.RetryTemplate}
 * 迁移到 Spring Framework 7 内置的 {@code org.springframework.core.retry.RetryTemplate}。</p>
 *
 * <p>策略：
 * <ul>
 *     <li>401/403/404/400/422 等永久性错误 → NonTransientAiException（不重试，秒级失败）</li>
 *     <li>429/408/5xx 等瞬时错误 → TransientAiException（有限重试）</li>
 *     <li>重试日志只打一行摘要，不打完整堆栈</li>
 * </ul>
 */
@Configuration
public class AiRetryConfig {

    private static final Logger logger = LoggerFactory.getLogger(AiRetryConfig.class);

    /** 这些状态码重试一百次也不会成功，必须立即失败。 */
    private static final Set<Integer> PERMANENT_CODES = Set.of(400, 401, 403, 404, 405, 422);

    @Bean
    @Primary
    public RetryTemplate retryTemplate() {
        // 单次尝试：AI 调用层不做任何自动重试。
        // 理由：401/403 等权限错误重试无效；429/5xx 重试会放大限流且让接口长尾等待。
        // 让失败秒级返回、由调用方/前端决定是否重试，体验和可控性都更好。
        // maxRetries(0) 即只执行一次，不进行任何重试。
        RetryPolicy policy = RetryPolicy.builder()
                .maxRetries(0)
                .build();
        RetryTemplate template = new RetryTemplate(policy);
        template.setRetryListener(new RetryListener() {
            @Override
            public void onRetryPolicyExhaustion(RetryPolicy retryPolicy, org.springframework.core.retry.Retryable<?> retryable,
                                                RetryException ex) {
                Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                // 一行摘要 + 异常类名，不打堆栈——这是日志刷屏的根因
                String msg = cause.getMessage() == null ? "" : cause.getMessage();
                logger.warn("[AI调用] 失败 {}: {}",
                        cause.getClass().getSimpleName(),
                        msg.length() > 160 ? msg.substring(0, 160) + "..." : msg);
                // 永久性错误（401/403 等）打标记：底层 SDK 有时会 hang，导致上层只看到超时。
                // 上层据此可返回真实原因（如"API Key 无效"），而不是误导性的"超时"。
                if (cause instanceof NonTransientAiException) {
                    com.jrl.common.AiLastError.recordPermanent(msg, System.currentTimeMillis());
                }
            }
        });
        return template;
    }

    @Bean
    @Primary
    public ResponseErrorHandler responseErrorHandler() {
        return new ResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) throws IOException {
                return response.getStatusCode().isError();
            }

            @Override
            public void handleError(java.net.URI uri, org.springframework.http.HttpMethod method,
                                    ClientHttpResponse response) throws IOException {
                int code = response.getStatusCode().value();
                String body;
                try {
                    body = StreamUtils.copyToString(response.getBody(), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    body = "(无响应体)";
                }
                String message = "HTTP " + code + " - " + (body == null || body.isEmpty() ? "无响应体" : body);

                if (PERMANENT_CODES.contains(code)) {
                    // 永久性错误：标记为不可重试，秒级失败
                    throw new NonTransientAiException(message);
                }
                // 429 限流、408 超时、5xx 服务端错误：可重试
                throw new TransientAiException(message);
            }
        };
    }
}
