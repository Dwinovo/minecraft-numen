package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.Scroller;
import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.resources.language.I18n;

import java.util.List;

/**
 * 一个技能的详情(从技能库点进来):它的说明、命令怎么打、从哪来,以及"谁带着"——这台电脑上每只同伴一行开关。
 * 开关改的是她的名单,和她自己的技能页是同一份({@link SkillSources#carry})。
 */
final class SkillDetailPage extends SettingsPage {

    private static final int FACE = 12;

    private final String parent;
    private final ClientLibraries.Skill skill;
    private final Scroller scroller = new Scroller();

    SkillDetailPage(Host host, String parent, ClientLibraries.Skill skill) {
        super(host);
        this.parent = parent;
        this.skill = skill;
    }

    @Override
    protected void build() {}

    @Override
    protected void draw(Frame f) {
        PageKit.phead(f, x, y, w, parent, skill.name(), host::pop);
        int gx = bodyX(), gw = bodyW();
        int cy = scroller.begin(f, x, y + PageKit.HEAD_H, w, h - PageKit.HEAD_H);

        cy += PageKit.groupTitle(f, gx, cy, I18n.get(ModLanguageData.Keys.SKILL_ABOUT));
        String about = LibrarySection.nb(skill.description()) ? skill.description() : I18n.get("numen.skill.no_desc");
        cy += PageKit.paragraph(f, gx + 1, cy, gw - 2, about, f.pal().text2()) + 8;

        int top = cy;
        cy += PageKit.navRow(f, "skill:command", gx, cy, gw, null, I18n.get(ModLanguageData.Keys.SKILL_COMMAND), null,
                "/" + skill.name(), false, RowPlace.FIRST, null);
        cy += PageKit.navRow(f, "skill:source", gx, cy, gw, null, I18n.get(ModLanguageData.Keys.SKILL_SOURCE), null,
                SkillSources.title(skill), false, RowPlace.LAST, null);
        PageKit.groupFrame(f, gx, top, gw, cy - top);

        List<NumenRoster.Entry> companions = SkillSources.companions();
        if (!companions.isEmpty()) {
            cy += PageKit.groupTitle(f, gx, cy, I18n.get(ModLanguageData.Keys.SKILL_CARRIED_BY));
            top = cy;
            for (int i = 0; i < companions.size(); i++) {
                NumenRoster.Entry e = companions.get(i);
                boolean on = SkillSources.carries(e.uuid(), skill.id());
                int rowY = cy;
                cy += PageKit.toggleRow(f, "skill:by:" + e.uuid(), gx, cy, gw, FACE, e.name(), null, on, RowPlace.of(i, companions.size()), null,
                        () -> SkillSources.carry(e.uuid(), skill.id(), !on));
                SkillSources.face(f.surface(), e.uuid(), gx + 7, rowY + (PageKit.ROW_H - FACE) / 2, FACE);
            }
            PageKit.groupFrame(f, gx, top, gw, cy - top);
        }
        scroller.end(f, cy + 10);
    }
}
