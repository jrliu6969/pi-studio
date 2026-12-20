package com.jrl.agent;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Agent 配置：app.agent.*。 */
@Component
@ConfigurationProperties(prefix = "app.agent")
public class AgentProperties {

    /** 是否启用 Agent（关闭时接口返回明确提示）。 */
    private boolean enabled = true;

    /** Agent 决策温度：略低以保证工具选择稳定。 */
    private double temperature = 0.3;

    /** 最多保留的历史对话轮数（一问一答算一轮）。 */
    private int maxHistoryTurns = 10;

    /** 单次回答中工具返回文本的长度上限（字符），防止上下文膨胀。 */
    private int maxToolResultChars = 1200;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public double getTemperature() {
        return temperature;
    }

    public void setTemperature(double temperature) {
        this.temperature = temperature;
    }

    public int getMaxHistoryTurns() {
        return maxHistoryTurns;
    }

    public void setMaxHistoryTurns(int maxHistoryTurns) {
        this.maxHistoryTurns = maxHistoryTurns;
    }

    public int getMaxToolResultChars() {
        return maxToolResultChars;
    }

    public void setMaxToolResultChars(int maxToolResultChars) {
        this.maxToolResultChars = maxToolResultChars;
    }
}
