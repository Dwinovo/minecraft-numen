package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.screen.Nb;
import com.dwinovo.numen.api.client.ui.mc.Sprites;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.mind.Mount;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.UUID;

/**
 * 技能:Numen 与各插件随包带来的和自己放进去的在同一张表里,能重扫;技能是目录,改它拿编辑器改文件。面板对着一只同伴时,行尾的开关是
 * "挂没挂在她身上",她挂着、库里却没有的排在后面标缺失;没对着哪一只、或对着的是分享来的(她的大脑不在这台电脑上)时只列不拨。
 */
final class SkillsSection extends LibrarySection<ClientLibraries.Skill> {

    SkillsSection(Host host) {
        super(host);
    }

    @Override
    String title() {
        return I18n.get("numen.settings.nav.skills");
    }

    @Override
    protected String sharedNoteKey() {
        return ModLanguageData.Keys.SHARE_SKILLS_BY;
    }

    @Override
    protected void ask() {
        ClientCompanions.library().ask(LibraryDesk.SKILL);
    }

    @Override
    protected LibraryListPanel<ClientLibraries.Skill> makeList() {
        UUID her = host.uuid();
        LibraryListPanel<ClientLibraries.Skill> list = new LibraryListPanel<ClientLibraries.Skill>(
                () -> her == null ? ClientLibraries.skills()
                        : ClientLibraries.skills(ClientCompanions.getOrCreate(her).mounted(Mount.SKILLS)),
                sk -> {
                    String desc = sk.missing() ? I18n.get(ModLanguageData.Keys.LIBRARY_MISSING)
                            : nb(sk.description()) ? sk.description() : I18n.get("numen.skill.no_desc");
                    return new LibraryListPanel.Row(sk.name(), sk.missing() ? desc : meta(sk.base(), desc), false, null);
                },
                null, null, null)
                .withList(null, "numen.skill.empty", null)
                .withMenu(sk -> sk.missing() ? List.of() : updateMenu(LibraryDesk.SKILL, sk.base()))
                // 往技能目录里放了新的,↻ 重扫
                .withHeaderAction(Sprites.REFRESH, I18n.get(ModLanguageData.Keys.LIBRARY_RELOAD),
                        () -> ClientCompanions.library().request(LibraryDesk.SKILL, LibraryDesk.RELOAD, new JsonObject()))
                .following(LibraryDesk.SKILL);
        if (her != null && ClientCompanions.getOrCreate(her).hasBrain()) {
            list.withRowToggle(
                    sk -> ClientCompanions.getOrCreate(her).mounted(Mount.SKILLS).contains(sk.id()),
                    sk -> ClientCompanions.getOrCreate(her).mount(Mount.SKILLS, sk.id(),
                            !ClientCompanions.getOrCreate(her).mounted(Mount.SKILLS).contains(sk.id())));
        }
        return list;
    }

    /** 悬停行体:技能名加完整的说明(行里被截过)。 */
    @Override
    protected List<Component> tooltip(ClientLibraries.Skill sk) {
        if (sk.description() == null) return null;
        return List.of(Component.literal(sk.name()), Nb.colored(sk.description(), HostThemeColors.current().textSecondary()));
    }
}
