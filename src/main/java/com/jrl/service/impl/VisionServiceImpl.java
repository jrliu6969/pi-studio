package com.jrl.service.impl;

import com.jrl.common.AiCallException;
import com.jrl.common.TraceContext;
import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.service.VisionService;
import com.jrl.util.AiErrorResolver;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

/**
 * 通用视觉服务实现：自定义 systemPrompt 的图片问答、多图对比、OCR。
 *
 * <p>沿用 FlowerServiceImpl 已验证的稳健模式：图片压缩降本、硬超时兜底、异步线程
 * 传递 traceId、错误人话化、可选额度埋点。为了不破坏已有构造注入测试，额外依赖
 * 一律用可选字段注入。</p>
 */
@Service
public class VisionServiceImpl implements VisionService {

    private static final Logger logger = LoggerFactory.getLogger(VisionServiceImpl.class);

    private static final long MAX_PIXELS = 40_000_000L;
    private static final String OUTPUT_FORMAT = "jpg";

    @Value("${flower.model:qwen3-vl-plus}")
    private String modelName;

    @Value("${app.vision.temperature:0.1}")
    private double temperature;

    @Value("${app.vision.max-output-tokens:800}")
    private int maxOutputTokens;

    @Value("${app.vision.ai-timeout-seconds:15}")
    private long timeoutSeconds;

    @Value("${flower.image.max-width:512}")
    private int maxWidth;

    @Value("${flower.image.max-height:512}")
    private int maxHeight;

    @Value("${flower.image.jpeg-quality:0.7}")
    private float jpegQuality;

    @Value("${app.vision.ocr-prompt:你是一个OCR文字识别助手。请准确识别图片中的所有文字，保持原有排版与段落结构，只输出识别出的文字，不要添加任何解释。}")
    private String ocrPrompt;

    @Value("${app.vision.ocr-question:请识别并输出图片中的所有文字。}")
    private String ocrQuestion;

    @Value("${app.vision.pdf-render-dpi:130}")
    private float pdfRenderDpi;

    private final ChatClient chatClient;
    private final ModelOptionsFactory optionsFactory;
    private final AiErrorResolver errorResolver;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.observability.AiUsageMeter usageMeter;

    /** 同 FlowerServiceImpl：DashScope 用直连客户端绕开 SDK options 合并缺陷。 */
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

    public VisionServiceImpl(
            ChatClient.Builder chatClientBuilder, ModelOptionsFactory optionsFactory, AiErrorResolver errorResolver) {
        this.chatClient = chatClientBuilder.build();
        this.optionsFactory = optionsFactory;
        this.errorResolver = errorResolver;
    }

    @Override
    public String describe(byte[] imageBytes, String systemPrompt, String question) {
        return callVision(List.of(imageBytes), systemPrompt, question, "单图问答");
    }

    @Override
    public String describeMultiple(List<byte[]> images, String systemPrompt, String question) {
        return callVision(images, systemPrompt, question, "多图问答");
    }

    @Override
    public String ocr(byte[] imageBytes) {
        return callVision(List.of(imageBytes), ocrPrompt, ocrQuestion, "OCR");
    }

