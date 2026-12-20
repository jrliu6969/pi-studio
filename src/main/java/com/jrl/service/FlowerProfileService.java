package com.jrl.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.common.AiCallException;
import com.jrl.common.FlowerProfile;
import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.observability.AiUsageMeter;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 花卉百科结构化输出：让模型按固定 JSON 字段回答，解析为 {@link FlowerProfile}。
 *
 * <p>用强提示词 + Jackson 解析，不依赖 responseFormat（各供应商支持不一），
 * 解析失败降级为 name + 原文摘要，绝不把模型输出异常抛给前端。
 */
@Service
public class FlowerProfileService {

    private static final Logger logger = LoggerFactory.getLogger(FlowerProfileService.class);

    private static final String PROMPT_TEMPLATE = """
            你是植物百科编辑。请为「%s」生成一张结构化百科卡片。
            只输出一个 JSON 对象，不要 markdown 代码块、不要解释文字，字段如下：
            {
              "name": "中文名",
              "latinName": "拉丁学名，不确定填空字符串",
              "family": "科属，不确定填空字符串",
              "toxicity": "有毒/无毒/轻微毒性，附简短说明",
              "difficulty": "容易/中等/较难",
              "bloomSeason": "花期季节",
              "careTips": ["养护建议1", "养护建议2", "养护建议3"],
              "summary": "60字以内简介"
            }
            """;

    private final ChatClient chatClient;
    private final ModelOptionsFactory optionsFactory;
    private final ObjectMapper mapper;

    @Autowired(required = false)
    private AiUsageMeter usageMeter;

    public FlowerProfileService(ChatClient.Builder builder, ModelOptionsFactory optionsFactory, ObjectMapper mapper) {
        this.chatClient = builder.build();
        this.optionsFactory = optionsFactory;
        this.mapper = mapper;
    }

    public FlowerProfile profile(String flowerName) {
        if (flowerName == null || flowerName.isBlank()) {
            throw new IllegalArgumentException("花名不能为空");
        }
        String safeName = flowerName.replaceAll("[\"\\\\]", "");
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }
        try {
            var options = optionsFactory.chatOptions(null, 0.2);
            Prompt prompt = new Prompt(String.format(PROMPT_TEMPLATE, safeName), options);
            String output = chatClient.prompt(prompt).call().content();
            if (usageMeter != null) {
                usageMeter.recordChat(
                        options.getModel() == null ? "flower-profile" : options.getModel(), safeName, true);
            }
            FlowerProfile parsed = parse(output);
            if (parsed != null) {
                return parsed;
            }
            logger.warn("[百科卡片] JSON 解析失败，降级为文本摘要：{}", safeName);
            return new FlowerProfile(
                    safeName,
                    "",
                    "",
                    "未知",
                    "未知",
                    "",
                    List.of(),
                    output == null ? "暂无百科信息" : output.substring(0, Math.min(120, output.length())));
        } catch (Exception e) {
            if (usageMeter != null) {
                usageMeter.recordChat("flower-profile", safeName, false);
            }
            logger.warn("[百科卡片] 生成失败: {}", e.getMessage());
            throw new AiCallException(502, "百科卡片生成失败：" + e.getMessage());
        }
    }

    /** 解析模型输出：容忍 ```json 代码块与前后空白。包可见便于单测。 */
    FlowerProfile parse(String output) {
        if (output == null || output.isBlank()) {
            return null;
        }
        String json = output.trim();
        if (json.startsWith("```")) {
            int first = json.indexOf('\n');
            int last = json.lastIndexOf("```");
            if (first > 0 && last > first) {
                json = json.substring(first + 1, last).trim();
            }
        }
        try {
            return mapper.readValue(json, FlowerProfile.class);
        } catch (Exception e) {
            return null;
        }
    }
}
