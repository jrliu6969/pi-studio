package com.jrl.service.impl;

import com.jrl.common.AnswerResponse;
import com.jrl.common.FlowerRagResponse;
import com.jrl.common.MultimodalResponse;
import com.jrl.common.TraceContext;
import com.jrl.common.VisionScene;
import com.jrl.service.AdvancedRagService;
import com.jrl.service.FlowerService;
import com.jrl.service.MultimodalService;
import com.jrl.service.VisionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 多模态编排层：把已验证的识花、RAG、视觉能力串起来，不重复实现模型调用。
 */
@Service
public class MultimodalServiceImpl implements MultimodalService {

    private static final Logger logger = LoggerFactory.getLogger(MultimodalServiceImpl.class);

    private final FlowerService flowerService;
    private final AdvancedRagService advancedRagService;
    private final VisionService visionService;

    @Value("${app.multimodal.know-more-template:%s这种植物如何养护？是否有毒？请结合知识库回答。}")
    private String knowMoreTemplate;

    @Value("${flower.model:qwen3-vl-plus}")
    private String visionModel;

    public MultimodalServiceImpl(FlowerService flowerService,
                                 AdvancedRagService advancedRagService,
                                 VisionService visionService) {
        this.flowerService = flowerService;
        this.advancedRagService = advancedRagService;
        this.visionService = visionService;
    }

    @Override
    public FlowerRagResponse flowerRag(MultipartFile file, String organId, String extraQuestion) throws IOException {
        long t0 = System.currentTimeMillis();
        FlowerRagResponse out = new FlowerRagResponse();
        out.setTraceId(TraceContext.current());

        // 阶段①：识花。复用现有服务（压缩/缓存/熔断/超时一应具备）。
        long r0 = System.currentTimeMillis();
        String flowerName = flowerService.recognizeFlowerByMultipartFile(
                file, "这朵花是什么品种？只回复花的中文名称，不确定回复未知。");
        out.setRecognizeMs(System.currentTimeMillis() - r0);
        if (flowerName == null || flowerName.isBlank() || isRecognitionFailure(flowerName)) {
            out.setFlowerName(flowerName == null ? "" : flowerName);
            out.setCombinedAnswer("识花未成功：" + (flowerName == null ? "无结果" : flowerName));
            out.setKnowledgeHit(false);
            out.setReferences(List.of());
            out.setTotalMs(System.currentTimeMillis() - t0);
            return out;
        }
        out.setFlowerName(flowerName.trim());

        // 阶段②：拿花名去知识库查养护/毒性，问题可由前端补充。
        String extra = (extraQuestion == null || extraQuestion.isBlank()) ? "" : extraQuestion.trim();
        String ragQuestion = String.format(knowMoreTemplate, flowerName.trim());
        if (!extra.isEmpty()) {
            ragQuestion = ragQuestion + " " + extra;
        }
        long g0 = System.currentTimeMillis();
        AnswerResponse rag = advancedRagService.askWithOrgan(ragQuestion, organId, List.of());
        out.setRagMs(System.currentTimeMillis() - g0);

        String ragAnswer = rag != null && rag.getAnswer() != null
                ? rag.getAnswer() : "根据已知信息无法回答";
        boolean hit = !"根据已知信息无法回答".equals(ragAnswer)
                && !"未能识别".equals(ragAnswer);
        out.setKnowledgeHit(hit);
        out.setKnowMoreAnswer(ragAnswer);
        out.setReferences(rag != null && rag.getReferences() != null ? rag.getReferences() : List.of());

        // 阶段③：组合成一段可直接展示的答案。
        StringBuilder combined = new StringBuilder();
        combined.append("🌸 识别结果：").append(flowerName.trim()).append("\n\n");
        if (hit) {
            combined.append("📚 知识库补充：\n").append(ragAnswer);
        } else {
            combined.append("📚 知识库暂无该植物的养护资料，以下是基于识别结果的提示：\n")
                    .append("已识别为「").append(flowerName.trim())
                    .append("」，建议补充相关资料到知识库后再查询养护与毒性信息。");
        }
        out.setCombinedAnswer(combined.toString());
        out.setTotalMs(System.currentTimeMillis() - t0);
        logger.info("[多模态] 识花联动完成 花名={} 知识命中={} 识花={}ms RAG={}ms traceId={}",
                flowerName, hit, out.getRecognizeMs(), out.getRagMs(), out.getTraceId());
        return out;
    }

