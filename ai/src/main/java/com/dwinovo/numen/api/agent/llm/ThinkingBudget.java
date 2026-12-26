package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.catalog.ThinkingLevel;
import com.dwinovo.numen.api.agent.provider.ThinkingPlan;

/**
 * 循环只报告任务处境。模型能不能关、哪几档能发,以这一刻的厂家与型号为准。
 * 继续执行已经定好的步骤尽量关掉思考;新指令用最低的开启档;失败或后台任务结束时需要重新规划。
 */
public enum ThinkingBudget {
    CONTINUE, NORMAL, REPLAN;

    public ThinkingLevel resolve(ThinkingPlan plan) {
        if (plan.effective(ThinkingLevel.ADAPTIVE) != ThinkingLevel.ADAPTIVE) return ThinkingLevel.AUTO;
        if (this == CONTINUE && plan.effective(ThinkingLevel.OFF) == ThinkingLevel.OFF) return ThinkingLevel.OFF;
        ThinkingLevel chosen = ThinkingLevel.AUTO;
        for (ThinkingPlan.Step step : plan.steps()) {
            ThinkingLevel level = step.level();
            if (level == ThinkingLevel.AUTO || level == ThinkingLevel.ADAPTIVE || level == ThinkingLevel.OFF) continue;
            chosen = level;
            // 重规划优先 high;只有更高一档可用时不把它当作每次失败的必选项。
            if (this != REPLAN || level == ThinkingLevel.HIGH) break;
        }
        return chosen;
    }
}
