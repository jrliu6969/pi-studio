package com.jrl.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.common.AnswerResponse;
import com.jrl.common.Rag2Response;
import com.jrl.rag2.Rag2QualityMetrics;
import com.jrl.service.AdvancedRagService;
import com.jrl.service.Rag2Service;
import com.jrl.store.KeyValueStore;
import com.jrl.util.CategoryUtil;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/**
 * 轻量质量评测：用内置或自定义题目跑真实检索+问答链路，输出
 * 检索命中率、答案相关性、忠实度代理指标与平均耗时，并从用户反馈中沉淀优化方向。
 * 注意：每题会真实调用模型（消耗额度），默认只跑 3 题。
 */
@Service
public class EvalService {

    private static final Logger logger = LoggerFactory.getLogger(EvalService.class);
    private static final String NS_REPORT = "eval-report";
    private static final String KEY_LATEST = "latest";
    private static final int MAX_CASES = 20;

    private final Rag2Service rag2Service;
    private final AdvancedRagService advancedRagService;
    private final Rag2QualityMetrics metrics;
    private final KeyValueStore store;
    private final ObjectMapper mapper;

    private volatile EvalReport latest;

    public EvalService(
            Rag2Service rag2Service,
            AdvancedRagService advancedRagService,
            Rag2QualityMetrics metrics,
            KeyValueStore store,
            ObjectMapper mapper) {
        this.rag2Service = rag2Service;
        this.advancedRagService = advancedRagService;
        this.metrics = metrics;
        this.store = store;
        this.mapper = mapper;
    }

