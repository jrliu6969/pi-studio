package com.jrl.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 调用异常 -> 中文人话提示转换器。
 *
 * <p>目标：前端永远看不到 {@code org.springframework.ai...} 之类的技术异常和长堆栈，
 * 只看到"密钥无效""模型未开通"这类能指导下一步操作的提示。</p>
 */
@Component
public class AiErrorResolver {

    private static final Logger logger = LoggerFactory.getLogger(AiErrorResolver.class);

    private static final Pattern HTTP_CODE = Pattern.compile("HTTP\\s+(\\d{3})", Pattern.CASE_INSENSITIVE);
    /** 兼容 Spring RestClient/WebClient 标准异常消息，如 "401 Unauthorized"。 */
    private static final Pattern STATUS_LINE = Pattern.compile(
            "\\b(4\\d{2}|5\\d{2})\\s+(Unauthorized|Forbidden|Not Found|Too Many Requests|Bad Request|"
                    + "Unprocessable Entity|Internal Server Error|Bad Gateway|Service Unavailable|Gateway Timeout)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ALI_CODE = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"");

    /** 解析异常，返回面向用户的中文提示。内部只打印一行精简日志，不打完整堆栈。 */
    public String resolve(Throwable e) {
        Throwable root = rootCause(e);
        String message = root.getMessage() == null ? "" : root.getMessage();

        Integer httpCode = extractHttpCode(message);
        String aliCode = extractAliCode(message);

        // 只记录一行摘要，避免满屏堆栈
        logger.warn("[AI错误] type={} http={} code={} msg={}",
                root.getClass().getSimpleName(), httpCode, aliCode, abbreviate(message, 200));

        if (httpCode != null) {
            String hint = byHttpCode(httpCode);
            if (hint != null) {
                return hint;
            }
        }

        if (aliCode != null) {
            String hint = byAliCode(aliCode);
            if (hint != null) {
                return hint;
            }
        }

        if (message.contains("timeout") || message.contains("Timeout") || message.contains("timed out")) {
            return "模型响应超时，请稍后重试";
        }
        if (message.contains("Connection refused") || message.contains("ConnectException")) {
            return "无法连接模型服务，请检查网络或代理设置";
        }
        if (message.contains("API key") || message.contains("api-key") || message.contains("apiKey")) {
            return "API Key 配置有误，请检查 DASHSCOPE_API_KEY 环境变量";
        }

        return "识别服务暂时不可用，请稍后重试（" + abbreviate(message, 80) + "）";
    }

    /** 流式对话异常 -> 简短中文提示（不把 WebClient/Reactor 技术栈信息抛给用户）。 */
    public static String describeStreamFailure(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        String outer = e.getMessage() == null ? "" : e.getMessage();
        String inner = root.getMessage() == null ? "" : root.getMessage();
        String all = (outer + " " + inner).toLowerCase(Locale.ROOT);
        if (all.contains("connection reset") || all.contains("stream processing failed")
                || all.contains("connection refused") || all.contains("connection observed an error")
                || all.contains("webclientrequestexception") || all.contains("timed out")
                || all.contains("timeout")) {
            return "模型连接中断，请稍后重试";
        }
        String display = !inner.isBlank() ? inner : outer;
        if (display.isBlank()) {
            return "模型服务暂时不可用，请稍后重试";
        }
        return display.length() > 150 ? display.substring(0, 150) + "…" : display;
    }

    /** 根据异常推断面向用户的错误码，用于构造业务异常。 */
    public int resolveCode(Throwable e) {
        Throwable root = rootCause(e);
        String message = root.getMessage() == null ? "" : root.getMessage();
        Integer code = extractHttpCode(message);
        if (code != null) {
            // 映射模型侧状态码到业务码，其余统一 502
            return switch (code) {
                case 400, 401, 403, 404, 422 -> code;
                case 429 -> 429;
                default -> 502;
            };
        }
        String aliCode = extractAliCode(message);
        if (aliCode != null) {
            return switch (aliCode) {
                case "InvalidApiKey" -> 401;
                case "AccessDenied" -> 403;
                case "Throttling", "Throttling.RateQuota" -> 429;
                default -> 502;
            };
        }
        if (isPermanent(e)) {
            return 403;
        }
        return 502;
    }

    /** 是否属于"重试也没用"的永久性错误，用于提前拦截。 */
    public boolean isPermanent(Throwable e) {
        Throwable root = rootCause(e);
        String message = root.getMessage() == null ? "" : root.getMessage();
        Integer code = extractHttpCode(message);
        if (code != null && (code == 400 || code == 401 || code == 403 || code == 404 || code == 422)) {
            return true;
        }
        // NonTransientAiException 语义上就是不可重试
        return e instanceof org.springframework.ai.retry.NonTransientAiException;
    }

    private String byHttpCode(int code) {
        return switch (code) {
            case 401 -> "API Key 无效或已过期，请在阿里云百炼控制台检查 DASHSCOPE_API_KEY";
            case 403 -> "模型访问被拒绝：请确认账号已开通该模型（如 qwen-vl-max），或改用 qwen-vl-plus，并检查 API Key 权限";
            case 404 -> "请求的模型不存在，请检查 FLOWER_MODEL 配置";
            case 429 -> "调用过于频繁或额度不足，请稍后再试或检查账户余额";
            case 400 -> "请求参数有误或图片格式不被支持，请更换图片重试";
            default -> null;
        };
    }

    private String byAliCode(String code) {
        return switch (code) {
            case "AccessDenied" -> "账号无权访问该模型，请在百炼控制台开通模型权限或更换 FLOWER_MODEL";
            case "InvalidApiKey" -> "API Key 无效，请检查 DASHSCOPE_API_KEY 配置";
            case "Throttling", "Throttling.RateQuota" -> "调用频率超限，请稍后重试";
            case "InsufficientBalance", "Arrearage" -> "账户余额不足，请充值后重试";
            default -> null;
        };
    }

    private Integer extractHttpCode(String message) {
        Matcher m = HTTP_CODE.matcher(message);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                // ignore
            }
        }
        // 兼容 "401 Unauthorized" 这类 Spring/WebClient 标准异常消息
        m = STATUS_LINE.matcher(message);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                // ignore
            }
        }
        return null;
    }

    private String extractAliCode(String message) {
        Matcher m = ALI_CODE.matcher(message);
        return m.find() ? m.group(1) : null;
    }

    private Throwable rootCause(Throwable e) {
        Throwable current = e;
        int guard = 0;
        while (current.getCause() != null && guard++ < 10) {
            current = current.getCause();
        }
        return current;
    }

    private String abbreviate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}
