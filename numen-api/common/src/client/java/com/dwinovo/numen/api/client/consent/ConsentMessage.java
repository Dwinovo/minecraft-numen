package com.dwinovo.numen.api.client.consent;

import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.network.payload.ConsentRequestPayload;

import net.minecraft.client.resources.language.I18n;

import java.util.List;

/**
 * 她的征询读成字:问的是什么({@link #summary}),收起以后是怎么收的({@link #result})。卡长什么样、哪里能点是零件
 * {@code AskCards} 的事;这里只出它上面写的那两句。
 */
public final class ConsentMessage {

    private ConsentMessage() {}

    /** 问话压成一行字:"想挖 原木×6,可以吗?";几件事一起问时写第一件,后面跟还有几件。 */
    public static String summary(ConsentCards.Card card) {
        List<ConsentRequestPayload.Line> lines = card.request().lines();
        if (lines.isEmpty()) return "";
        ConsentRequestPayload.Line head = lines.get(0);
        String more = lines.size() > 1 ? " +" + (lines.size() - 1) : "";
        return I18n.get(ModLanguageData.Keys.CONSENT_ASK, verb(head) + " " + head.name().getString() + count(head))
                + more;
    }

    /** 收起以后写什么:点了哪个键、拒绝时说的那句、在别处答的、没等到答复为什么撤了。 */
    public static String result(ConsentCards.Card card) {
        if (card.chosen() == ConsentCards.DENY && !card.note().isEmpty()) {
            return I18n.get(ModLanguageData.Keys.CONSENT_DENIED_SAYING, card.note());
        }
        if (card.chosen() >= 0) {
            return I18n.get(ModLanguageData.Keys.CONSENT_CHOSE, ConsentCards.Card.shortLabel(card.chosen()));
        }
        if (card.gone() == null) {
            return I18n.get(ModLanguageData.Keys.CONSENT_ANSWERED_ELSEWHERE);
        }
        return I18n.get(ModLanguageData.Keys.CONSENT_WITHDRAWN, ConsentCards.name(card.companion()),
                card.goneText());
    }

    private static String verb(ConsentRequestPayload.Line line) {
        return I18n.get(ModLanguageData.Keys.CONSENT_VERB_PREFIX + line.kind().word());
    }

    private static String count(ConsentRequestPayload.Line line) {
        return line.count() > 1 ? "×" + line.count() : "";
    }
}
