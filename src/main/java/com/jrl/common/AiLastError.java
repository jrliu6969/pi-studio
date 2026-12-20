package com.jrl.common;

/**
 * 记录底层 AI 调用最近一次"永久性错误"（401/403 等）。
 *
 * <p>背景：DashScope SDK 在拿到 401/403 时，Spring AI 的 RetryListener 会立即捕获到
 * NonTransientAiException，但 ChatClient.call() 内部仍可能 hang 住，直到上层硬超时才返回。
 * 结果用户看到的是"模型响应超时"而不是真实的"API Key 无效"，误导排查方向。</p>
 *
 * <p>这里由 RetryListener 在捕获永久性错误时打一个带时间戳的标记，上层超时/失败分支
 * 若在短时间内发现该标记，就优先返回真实原因。仅用于改善提示，容忍并发竞态，
 * 不影响任何业务逻辑。</p>
 */
public final class AiLastError {

    private static volatile String message;
    private static volatile long at;

    private AiLastError() {
    }

    /** RetryListener 捕获到永久性错误时调用。 */
    public static void recordPermanent(String rawMessage, long timestamp) {
        message = rawMessage;
        at = timestamp;
    }

    /**
     * 取近期（默认 5 秒内）的永久性错误原始消息；无有效记录返回 null。
     */
    public static String recentPermanentWithin(long windowMs) {
        long t = at;
        String m = message;
        if (m == null || t <= 0 || System.currentTimeMillis() - t > windowMs) {
            return null;
        }
        return m;
    }

    public static void clear() {
        message = null;
        at = 0;
    }
}
