package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.resources.language.I18n;

import java.util.List;
import java.util.function.Supplier;

/**
 * 一个技能的详情(从技能库点进来):条目页({@link EntryPage})加上"谁带着"——这台电脑上每只同伴一行开关。
 * 开关改的是她的名单,和她自己的技能页是同一份({@link SkillSources#carry})。
 */
final class SkillDetailPage extends EntryPage {

    private static final int FACE = 12;

    private final ClientLibraries.Skill skill;

    SkillDetailPage(Host host, String parent, ClientLibraries.Skill skill, Supplier<List<Line>> lines) {
        super(host, parent, skill.base().name(), I18n.get(ModLanguageData.Keys.ENTRY_ABOUT),
                LibrarySection.nb(skill.description()) ? skill.description() : I18n.get("numen.skill.no_desc"), lines);
        this.skill = skill;
    }

    @Override
    protected int more(Frame f, int gx, int cy, int gw) {
        List<NumenRoster.Entry> companions = SkillSources.companions();
        if (companions.isEmpty()) {
            return cy;
        }
        cy += PageKit.groupTitle(f, gx, cy, I18n.get(ModLanguageData.Keys.SKILL_CARRIED_BY));
        int top = cy;
        for (int i = 0; i < companions.size(); i++) {
            NumenRoster.Entry e = companions.get(i);
            boolean on = SkillSources.carries(e.uuid(), skill.id());
            int rowY = cy;
            cy += PageKit.toggleRow(f, "skill:by:" + e.uuid(), gx, cy, gw, FACE, e.name(), null, on, RowPlace.of(i, companions.size()), null,
                    () -> SkillSources.carry(e.uuid(), skill.id(), !on));
            SkillSources.face(f.surface(), e.uuid(), gx + 7, rowY + (PageKit.ROW_H - FACE) / 2, FACE);
        }
        PageKit.groupFrame(f, gx, top, gw, cy - top);
        return cy;
    }
}
