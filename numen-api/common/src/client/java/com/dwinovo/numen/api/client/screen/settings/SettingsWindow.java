package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.screen.settings.SettingsView.Section;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.Scissors;
import com.dwinovo.numen.api.client.ui.part.SideNav;
import com.dwinovo.numen.api.client.ui.widget.DialogBox;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 设置窗口(ADR ui 0009):盖在当时那一页上的一张不透明的面,左边一列分区常驻,右边是分区的内容。
 * 这里只管窗口摆在哪、出没、左边那一列、右上角的图标钮与 ×;右边画什么是 {@link SettingsView} 的事——它以为的"面板"就是右半边。
 *
 * <p>窗口比面板四边各缩一圈;缩完放不下左边那一列时铺满面板。外壳与确认卡、别的卡是同一个({@link DialogBox})。
 */
public final class SettingsWindow {

    /** 窗口离面板的边:左右、上下。 */
    private static final int INSET_X = 12;
    private static final int INSET_Y = 9;
    /** 右上角图标钮的边长,与它离窗口右上角的距离。 */
    private static final int BUTTON = 18;
    private static final int BUTTON_INSET = 5;

    /** 左边那一列的三组:她们用的、能力、这台电脑。 */
    private static final Section[][] GROUPS = {
            {Section.PROVIDER, Section.PERSONA, Section.SKILLS, Section.VOICE},
            {Section.PERMISSION, Section.MCP, Section.PLUGINS, Section.BRAIN},
            {Section.STT, Section.THEME}};

    private final SettingsView.Host screen;
    private final SettingsView view;
    private final SideNav nav = new SideNav();
    private final Frame frame = new Frame(ClientPrefs::motion);
    private final DialogBox box = new DialogBox();

    public SettingsWindow(SettingsView.Host screen) {
        this.screen = screen;
        this.view = new SettingsView(new Pane());
    }

    /** 右半边:分区内容的宿主。几何是右半边的,别的原样交给屏幕。 */
    private final class Pane implements SettingsView.Host {
        @Override public <T extends AbstractWidget> T add(T w) { return screen.add(w); }
        @Override public void rebuild() { screen.rebuild(); }
        @Override public void focus(AbstractWidget w) { screen.focus(w); }
        @Override public Font font() { return screen.font(); }
        @Override public int left() { return x() + SideNav.WIDTH; }
        @Override public int top() { return y(); }
        @Override public int panelW() { return w() - SideNav.WIDTH; }
        @Override public int panelH() { return h(); }
        @Override public int railX() { return x(); }
        @Override public UUID uuid() { return screen.uuid(); }
        @Override public void back() { screen.back(); }
        @Override public void tip(List<Component> lines, int tx, int ty) { screen.tip(lines, tx, ty); }
        @Override public void repaintPalette() { screen.repaintPalette(); }
    }

    // ---- 摆在哪 ----

    private List<List<SideNav.Item>> groups() {
        List<String> labels = SettingsView.navLabels();
        List<List<SideNav.Item>> out = new ArrayList<>();
        for (Section[] group : GROUPS) {
            List<SideNav.Item> items = new ArrayList<>();
            for (Section sec : group) {
                items.add(new SideNav.Item(sec.name(), SettingsView.iconOf(sec), labels.get(sec.ordinal())));
            }
            out.add(items);
        }
        return out;
    }

    /** 缩一圈之后放不下左边那一列:铺满面板。 */
    private boolean fills() {
        return screen.panelH() - 2 * INSET_Y < SideNav.heightFor(groups());
    }

    private int x() { return screen.left() + (fills() ? 0 : INSET_X); }
    private int y() { return screen.top() + (fills() ? 0 : INSET_Y); }
    private int w() { return screen.panelW() - (fills() ? 0 : 2 * INSET_X); }
    private int h() { return screen.panelH() - (fills() ? 0 : 2 * INSET_Y); }

    private boolean contains(double mx, double my) {
        return mx >= x() && mx < x() + w() && my >= y() && my < y() + h();
    }

    // ---- 出没 ----

    /** 打开:停在上次那个分区,向库要一遍最新的表。 */
    public void show() {
        box.show();
        view.select(view.section());
    }

    public void hide() {
        box.hide();
    }

