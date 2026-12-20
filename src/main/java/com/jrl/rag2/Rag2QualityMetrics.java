package com.jrl.rag2;

import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * RAG 质量指标（启发式、零模型调用）：
 * - 引用覆盖率：检索引用中命中期望关键词的比例
 * - 答案相关性：答案与问题的字符二元组重叠率
 * - 忠实度代理：答案词在引用上下文中出现的比例
 *
 * <p>不是语义级评估（那需要调用模型），但可回归比较不同检索配置的质量变化，
 * 全程不消耗模型额度。
 */
@Component
public class Rag2QualityMetrics {

    /** 引用覆盖率：期望关键词是否出现在任一引用文本中。 */
    public double citationCoverage(List<String> referenceTexts, String expectKeyword) {
        if (expectKeyword == null || expectKeyword.isBlank() || referenceTexts.isEmpty()) {
            return 0;
        }
        long hit = referenceTexts.stream()
                .filter(text -> text != null && text.contains(expectKeyword))
                .count();
        return Math.min(1.0, (double) hit / referenceTexts.size());
    }

    /** 答案相关性：答案与问题 bigram 集合的 Jaccard 相似度。 */
    public double answerRelevance(String answer, String question) {
        Set<String> a = bigrams(answer);
        Set<String> q = bigrams(question);
        if (q.isEmpty() || a.isEmpty()) {
            return 0;
        }
        Set<String> intersection = new HashSet<>(a);
        intersection.retainAll(q);
        return (double) intersection.size() / Math.max(1, a.size() + q.size() - intersection.size());
    }

    /** 忠实度代理：答案 bigram 在引用上下文中出现的比例。 */
    public double faithfulnessProxy(String answer, List<String> referenceTexts) {
        Set<String> a = bigrams(answer);
        if (a.isEmpty() || referenceTexts.isEmpty()) {
            return 0;
        }
        String context = String.join(" ", referenceTexts);
        long supported = a.stream().filter(context::contains).count();
        return (double) supported / a.size();
    }

    /** 汇总一次评测的三项指标。 */
    public Map<String, Double> evaluate(String question, String answer,
                                        List<String> referenceTexts, String expectKeyword) {
        return Map.of(
                "citationCoverage", citationCoverage(referenceTexts, expectKeyword),
                "answerRelevance", answerRelevance(answer, question),
                "faithfulnessProxy", faithfulnessProxy(answer, referenceTexts));
    }

    private static Set<String> bigrams(String text) {
        Set<String> out = new HashSet<>();
        if (text == null || text.isBlank()) {
            return out;
        }
        String normalized = text.toLowerCase().replaceAll("[^\\p{L}\\p{N}]", "");
        for (int i = 0; i + 1 < normalized.length(); i++) {
            out.add(normalized.substring(i, i + 2));
        }
        if (normalized.length() == 1) {
            out.add(normalized);
        }
        return out;
    }
}
