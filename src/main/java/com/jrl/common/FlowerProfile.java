package com.jrl.common;

import java.util.List;

/** 花卉百科卡片：结构化字段，供前端渲染为卡片而非纯文本。 */
public record FlowerProfile(
        String name,
        String latinName,
        String family,
        String toxicity,
        String difficulty,
        String bloomSeason,
        List<String> careTips,
        String summary) {

    public static FlowerProfile empty(String name) {
        return new FlowerProfile(name, "", "", "未知", "未知", "", List.of(), "暂无百科信息");
    }
}
