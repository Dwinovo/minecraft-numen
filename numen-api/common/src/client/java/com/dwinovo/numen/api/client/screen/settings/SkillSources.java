package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.agent.EntryWords;
import com.dwinovo.numen.api.client.agent.KnownSkins;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.skin.CompanionFace;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.mind.Mount;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * 技能几页共用的两样:技能按来源分组(各个插件带来的、主人自己的),以及"这台电脑上、大脑在这里的同伴有哪些、谁带着哪个技能"。
 * 库页、详情页、她的技能页都问这里,不各算各的。
 */
final class SkillSources {

    private SkillSources() {}

    /** 一个来源:插件的名字空间(主人自己的是 {@code null})与给人看的标题。 */
    record Source(String source, String title) {}

    /** 这些技能出自哪几个来源,按显示的次序:主人自己的在最前(同别的库页),插件按标题。 */
    static List<Source> of(List<ClientLibraries.Skill> skills) {
        return skills.stream().map(sk -> sk.base().source()).distinct()
                .map(source -> new Source(source, EntryWords.source(source)))
                .sorted(Comparator.comparing((Source s) -> s.source() != null).thenComparing(Source::title, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** 这台电脑上能改挂载的同伴:名册上、大脑此刻挂着的那几只,按名册的次序。 */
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
