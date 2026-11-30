package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.TextWrap;
import com.dwinovo.numen.api.client.ui.widget.Label;
import com.dwinovo.numen.api.client.ui.widget.Segmented;
import com.dwinovo.numen.api.client.ui.widget.Slider;
import com.dwinovo.numen.api.client.ui.widget.Toggle;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.util.List;

/**
 * 外观分区:日间夜间(一个分段钮,点了当场切换并记下,宿主重读调色板)、快捷对话提醒的开关、主动性的滑条。
 * 一行一项,左边名字、右边控件(见 {@link SettingsRows})。
 */
public final class ThemePanel {

    /** 滑条的宽上限,与它右边留给读数的宽。 */
    private static final int SLIDER_W = 120;
    private static final int READOUT_W = 16;

    private final UiRoot ui = new UiRoot();
    private final Runnable onThemeChanged;

    public ThemePanel(Runnable onThemeChanged) {
        this.onThemeChanged = onThemeChanged;
    }

    public void build(int x, int y, int w, int h) {
        ui.clear();
        var font = Minecraft.getInstance().font;
        int ry = y;

        // 日间与夜间:名字与 ☰ 菜单里同一份语言键
        List<String> names = UiTheme.ALL.stream().map(t -> I18n.get(t.isDark() ? "numen.menu.night" : "numen.menu.day")).toList();
        int segW = Segmented.widthFor(names, font::width);
        SettingsRows.label(ui, I18n.get("numen.settings.nav.theme"), x, ry, w - segW - 8);
        Segmented theme = ui.add(new Segmented(names, () -> UiTheme.ALL.indexOf(UiTheme.current()), pick -> {
            UiTheme.select(UiTheme.ALL.get(pick).id());
            onThemeChanged.run();   // 屏幕的调色板重读新主题
        }));
        theme.setBounds(x + w - segW, SettingsRows.controlY(ry, Segmented.H), segW, Segmented.H);
        ry += SettingsRows.ROW_H;
        SettingsRows.gap(ui, x, ry, w);
        ry += SettingsRows.GAP_H;

        // 快捷对话提醒(默认开:准星指着同伴时浮"按 [键] 对话")
        SettingsRows.label(ui, I18n.get(ModLanguageData.Keys.THEME_TALK_HINT), x, ry, w - Toggle.W - 8);
        Toggle hint = ui.add(new Toggle(ClientPrefs.talkHint(), ClientPrefs::setTalkHint));
        hint.setBounds(x + w - Toggle.W, SettingsRows.controlY(ry, Toggle.H), Toggle.W, Toggle.H);
        ry += SettingsRows.ROW_H;

        // 主动性:她多久把攒下的世界变化说一次。这是"及时性"的旋钮,不是"话多话少"——拉小知道得及时、token 烧得快,拉大知道得晚、省。
        int sliderW = Math.min(SLIDER_W, w / 2);
        SettingsRows.label(ui, I18n.get(ModLanguageData.Keys.THEME_INITIATIVE), x, ry, w - sliderW - READOUT_W - 8);
        Slider initiative = ui.add(new Slider(EventQueue.MIN_LEVEL, EventQueue.MAX_LEVEL, 1, ClientLibraries.initiative(),
                v -> ClientLibraries.setInitiative((int) v), v -> String.valueOf((int) v)));
        initiative.setBounds(x + w - READOUT_W - sliderW, SettingsRows.controlY(ry, NumenStyle.CONTROL_H), sliderW, NumenStyle.CONTROL_H);
        ry += SettingsRows.ROW_H;
        wrapped(I18n.get(ModLanguageData.Keys.THEME_INITIATIVE_HINT), x, ry, w);
    }

    /** 一段说明折进 {@code width} 宽,每行一个 {@link Label} 自上而下排(英文比中文长得多,放不下的字不能交给页面的裁剪框去切)。 */
    private void wrapped(String text, int lx, int ly, int width) {
        var font = Minecraft.getInstance().font;
        int lineH = font.lineHeight + 1;
        List<String> lines = TextWrap.wrap(text, width, font::width, 0);
        for (int i = 0; i < lines.size(); i++) {
            ui.add(new Label(lines.get(i), Label.Role.SECONDARY)).setBounds(lx, ly + i * lineH, width, 9);
        }
    }

    // ---- 宿主转发面 ----

    public void render(IDrawSurface s, NumenTheme.Colors c, int mouseX, int mouseY, long nowMs) {
        ui.render(s, c, mouseX, mouseY, nowMs);
    }

    public boolean mouseClicked(double mx, double my, int button) {
        return ui.mouseClicked(mx, my, button);
    }

    public boolean mouseScrolled(double mx, double my, double delta) {
        return ui.mouseScrolled(mx, my, delta);
    }
}