    /** 推进出没的过渡;返回 {@code false} = 已经关完,这一帧不用画。 */
    public boolean advance(long nowMs) {
        return box.advance(nowMs);
    }

    public void openVoice() {
        view.select(Section.VOICE);
    }

    public void openPermission() {
        view.select(Section.PERMISSION);
    }

    // ---- 画 ----

    /** @param live 这一帧窗口接不接指针(上面盖着卡、或正在淡出时不接) */
    public void render(GuiGraphics g, int mouseX, int mouseY, boolean live) {
        long now = System.currentTimeMillis();
        IDrawSurface s = new McDrawSurface(g, screen.font());
        box.paint(s, HostThemeColors.current(), screen.left(), screen.top(), screen.panelW(), screen.panelH(), x(), y(), w(), h());
        float a = box.card();
        if (a < 0.02f) return;   // 淡到几乎看不见就不画字:不透明度极低的字原版当不透明画
        boolean pointed = live && box.shown();
        int mx = pointed ? mouseX : -10000, my = pointed ? mouseY : -10000;
        PanelPalette pal = PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT);
        s.pushAlpha(a);
        Scissors.enable(g, x(), y(), x() + w(), y() + h());
        view.render(g, mx, my);
        frame.begin(s, pal, mx, my, now);
        nav.render(frame, I18n.get("numen.tab.settings"), groups(), view.section().name(), x(), y(), SideNav.WIDTH, h(),
                id -> view.select(Section.valueOf(id)));
        int bx = x() + w() - BUTTON_INSET - BUTTON, by = y() + BUTTON_INSET;
        iconButton("win:close", "x", bx, by, screen::back, null);
        var action = view.headerAction();
        if (action != null) {
            iconButton("win:action", action.icon(), bx - BUTTON - 3, by, action.run(), action.tooltip());
        }
        g.disableScissor();
        view.renderCard(g, mx, my);
        s.popAlpha();
        String tip = frame.tipAt(mx, my);
        if (tip != null) screen.tip(List.of(Component.literal(tip)), mouseX, mouseY);
    }

    /** 页头里的图标钮(原型的 .sbtn):18 的格,指着时一层 s1、图标亮一档。 */
    private void iconButton(String key, String icon, int bx, int by, Runnable run, String tip) {
        PanelPalette pal = frame.pal();
        float hv = frame.hover(key, frame.over(bx, by, BUTTON, BUTTON));
        frame.surface().roundRect(bx, by, BUTTON, BUTTON, NumenStyle.R_BUTTON, PanelPalette.fade(pal.s1(), hv), 0, 0f);
        frame.icon(icon, bx + 4, by + 4, 10, NumenStyle.mixColor(pal.text2(), pal.text(), hv), 0f);
        frame.hit(bx, by, BUTTON, BUTTON, run, tip);
    }

    /** 分区自己压在真输入框之上的那一层(占位字、表单里展开的下拉)。 */
    public void renderOverlays(GuiGraphics g, int mouseX, int mouseY) {
        view.renderOverlays(g, mouseX, mouseY);
    }

    // ---- 事件 ----

    public boolean mouseClicked(double mx, double my, int button) {
        if (view.formActive()) return view.mouseClicked(mx, my, button);   // 表单在场:只有表单接
        if (button == 0 && frame.click(mx, my)) return true;
        if (!contains(mx, my)) {
            if (button == 0) screen.back();   // 点窗口外面:关
            return true;
        }
        return view.mouseClicked(mx, my, button);
    }

    public boolean mouseScrolledEarly(double mx, double my, double amount) {
        return frame.scroll(mx, my, amount) || view.mouseScrolledEarly(mx, my, amount);
    }

    public boolean mouseDragged(double mx, double my, double dx, double dy) {
        return view.mouseDragged(mx, my, dx, dy);
    }

    public boolean mouseReleased(double mx, double my, int button) {
        return view.mouseReleased(mx, my, button);
    }

    public boolean keyPressed(int keyCode, int modifiers) {
        return view.keyPressed(keyCode, modifiers);
    }

    public boolean charTyped(char ch) {
        return view.charTyped(ch);
    }

    public boolean formActive() {
        return view.formActive();
    }

    public boolean cancelForm() {
        return view.cancelForm();
    }

    public void buildWidgets() {
        view.buildWidgets();
    }

    public void clearWidgets() {
        view.clearWidgets();
    }
}
