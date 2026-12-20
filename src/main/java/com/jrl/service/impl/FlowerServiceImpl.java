package com.jrl.service.impl;

import com.jrl.cache.ImageCache;
import com.jrl.common.AiCallException;
import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.service.FlowerService;
import com.jrl.util.AiErrorResolver;
import com.jrl.util.MD5Util;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class FlowerServiceImpl implements FlowerService {

    private static final Logger logger = LoggerFactory.getLogger(FlowerServiceImpl.class);

    // ========== 可配置参数（见 application.yml 的 flower.*） ==========
    @Value("${flower.model:qwen3-vl-plus}")
    private String modelName;

    @Value("${flower.temperature:0.1}")
    private double temperature;

    @Value("${flower.max-output-tokens:200}")
    private int maxOutputTokens;

    @Value("${flower.system-prompt:你是花卉识别专家。请准确识别图片中的花卉品种。无法识别时回答未知花卉。}")
    private String systemPrompt;

    @Value("${flower.default-question:这朵花是什么品种？只回复花的中文名称，不确定回复未知。}")
    private String defaultQuestion;

    @Value("${flower.image.max-width:512}")
    private int maxWidth;

    @Value("${flower.image.max-height:512}")
    private int maxHeight;

    @Value("${flower.image.jpeg-quality:0.7f}")
    private float jpegQuality;

    @Value("${flower.image.enhance-contrast:false}")
    private boolean enhanceContrast;

    @Value("${flower.cache-ttl-minutes:10}")
    private long cacheTtlMinutes;

    /** AI 调用硬超时：无论底层框架如何重试，最长等待这么久就返回，避免接口长尾。 */
    @Value("${flower.ai-timeout-seconds:8}")
    private long aiTimeoutSeconds;

    /** 是否允许按服务端本地路径读图识别；默认关闭，避免任意本地文件读取风险。 */
    @Value("${flower.allow-local-path:false}")
    private boolean allowLocalPath;

    /** 防御性上限：像素过大的图片直接拒绝，避免 ImageIO 解码 OOM。 */
    private static final long MAX_PIXELS = 40_000_000L;

    private static final String OUTPUT_FORMAT = "jpg";

    /** 失败熔断：连续失败达到阈值后，短时间内直接短路，避免反复触发无效调用与日志刷屏。 */
    private volatile String lastFailureMessage;

    private volatile long lastFailureAt;
    private volatile int consecutiveFailures;
    private static final long CIRCUIT_BREAKER_MS = 60_000;
    private static final int FAILURE_THRESHOLD = 2;

    private final ChatClient chatClient;
    private final ImageCache imageCache;
    private final AiErrorResolver errorResolver;
    private final ModelOptionsFactory optionsFactory;

    /** 应用侧额度统计；单元测试中以 new 构造时为 null，埋点做空值保护，不改构造签名。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.observability.AiUsageMeter usageMeter;

    /**
     * 底层 ChatModel：识花必须直接用它而不是 ChatClient。
     * 原因：ChatClient.prompt(Prompt) 会用构建时的默认 options 覆盖 Prompt 自带的 options，
     * 丢失 multiModel=true，导致 DashScope 走文本端点报 "url error"。
     * 测试以 new 构造时为 null，自动回退到原 ChatClient 路径。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.config.model.DashScopeVisionClient visionClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.config.model.ModelRouterProperties routerProperties;

    /** 专用 AI 调用线程池；单测 new 构造时为 null，回退 commonPool 保持测试兼容。 */
    private ExecutorService aiExecutor;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAiExecutor(
            @org.springframework.beans.factory.annotation.Qualifier("aiCallExecutor") ExecutorService aiExecutor) {
        this.aiExecutor = aiExecutor;
    }

    public FlowerServiceImpl(
            ChatClient.Builder chatClientBuilder,
            ImageCache imageCache,
            AiErrorResolver errorResolver,
            ModelOptionsFactory optionsFactory) {
        this.chatClient = chatClientBuilder.build();
        this.imageCache = imageCache;
        this.errorResolver = errorResolver;
        this.optionsFactory = optionsFactory;
    }

    /** 轻量校验：拒绝像素过大的图片，防止服务端解码时内存溢出。 */
    private void assertNotTooLarge(BufferedImage image) {
        long pixels = (long) image.getWidth() * image.getHeight();
        if (pixels > MAX_PIXELS) {
            throw new IllegalArgumentException("图片分辨率过高（" + image.getWidth() + "x" + image.getHeight() + "），请压缩后重试");
        }
    }

    private BufferedImage preprocessImage(BufferedImage original) {
        int width = original.getWidth();
        int height = original.getHeight();
        BufferedImage processed = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);

        Graphics2D g = processed.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(original, 0, 0, null);

        if (enhanceContrast) {
            float contrastFactor = 1.2f;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int rgb = processed.getRGB(x, y);
                    int r = (rgb >> 16) & 0xFF;
                    int gb = (rgb >> 8) & 0xFF;
                    int b = rgb & 0xFF;
                    r = Math.min(255, Math.max(0, (int) ((r - 128) * contrastFactor + 128)));
                    gb = Math.min(255, Math.max(0, (int) ((gb - 128) * contrastFactor + 128)));
                    b = Math.min(255, Math.max(0, (int) ((b - 128) * contrastFactor + 128)));
                    processed.setRGB(x, y, (r << 16) | (gb << 8) | b);
                }
            }
        }
        g.dispose();
        return processed;
    }

    private byte[] compressImage(BufferedImage originalImage) throws IOException {
        BufferedImage processedImage = preprocessImage(originalImage);
        int width = processedImage.getWidth();
        int height = processedImage.getHeight();

        float ratio = Math.min((float) maxWidth / width, (float) maxHeight / height);
        if (ratio < 1.0f) {
            width = Math.max(1, Math.round(width * ratio));
            height = Math.max(1, Math.round(height * ratio));
        }

        BufferedImage scaledImage = new BufferedImage(width, height, processedImage.getType());
        Graphics2D g2d = scaledImage.createGraphics();
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2d.drawImage(processedImage, 0, 0, width, height, null);
        g2d.dispose();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        javax.imageio.ImageWriter writer =
                ImageIO.getImageWritersByFormatName(OUTPUT_FORMAT).next();
        if (writer == null) {
            throw new IOException("服务端不支持 JPEG 编码");
        }
        try (javax.imageio.stream.ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
            writer.setOutput(ios);
            javax.imageio.IIOImage image = new javax.imageio.IIOImage(scaledImage, null, null);
            javax.imageio.plugins.jpeg.JPEGImageWriteParam param =
                    (javax.imageio.plugins.jpeg.JPEGImageWriteParam) writer.getDefaultWriteParam();
            param.setCompressionMode(javax.imageio.plugins.jpeg.JPEGImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(jpegQuality);
            writer.write(null, image, param);
        } finally {
            writer.dispose();
        }
        return baos.toByteArray();
    }

    @Override
    public String recognizeFlowerByPath(String imagePath, String userQuestion) {
        if (!allowLocalPath) {
            return "本地路径识花已禁用（如确需使用请设置 FLOWER_ALLOW_LOCAL_PATH=true）";
        }
        try {
            java.io.File file = new java.io.File(imagePath);
            if (!file.exists() || !file.isFile()) {
                return "图片文件不存在：" + imagePath;
            }
            BufferedImage image = ImageIO.read(file);
            if (image == null) {
                return "无法读取图片文件，请检查文件路径和格式";
            }
            assertNotTooLarge(image);
            return callAIWithCache(compressImage(image), userQuestion);
        } catch (IllegalArgumentException e) {
            logger.warn("[识花-路径] 参数错误: {}", e.getMessage());
            return e.getMessage();
        } catch (AiCallException e) {
            throw e;
        } catch (Exception e) {
            throw new AiCallException(errorResolver.resolveCode(e), errorResolver.resolve(e));
        }
    }

    @Override
    public String recognizeFlowerByMultipartFile(MultipartFile file, String userQuestion) throws IOException {
        if (file == null || file.isEmpty()) {
            return "请选择图片文件";
        }
        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            return "只支持图片格式文件（JPG / PNG / WEBP）";
        }
        if (file.getSize() > 10L * 1024 * 1024) {
            return "图片过大，请控制在 10MB 以内";
        }

        long start = System.currentTimeMillis();
        BufferedImage image = ImageIO.read(file.getInputStream());
        if (image == null) {
            return "无法解析图片，请确保文件是有效的 JPG / PNG / WEBP 图片";
        }
        assertNotTooLarge(image);
        byte[] compressedImage = compressImage(image);

        logger.debug(
                "图片压缩: {}KB -> {}KB，耗时 {}ms",
                file.getSize() / 1024,
                compressedImage.length / 1024,
                System.currentTimeMillis() - start);

        return callAIWithCache(compressedImage, userQuestion);
    }

    /** 带缓存的 AI 调用。失败结果绝不入缓存，避免一次 403 把错误固化 10 分钟。 */
    private String callAIWithCache(byte[] imageBytes, String userQuestion) {
        long start = System.currentTimeMillis();
        String md5 = MD5Util.getMD5(imageBytes);
        String question = (userQuestion != null && !userQuestion.trim().isEmpty()) ? userQuestion : defaultQuestion;
        String cacheKey = md5 + ":" + question;

        String cachedResult = imageCache.get(cacheKey);
        if (cachedResult != null) {
            logger.info("[识花] 缓存命中 耗时={}ms key={}", System.currentTimeMillis() - start, md5.substring(0, 8));
            return cachedResult;
        }

        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }

        // 熔断器：连续失败达阈值后，1 分钟内直接短路，不再打模型、不再刷日志
        long now = System.currentTimeMillis();
        if (consecutiveFailures >= FAILURE_THRESHOLD && lastFailureAt > 0 && now - lastFailureAt < CIRCUIT_BREAKER_MS) {
            logger.warn("[识花] 熔断中（连续失败 {} 次，距上次 {}ms），直接返回", consecutiveFailures, now - lastFailureAt);
            throw new AiCallException(503, lastFailureMessage + "（服务已熔断，1 分钟后自动恢复）");
        }

        try {
            Resource imageResource = new ByteArrayResource(imageBytes);
            // compressImage 输出固定为 JPEG，必须按实际字节声明 MIME
            MediaType mediaType = MediaType.IMAGE_JPEG;
            UserMessage userMessage = UserMessage.builder()
                    .text(question)
                    .media(new Media(mediaType, imageResource))
                    .build();
            ChatOptions options = optionsFactory.visionOptions(modelName, temperature, maxOutputTokens);

            // 关键：必须把 system 消息直接放进 Prompt。若在 chatClient.prompt(Prompt) 之后
            // 再链式调用 .system(...)，会重建 Prompt 并丢失这里的 options（含 multiModel=true），
            // 导致 SDK 走文本端点、DashScope 报 "url error, please check url"。
            Prompt prompt = new Prompt(
                    java.util.List.of(
                            new org.springframework.ai.chat.messages.SystemMessage(systemPrompt), userMessage),
                    options);
            // 硬超时保护：底层框架的重试不受我们控制，这里用异步 + 超时兜底，
            // 保证用户最多等 aiTimeoutSeconds 秒就能拿到结果，而不是干等 40 秒。
            // MDC 是 ThreadLocal，异步线程不会自动继承；显式捕获并在工作线程恢复/清理，
            // 保证识花链路日志同样带 traceId，且任务结束后不残留到池化线程。
            final java.util.Map<String, String> mdcSnapshot = com.jrl.common.TraceContext.capture();
            final boolean isDashScope = routerProperties == null
                    || routerProperties.provider() == com.jrl.config.model.ModelRouterProperties.Provider.DASHSCOPE;
            final boolean useDirect = visionClient != null && isDashScope;
            CompletableFuture<String> future;
            try {
                java.util.function.Supplier<String> task = () -> {
                    com.jrl.common.TraceContext.restore(mdcSnapshot);
                    try {
                        // DashScope 走直连多模态客户端，绕开 SDK 的 options 合并缺陷；
                        // 其他供应商/单测回退到 ChatClient。
                        if (useDirect) {
                            return visionClient.recognize(
                                    modelName, imageBytes, systemPrompt, question, maxOutputTokens, (int)
                                            (aiTimeoutSeconds * 1000));
                        }
                        return chatClient.prompt(prompt).call().content();
                    } finally {
                        com.jrl.common.TraceContext.clear();
                    }
                };
                java.util.concurrent.Executor executor = aiExecutor;
                future = executor != null
                        ? CompletableFuture.supplyAsync(task, executor)
                        : CompletableFuture.supplyAsync(task);
            } catch (RejectedExecutionException ex) {
                throw new AiCallException(503, "识花服务繁忙，请稍后重试");
            }
            String result;
            try {
                result = future.get(aiTimeoutSeconds, TimeUnit.SECONDS);
                if (usageMeter != null) {
                    usageMeter.recordVision(modelName, question, true);
                }
            } catch (TimeoutException e) {
                future.cancel(true);
                if (usageMeter != null) {
                    usageMeter.recordVision(modelName, question, false);
                }
                consecutiveFailures++;
                lastFailureAt = System.currentTimeMillis();
                logger.warn("[识花] 调用超时（连续失败 {} 次）: 已等待 {}ms", consecutiveFailures, System.currentTimeMillis() - start);
                if (consecutiveFailures >= FAILURE_THRESHOLD) {
                    logger.warn("[识花] 已触发熔断：1 分钟内不再调用模型");
                }
                // 若底层其实已返回 401/403 等永久性错误（SDK 内部 hang 才会走到超时），
                // 优先用真实原因提示用户，避免误导航到"检查网络"。
                String permanentRaw = com.jrl.common.AiLastError.recentPermanentWithin(aiTimeoutSeconds * 1000 + 2000);
                if (permanentRaw != null && !permanentRaw.isEmpty()) {
                    String friendly = errorResolver.resolve(new com.jrl.common.AiCallException(500, permanentRaw));
                    int code = errorResolver.resolveCode(new com.jrl.common.AiCallException(500, permanentRaw));
                    lastFailureMessage = friendly;
                    throw new AiCallException(code, friendly);
                }
                lastFailureMessage = "模型响应超时（超过 " + aiTimeoutSeconds + " 秒）";
                throw new AiCallException(504, "模型响应超时（超过 " + aiTimeoutSeconds + " 秒），请稍后重试或检查网络");
            } catch (ExecutionException e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                if (cause instanceof AiCallException) {
                    if (usageMeter != null) {
                        usageMeter.recordVision(modelName, question, false);
                    }
                    consecutiveFailures++;
                    lastFailureMessage = ((AiCallException) cause).getMessage();
                    lastFailureAt = System.currentTimeMillis();
                    throw (AiCallException) cause;
                }
                throw new RuntimeException(cause);
            }

            if (result == null || result.trim().isEmpty()) {
                result = "未能识别出花卉，请换一张清晰的照片试试";
            } else {
                result = result.trim().replaceAll("[。．，、！？\\s]+$", "").replaceAll("^[\"']|[\"']$", "");
                if (result.length() > 200) {
                    result = result.substring(0, 200) + "...";
                }
            }

            // 成功：重置连续失败计数
            consecutiveFailures = 0;
            // 只缓存成功结果；错误结果不缓存，避免故障被放大
            if (!result.startsWith("未能识别")) {
                imageCache.put(cacheKey, result, cacheTtlMinutes * 60 * 1000);
            }
            logger.info("[识花] 成功 模型={} 耗时={}ms 结果={}", modelName, System.currentTimeMillis() - start, result);
            return result;

        } catch (AiCallException e) {
            // 熔断态下抛出的异常不算新失败，避免无限延长熔断时间
            throw e;
        } catch (Exception e) {
            if (usageMeter != null) {
                usageMeter.recordVision(modelName, defaultQuestion, false);
            }
            String friendly = errorResolver.resolve(e);
            int code = errorResolver.resolveCode(e);
            boolean permanent = errorResolver.isPermanent(e);

            // 累加连续失败计数
            consecutiveFailures++;
            lastFailureMessage = friendly;
            lastFailureAt = System.currentTimeMillis();

            if (permanent) {
                logger.error(
                        "[识花] 配置/权限错误（重试无效）: {} | 模型={} | 连续失败={} | 耗时={}ms",
                        friendly,
                        modelName,
                        consecutiveFailures,
                        System.currentTimeMillis() - start);
            } else {
                logger.warn(
                        "[识花] 调用失败: {} | 连续失败={} | 耗时={}ms",
                        friendly,
                        consecutiveFailures,
                        System.currentTimeMillis() - start);
            }
            if (consecutiveFailures >= FAILURE_THRESHOLD) {
                logger.warn("[识花] 已触发熔断：1 分钟内不再调用模型，避免无效重试与日志刷屏");
            }
            throw new AiCallException(code, friendly);
        }
    }

    @Override
    public int getCacheSize() {
        return imageCache.size();
    }

    @Override
    public void clearCache() {
        imageCache.clear();
    }

    @Override
    public boolean isCircuitOpen() {
        return consecutiveFailures >= FAILURE_THRESHOLD
                && lastFailureAt > 0
                && System.currentTimeMillis() - lastFailureAt < CIRCUIT_BREAKER_MS;
    }

    @Override
    public int getConsecutiveFailures() {
        return consecutiveFailures;
    }
}