    public EvalReport run(EvalRequest request) {
        EvalRequest req = request == null ? new EvalRequest() : request;
        String mode = "advanced".equalsIgnoreCase(req.getMode()) ? "advanced" : "rag2";
        List<String> categories = CategoryUtil.normalizeList(req.getCategories());
        List<EvalCase> allCases =
                (req.getCases() != null && !req.getCases().isEmpty()) ? req.getCases() : loadDefaultCases();
        int limit = req.getLimit() == null || req.getLimit() <= 0 ? 3 : Math.min(req.getLimit(), MAX_CASES);
        List<EvalCase> cases = new ArrayList<>();
        for (EvalCase c : allCases) {
            if (c != null && c.getQuestion() != null && !c.getQuestion().isBlank() && cases.size() < limit) {
                cases.add(c);
            }
        }
        if (cases.isEmpty()) {
            throw new IllegalArgumentException("没有可评测的题目");
        }

        List<EvalCaseResult> results = new ArrayList<>();
        int succeeded = 0;
        int keywordCases = 0;
        int keywordHits = 0;
        double sumRelevance = 0;
        double sumFaithfulness = 0;
        long sumLatency = 0;

        for (int i = 0; i < cases.size(); i++) {
            EvalCase c = cases.get(i);
            EvalCaseResult r = new EvalCaseResult();
            r.setId(c.getId() == null || c.getId().isBlank() ? "q" + (i + 1) : c.getId());
            r.setQuestion(c.getQuestion().trim());
            r.setExpectKeyword(c.getExpectKeyword());
            long start = System.currentTimeMillis();
            try {
                String answer;
                List<Map<String, Object>> refs;
                if ("advanced".equals(mode)) {
                    AnswerResponse resp =
                            advancedRagService.askWithOrgan(c.getQuestion(), req.getOrganId(), List.of(), categories);
                    answer = resp.getAnswer();
                    refs = resp.getReferences() == null ? List.of() : resp.getReferences();
                } else {
                    Rag2Response resp = rag2Service.ask(c.getQuestion(), req.getOrganId(), List.of(), categories);
                    answer = resp.getAnswer();
                    refs = resp.getReferences() == null ? List.of() : resp.getReferences();
                }
                r.setLatencyMs(System.currentTimeMillis() - start);
                answer = answer == null ? "" : answer;
                r.setAnswer(clip(answer, 500));
                r.setReferenceCount(refs.size());

                List<String> referenceTexts = new ArrayList<>();
                for (Map<String, Object> ref : refs) {
                    if (ref == null) {
                        continue;
                    }
                    Object content = ref.get("content") != null ? ref.get("content") : ref.get("text");
                    if (content != null) {
                        referenceTexts.add(String.valueOf(content));
                    }
                }
                String keyword = c.getExpectKeyword();
                if (keyword != null && !keyword.isBlank()) {
                    keywordCases++;
                    boolean hit = referenceTexts.stream().anyMatch(t -> t.contains(keyword));
                    if (hit) {
                        keywordHits++;
                    }
                    r.setRetrievalHit(hit);
                    r.setCitationCoverage(round(metrics.citationCoverage(referenceTexts, keyword)));
                }
                double relevance = metrics.answerRelevance(answer, c.getQuestion());
                double faithfulness = metrics.faithfulnessProxy(answer, referenceTexts);
                r.setAnswerRelevance(round(relevance));
                r.setFaithfulnessProxy(round(faithfulness));
                sumRelevance += relevance;
                sumFaithfulness += faithfulness;
                sumLatency += r.getLatencyMs();
                succeeded++;
            } catch (Exception e) {
                r.setLatencyMs(System.currentTimeMillis() - start);
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                r.setError(msg.length() > 200 ? msg.substring(0, 200) : msg);
                logger.warn("[评测] 题目 {} 执行失败: {}", r.getId(), r.getError());
            }
            results.add(r);
        }

        EvalReport report = new EvalReport();
        report.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        report.setCreatedAt(System.currentTimeMillis());
        report.setMode(mode);
        report.setOrganId(req.getOrganId());
        report.setCategories(categories);
        report.setTotal(cases.size());
        report.setSucceeded(succeeded);
        report.setRetrievalHitRate(keywordCases == 0 ? 0 : round((double) keywordHits / keywordCases));
        report.setAvgAnswerRelevance(succeeded == 0 ? 0 : round(sumRelevance / succeeded));
        report.setAvgFaithfulness(succeeded == 0 ? 0 : round(sumFaithfulness / succeeded));
        report.setAvgLatencyMs(succeeded == 0 ? 0 : sumLatency / succeeded);
        report.setCases(results);
        this.latest = report;
        persist(report);
        logger.info(
                "[评测] 完成 模式={} 总数={} 成功={} 命中率={} 平均耗时={}ms",
                mode,
                report.getTotal(),
                succeeded,
                report.getRetrievalHitRate(),
                report.getAvgLatencyMs());
        return report;
    }

    public EvalReport latest() {
        if (latest != null) {
            return latest;
        }
        return store.get(NS_REPORT, KEY_LATEST)
                .map(raw -> {
                    try {
                        EvalReport r = mapper.readValue(raw, EvalReport.class);
                        latest = r;
                        return r;
                    } catch (Exception e) {
                        return null;
                    }
                })
                .orElse(null);
    }

    private void persist(EvalReport report) {
        try {
            store.put(NS_REPORT, KEY_LATEST, mapper.writeValueAsString(report));
        } catch (Exception e) {
            logger.warn("[评测] 保存报告失败: {}", e.getMessage());
        }
    }

    /** 读取 classpath:eval/qa-eval-set.json 内置评测集。 */
    List<EvalCase> loadDefaultCases() {
        try (InputStream in = new ClassPathResource("eval/qa-eval-set.json").getInputStream()) {
            JsonNode root = mapper.readTree(in);
            JsonNode arr = root.path("cases");
            List<EvalCase> out = new ArrayList<>();
            if (arr.isArray()) {
                for (JsonNode n : arr) {
                    out.add(new EvalCase(
                            n.path("id").asText(""),
                            n.path("question").asText(""),
                            n.path("expectKeyword").asText(null)));
                }
            }
            return out;
        } catch (Exception e) {
            logger.warn("[评测] 读取内置评测集失败: {}", e.getMessage());
            return List.of();
        }
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
