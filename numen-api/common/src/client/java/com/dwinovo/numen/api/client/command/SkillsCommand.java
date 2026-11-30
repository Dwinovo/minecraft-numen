package com.dwinovo.numen.api.client.command;

import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.mind.Mount;
import net.minecraft.client.resources.language.I18n;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.ui.widget.SelectPanel;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /skills} —— 技能面板:这台电脑技能库里的一行一个,开关是"挂没挂在这只同伴身上",回车拨它;她挂着、库里却没有的排在后面标缺失。
 *
 * <p>与设置页的技能页<b>同源</b>:两边读的都是这台电脑上的技能表(库协议 {@code skill})与她的名单({@link CompanionView#mounted})。
 * 没有第二份状态,也就没有要对齐的东西。没对着哪一只(会话没有单一的主)时只列不拨。
 *
 * <p>对着一只分享来的同伴时,她的技能由创建者管理、在他的电脑上,这里看不到,面板只说这一件事。
 */
final class SkillsCommand implements PopupCommand {

    @Override
    public String name() {
        return "skills";
    }

    @Override
    public String description() {
        return I18n.get(Keys.CMD_SKILLS);
    }

    @Override
    public com.dwinovo.numen.api.client.ui.widget.Popup popup(CompanionView loop) {
        NumenRoster.Entry her = loop == null ? null : NumenRoster.instance().entry(loop.entityUuid());
        return new SelectPanel(her != null && her.sharedWith(ClientCompanions.viewer())
                ? new CreatorsSkillsPage(her) : new SkillsPage(loop != null && loop.hasBrain() ? loop : null));
    }

    /** 分享来的她:技能在创建者的电脑上,这里列不出来,只说明这一点(不能写成"没有技能")。 */
    private record CreatorsSkillsPage(NumenRoster.Entry her) implements SelectPanel.Page {

        @Override
        public String title() {
            return I18n.get(Keys.CMD_SKILLS_BY_CREATOR, her.creator().shown());
        }

        @Override
        public List<SelectPanel.Row> rows() {
            return List.of(new SelectPanel.Row(I18n.get(Keys.CMD_SKILLS_ELSEWHERE, her.creator().shown()), "", null));
        }

        @Override
        public boolean activate(int index) {
            return false;   // 她的技能由创建者管理,这里拨不动
        }
    }

    /** 面板内容。每次 {@link #rows} 都现问库与她的名单——设置页那边改了,这边下一帧就对。 */
    private record SkillsPage(CompanionView her) implements SelectPanel.Page {

        private List<ClientLibraries.Skill> skills() {
            return her == null ? ClientLibraries.skills() : ClientLibraries.skills(her.mounted(Mount.SKILLS));
        }

        @Override
        public String title() {
            return I18n.get(Keys.CMD_SKILLS_TITLE);
        }

        @Override
        public List<SelectPanel.Row> rows() {
            List<SelectPanel.Row> out = new ArrayList<>();
            for (ClientLibraries.Skill skill : skills()) {
                String desc = skill.missing() ? I18n.get(Keys.LIBRARY_MISSING)
                        : skill.description() == null || skill.description().isBlank() ? "" : skill.description();
                out.add(new SelectPanel.Row(skill.name(), desc,
                        her == null ? null : her.mounted(Mount.SKILLS).contains(skill.id())));
            }
            if (out.isEmpty()) {
                out.add(new SelectPanel.Row(I18n.get(Keys.CMD_SKILLS_EMPTY), I18n.get(Keys.CMD_SKILLS_EMPTY_HINT), null));
            }
            return out;
        }

        @Override
        public boolean activate(int index) {
            List<ClientLibraries.Skill> all = skills();
            if (her == null || index < 0 || index >= all.size()) {
                return false;   // 没对着哪一只,或空库时那条占位行:按了也没有东西可拨
            }
            EntryId id = all.get(index).id();
            her.mount(Mount.SKILLS, id, !her.mounted(Mount.SKILLS).contains(id));
            return true;
        }
    }
}
