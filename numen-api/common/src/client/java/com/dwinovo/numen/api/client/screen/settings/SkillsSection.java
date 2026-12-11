package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.screen.Nb;
import com.dwinovo.numen.api.client.ui.mc.Sprites;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.owner.Libraries;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 技能库(ADR ui 0009 第 3 点):这台电脑的库里装了哪些技能,按来源分组,一行一个名字;行尾是带着它的同伴的脸,点进去是这个技能的详情
 * ({@link SkillDetailPage})。这里没有"挂没挂"的开关——她带哪些在她自己的技能页({@link HerSkillsPage}),或详情页的"谁带着"。
 * 技能是目录,改它拿编辑器改文件;往目录里放了新的,页头右端的 ↻ 重扫。
 */
final class SkillsSection extends LibrarySection<ClientLibraries.Skill> {

    /** 行尾那排脸的边长、间距,最多画几张。 */
    private static final int FACE = 10;
    private static final int FACE_GAP = 2;
    private static final int FACES_MAX = 4;

    SkillsSection(Host host) {
        super(host);
    }

    @Override
    String title() {
        return I18n.get("numen.settings.nav.skills");
    }

    @Override
    protected void ask() {
        ClientCompanions.library().ask(LibraryDesk.SKILL);
        ClientCompanions.library().ask(Libraries.PLUGIN);   // 来源的标题要插件的名字
    }

    @Override
    protected LibraryListPanel<ClientLibraries.Skill> makeList() {
        return new LibraryListPanel<ClientLibraries.Skill>(
                ClientLibraries::skills,
                sk -> new LibraryListPanel.Row(sk.name(), null, false, null),
                null, null, null)
                .withOpen(sk -> host.push(new SkillDetailPage(host, title(), sk)))
                .withSections(sk -> sk.id().namespace(), () -> {
                    List<LibraryListPanel.Section> sections = new ArrayList<>();
                    for (SkillSources.Source src : SkillSources.of(ClientLibraries.skills())) {
                        sections.add(new LibraryListPanel.Section(src.namespace(), src.title(), null, null, null, false));
                    }
                    if (sections.isEmpty()) {
                        // 库是空的:留一节说"还没有技能"
                        sections.add(new LibraryListPanel.Section("", null, null, I18n.get("numen.skill.empty"), null, true));
                    } else {
                        var last = sections.remove(sections.size() - 1);
                        sections.add(new LibraryListPanel.Section(last.id(), last.title(),
                                I18n.get(ModLanguageData.Keys.SKILL_LIBRARY_NOTE), null, null, false));
                    }
                    return sections;
                })
                .withMenu(sk -> updateMenu(LibraryDesk.SKILL, sk.base()))
                .withRowTail((s, sk, right, cy) -> {
                    // 带着它的同伴的脸,从右往左排
                    int x = right, shown = 0;
                    for (NumenRoster.Entry e : SkillSources.companions()) {
                        if (shown == FACES_MAX || !SkillSources.carries(e.uuid(), sk.id())) continue;
                        x -= FACE;
                        SkillSources.face(s, e.uuid(), x, cy - FACE / 2, FACE);
                        x -= FACE_GAP;
                        shown++;
                    }
                    return shown == 0 ? 0 : right - x - FACE_GAP;
                })
                .withHeaderAction(Sprites.REFRESH, I18n.get(ModLanguageData.Keys.LIBRARY_RELOAD),
                        () -> ClientCompanions.library().request(LibraryDesk.SKILL, LibraryDesk.RELOAD, new JsonObject()))
                .following(LibraryDesk.SKILL);
    }

    /** 悬停行体:技能名加它的说明。 */
    @Override
    protected List<Component> tooltip(ClientLibraries.Skill sk) {
        if (!nb(sk.description())) return null;
        return List.of(Component.literal(sk.name()), Nb.colored(sk.description(), HostThemeColors.current().textSecondary()));
    }
}
