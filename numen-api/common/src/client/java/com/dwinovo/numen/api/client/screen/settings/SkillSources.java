package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.agent.KnownSkins;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.skin.CompanionFace;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.mind.Mount;
import com.dwinovo.numen.api.plugin.PluginRoster;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 技能几页共用的两样:技能按来源分组(随 Numen 自带的、某个插件带来的、主人自己的——来源就是条目 id 的命名空间),
 * 以及"这台电脑上、大脑在这里的同伴有哪些、谁带着哪个技能"。库页、详情页、她的技能页都问这里,不各算各的。
 */
final class SkillSources {

    private SkillSources() {}

    /** 一个来源:命名空间与给人看的标题。 */
    record Source(String namespace, String title) {}

    /**
     * 这些技能出自哪几个来源,按显示的次序:随 Numen 内嵌的插件带来的在前,其余插件按名字,主人自己的在最后。
     * 插件的名字与"是不是内嵌的"问插件表;表里没有的(还没到、或那个插件卸了)照命名空间写。
     */
    static List<Source> of(List<ClientLibraries.Skill> skills) {
        List<String> seen = new ArrayList<>();
        for (ClientLibraries.Skill sk : skills) {
            String ns = sk.id().namespace();
            if (!seen.contains(ns)) seen.add(ns);
        }
        List<Source> bundled = new ArrayList<>(), plugins = new ArrayList<>(), mine = new ArrayList<>();
        for (String ns : seen) {
            if (ns.equals(EntryId.MINE)) {
                mine.add(new Source(ns, I18n.get(ModLanguageData.Keys.SKILL_SOURCE_MINE)));
                continue;
            }
            ClientLibraries.Plugin plugin = ClientLibraries.plugins().stream().filter(p -> p.id().equals(ns)).findFirst().orElse(null);
            if (plugin != null && plugin.source() == PluginRoster.Source.BUNDLED) {
                bundled.add(new Source(ns, I18n.get(ModLanguageData.Keys.SKILL_SOURCE_NUMEN)));
            } else {
                plugins.add(new Source(ns, I18n.get(ModLanguageData.Keys.SKILL_SOURCE_PLUGIN, plugin == null ? ns : plugin.name())));
            }
        }
        plugins.sort((a, b) -> a.title().compareToIgnoreCase(b.title()));
        List<Source> out = new ArrayList<>(bundled);
        out.addAll(plugins);
        out.addAll(mine);
        return out;
    }

    /** 这一条的来源写成什么(详情页的"来源"一行)。 */
    static String title(ClientLibraries.Skill skill) {
        return of(List.of(skill)).get(0).title();
    }

    /** 这台电脑上能改挂载的同伴:名册上、大脑在这台电脑上的那几只(分享来的不算),按名册的次序。 */
    static List<NumenRoster.Entry> companions() {
        List<NumenRoster.Entry> out = new ArrayList<>();
        for (NumenRoster.Entry e : NumenRoster.instance().entries()) {
            if (ClientCompanions.getOrCreate(e.uuid()).hasBrain()) out.add(e);
        }
        return out;
    }

    static boolean carries(UUID companion, EntryId skill) {
        return ClientCompanions.getOrCreate(companion).mounted(Mount.SKILLS).contains(skill);
    }

    /** 给她挂上或卸下这一条;名单只有她那一份({@link CompanionView#mount})。 */
    static void carry(UUID companion, EntryId skill, boolean on) {
        ClientCompanions.getOrCreate(companion).mount(Mount.SKILLS, skill, on);
    }

    /** 一张同伴的脸,左上角在 {@code (x, y)}。 */
    static void face(IDrawSurface s, UUID companion, int x, int y, int size) {
        CompanionFace.draw(McDrawSurface.unwrap(s), companion, KnownSkins.of(companion), x, y, size);
    }
}
