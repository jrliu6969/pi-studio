package com.jrl.agent;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 工具调用轨迹采集器（请求作用域，基于 ThreadLocal）。
 *
 * <p>Spring AI 的工具调用由模型在同一次对话中同步触发，工具方法执行线程与 Agent 调用线程一致，
 * 因此用 ThreadLocal 累积轨迹即可，不依赖任何供应商特有的 metadata。</p>
 *
 * <p>每次 Agent 请求开始调用 {@link #begin()}，结束调用 {@link #end()} 取出并清理，
 * 避免线程复用导致轨迹串台。</p>
 */
@Component
public class ToolTraceContext {

    private static final ThreadLocal<List<ToolTrace>> TRACES = new ThreadLocal<>();

    /** 开始一次 Agent 调用，初始化空轨迹。 */
    public void begin() {
        TRACES.set(Collections.synchronizedList(new ArrayList<>()));
    }

    /** 记录一次工具调用。若未 begin 则静默忽略（工具被直接调用时不报错）。 */
    public void record(String tool, String arguments, String result, long costMs) {
        List<ToolTrace> traces = TRACES.get();
        if (traces != null) {
            traces.add(new ToolTrace(tool, abbreviate(arguments, 500), abbreviate(result, 1200), costMs));
        }
    }

    /** 结束本次调用，取出轨迹快照并清理 ThreadLocal。 */
    public List<ToolTrace> end() {
        List<ToolTrace> traces = TRACES.get();
        TRACES.remove();
        if (traces == null || traces.isEmpty()) {
            return List.of();
        }
        synchronized (traces) {
            return List.copyOf(traces);
        }
    }

    private static String abbreviate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…（已截断）";
    }
}
