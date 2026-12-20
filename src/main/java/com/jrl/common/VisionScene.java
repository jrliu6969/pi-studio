package com.jrl.common;

/**
 * 多模态视觉场景模板：不同场景配不同的 systemPrompt 与默认问题。
 * 前端可切换场景，后端按模板调用视觉模型。
 */
public enum VisionScene {

    FLOWER("识花", "你是花卉识别专家。准确识别图片中的花卉品种，给出中文名、科属与辨识要点。无法识别时回答'未知花卉'。",
            "这是什么花？请给出品种、科属和辨识要点。"),
    DISEASE("叶片病害", "你是植物病理专家。观察叶片/植株图片，判断可能的病害或缺素症状，给出成因、判断依据和防治建议。不确定时明确说明。",
            "这片叶子可能有什么问题？请给出判断依据和防治建议。"),
    GENERAL("通用图片问答", "你是图像理解助手。仔细观察图片，准确回答用户的问题；描述要具体、客观，不确定时明确说明。",
            "请详细描述这张图片的内容。");

    private final String label;
    private final String systemPrompt;
    private final String defaultQuestion;

    VisionScene(String label, String systemPrompt, String defaultQuestion) {
        this.label = label;
        this.systemPrompt = systemPrompt;
        this.defaultQuestion = defaultQuestion;
    }

    public String getLabel() {
        return label;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public String getDefaultQuestion() {
        return defaultQuestion;
    }

    /** 宽松解析：大小写不敏感，支持 flower/disease/general 或中文标签；非法值回退 GENERAL。 */
    public static VisionScene parse(String value) {
        if (value == null || value.isBlank()) {
            return GENERAL;
        }
        String v = value.trim();
        for (VisionScene scene : values()) {
            if (scene.name().equalsIgnoreCase(v) || scene.label.equals(v)) {
                return scene;
            }
        }
        return GENERAL;
    }
}
