package com.dwinovo.numen.api.client.chat;

import com.dwinovo.numen.api.agent.llm.QueryMarkup;
import com.dwinovo.numen.api.client.screen.chat.ContactLook;
import com.dwinovo.numen.api.sdk.EntityLabel;

/**
 * 看<b>对话</b>:主人和她说过的话,别的都不是这一份的内容。
 * <ul>
 *   <li><b>主人消息</b>:只取 {@code <query>} 里的原话。标记外面的都是系统添给模型读的(事件、她的联系人说的话、
 *       记忆索引、各种提示),一个字都不算;整条没有标记的显示为空(调用方跳过);</li>
 *   <li><b>同伴消息</b>:原样,只去掉首尾空白;</li>
 *   <li><b>写给模型的文字</b>(步骤那一句、回执):里面的身份读成名字。</li>
 * </ul>
 *
 * <p>要看标记外面那些东西,换 {@link RawMessageMode}。
 */
public final class OwnerWordsMode implements ChatDisplayMode {

    @Override
    public String userText(String raw) {
        // <query> 怎么认只有一处(QueryMarkup.queries):面板、归并都从那里取,别各写一份正则
        return String.join("\n", QueryMarkup.queries(raw)).strip();
    }

    @Override
    public String assistantText(String raw) {
        if (raw == null) return "";
        // 空行留着:对话面板靠它认出 Markdown 的块(段落、代码块、列表);要折空行的地方自己折。
        return raw.strip();
    }

    /** 身份换成这位玩家认得的名字;他不认得的,用文字里带着的名字,再没有就只留种类。 */
    @Override
    public String toolText(String raw) {
        return raw == null ? "" : EntityLabel.named(raw, ContactLook::nameOf);
    }
}
