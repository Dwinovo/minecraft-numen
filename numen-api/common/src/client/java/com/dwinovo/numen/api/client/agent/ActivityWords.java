package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.agent.loop.LoopStatus;
import com.dwinovo.numen.api.client.chat.ChatDisplayModes;
import com.dwinovo.numen.api.mind.DoingText;
import net.minecraft.client.resources.language.I18n;

/**
 * "她此刻在干什么"({@link LoopStatus.Doing})翻成当前语言的话,界面里说这件事的唯一一处:头顶气泡、档案页都用它。
 * 怎么说是 {@link DoingText} 的规矩,这里只回答客户端这一头"哪些键有译文"。
 */
public final class ActivityWords {

    private ActivityWords() {}

    public static String text(LoopStatus.Doing doing) {
        // 工具那一句里写给模型的身份,给人看时读成名字(和面板里的步骤同一个口径)
        return ChatDisplayModes.current().toolText(DoingText.of(doing, net.minecraft.locale.Language.getInstance()::has).getString());
    }
}
