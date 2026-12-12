package com.dwinovo.numen.api.client.screen;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.ThinkingWords;
import com.dwinovo.numen.api.client.screen.SetupDraft.Item;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 召唤一只新同伴与编辑一只已有的同伴共用的配置项({@link SetupPage} 的两种用法):每一项有哪些选项、各叫什么、
 * 默认是什么,都只在这里定;值记在 {@link SetupDraft} 里。
 *
 * <ul>
 *   <li>库绑定的"不绑"那一项叫"默认(X)",X 是不绑时她实际的样子(见 {@link SetupDraft#summonDefaults});</li>
 *   <li>模型配置没有"不绑"可选:基线没绑(召唤时、没绑过的老档)才摆着"默认(未配置)"这一项;</li>
 *   <li>能选的是这台电脑库里的条目,值是条目的 id,行上写它给人看的名字;</li>
 *   <li>模式是生存与创造两格。</li>
 * </ul>
 */
final class SetupRows {

    private SetupDraft draft = SetupDraft.summonDefaults();

    /** 开页:换成这一份草稿;人设目录可能刚被增删过,让库重扫一次。 */
    void reset(SetupDraft draft) {
        this.draft = draft;
        ClientCompanions.library().request(LibraryDesk.PERSONA, LibraryDesk.RELOAD, new JsonObject());
    }

    SetupDraft draft() {
        return draft;
    }

    /** 这一项能选的值与它们的名字,按显示的次序。基线与此刻的值即使不在列表里(条目刚被删、被关)也照实摆着。 */
    Map<Object, String> choices(Item item) {
        Map<Object, String> out = new LinkedHashMap<>();
        switch (item) {
            case PERSONA -> {
                out.put(null, defaultName(item));
                ClientLibraries.personasInUse().forEach(p -> out.put(EntryId.parse(p.id()), p.name()));
            }
            case PROVIDER -> {
                if (draft.base(item) == null) {
                    out.put(null, defaultName(item));
                }
                ClientLibraries.providersInUse().forEach(p -> out.put(EntryId.parse(p.id()), ThinkingWords.named(p.name(), p.thinking())));
            }
            case VOICE -> {
                out.put(null, defaultName(item));
                ClientLibraries.voicesInUse().forEach(v -> out.put(EntryId.parse(v.id()), v.name()));
            }
            case MODE -> {
                out.put(Boolean.FALSE, t(Keys.SUMMON_MODE_SURVIVAL));
                out.put(Boolean.TRUE, t(Keys.SUMMON_MODE_CREATIVE));
            }
            case SKIN -> throw new IllegalArgumentException("the skin is chosen from the skin tiles");
        }
        for (Object kept : new Object[]{draft.base(item), draft.value(item)}) {
            if (!out.containsKey(kept)) {
                out.put(kept, String.valueOf(kept));   // 不在能选的名单里(条目刚被删、被关):照写 id
            }
        }
        return out;
    }

    /** "默认(X)":X 是不指定这一项时她实际的样子。 */
    private static String defaultName(Item item) {
        return I18n.get(Keys.SETUP_DEFAULT, defaultValue(item));
    }

    /** 不绑这一项时她实际的样子(见 {@link SetupDraft#summonDefaults});只有三项库绑定有"不绑"。 */
    private static String defaultValue(Item item) {
        return switch (item) {
            case PERSONA -> t(Keys.SETUP_PERSONA_DEFAULT);
            case PROVIDER -> t(Keys.SETUP_PROVIDER_DEFAULT);
            case VOICE -> t(Keys.SETUP_VOICE_DEFAULT);
            case MODE, SKIN -> throw new IllegalArgumentException(item + " is never unbound");
        };
    }

    static String label(Item item) {
        return item.slot() != null ? t(item.slot().label()) : t("numen.summon.mode");
    }

    private static String t(String key) {
        return I18n.get(key);
    }
}
