package com.jrl.util;

import java.util.regex.Pattern;

/**
 * 机构 ID 校验：避免把未经校验的字符串拼进向量库过滤表达式。
 */
public final class TenantValidator {

    private static final Pattern SAFE_ORGAN_ID = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    private TenantValidator() {
    }

    public static String validate(String organId) {
        if (organId == null || !SAFE_ORGAN_ID.matcher(organId).matches()) {
            throw new IllegalArgumentException("机构 ID 不合法：只允许字母、数字、下划线和短横线，长度 1-64");
        }
        return organId;
    }

    public static String validateOrEmpty(String organId) {
        if (organId == null || organId.trim().isEmpty()) {
            return "";
        }
        return validate(organId.trim());
    }
}
