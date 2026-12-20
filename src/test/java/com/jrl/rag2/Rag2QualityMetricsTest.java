package com.jrl.rag2;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class Rag2QualityMetricsTest {

    private final Rag2QualityMetrics metrics = new Rag2QualityMetrics();

    @Test
    @DisplayName("引用覆盖率：命中为1，未命中为0")
    void citationCoverage() {
        assertEquals(0.5, metrics.citationCoverage(List.of("月季养护方法", "其他"), "月季"));
        assertEquals(0.0, metrics.citationCoverage(List.of("无关内容"), "月季"));
    }

    @Test
    @DisplayName("答案相关性：相同或相关文本高于无关文本")
    void answerRelevance() {
        double relevant = metrics.answerRelevance("月季的养护方法", "月季怎么养护");
        double irrelevant = metrics.answerRelevance("报销流程说明", "月季怎么养护");
        assertTrue(relevant > irrelevant, "相关答案得分应更高");
        assertTrue(relevant >= 0 && relevant <= 1);
    }

    @Test
    @DisplayName("忠实度代理：答案词全在引用中为1，全不在为0")
    void faithfulness() {
        assertEquals(1.0, metrics.faithfulnessProxy("月季养护", List.of("月季养护方法")));
        assertEquals(0.0, metrics.faithfulnessProxy("月季养护", List.of("完全无关的文本")));
    }

    @Test
    @DisplayName("evaluate 一次返回三项指标")
    void evaluate() {
        Map<String, Double> result = metrics.evaluate(
                "月季怎么养护", "月季需要充足光照", List.of("月季需要充足光照和通风"), "月季");
        assertEquals(3, result.size());
        assertTrue(result.containsKey("citationCoverage"));
        assertTrue(result.containsKey("answerRelevance"));
        assertTrue(result.containsKey("faithfulnessProxy"));
    }
}
