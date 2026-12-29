package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;

/** 库里一条写给人看时的几句话:它从哪来、说明行里的标记。设置里的库页、召唤页都问这里。 */
public final class EntryWords {

    private EntryWords() {}

    /** 从哪来:主人自己的({@code null}),或哪个插件带的。 */
    public static String source(String source) {
        return source == null ? I18n.get(ModLanguageData.Keys.LIBRARY_MINE)
                : I18n.get(ModLanguageData.Keys.SKILL_SOURCE_PLUGIN, pluginName(source));
    }

    /** 插件的名字问插件表;表里没有的(还没到)照它的名字空间写。 */
    private static String pluginName(String source) {
        return ClientLibraries.plugins().stream().filter(p -> p.id().equals(source)).map(ClientLibraries.Plugin::name)
                .findFirst().orElse(source);
    }

    /** 说明行:关着、哪个插件带的,这些标记在前,这一条自己的说明在后。 */
    public static String meta(ClientLibraries.Base b, String detail) {
        List<String> parts = new ArrayList<>();
        if (!b.enabled()) parts.add(I18n.get(ModLanguageData.Keys.LIBRARY_OFF));
        if (!b.own()) parts.add(source(b.source()));
        if (!detail.isEmpty()) parts.add(detail);
        return String.join(" · ", parts);
    }
}
