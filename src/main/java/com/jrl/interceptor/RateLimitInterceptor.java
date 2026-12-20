package com.jrl.interceptor;

import com.jrl.annotation.RateLimit;
import com.jrl.common.Result;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.PersistentState;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private static final String NS_RATE = "rate-limit";

    // 存储限流信息：key -> (时间窗口开始时间, 请求计数)
    private final Map<String, RateLimitInfo> rateLimitMap = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 可选持久化：容器注入时限流计数跨重启保留；单测直接 new 时保持纯内存行为。 */
    private PersistentState state;

    /** 是否信任反向代理传来的客户端 IP 头；默认关闭，防止伪造 X-Forwarded-For 绕过限流。 */
    @Value("${app.rate-limit.trust-proxy-headers:false}")
    private boolean trustProxyHeaders;

    @Autowired(required = false)
    public void setState(PersistentState state) {
        this.state = state;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }

        HandlerMethod handlerMethod = (HandlerMethod) handler;
        RateLimit rateLimit = handlerMethod.getMethodAnnotation(RateLimit.class);

        if (rateLimit == null) {
            return true;
        }

        long currentTime = System.currentTimeMillis();

        // 简易清理：避免长期运行后 Map 无限增长
        if (rateLimitMap.size() > 1000) {
            rateLimitMap.entrySet().removeIf(e -> currentTime - e.getValue().startTime > 10 * 60 * 1000L);
        }

        // 获取限流 key：默认按 IP；byTenant=true 时按租户维度（同一租户共享配额）
        String key = getRateLimitKey(request, rateLimit);
        long timeWindowMillis = rateLimit.timeWindow() * 1000L;

        boolean persistent = state != null && state.isPersistent();
        // 仅当内存缺失该 key 时才从 KV 恢复（重启后的首次请求；避免每请求读盘）
        if (persistent && !rateLimitMap.containsKey(key)) {
            restoreFromStore(key);
        }

        RateLimitInfo info = rateLimitMap.compute(key, (k, v) -> {
            if (v == null || currentTime - v.startTime > timeWindowMillis) {
                // 新的时间窗口
                return new RateLimitInfo(currentTime, 1);
            } else {
                // 增加计数
                v.count++;
                return v;
            }
        });
        if (persistent) {
            state.put(NS_RATE, key, info.startTime + ":" + info.count,
                    Duration.ofMillis(timeWindowMillis));
        }

        if (info.count > rateLimit.maxRequests()) {
            // 超出限流
            response.setContentType("application/json;charset=UTF-8");
            response.setStatus(429);
            Result<?> result = Result.error(429, "请求过于频繁，请稍后再试");
            response.getWriter().write(objectMapper.writeValueAsString(result));
            return false;
        }

        return true;
    }

    /** 从持久化层恢复单个限流 key；格式 startTime:count，TTL 由写入端保证。 */
    private void restoreFromStore(String key) {
        Optional<String> cached = state.get(NS_RATE, key);
        if (cached.isEmpty()) {
            return;
        }
        try {
            String[] parts = cached.get().split(":", -1);
            if (parts.length != 2) {
                return;
            }
            long startTime = Long.parseLong(parts[0]);
            int count = Integer.parseInt(parts[1]);
            rateLimitMap.putIfAbsent(key, new RateLimitInfo(startTime, count));
        } catch (NumberFormatException ignored) {
            // 脏数据直接忽略，按新窗口重新计数
        }
    }

    private String getRateLimitKey(HttpServletRequest request, RateLimit rateLimit) {
        String url = request.getRequestURI();
        String name = rateLimit.key().isEmpty() ? "default" : rateLimit.key();
        if (rateLimit.byTenant()) {
            String tenant = resolveTenant(request);
            // tenant: 前缀区分，避免与 IP 维度的 key 碰撞
            return "tenant:" + tenant + ":" + name + ":" + url;
        }
        String ip = getClientIp(request);
        return ip + ":" + name + ":" + url;
    }

    /** 从请求头 X-Organ-Id 或参数 organId 提取租户；缺失时用 "anonymous" 兜底。 */
    private String resolveTenant(HttpServletRequest request) {
        String tenant = request.getHeader("X-Organ-Id");
        if (tenant == null || tenant.isBlank()) {
            tenant = request.getParameter("organId");
        }
        if (tenant == null || tenant.isBlank()) {
            tenant = "anonymous";
        }
        // 简单清洗，避免 key 注入或过长
        tenant = tenant.replaceAll("[^A-Za-z0-9_-]", "_");
        return tenant.length() > 64 ? tenant.substring(0, 64) : tenant;
    }

    private String getClientIp(HttpServletRequest request) {
        if (!trustProxyHeaders) {
            return request.getRemoteAddr();
        }
        String ip = request.getHeader("X-Forwarded-For");
        if (ip != null && !ip.isEmpty() && !"unknown".equalsIgnoreCase(ip)) {
            ip = ip.split(",")[0].trim();
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("WL-Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        return ip;
    }

    private static class RateLimitInfo {
        long startTime;
        int count;

        RateLimitInfo(long startTime, int count) {
            this.startTime = startTime;
            this.count = count;
        }
    }
}