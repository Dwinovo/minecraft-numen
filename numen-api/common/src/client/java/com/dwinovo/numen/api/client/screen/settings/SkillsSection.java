package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.client.ClientMachines;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.EntryWords;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.hud.NumenHudToasts;
import com.dwinovo.numen.api.client.screen.Nb;
import com.dwinovo.numen.api.client.skin.FolderOpener;
import com.dwinovo.numen.api.client.ui.NumenToasts;
import com.dwinovo.numen.api.client.ui.mc.Sprites;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.library.NotLoaded;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 技能库(ADR ui 0009 第 3 点):这台电脑上加载了哪些技能,按来源分组,一行一个名字;行尾是带着它的同伴的脸,点进去是这个技能的详情
 * ({@link SkillDetailPage})。最后一组是放在那儿却没加载的,各写原因,点进去写明它在哪;没有就不出现。这里没有"挂没挂"的开关——她带哪些
 * 在她自己的技能页({@link HerSkillsPage}),或详情页的"谁带着"。技能是目录,改它拿编辑器改文件(插件带的先复制成自己的);往目录里放了新的,
 * 页头右端的 ↻ 重扫。
 */
final class SkillsSection extends LibrarySection<ClientLibraries.Skill> {

    /** 行尾那排脸的边长、间距,最多画几张。 */
    private static final int FACE = 10;
    private static final int FACE_GAP = 2;
    private static final int FACES_MAX = 4;

    /** "加载失败"那一组的节 id;来源的节用插件的名字空间,主人自己的是空串。 */
    private static final String NOT_LOADED = "!";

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
    }

    /** 加载了的和没加载的都是这张表里的行。 */
    private static List<ClientLibraries.Skill> rows() {
        List<ClientLibraries.Skill> rows = new ArrayList<>(ClientLibraries.skills());
        rows.addAll(ClientLibraries.notLoadedSkills());
        return rows;
    }

    @Override
    protected LibraryListPanel<ClientLibraries.Skill> makeList() {
        return new LibraryListPanel<ClientLibraries.Skill>(
                SkillsSection::rows,
                sk -> sk.base().id(),
                sk -> sk.problem() == null ? new LibraryListPanel.Row(sk.base().name(), null, false, null)
                        : new LibraryListPanel.Row(sk.base().name(),
                                EntryWords.source(sk.base().source()) + " · " + reason(sk.problem()), true, null))
                .withOpen(this::open)
                .withSections(sk -> sk.problem() != null ? NOT_LOADED : nv(sk.base().source()), () -> {
                    List<LibraryListPanel.Section> sections = new ArrayList<>();
                    for (SkillSources.Source src : SkillSources.of(ClientLibraries.skills())) {
                        sections.add(new LibraryListPanel.Section(nv(src.source()), src.title(), null, null, null, false));
                    }
                    if (!sections.isEmpty()) {
                        var last = sections.remove(sections.size() - 1);
                        sections.add(new LibraryListPanel.Section(last.id(), last.title(),
                                I18n.get(ModLanguageData.Keys.SKILL_LIBRARY_NOTE), null, null, false));
                    } else if (ClientLibraries.notLoadedSkills().isEmpty()) {
                        // 库是空的:留一节说"还没有技能"
                        sections.add(new LibraryListPanel.Section("", null, null, I18n.get("numen.skill.empty"), null, true));
                    }
                    sections.add(new LibraryListPanel.Section(NOT_LOADED,
                            I18n.get(ModLanguageData.Keys.SKILL_NOT_LOADED), null, null, null, false));
                    return sections;
                })
                .withRowTail((s, sk, right, cy) -> {
                    // 带着它的同伴的脸,从右往左排
                    if (sk.problem() != null) return 0;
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

    private void open(ClientLibraries.Skill sk) {
        host.push(sk.problem() == null
                ? new SkillDetailPage(host, title(), sk, () -> lines(sk))
                : new EntryPage(host, title(), sk.base().name(), I18n.get(ModLanguageData.Keys.SKILL_NOT_LOADED),
                        reason(sk.problem()) + "\n" + I18n.get(ModLanguageData.Keys.LIBRARY_FOLDER_AT, sk.problem().path()), () -> lines(sk)));
    }

    /** 条目页上的行:加载了的写明命令,插件带来的能复制,主人自己的能打开文件夹、能删。 */
    private List<EntryPage.Line> lines(ClientLibraries.Skill sk) {
        ClientLibraries.Base b = sk.base();
        List<EntryPage.Line> out = new ArrayList<>();
        if (sk.problem() == null) {
            out.add(EntryPage.Line.fact("command", I18n.get(ModLanguageData.Keys.SKILL_COMMAND), "/" + sk.skill()));
        }
        out.add(sourceLine(b));
        if (b.own()) {
            out.add(EntryPage.Line.action("folder", I18n.get(ModLanguageData.Keys.SKIN_OPEN_FOLDER), () -> openFolder(sk)));
            out.add(deleteLine(LibraryDesk.SKILL, b, ModLanguageData.Keys.SKILL_DELETE_CONFIRM));
        } else if (sk.problem() == null) {
            out.add(copyLine(LibraryDesk.SKILL, b, id -> ClientLibraries.skills().stream()
                    .filter(own -> own.base().id().equals(id)).findFirst().ifPresent(this::open)));
        }
        return out;
    }

    /** 打开主人自己的这个技能的文件夹;这台设备打不开文件夹的(手机)说它在哪。 */
    private static void openFolder(ClientLibraries.Skill own) {
        Path dir = ClientMachines.get().library(SkillRegistry.KIND).shelf().pathOf(own.id());
        if (FolderOpener.available()) {
            FolderOpener.open(dir);
        } else {
            NumenHudToasts.push(NumenToasts.Severity.INFO, I18n.get(ModLanguageData.Keys.LIBRARY_FOLDER_AT, dir));
        }
    }

    private static String reason(NotLoaded missed) {
        return switch (missed.reason()) {
            case DUPLICATE -> I18n.get(ModLanguageData.Keys.SKILL_DUPLICATE, missed.winner());
            case NO_MARKER -> I18n.get(ModLanguageData.Keys.SKILL_NO_MARKER);
            case NO_NAME -> I18n.get(ModLanguageData.Keys.SKILL_NO_NAME);
            case NO_DESCRIPTION -> I18n.get(ModLanguageData.Keys.SKILL_NO_DESCRIPTION);
            case UNREADABLE -> I18n.get(ModLanguageData.Keys.SKILL_UNREADABLE);
            case MISPLACED -> I18n.get(ModLanguageData.Keys.SKILL_MISPLACED);
        };
    }

    /** 悬停行体:她叫它的全名加它的说明。 */
    @Override
    protected List<Component> tooltip(ClientLibraries.Skill sk) {
        if (!nb(sk.description())) return null;
        return List.of(Component.literal(sk.skill()), Nb.colored(sk.description(), HostThemeColors.current().textSecondary()));
    }
}
