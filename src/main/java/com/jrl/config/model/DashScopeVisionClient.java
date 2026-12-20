package com.jrl.config.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.common.AiCallException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * DashScope 多模态直连客户端，专供识花/图片问答。
 *
 * <p>为什么不复用 Spring AI Alibaba 的 DashScopeChatModel：1.0.0.2 在合并 options 时
 * 丢失 per-request 的 multiModel 标志，识花请求错误地走文本端点，DashScope 返回
 * "url error, please check url"。直连官方多模态端点最可控，也避免纠缠 SDK 内部实现。</p>
 *
 * <p>端点与请求体已用真实 Key 验证：{@code /api/v1/services/aigc/multimodal-generation/generation}
 * + input.messages[].content=[{image:dataURI},{text:...}]，qwen3-vl-plus 返回 200。</p>
 */
@Component
public class DashScopeVisionClient {

    private static final Logger logger = LoggerFactory.getLogger(DashScopeVisionClient.class);
    private static final String MULTIMODAL_PATH = "/api/v1/services/aigc/multimodal-generation/generation";

    private final RestClient restClient;
    private final int connectTimeoutMs;
    private final boolean allowPerRequestTimeout;
    private final Map<Integer, RestClient> timeoutClients = new ConcurrentHashMap<>();
    private final ObjectMapper mapper = new ObjectMapper();

    @Value("${spring.ai.dashscope.api-key:}")
    private String apiKey;

    @Value("${dashscope.base-url:https://dashscope.aliyuncs.com}")
    private String baseUrl;

    @Autowired
    public DashScopeVisionClient(
            @Value("${app.vision.connect-timeout-seconds:5}") int connectTimeoutSeconds,
            @Value("${app.vision.http-read-timeout-seconds:30}") int readTimeoutSeconds) {
        this.connectTimeoutMs = Math.max(500, connectTimeoutSeconds * 1000);
        this.restClient = buildClient(connectTimeoutMs, Math.max(1000, readTimeoutSeconds * 1000));
        this.allowPerRequestTimeout = true;
    }

    /** 带超时参数的重载，便于测试注入自定义 client。 */
    public DashScopeVisionClient(RestClient restClient) {
        this.restClient = restClient;
        this.connectTimeoutMs = 0;
        this.allowPerRequestTimeout = false;
    }

    private static RestClient buildClient(int connectMs, int readMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectMs);
        factory.setReadTimeout(readMs);
        return RestClient.builder().requestFactory(factory).build();
    }

    private RestClient clientFor(int timeoutMs) {
        if (!allowPerRequestTimeout || timeoutMs <= 0) {
            return restClient;
        }
        // 读超时与上层硬超时对齐，避免超时后底层线程仍长时间阻塞
        return timeoutClients.computeIfAbsent(timeoutMs, ms -> buildClient(connectTimeoutMs, ms));
    }

    /**
     * 识花：把 JPEG 字节以 data URI 发给多模态模型。
     *
     * @param model         视觉模型名，如 qwen3-vl-plus
     * @param jpegBytes     压缩后的 JPEG 图片字节
     * @param systemPrompt  系统提示
     * @param userQuestion  用户问题
     * @param maxTokens     最大输出 token
     * @return 模型回复文本
     */
    public String recognize(
            String model, byte[] jpegBytes, String systemPrompt, String userQuestion, int maxTokens, int timeoutMs) {
        return recognizeMulti(model, List.of(jpegBytes), systemPrompt, userQuestion, maxTokens, timeoutMs);
    }

    /** 多图版本：把 N 张图片与问题一起发给多模态模型。 */
    public String recognizeMulti(
            String model, List<byte[]> jpegBytesList, String systemPrompt, String userQuestion, int maxTokens) {
        return recognizeMulti(model, jpegBytesList, systemPrompt, userQuestion, maxTokens, 0);
    }

    /** 多图版本（带读超时）：timeoutMs>0 时按该值设置本次请求的读取超时。 */
    public String recognizeMulti(
            String model,
            List<byte[]> jpegBytesList,
            String systemPrompt,
            String userQuestion,
            int maxTokens,
            int timeoutMs) {
        if (apiKey == null || apiKey.isBlank() || apiKey.startsWith("sk-placeholder")) {
            throw new AiCallException(401, "DashScope API Key 未配置");
        }
        java.util.List<Map<String, Object>> contentParts = new java.util.ArrayList<>();
        for (byte[] bytes : jpegBytesList) {
            String dataUri = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(bytes);
            contentParts.add(Map.of("image", dataUri));
        }
        contentParts.add(Map.of("text", userQuestion == null || userQuestion.isBlank() ? "请描述图片内容" : userQuestion));
        Map<String, Object> userMsg = Map.of("role", "user", "content", contentParts);
        Map<String, Object> sysMsg =
                Map.of("role", "system", "content", List.of(Map.of("text", systemPrompt == null ? "" : systemPrompt)));
        Map<String, Object> input = Map.of("messages", List.of(sysMsg, userMsg));
        Map<String, Object> parameters = Map.of("max_output_tokens", maxTokens);
        Map<String, Object> body = Map.of("model", model, "input", input, "parameters", parameters);

        String url = baseUrl.replaceAll("/$", "") + MULTIMODAL_PATH;
        logger.info(
                "[识花直连] model={} url={} 图片字节={} system长度={}",
                model,
                url,
                jpegBytesList.get(0).length,
                systemPrompt == null ? 0 : systemPrompt.length());
        String raw;
        try {
            raw = clientFor(timeoutMs)
                    .post()
                    .uri(url)
                    .header("Authorization", "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (HttpClientErrorException e) {
            String msg = e.getResponseBodyAsString();
            logger.warn(
                    "[识花直连] HTTP {}: {}",
                    e.getStatusCode().value(),
                    msg == null ? "" : msg.substring(0, Math.min(200, msg.length())));
            throw new AiCallException(e.getStatusCode().value(), "模型调用失败：" + extractError(msg));
        } catch (HttpServerErrorException e) {
            throw new AiCallException(502, "模型服务暂时不可用（" + e.getStatusCode().value() + "）");
        } catch (ResourceAccessException e) {
            throw new AiCallException(504, "模型服务连接超时或网络不可达");
        }

        try {
            JsonNode root = mapper.readTree(raw);
            JsonNode err = root.get("code");
            if (err != null && !"200".equals(err.asText()) && root.has("message")) {
                throw new AiCallException(502, "模型返回错误：" + root.get("message").asText());
            }
            JsonNode content =
                    root.path("output").path("choices").path(0).path("message").path("content");
            StringBuilder sb = new StringBuilder();
            if (content.isArray()) {
                for (JsonNode node : content) {
                    if (node.has("text")) {
                        sb.append(node.get("text").asText());
                    }
                }
            } else if (content.isTextual()) {
                sb.append(content.asText());
            }
            String result = sb.toString().trim();
            if (result.isEmpty()) {
                throw new AiCallException(502, "模型返回空结果");
            }
            return result;
        } catch (AiCallException e) {
            throw e;
        } catch (Exception e) {
            logger.warn("[识花直连] 响应解析失败: {}", e.getMessage());
            throw new AiCallException(502, "模型响应解析失败");
        }
    }

    private static String extractError(String body) {
        if (body == null) {
            return "未知错误";
        }
        try {
            JsonNode node = new ObjectMapper().readTree(body);
            if (node.has("message")) {
                return node.get("message").asText();
            }
        } catch (Exception ignored) {
            // 非 JSON 响应，回退到截断原文
        }
        return body.substring(0, Math.min(120, body.length()));
    }
}
