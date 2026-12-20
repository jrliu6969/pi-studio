package com.jrl.observability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.common.AiCallException;
import com.jrl.store.PersistentState;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 应用侧调用统计与预算提醒。
 *
 * <p>重要边界：本组件只统计"本应用发出去的调用"，无法读取百炼账户的真实余额或真实用量。
 * token 数为基于输入字符的启发式估算，仅供趋势参考。要实现"免费额度用到 70% 提醒"，
 * 需用户配置每日预算（次数），达到阈值即告警。</p>
 */
@Component
public class AiUsageMeter {

    private static final Logger logger = LoggerFactory.getLogger(AiUsageMeter.class);

    public enum CallType {
        VISION,
        CHAT,
        EMBEDDING,
        RERANK
    }

    /** 今日快照，供前端展示与 API 返回。 */
    public static class UsageSnapshot {
        public final String date;
        public final int totalRequests;
        public final long estimatedTokens;
        public final int failures;
        public final Map<String, Integer> byType;
        public final int budgetRequests;
        public final int budgetTokens;
        public final int usagePercent;
        public final boolean warning;
        public final boolean exceeded;
        public final boolean enforceBudget;
        public final String source = "application-side-estimate";
        public final String note = "应用侧估算：无法读取百炼账户真实余额，token 为启发式估算值";

        public UsageSnapshot(
                String date,
                int totalRequests,
                long estimatedTokens,
                int failures,
                Map<String, Integer> byType,
                int budgetRequests,
                int budgetTokens,
                int usagePercent,
                boolean warning,
                boolean exceeded,
                boolean enforceBudget) {
            this.date = date;
            this.totalRequests = totalRequests;
            this.estimatedTokens = estimatedTokens;
            this.failures = failures;
            this.byType = byType;
            this.budgetRequests = budgetRequests;
            this.budgetTokens = budgetTokens;
            this.usagePercent = usagePercent;
            this.warning = warning;
            this.exceeded = exceeded;
            this.enforceBudget = enforceBudget;
        }
    }

    private static final String NS_USAGE = "ai-usage";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ConcurrentHashMap<String, DailyUsage> usage = new ConcurrentHashMap<>();

    /** 可选持久化：容器注入时重启不丢当日统计；单测直接 new 时为 null，保持纯内存行为。 */
    private PersistentState state;

    @Autowired(required = false)
    public void setState(PersistentState state) {
        this.state = state;
    }

    /** 启动时从持久化恢复当日统计，避免重启后预算提醒归零。失败不阻塞启动。 */
    @PostConstruct
    public void restore() {
        if (state == null || !state.isPersistent()) {
            return;
        }
        Map<String, String> entries = state.entries(NS_USAGE);
        String today = LocalDate.now().toString();
        String json = entries.get(today);
        if (json == null || json.isBlank()) {
            return;
        }
        try {
            DailyUsageData data = MAPPER.readValue(json, DailyUsageData.class);
            DailyUsage u = today();
            u.totalRequests.set(data.totalRequests);
            u.estimatedTokens.set(data.estimatedTokens);
            u.failures.set(data.failures);
            data.byType.forEach((k, v) -> u.byType.put(k, new AtomicInteger(v)));
            logger.info("[额度] 已从持久化恢复今日统计：{} 次调用", data.totalRequests);
        } catch (Exception e) {
            logger.warn("[额度] 恢复今日统计失败，按 0 重新开始：{}", e.getMessage());
        }
    }

    @Value("${app.budget.daily-requests:200}")
    private int dailyRequests;

    @Value("${app.budget.daily-tokens:100000}")
    private int dailyTokens;

    @Value("${app.budget.warn-percent:70}")
    private int warnPercent;

    /** 默认只提醒不强制，避免误伤。 */
    @Value("${app.budget.enforce:false}")
    private boolean enforceBudget;

    // ===== 埋点入口 =====

    public void recordVision(String model, String inputText, boolean success) {
        record(CallType.VISION, model, estimateTokens(inputText), success);
    }

    public void recordChat(String model, String inputText, boolean success) {
        record(CallType.CHAT, model, estimateTokens(inputText), success);
    }

    public void recordEmbedding(String model, int chars, boolean success) {
        record(CallType.EMBEDDING, model, estimateTokens(chars), success);
    }

    public void recordRerank(String model, String inputText, boolean success) {
        record(CallType.RERANK, model, estimateTokens(inputText), success);
    }

