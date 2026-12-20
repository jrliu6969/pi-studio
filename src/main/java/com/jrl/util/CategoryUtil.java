package com.jrl.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 知识库资料分类工具：统一默认分类、校验格式并安全用于过滤表达式。
 * 允许中文、字母、数字、下划线、短横线，避免引号/反斜杠破坏过滤语法。
 */
public final class CategoryUtil {

    public static final String DEFAULT = "通用";
    private static final Pattern SAFE = Pattern.compile("^[\\u4e00-\\u9fffA-Za-z0-9_-]{1,20}$");

    private CategoryUtil() {
    }

    public static String normalize(String category) {
        if (category == null || category.isBlank()) {
            return DEFAULT;
        }
        String c = category.trim();
        if (!SAFE.matcher(c).matches()) {
            throw new IllegalArgumentException("资料分类仅支持中文、字母、数字、下划线和短横线，长度 1-20");
        }
        return c;
    }

    public static List<String> normalizeList(List<String> categories) {
        if (categories == null || categories.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String c : categories) {
            if (c != null && !c.isBlank()) {
                out.add(normalize(c));
            }
        }
        return new ArrayList<>(out);
    }
}