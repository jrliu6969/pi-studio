package com.jrl.config.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.ChatOptions;

/**
 * 锁定 DashScopeChatOptions 在 Spring AI 2.x 下的不可变/合并行为。
 *
 * <p>识花曾因选项在合并时丢失 multiModel 而错误走文本端点（DashScope 报 url error）。
 * Spring AI 2.x 起 Options 不可变，ChatClient 要求传入 Builder（本项目调用处为
 * {@code chatOptions(...).mutate()}）。本测试确认：multiModel=true 在经过 mutate() 往返
 * 以及"请求选项合并到默认选项"之后仍然保留。</p>
 */
class DashScopeOptionsMergeDebugTest {

    @Test
    void multiModelSurvivesMutateAndMerge() {
        DashScopeChatOptions request = DashScopeChatOptions.builder()
                .model("qwen3-vl-plus")
                .multiModel(true)
                .build();

        // 1) mutate() 往返：ChatClient.options(options.mutate()) 依赖这条路径
        ChatOptions mutated = request.mutate().build();
        assertTrue(((DashScopeChatOptions) mutated).getMultiModel(), "mutate() 应保留 multiModel=true");
        assertEquals("qwen3-vl-plus", mutated.getModel());

        // 2) 合并：请求选项（multiModel=true）叠加到默认选项（multiModel=false）之上，以请求为准
        DashScopeChatOptions merged = (DashScopeChatOptions) DashScopeChatOptions.builder()
                .multiModel(false)
                .combineWith(request.mutate())
                .build();
        assertTrue(merged.getMultiModel(), "合并后应保留请求的 multiModel=true");
        assertEquals("qwen3-vl-plus", merged.getModel());
    }
}
