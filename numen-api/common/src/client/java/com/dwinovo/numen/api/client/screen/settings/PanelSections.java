package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.owner.Libraries;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.List;

/** 不是条目库的那四个分区:外接大脑、语音输入、外观、权限。各包一个自己的面板,页只给位置、转事件。 */
final class PanelSections {

    private PanelSections() {}

    /** 外接大脑:我们当 MCP 服务器,把同伴交给外面的 AI 驱动。 */
    static final class Brain extends SectionPage {
        private final BrainPanel panel = new BrainPanel();

        Brain(Host host) {
            super(host);
        }

        @Override String title() { return I18n.get("numen.settings.nav.brain"); }

        @Override void entered() {
            ClientCompanions.library().ask(LibraryDesk.MCP_SERVER);
        }

        @Override protected void build() {
            panel.build(bodyX(), contentTop(), bodyW(), contentH());
        }

        @Override protected void drawContent(Frame f, NumenTheme.Colors c, int mouseX, int mouseY) {
            panel.render(f.surface(), c, mouseX, mouseY, clock());
            String tip = panel.tooltipAt(mouseX, mouseY);   // 图标钮悬停说的那句
            if (tip != null) host.tip(List.of(Component.literal(tip)), mouseX, mouseY);
        }

        @Override public boolean mouseClicked(double mx, double my, int button) { return built() && button == 0 && panel.mouseClicked(mx, my, button); }
        @Override public boolean mouseScrolled(double mx, double my, double amount) { return built() && panel.mouseScrolled(mx, my, amount); }
        @Override public boolean keyPressed(int keyCode, int modifiers) { return built() && panel.keyPressed(keyCode, modifiers); }
        @Override public boolean charTyped(char ch) { return built() && panel.charTyped(ch); }
    }

    /** 语音输入:服务商、key、型号、麦克风。每次进页从已存的配置重新填。 */
    static final class Stt extends SectionPage {
        private final SttPanel panel = new SttPanel();

        Stt(Host host) {
            super(host);
        }

        @Override String title() { return I18n.get(ModLanguageData.Keys.STT_NAV); }

        @Override void entered() {
            panel.reseed();
        }

        @Override protected void build() {
            panel.build(bodyX(), contentTop(), bodyW(), contentH(), viewport());
        }

        @Override protected void drawContent(Frame f, NumenTheme.Colors c, int mouseX, int mouseY) {
            panel.render(f.surface(), c, mouseX, mouseY, clock());
        }

        @Override public boolean mouseClicked(double mx, double my, int button) { return built() && button == 0 && panel.mouseClicked(mx, my, button); }
        @Override public boolean mouseScrolled(double mx, double my, double amount) { return built() && panel.mouseScrolled(mx, my, amount); }
        @Override public boolean keyPressed(int keyCode, int modifiers) { return built() && panel.keyPressed(keyCode, modifiers); }
        @Override public boolean charTyped(char ch) { return built() && panel.charTyped(ch); }
    }

    /** 外观:日间夜间、快捷对话提醒、主动性。 */
    static final class Theme extends SectionPage {
        private final ThemePanel panel;

        Theme(Host host) {
            super(host);
            this.panel = new ThemePanel(host::repaintPalette);
        }

        @Override String title() { return I18n.get("numen.settings.nav.theme"); }

        @Override protected void build() {
            panel.build(bodyX(), contentTop(), bodyW(), contentH());
        }

        @Override protected void drawContent(Frame f, NumenTheme.Colors c, int mouseX, int mouseY) {
            panel.render(f.surface(), c, mouseX, mouseY, clock());
        }

        @Override public boolean mouseClicked(double mx, double my, int button) { return built() && button == 0 && panel.mouseClicked(mx, my, button); }
        @Override public boolean mouseScrolled(double mx, double my, double amount) { return built() && panel.mouseScrolled(mx, my, amount); }
    }

    /** 权限:每只同伴的档位,加不用问的名单。每次进页一张新的面板(名单要最新的)。 */
    static final class Permission extends SectionPage {
        private PermissionPanel panel = new PermissionPanel();

        Permission(Host host) {
            super(host);
        }

        @Override String title() { return I18n.get("numen.settings.nav.permission"); }

        @Override protected String sharedNoteKey() { return ModLanguageData.Keys.SHARE_RULES_BY; }

        @Override void entered() {
            panel = new PermissionPanel();
            ClientCompanions.library().ask(Libraries.PERMISSION);
        }

        @Override LibraryListPanel.HeaderAction headerAction() {
            return built() ? panel.list().headerAction() : null;
        }

        @Override protected void build() {
            panel.build(bodyX(), contentTop(), bodyW(), contentH(), x, y, w, h);
        }

        @Override protected void drawContent(Frame f, NumenTheme.Colors c, int mouseX, int mouseY) {
            panel.render(f.surface(), c, mouseX, mouseY, clock());
        }

        @Override public boolean mouseClicked(double mx, double my, int button) {
            if (!built()) return false;
            return button == 0 ? panel.mouseClicked(mx, my, button) : panel.list().mouseClicked(mx, my, button);
        }
        @Override public boolean mouseScrolled(double mx, double my, double amount) { return built() && panel.mouseScrolled(mx, my, amount); }
        @Override public boolean keyPressed(int keyCode, int modifiers) { return built() && panel.keyPressed(keyCode, modifiers); }
    }
}