    @Override
    public String ocrPdf(byte[] pdfBytes, int maxPages) throws IOException {
        long start = System.currentTimeMillis();
        int pages = 0;
        StringBuilder sb = new StringBuilder();
        // try-with-resources 保证 PDDocument 关闭；扫描件通常每页一张图，逐页识别后拼接。
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            int total = doc.getNumberOfPages();
            PDFRenderer renderer = new PDFRenderer(doc);
            int limit = Math.min(total, maxPages);
            for (int i = 0; i < limit; i++) {
                BufferedImage pageImage = renderer.renderImageWithDPI(i, pdfRenderDpi);
                byte[] jpeg = compressImage(pageImage);
                String text = callVision(List.of(jpeg), ocrPrompt, ocrQuestion, "PDF-OCR");
                if (text != null && !text.isBlank()) {
                    if (sb.length() > 0) {
                        sb.append("\n\n");
                    }
                    sb.append("【第 ").append(i + 1).append(" 页】\n").append(text);
                }
                pages++;
            }
            if (total > limit) {
                sb.append("\n\n（文档共 ")
                        .append(total)
                        .append(" 页，已识别前 ")
                        .append(limit)
                        .append(" 页）");
            }
        }
        logger.info("[视觉] PDF OCR 完成 页数={}/{} 耗时={}ms", pages, pages, System.currentTimeMillis() - start);
        return sb.toString().trim();
    }

    /** 核心：把 N 张图片 + systemPrompt + 问题送视觉模型，带硬超时与错误归一化。 */
    private String callVision(List<byte[]> rawImages, String systemPrompt, String question, String scene) {
        if (rawImages == null || rawImages.isEmpty()) {
            throw new AiCallException(400, "请至少提供一张图片");
        }
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }
        long start = System.currentTimeMillis();
        try {
            List<byte[]> jpegBytesList = new ArrayList<>();
            for (byte[] raw : rawImages) {
                byte[] jpeg = compressImage(ImageIO.read(new java.io.ByteArrayInputStream(raw)));
                jpegBytesList.add(jpeg);
            }
            final String effectiveQuestion = question == null || question.isBlank() ? "请描述图片内容" : question;
            List<Media> medias = new ArrayList<>();
            for (byte[] jpeg : jpegBytesList) {
                medias.add(new Media(MediaType.IMAGE_JPEG, new ByteArrayResource(jpeg)));
            }
            UserMessage userMessage =
                    UserMessage.builder().text(effectiveQuestion).media(medias).build();
            ChatOptions options = optionsFactory.visionOptions(modelName, temperature, maxOutputTokens);
            Prompt prompt = new Prompt(
                    java.util.List.of(
                            new org.springframework.ai.chat.messages.SystemMessage(systemPrompt), userMessage),
                    options);

            final Map<String, String> mdcSnapshot = TraceContext.capture();
            final boolean isDashScope = routerProperties == null
                    || routerProperties.provider() == com.jrl.config.model.ModelRouterProperties.Provider.DASHSCOPE;
            final boolean useDirect = visionClient != null && isDashScope;
            CompletableFuture<String> future;
            try {
                java.util.concurrent.Executor executor = aiExecutor;
                java.util.function.Supplier<String> task = () -> {
                    TraceContext.restore(mdcSnapshot);
                    try {
                        if (useDirect) {
                            return visionClient.recognizeMulti(
                                    modelName, jpegBytesList, systemPrompt, effectiveQuestion, maxOutputTokens, (int)
                                            (timeoutSeconds * 1000));
                        }
                        return chatClient.prompt(prompt).call().content();
                    } finally {
                        TraceContext.clear();
                    }
                };
                future = executor != null
                        ? CompletableFuture.supplyAsync(task, executor)
                        : CompletableFuture.supplyAsync(task);
            } catch (RejectedExecutionException ex) {
                throw new AiCallException(503, "视觉服务繁忙，请稍后重试");
            }

            String result;
            try {
                result = future.get(timeoutSeconds, TimeUnit.SECONDS);
                if (usageMeter != null) {
                    usageMeter.recordVision(modelName, question, true);
                }
            } catch (TimeoutException e) {
                future.cancel(true);
                if (usageMeter != null) {
                    usageMeter.recordVision(modelName, question, false);
                }
                logger.warn("[视觉][{}] 调用超时 等待={}ms", scene, System.currentTimeMillis() - start);
                throw new AiCallException(504, "视觉模型响应超时（超过 " + timeoutSeconds + " 秒），请稍后重试");
            } catch (ExecutionException e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                if (cause instanceof AiCallException) {
                    if (usageMeter != null) {
                        usageMeter.recordVision(modelName, question, false);
                    }
                    throw (AiCallException) cause;
                }
                throw new RuntimeException(cause);
            }

            if (result == null || result.isBlank()) {
                return "未能从图片中识别到有效内容";
            }
            logger.info("[视觉][{}] 成功 模型={} 耗时={}ms", scene, modelName, System.currentTimeMillis() - start);
            return result.trim();
        } catch (AiCallException e) {
            throw e;
        } catch (IOException e) {
            throw new AiCallException(400, "图片解析失败：" + e.getMessage());
        } catch (Exception e) {
            if (usageMeter != null) {
                usageMeter.recordVision(modelName, question, false);
            }
            logger.warn("[视觉][{}] 调用失败: {} | 耗时={}ms", scene, e.getMessage(), System.currentTimeMillis() - start);
            throw new AiCallException(errorResolver.resolveCode(e), errorResolver.resolve(e));
        }
    }

    /** 缩放 + JPEG 编码，控制图片体积与 token 消耗。 */
    private byte[] compressImage(BufferedImage original) throws IOException {
        if (original == null) {
            throw new IOException("图片内容为空或格式不受支持");
        }
        long pixels = (long) original.getWidth() * original.getHeight();
        if (pixels > MAX_PIXELS) {
            throw new IOException("图片分辨率过高（" + original.getWidth() + "x" + original.getHeight() + "），请压缩后重试");
        }
        int width = original.getWidth();
        int height = original.getHeight();
        float ratio = Math.min((float) maxWidth / width, (float) maxHeight / height);
        if (ratio < 1.0f) {
            width = Math.max(1, Math.round(width * ratio));
            height = Math.max(1, Math.round(height * ratio));
        }
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scaled.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(original, 0, 0, width, height, null);
        g.dispose();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        javax.imageio.ImageWriter writer =
                ImageIO.getImageWritersByFormatName(OUTPUT_FORMAT).next();
        if (writer == null) {
            throw new IOException("服务端不支持 JPEG 编码");
        }
        try (javax.imageio.stream.ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
            writer.setOutput(ios);
            javax.imageio.IIOImage image = new javax.imageio.IIOImage(scaled, null, null);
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
}