    /** 以字符数估算 token；调用方已有文本时优先用上面的 String 重载。 */
    public void record(CallType type, String model, int chars, boolean success) {
        if (type == null) {
            return;
        }
        DailyUsage today = today();
        int tokens = estimateTokens(chars);
        int before = today.totalRequests.get();
        today.totalRequests.incrementAndGet();
        today.estimatedTokens.addAndGet(tokens);
        today.byType.computeIfAbsent(type.name(), k -> new AtomicInteger()).incrementAndGet();
        if (!success) {
            today.failures.incrementAndGet();
        }

        int requests = today.totalRequests.get();
        int warnAt = Math.round(dailyRequests * warnPercent / 100.0f);
        if (before < warnAt && requests >= warnAt) {
            logger.warn(
                    "[额度提醒] 今日调用已达预算 {}% ({}/{}), 模型={}, 类型={}。" + "注意：这是应用侧估算，非百炼账户真实余额。",
                    warnPercent, requests, dailyRequests, model, type);
        }
        if (requests == dailyRequests + 1) {
            logger.warn("[额度提醒] 今日调用已超出预算 {}，按配置继续放行（enforce={}）。", dailyRequests, enforceBudget);
        }
        persistToday();
        purgeOld();
    }

    /** 把当日累计值写到持久化层，供重启恢复。整个快照单键覆盖，避免多次 increment 漂移。 */
    private void persistToday() {
        if (state == null || !state.isPersistent()) {
            return;
        }
        DailyUsage u = today();
        DailyUsageData data = new DailyUsageData();
        data.totalRequests = u.totalRequests.get();
        data.estimatedTokens = u.estimatedTokens.get();
        data.failures = u.failures.get();
        u.byType.forEach((k, v) -> data.byType.put(k, v.get()));
        try {
            state.put(NS_USAGE, LocalDate.now().toString(), MAPPER.writeValueAsString(data), Duration.ofDays(7));
        } catch (Exception e) {
            logger.warn("[额度] 持久化今日统计失败：{}", e.getMessage());
        }
    }

    /** 是否允许继续调用；默认不强制拦截，仅当显式开启强制且已超预算时返回 false。 */
    public boolean isAllowed() {
        if (!enforceBudget) {
            return true;
        }
        return today().totalRequests.get() < dailyRequests;
    }

    /** 预算强制模式下超限直接抛 429；AI 调用入口统一先调用本方法。 */
    public void ensureAllowed() {
        if (!isAllowed()) {
            throw new AiCallException(429, "今日 AI 调用额度已用完，请明日再试或联系管理员调整预算");
        }
    }

    public boolean isWarning() {
        return today().totalRequests.get() >= Math.round(dailyRequests * warnPercent / 100.0f);
    }

    /** 今日快照，供前端展示。 */
    public UsageSnapshot getTodaySnapshot() {
        DailyUsage t = today();
        int requests = t.totalRequests.get();
        Map<String, Integer> byType = new LinkedHashMap<>();
        t.byType.forEach((k, v) -> byType.put(k, v.get()));
        return new UsageSnapshot(
                LocalDate.now().toString(),
                requests,
                t.estimatedTokens.get(),
                t.failures.get(),
                byType,
                dailyRequests,
                dailyTokens,
                percentOf(requests, dailyRequests),
                requests >= Math.round(dailyRequests * warnPercent / 100.0f),
                requests > dailyRequests,
                enforceBudget);
    }

    /** 重置当日统计（供运维/测试使用）。 */
    public void resetToday() {
        String today = LocalDate.now().toString();
        usage.remove(today);
        if (state != null) {
            state.delete(NS_USAGE, today);
        }
    }

    /** 基于字符数的 token 粗估：中文约 1.5 字符/token，英文约 4 字符/token。 */
    public static int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 1;
        }
        return estimateTokens(text.length());
    }

    /** 以字符数估算 token。 */
    public static int estimateTokens(int chars) {
        if (chars <= 0) {
            return 1;
        }
        return Math.max(1, (int) Math.ceil(chars / 2.0));
    }

    private DailyUsage today() {
        return usage.computeIfAbsent(LocalDate.now().toString(), k -> new DailyUsage());
    }

    private static int percentOf(long value, long total) {
        if (total <= 0) {
            return 0;
        }
        return (int) Math.min(Integer.MAX_VALUE, Math.round(value * 100.0 / total));
    }

    private void purgeOld() {
        if (usage.size() <= 3) {
            return;
        }
        String today = LocalDate.now().toString();
        String yesterday = LocalDate.now().minusDays(1).toString();
        usage.keySet().removeIf(d -> !d.equals(today) && !d.equals(yesterday));
    }

    private static class DailyUsage {
        final AtomicInteger totalRequests = new AtomicInteger();
        final AtomicLong estimatedTokens = new AtomicLong();
        final AtomicInteger failures = new AtomicInteger();
        final Map<String, AtomicInteger> byType = new ConcurrentHashMap<>();
    }

    /** 持久化 DTO：用普通 int/long 而非 Atomic*，避免 Jackson 序列化包装对象。 */
    static class DailyUsageData {
        public int totalRequests;
        public long estimatedTokens;
        public int failures;
        public Map<String, Integer> byType = new LinkedHashMap<>();
    }
}
