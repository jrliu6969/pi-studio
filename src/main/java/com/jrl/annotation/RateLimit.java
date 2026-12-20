package com.jrl.annotation;

import java.lang.annotation.*;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RateLimit {
    /**
     * 限流 key
     */
    String key() default "";

    /**
     * 时间窗口（秒）
     */
    int timeWindow() default 60;

    /**
     * 允许的最大请求数
     */
    int maxRequests() default 10;

    /**
     * 是否按租户（organId）维度限流。开启后同一租户共享配额，不区分来源 IP。
     * 适用于需要"每租户每日配额"的接口；默认 false 保持原有按 IP 行为。
     */
    boolean byTenant() default false;
}
