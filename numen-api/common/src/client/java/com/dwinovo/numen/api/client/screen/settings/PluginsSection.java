package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.screen.Nb;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.owner.Libraries;
import com.dwinovo.numen.api.plugin.ClientMods;
import com.dwinovo.numen.api.platform.Services;
import com.dwinovo.numen.api.plugin.PluginRoster;
import com.dwinovo.numen.api.plugin.TargetMod;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 插件:随 Numen 内嵌的、单独安装的与脚本里写的三节,人人看得到;开关只有管理员与房主有(服务端按每行的 {@code toggle} 说了算)。
 * 开关当场生效;只有登记时声明了卸下要重启的插件,翻过之后那一行写明"重启后生效",状态仍是此刻的样子。
 */
final class PluginsSection extends LibrarySection<ClientLibraries.Plugin> {

    PluginsSection(Host host) {
        super(host);
    }

    @Override
    String title() {
        return I18n.get(ModLanguageData.Keys.PLUGIN_NAV);
    }

    @Override
    protected void ask() {
        ClientCompanions.library().ask(Libraries.PLUGIN);
    }

    @Override
    protected LibraryListPanel<ClientLibraries.Plugin> makeList() {
        String about = I18n.get(ModLanguageData.Keys.PLUGIN_ABOUT);
        return new LibraryListPanel<ClientLibraries.Plugin>(
                ClientLibraries::plugins,
                p -> new LibraryListPanel.Row(p.name(), meta(p), broken(p), null, p.toggle()),
                null, null, null)
                .withSections(p -> p.source().name(), () -> List.of(
                        new LibraryListPanel.Section(PluginRoster.Source.BUNDLED.name(),
                                I18n.get(ModLanguageData.Keys.PLUGIN_BUNDLED), about, null, null, false),
                        new LibraryListPanel.Section(PluginRoster.Source.JAR.name(),
                                I18n.get(ModLanguageData.Keys.PLUGIN_JAR), about, null, null, false),
                        new LibraryListPanel.Section(PluginRoster.Source.SCRIPT.name(),
                                I18n.get(ModLanguageData.Keys.PLUGIN_SCRIPT), about, null, null, false)))
                .withRowToggle(p -> !p.disabled(), p -> {
                    JsonObject body = new JsonObject();
                    body.addProperty("id", p.id());
                    ClientCompanions.library().request(Libraries.PLUGIN, p.disabled() ? Libraries.ENABLE : Libraries.DISABLE, body);
                })
                .following(Libraries.PLUGIN);
    }

    /** 说明行:开关要重启才对得上时先说"重启后生效"(行窄会被截,要紧的放前面),再是此刻的状态与版本。 */
    private static String meta(ClientLibraries.Plugin p) {
        List<String> parts = new ArrayList<>();
        if (p.pending()) parts.add(I18n.get(ModLanguageData.Keys.PLUGIN_RESTART));
        parts.add(status(p));
        if (nb(p.version())) parts.add(p.version());
        return String.join(" · ", parts);
    }

    private static String status(ClientLibraries.Plugin p) {
        return switch (p.status()) {
            case LOADED -> switch (here(p)) {
                case FITS -> I18n.get(ModLanguageData.Keys.PLUGIN_LOADED);
                case ABSENT -> I18n.get(ModLanguageData.Keys.PLUGIN_CLIENT_ABSENT, p.target());
                case TOO_OLD -> tooOld(p.target(), ClientMods.target(p.id()).minVersion(), Services.platform().modVersion(p.target()));
            };
            case DISABLED -> I18n.get(ModLanguageData.Keys.PLUGIN_DISABLED);
            case TARGET_TOO_OLD -> tooOld(p.target(), p.requires(), p.targetVersion());
            case FAILED -> I18n.get(ModLanguageData.Keys.PLUGIN_FAILED);
        };
    }

    /** 目标模组只在客户端的联动:服务端把它装好了,这台电脑上的目标模组接不接得上由这台客户端自己答;别的联动服务端已经答了。 */
    private static TargetMod.Fit here(ClientLibraries.Plugin p) {
        TargetMod target = p.clientMod() ? ClientMods.target(p.id()) : null;
        return target == null ? TargetMod.Fit.FITS : target.fit();
    }

    private static String tooOld(String target, String wanted, String installed) {
        return I18n.get(ModLanguageData.Keys.PLUGIN_TARGET_TOO_OLD, target, wanted, installed);
    }

    /** 装着却用不了,要人去处理的:标成出错的颜色。没装目标模组、自己关掉的不算。 */
    private static boolean broken(ClientLibraries.Plugin p) {
        return switch (p.status()) {
            case FAILED, TARGET_TOO_OLD -> true;
            case LOADED -> here(p) == TargetMod.Fit.TOO_OLD;
            case DISABLED -> false;
        };
    }

    /** 悬停一行说全:谁做的、联动谁、这一次的状态与原因、它加了什么。 */
    @Override
    protected List<Component> tooltip(ClientLibraries.Plugin p) {
        NumenTheme.Colors c = HostThemeColors.current();
        int dim = c.textSecondary();
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal(p.name()));
        if (nb(p.version())) lines.add(Nb.colored(I18n.get(ModLanguageData.Keys.PLUGIN_VERSION, p.version()), dim));
        if (!p.authors().isEmpty()) {
            lines.add(Nb.colored(I18n.get(ModLanguageData.Keys.PLUGIN_AUTHORS, String.join(", ", p.authors())), dim));
        }
        if (nb(p.target())) lines.add(Nb.colored(I18n.get(ModLanguageData.Keys.PLUGIN_TARGET, p.target()), dim));
        lines.add(Nb.colored(status(p), broken(p) ? c.danger() : dim));
        if (nb(p.reason())) lines.add(Nb.colored(p.reason(), c.danger()));
        if (p.pending()) lines.add(Nb.colored(I18n.get(ModLanguageData.Keys.PLUGIN_RESTART), dim));
        List<String> adds = new ArrayList<>();
        p.adds().forEach((kind, n) -> adds.add(I18n.get(ModLanguageData.Keys.pluginAdds(kind), n)));
        if (!adds.isEmpty()) lines.add(Nb.colored(String.join(" · ", adds), dim));
        return lines;
    }
}
