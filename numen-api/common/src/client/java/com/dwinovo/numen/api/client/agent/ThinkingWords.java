package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.agent.catalog.ThinkingLevel;
import com.dwinovo.numen.api.agent.provider.ThinkingPlan;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import net.minecraft.client.resources.language.I18n;

/**
 * 思考的一档({@link ThinkingPlan.Step})翻成当前语言的话,界面里说"哪一档"的唯一一处:档案表单里那排点旁边的名字与说明、
 * 档案名后面标的档位(资料面板、设置里的档案列表、选档案的地方)。
 */
public final class ThinkingWords {

    private ThinkingWords() {}

    /** 一档的名字:只能开关的型号那一档叫"开";自定义思考值不是标准档位时叫"自定义"。 */
    public static String label(ThinkingPlan.Step step) {
        if (step.wire().kind() == ThinkingPlan.Wire.Kind.ON) return I18n.get(Keys.GUI_PROVIDERS_THINKING_ON);
        if (step.wire().kind() == ThinkingPlan.Wire.Kind.EFFORT && !standardEffort(step)) {
            return I18n.get(Keys.GUI_PROVIDERS_THINKING_CUSTOM);
        }
        return I18n.get(switch (step.level()) {
            case AUTO -> Keys.GUI_PROVIDERS_THINKING_AUTO;
            case OFF -> Keys.GUI_PROVIDERS_THINKING_OFF;
            case LOW -> Keys.GUI_PROVIDERS_EFFORT_LOW;
            case MEDIUM -> Keys.GUI_PROVIDERS_EFFORT_MEDIUM;
            case HIGH -> Keys.GUI_PROVIDERS_EFFORT_HIGH;
            case MAX -> Keys.GUI_PROVIDERS_EFFORT_MAX;
        });
    }

    private static boolean standardEffort(ThinkingPlan.Step step) {
        String effort = step.wire().effort();
        if (effort == null) return true;
        return switch (step.level()) {
            case LOW -> effort.equals("low") || effort.equals("minimal");
            case MEDIUM -> effort.equals("medium");
            case HIGH -> effort.equals("high");
            case MAX -> effort.equals("max") || effort.equals("xhigh");
            default -> true;
        };
    }

    /** 一档的说明:这一档实际会发什么;带 effort 的就是发给厂家的那个字。 */
    public static String note(ThinkingPlan.Wire wire) {
        return switch (wire.kind()) {
            case AUTO -> I18n.get(Keys.GUI_PROVIDERS_NOTE_AUTO);
            case OFF -> I18n.get(Keys.GUI_PROVIDERS_NOTE_OFF);
            case ON -> I18n.get(Keys.GUI_PROVIDERS_NOTE_ON);
            case EFFORT -> wire.effort();
            case BUDGET -> I18n.get(Keys.GUI_PROVIDERS_NOTE_BUDGET, wire.tokens());
        };
    }

    /**
     * 标在档案上的档位("思考高强度"):型号加档位合起来才是"一个模型",两份同型号的档案靠它分得开。
     * 自动的是空串——什么都没选,没有可标的。
     */
    public static String tag(ThinkingPlan.Step step) {
        return step.level() == ThinkingLevel.AUTO ? "" : I18n.get(Keys.GUI_PROVIDERS_THINKING_AT, label(step));
    }

    /** 档案的名字连同它的档位,写在一行里:"名字 · 思考高强度"。 */
    public static String named(String name, ThinkingPlan.Step step) {
        String tag = tag(step);
        return tag.isEmpty() ? name : name + " · " + tag;
    }
}
