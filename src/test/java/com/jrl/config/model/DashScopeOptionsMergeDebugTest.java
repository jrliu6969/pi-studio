package com.jrl.config.model;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import org.junit.jupiter.api.Test;
import org.springframework.ai.model.ModelOptionsUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 锁定 Spring AI Alibaba 的 options 合并行为。
 *
 * <p>识花曾因 SDK 在 merge 时丢失 multiModel 而错误走文本端点（DashScope 报 url error）。
 * 本测试确认：只要 options 是 DashScopeChatOptions 且 multiModel=true，
 * copyToTarget 与 merge(src, default) 都会保留该标志——这也是「识花改用直连客户端」决策的依据：
 * 与其依赖 SDK 内部合并语义，不如直连多模态端点彻底规避。</p>
 */
class DashScopeOptionsMergeDebugTest {

    @Test
    void multiModelSurvivesCopyAndMerge() {
        DashScopeChatOptions request = DashScopeChatOptions.builder()
                .withModel("qwen3-vl-plus").withMultiModel(true).build();
        DashScopeChatOptions defaults = DashScopeChatOptions.builder()
                .withModel("qwen-plus").withMultiModel(false).build();

        DashScopeChatOptions copied = ModelOptionsUtils.copyToTarget(
                request, DashScopeChatOptions.class, DashScopeChatOptions.class);
        assertTrue(copied.getMultiModel(), "copyToTarget 应保留 multiModel=true");

        DashScopeChatOptions merged = ModelOptionsUtils.merge(copied, defaults, DashScopeChatOptions.class);
        assertTrue(merged.getMultiModel(), "merge(请求, 默认) 应以请求值为准，保留 multiModel=true");
        assertEquals("qwen3-vl-plus", merged.getModel());
    }
}
