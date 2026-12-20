package com.jrl.service;

import java.io.IOException;
import java.util.List;

/**
 * 通用视觉能力：识花之外的图片理解、多图对比、OCR。
 *
 * <p>与 FlowerService 的差异：识花有自己专属的缓存/熔断/花卉提示词；本服务提供
 * 可自定义 systemPrompt 的通用图片问答，供多模态与扫描件 OCR 复用，避免改动
 * 已有 119 项测试覆盖的 FlowerServiceImpl。</p>
 */
public interface VisionService {

    /** 单图问答：systemPrompt + 用户问题 + 一张图片。 */
    String describe(byte[] imageBytes, String systemPrompt, String question);

    /** 多图问答：多张图片一起送入视觉模型（用于对比/病害诊断）。 */
    String describeMultiple(List<byte[]> images, String systemPrompt, String question);

    /** 图片 OCR：返回图片中的文字，保持排版。 */
    String ocr(byte[] imageBytes);

    /** 扫描件 PDF OCR：逐页渲染为图片后识别文字，最多识别 maxPages 页。 */
    String ocrPdf(byte[] pdfBytes, int maxPages) throws IOException;
}
