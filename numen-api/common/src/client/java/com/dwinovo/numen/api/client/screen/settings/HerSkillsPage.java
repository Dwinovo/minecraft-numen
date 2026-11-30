package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.Scroller;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.Mount;
import net.minecraft.client.resources.language.I18n;

import java.util.List;
import java.util.UUID;

/**
 * 她带哪些技能(ADR ui 0009 第 3 点;从编辑同伴页的"技能"进来):库里的技能按来源分组,一行一个名字加开关,组头右边写"几个里带了几个";
 * 她名单上有、库里却没有的单独一组"缺失",可以移除。开关改的是她的名单({@link CompanionView#mount}),和技能详情页的"谁带着"、
 * 聊天页的 {@code /skills} 是同一份。
 *
 * <p>她是分享来的(大脑不在这台电脑上)时,这里只有一句话:她的技能由创建者管理。
 */
final class HerSkillsPage extends SettingsPage {

    private final UUID her;
    private final Scroller scroller = new Scroller();

    HerSkillsPage(Host host, UUID her) {
        super(host);
        this.her = her;
    }

    @Override
    protected void build() {}

    @Override
    protected void draw(Frame f) {
        NumenRoster.Entry entry = NumenRoster.instance().entry(her);
        String name = entry == null ? "" : entry.name();
        PageKit.phead(f, x, y, w, name, I18n.get("numen.settings.nav.skills"), host::pop);
        int gx = bodyX(), gw = bodyW();
        int cy = scroller.begin(f, x, y + PageKit.HEAD_H, w, h - PageKit.HEAD_H);
        CompanionView view = ClientCompanions.getOrCreate(her);
        if (!view.hasBrain()) {
            // 分享来的:她用的是创建者的那一份,这里改不了
            String by = entry == null ? "" : entry.creator().shown();
            cy += 10 + PageKit.paragraph(f, gx + 1, cy + 10, gw - 2, I18n.get(ModLanguageData.Keys.SHARE_SKILLS_BY, name, by), f.pal().text2());
            scroller.end(f, cy + 10);
            return;
        }
        List<ClientLibraries.Skill> all = ClientLibraries.skills(view.mounted(Mount.SKILLS));
        List<ClientLibraries.Skill> library = all.stream().filter(sk -> !sk.missing()).toList();
        for (SkillSources.Source src : SkillSources.of(library)) {
            List<ClientLibraries.Skill> mine = library.stream().filter(sk -> sk.id().namespace().equals(src.namespace())).toList();
            long on = mine.stream().filter(sk -> SkillSources.carries(her, sk.id())).count();
            String count = I18n.get(ModLanguageData.Keys.SKILL_COUNT, on, mine.size());
            f.text(count, gx + gw - 1 - f.surface().textWidth(count), cy + PageKit.GROUP_TITLE_TOP, f.pal().text3());
            cy += PageKit.groupTitle(f, gx, cy, src.title());
            int top = cy;
            for (int i = 0; i < mine.size(); i++) {
                ClientLibraries.Skill sk = mine.get(i);
                boolean carried = SkillSources.carries(her, sk.id());
                cy += PageKit.toggleRow(f, "her:" + sk.base().id(), gx, cy, gw, 0, sk.name(), null, carried, RowPlace.of(i, mine.size()),
                        LibrarySection.nb(sk.description()) ? sk.description() : null,
                        () -> SkillSources.carry(her, sk.id(), !carried));
            }
            PageKit.groupFrame(f, gx, top, gw, cy - top);
        }
        List<ClientLibraries.Skill> missing = all.stream().filter(ClientLibraries.Skill::missing).toList();
        if (!missing.isEmpty()) {
            cy += PageKit.groupTitle(f, gx, cy, I18n.get(ModLanguageData.Keys.SKILL_MISSING_GROUP));
            int top = cy;
            for (int i = 0; i < missing.size(); i++) {
                ClientLibraries.Skill sk = missing.get(i);
                int rowY = cy;
                cy += PageKit.navRow(f, "her:gone:" + sk.base().id(), gx, cy, gw, null, sk.name(),
                        I18n.get(ModLanguageData.Keys.LIBRARY_MISSING), null, false, RowPlace.of(i, missing.size()), null);
                PageKit.smallButton(f, "her:drop:" + sk.base().id(), gx + gw - 7, rowY, cy - rowY,
                        I18n.get(ModLanguageData.Keys.SKILL_REMOVE), () -> SkillSources.carry(her, sk.id(), false));
            }
            PageKit.groupFrame(f, gx, top, gw, cy - top);
        }
        scroller.end(f, cy + 10);
    }
}
