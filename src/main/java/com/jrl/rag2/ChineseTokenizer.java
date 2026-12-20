package com.jrl.rag2;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 轻量中文分词：正向最大匹配词典 + bigram 兜底，纯 Java 零依赖、离线可用。
 *
 * <p>相比纯 bigram，词典词（如"月季""养护""光照"）作为整体参与 BM25，
 * 显著提升专有名词与固定搭配的召回精度；未登录词仍按 bigram 切分，不丢失召回。
 * 词典聚焦花卉/养护/办公常见词，可按需在 DICT_TEXT 增加。
 */
@Component
public class ChineseTokenizer {

    /** 停用词：常见虚词 + 英文停用词。 */
    private static final Set<String> STOPWORDS = new HashSet<>(Arrays.asList(
            "的", "了", "和", "是", "在", "有", "与", "及", "或", "这", "那", "我", "你", "他", "它", "吗", "呢", "吧", "啊", "请", "问",
            "个", "中", "为", "对", "从", "到", "被", "把", "也", "就", "都", "而", "等", "并", "但", "如", "若", "很", "更", "最", "上",
            "下", "不", "the", "a", "an", "of", "is", "are", "to", "and", "or", "in", "for", "on", "what", "how"));

    /** 词典：花卉、养护、通用名词动词。空格分隔，启动时构造成 Map 前缀树近似结构。 */
    private static final String DICT_TEXT = String.join(
            " ",
            // 花卉与植物
            "月季 玫瑰 蔷薇 牡丹 芍药 菊花 荷花 莲花 兰花 蝴蝶兰 多肉 仙人掌 绿萝 吊兰 发财树",
            "花草 花卉 植物 盆栽 鲜花 花瓣 花叶 花苞 花朵 花蕊 枝叶 叶片 叶尖 根系 根部 茎干",
            "养护 种植 栽培 浇水 施肥 修剪 换盆 扦插 播种 繁殖 光照 阳光 遮阴 通风 温度 湿度",
            "土壤 泥土 基质 花盆 肥料 有机肥 复合肥 叶面肥 农药 杀虫 病害 虫害 真菌 细菌",
            "枯萎 发黄 烂根 徒长 休眠 开花 花期 结果 生长 发育 发芽 育苗 移栽 越冬 夏季 冬季",
            "阳光充足 半阴 耐阴 喜光 耐旱 喜湿 保水 排水 透气 疏松 肥沃 酸性 碱性",
            // 通用办公与生活
            "报销 流程 发票 规范 制度 规定 说明 手册 指南 申请 审批 管理员 员工 部门 公司",
            "财务 人事 行政 采购 合同 付款 预算 费用 标准 要求 条件 范围 期限 责任 义务",
            "方法 步骤 方式 问题 答案 结果 原因 影响 注意 事项 建议 提示 规则 政策 文件",
            "知识库 文档 问答 检索 召回 向量 索引 缓存 模型 系统 服务 接口 数据 用户 权限");

    private static final Pattern LATIN = Pattern.compile("[a-z0-9]+");
    private static final int MAX_WORD_LEN = 8;

    /** 词典词 -> 出现次数（用于最大匹配）。 */
    private final Set<String> dictionary = new HashSet<>(Arrays.asList(DICT_TEXT.split(" ")));

    /** 分词：词典最大匹配中文 + 英文数字按词 + 未登录中文 bigram 兜底。 */
    public Map<String, Integer> tokenize(String text) {
        Map<String, Integer> tf = new HashMap<>();
        if (text == null || text.isBlank()) {
            return tf;
        }
        String lower = text.toLowerCase(Locale.ROOT);

        Matcher m = LATIN.matcher(lower);
        while (m.find()) {
            String word = m.group();
            if (!STOPWORDS.contains(word) && word.length() >= 2) {
                tf.merge(word, 1, Integer::sum);
            }
        }

        StringBuilder cjk = new StringBuilder();
        for (char c : lower.toCharArray()) {
            if (isCjk(c)) {
                cjk.append(c);
            } else {
                tokenizeCjk(cjk, tf);
                cjk.setLength(0);
            }
        }
        tokenizeCjk(cjk, tf);
        return tf;
    }

    private void tokenizeCjk(CharSequence cjk, Map<String, Integer> tf) {
        int i = 0;
        StringBuilder unknown = new StringBuilder();
        while (i < cjk.length()) {
            int maxLen = Math.min(MAX_WORD_LEN, cjk.length() - i);
            String matched = null;
            for (int len = maxLen; len >= 2; len--) {
                String candidate = cjk.subSequence(i, i + len).toString();
                if (dictionary.contains(candidate)) {
                    matched = candidate;
                    break;
                }
            }
            if (matched != null) {
                flushUnknown(unknown, tf);
                if (!STOPWORDS.contains(matched)) {
                    tf.merge(matched, 1, Integer::sum);
                }
                i += matched.length();
            } else {
                char ch = cjk.charAt(i);
                if (STOPWORDS.contains(String.valueOf(ch))) {
                    flushUnknown(unknown, tf);
                } else {
                    unknown.append(ch);
                }
                i++;
            }
        }
        flushUnknown(unknown, tf);
    }

    /** 未登录连续中文按 bigram 切，保留召回能力。 */
    private void flushUnknown(StringBuilder unknown, Map<String, Integer> tf) {
        if (unknown.length() == 0) {
            return;
        }
        if (unknown.length() == 1) {
            String single = unknown.toString();
            if (!STOPWORDS.contains(single)) {
                tf.merge(single, 1, Integer::sum);
            }
        } else {
            for (int i = 0; i + 1 < unknown.length(); i++) {
                String bi = unknown.substring(i, i + 2);
                if (!STOPWORDS.contains(bi)) {
                    tf.merge(bi, 1, Integer::sum);
                }
            }
        }
        unknown.setLength(0);
    }

    private static boolean isCjk(char c) {
        return (c >= 0x4e00 && c <= 0x9fff) || (c >= 0x3400 && c <= 0x4dbf);
    }
}