    @Override
    public MultimodalResponse imageChat(MultipartFile file, String scene, String question) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择图片文件");
        }
        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new IllegalArgumentException("只支持图片格式文件（JPG / PNG / WEBP）");
        }
        VisionScene s = VisionScene.parse(scene);
        String q = (question == null || question.isBlank()) ? s.getDefaultQuestion() : question.trim();
        long start = System.currentTimeMillis();

        String answer = visionService.describe(file.getBytes(), s.getSystemPrompt(), q);
        MultimodalResponse out = baseResponse(s, List.of(file), q, start);
        out.setAnswer(answer);
        return out;
    }

    @Override
    public MultimodalResponse diagnose(List<MultipartFile> files, String scene, String question) throws IOException {
        if (files == null || files.isEmpty()) {
            throw new IllegalArgumentException("请至少上传一张图片");
        }
        if (files.size() > 6) {
            throw new IllegalArgumentException("单次最多对比 6 张图片");
        }
        List<byte[]> images = new ArrayList<>();
        for (MultipartFile f : files) {
            if (f == null || f.isEmpty()) {
                continue;
            }
            String ct = f.getContentType();
            if (ct == null || !ct.startsWith("image/")) {
                throw new IllegalArgumentException("只支持图片格式文件：" + f.getOriginalFilename());
            }
            images.add(f.getBytes());
        }
        if (images.isEmpty()) {
            throw new IllegalArgumentException("没有可识别的图片");
        }
        VisionScene s = VisionScene.parse(scene);
        String q = (question == null || question.isBlank()) ? s.getDefaultQuestion() : question.trim();
        long start = System.currentTimeMillis();

        String answer = images.size() == 1
                ? visionService.describe(images.get(0), s.getSystemPrompt(), q)
                : visionService.describeMultiple(images, s.getSystemPrompt(), q);
        MultimodalResponse out = baseResponse(s, files, q, start);
        out.setAnswer(answer);
        // 多图诊断附带成本提示，前端可展示
        if (images.size() > 1) {
            out.setAnswer("（本次提交 " + images.size() + " 张图片，视觉调用成本随图片数增加）\n\n" + answer);
        }
        return out;
    }

    @Override
    public List<Map<String, String>> scenes() {
        List<Map<String, String>> list = new ArrayList<>();
        for (VisionScene s : VisionScene.values()) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("key", s.name());
            m.put("label", s.getLabel());
            m.put("systemPrompt", s.getSystemPrompt());
            m.put("defaultQuestion", s.getDefaultQuestion());
            list.add(m);
        }
        return list;
    }

    private MultimodalResponse baseResponse(VisionScene s, List<?> images, String question, long start) {
        MultimodalResponse out = new MultimodalResponse();
        out.setScene(s.name());
        out.setSceneLabel(s.getLabel());
        out.setSystemPrompt(s.getSystemPrompt());
        out.setImageCount(images == null ? 0 : images.size());
        out.setModel(visionModel);
        out.setTraceId(TraceContext.current());
        out.setElapsedMs(System.currentTimeMillis() - start);
        out.setReferences(List.of());
        List<Map<String, Object>> stages = new ArrayList<>();
        Map<String, Object> stage = new LinkedHashMap<>();
        stage.put("stage", "视觉模型推理");
        stage.put("ms", out.getElapsedMs());
        stage.put("question", question);
        stages.add(stage);
        out.setStages(stages);
        return out;
    }

    /** 识花失败文本判定，与 FlowerController 保持同一套前缀。 */
    private boolean isRecognitionFailure(String text) {
        if (text == null) {
            return true;
        }
        String[] prefixes = {"未能识别", "请选择", "只支持", "无法", "图片", "没有识别出", "未知"};
        for (String p : prefixes) {
            if (text.startsWith(p)) {
                return true;
            }
        }
        return false;
    }
}
