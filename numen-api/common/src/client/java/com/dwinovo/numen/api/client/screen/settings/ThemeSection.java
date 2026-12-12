package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.widget.Slider;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.resources.language.I18n;

import java.util.List;

/**
 * 外观分区,照原型成组:第一组是日间夜间(分段钮,点了当场切换并记下,屏幕重读调色板)与减少动效的开关;第二组是快捷对话提醒的开关与
 * 主动性的滑条,组下面一段灰字说主动性是什么。
 */
final class ThemeSection extends SectionPage {

    /** 滑条的宽上限,与它右边留给读数的宽。 */
    private static final int SLIDER_W = 120;
    private static final int READOUT_W = 16;

    /** 滑条要接拖动,是个控件;它每帧摆到自己那一行上。 */
    private final UiRoot ui = new UiRoot();
    // 主动性:她多久把攒下的世界变化说一次。这是"及时性"的旋钮,不是"话多话少"——拉小知道得及时、token 烧得快,拉大知道得晚、省。
    private final Slider initiative = ui.add(new Slider(EventQueue.MIN_LEVEL, EventQueue.MAX_LEVEL, 1, ClientLibraries.initiative(),
            v -> ClientLibraries.setInitiative((int) v), v -> String.valueOf((int) v)));

    ThemeSection(Host host) {
        super(host);
    }

    @Override String title() { return I18n.get("numen.settings.nav.theme"); }

    @Override void entered() {
        initiative.setValue(ClientLibraries.initiative());
    }

    @Override protected void build() {}

    @Override protected void drawContent(Frame f, NumenTheme.Colors c, int mouseX, int mouseY) {
        int gx = bodyX(), gw = bodyW(), cy = contentTop();

        // 日间与夜间:名字与 ☰ 菜单里同一份语言键
        List<String> names = UiTheme.ALL.stream().map(t -> I18n.get(t.isDark() ? "numen.menu.night" : "numen.menu.day")).toList();
        int top = cy;
        cy += PageKit.segmentRow(f, "theme:mode", gx, cy, gw, I18n.get(ModLanguageData.Keys.THEME_MODE), names, null,
                UiTheme.ALL.indexOf(UiTheme.current()), RowPlace.FIRST, null, pick -> {
                    UiTheme.select(UiTheme.ALL.get(pick).id());
                    host.repaintPalette();   // 屏幕的调色板重读新主题
                });
        cy += PageKit.toggleRow(f, "theme:motion", gx, cy, gw, 0, I18n.get(ModLanguageData.Keys.THEME_REDUCED_MOTION),
                I18n.get(ModLanguageData.Keys.THEME_REDUCED_MOTION_ABOUT), ClientPrefs.reducedMotion(), RowPlace.LAST, null,
                () -> ClientPrefs.setReducedMotion(!ClientPrefs.reducedMotion()));
        PageKit.groupFrame(f, gx, top, gw, cy - top);

        cy += PageKit.GROUP_GAP;
        top = cy;
        // 快捷对话提醒(默认开:准星指着同伴时浮"按 [键] 对话")
        cy += PageKit.toggleRow(f, "theme:hint", gx, cy, gw, 0, I18n.get(ModLanguageData.Keys.THEME_TALK_HINT), null,
                ClientPrefs.talkHint(), RowPlace.FIRST, null, () -> ClientPrefs.setTalkHint(!ClientPrefs.talkHint()));
        int sliderW = Math.min(SLIDER_W, gw / 2);
        int rowY = cy;
        cy += PageKit.row(f, gx, cy, gw, I18n.get(ModLanguageData.Keys.THEME_INITIATIVE), null, sliderW + READOUT_W, RowPlace.LAST);
        initiative.setBounds(gx + gw - PageKit.ROW_PAD_X - READOUT_W - sliderW,
                NumenStyle.centerIn(rowY, PageKit.ROW_H, NumenStyle.CONTROL_H), sliderW, NumenStyle.CONTROL_H);
        ui.render(f.surface(), c, mouseX, mouseY, clock());
        PageKit.groupFrame(f, gx, top, gw, cy - top);
        PageKit.paragraph(f, gx + 2, cy + 5, gw - 4, I18n.get(ModLanguageData.Keys.THEME_INITIATIVE_HINT), f.pal().text3());
    }

    @Override public boolean mouseClicked(double mx, double my, int button) { return built() && ui.mouseClicked(mx, my, button); }
    @Override public boolean mouseDragged(double mx, double my, double dx, double dy) { return built() && ui.mouseDragged(mx, my, dx, dy); }
    @Override public boolean mouseReleased(double mx, double my, int button) { return built() && ui.mouseReleased(mx, my, button); }
}
