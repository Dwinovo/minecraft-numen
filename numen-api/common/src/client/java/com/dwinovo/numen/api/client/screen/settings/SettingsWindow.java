package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.Scissors;
import com.dwinovo.numen.api.client.ui.page.PageStack;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.SideNav;
import com.dwinovo.numen.api.client.ui.widget.DialogBox;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * 设置窗口(ADR ui 0009):盖在当时那一页上的一张不透明的面,左边一列分区常驻,右边是一个页栈——分区页在栈底,
 * 表单是推进来的页。这里管窗口摆在哪、出没、左边那一列、右上角的图标钮与 ×、把事件交给栈顶那一页;每一页画什么是那一页的事。
 *
 * <p>窗口比面板四边各缩一圈;缩完放不下左边那一列时铺满面板。外壳与确认卡、别的卡是同一个({@link DialogBox})。
 * 分区是一张表({@link #GROUPS}):左边那一列与"去某个分区"都读它,加一个分区是加一行、写一个页类。
 */
public final class SettingsWindow {

    /** 屏幕给窗口的东西:面板的矩形,和几样只有屏幕办得了的事。 */
    public interface Screen {
        Font font();

        int left();

        int top();

        int panelW();

        int panelH();

        /** 面板此刻对着的那只同伴;没对着哪一只是 {@code null}。 */
        UUID uuid();

        /** 让屏幕把控件重搭一遍。 */
        void rebuild();

        /** 关掉窗口(× 、点窗口外面)。 */
        void close();

        /** 交一段悬停提示,屏幕画在最上面。 */
        void tip(List<Component> lines, int x, int y);

        /** 换了主题:屏幕把自己记着的颜色重读一遍。 */
        void repaintPalette();

        /** 在最上面开一张确认卡,点了 {@code action} 才做;开着时窗口不接输入。 */
        void confirm(String question, String action, Runnable run);
    }

    /** 一个分区:标识、左边那一列里的图标、怎么建它的页(名字由页自己说)。 */
    private record Section(String id, String icon, Function<SettingsPage.Host, SectionPage> make) {}

    private static final String PROVIDER = "provider";
    static final String PERSONA = "persona";
    public static final String SKILLS = "skills";
    public static final String VOICE = "voice";
    public static final String PERMISSION = "permission";

    /** 左边那一列的三组:她们用的、能力、这台电脑。 */
    private static final List<List<Section>> GROUPS = List.of(
            List.of(new Section("account", "account", AccountSection::new),
                    new Section("community", "users", CommunitySection::new)),
            List.of(new Section(PROVIDER, "spark", ProviderSection::new),
                    new Section(PERSONA, "person", PersonaSection::new),
                    new Section(SKILLS, "book", SkillsSection::new),
                    new Section(VOICE, "wave", VoiceSection::new)),
            List.of(new Section(PERMISSION, "shield", PermissionSection::new),
                    new Section("mcp", "plug", McpSection::new),
                    new Section("plugins", "puzzle", PluginsSection::new),
                    new Section("brain", "robot", BrainSection::new)),
            List.of(new Section("stt", "mic", SttSection::new),
                    new Section("theme", "half", ThemeSection::new)));

    /** 窗口离面板的边:左右、上下。 */
    private static final int INSET_X = 12;
    private static final int INSET_Y = 9;
    /** 右上角图标钮的边长,与它离窗口右上角的距离。 */
    private static final int BUTTON = PageKit.ICON_BUTTON;
    private static final int BUTTON_INSET = 5;

    private final Screen screen;
    private final SideNav nav = new SideNav();
    private final Frame frame = new Frame(ClientPrefs::motion);
    private boolean open;
    private final DialogBox box = new DialogBox();
    private final PageStack stack = new PageStack();
    /** 建过的分区页(面板自己的状态——外接大脑的展开、语音输入填到一半的——跟着页留着)。 */
    private final Map<String, SectionPage> pages = new HashMap<>();
    /** 此刻在哪个分区;这次开着游戏期间记着上次停在哪。 */
    private String current = PROVIDER;
    private int generation;

    public SettingsWindow(Screen screen) {
        this.screen = screen;
    }

    /** 页向窗口要的东西。 */
    private final SettingsPage.Host host = new SettingsPage.Host() {
        @Override public Font font() { return screen.font(); }
        @Override public UUID uuid() { return screen.uuid(); }
        @Override public void rebuild() { screen.rebuild(); }
        @Override public int generation() { return generation; }
        @Override public void tip(List<Component> lines, int x, int y) { screen.tip(lines, x, y); }
        @Override public void repaintPalette() { screen.repaintPalette(); }
        @Override public void confirm(String question, String action, Runnable run) { screen.confirm(question, action, run); }

        @Override public void select(String id) { SettingsWindow.this.select(id); }

        @Override public void push(SettingsPage page) {
            stack.push(page);
            screen.rebuild();   // 换了一页:屏幕上挂着的真输入框跟着换
        }

        @Override public void pop() {
            if (stack.pop()) screen.rebuild();
            else screen.close();
        }
    };

    // ---- 分区 ----

    private SectionPage page(String id) {
        return pages.computeIfAbsent(id, key -> {
            for (List<Section> group : GROUPS) {
                for (Section s : group) {
                    if (s.id().equals(key)) return s.make().apply(host);
                }
            }
            throw new IllegalArgumentException("no settings section " + key);
        });
    }

    /** 去一个分区:右边换成它(再选一次当前的 = 向库要一遍最新的表)。 */
    public void select(String id) {
        SectionPage page = page(id);
        boolean first = stack.top() == null;
        current = id;
        page.entered();
        if (first || stack.top() == page) stack.reset(page);
        else stack.swapRoot(page);
        screen.rebuild();
    }

    private List<List<SideNav.Item>> groups() {
        List<List<SideNav.Item>> out = new ArrayList<>();
        for (List<Section> group : GROUPS) {
            List<SideNav.Item> items = new ArrayList<>();
            for (Section s : group) {
                items.add(new SideNav.Item(s.id(), s.icon(), page(s.id()).title()));
            }
            out.add(items);
        }
        return out;
    }

    // ---- 摆在哪 ----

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

    /** 打开:停在上次那个分区。 */
    public void show() {
        show(current);
    }

    /** 打开在这个分区上。 */
    public void show(String id) {
        open = true;
        box.show();
        select(id);
    }

    /** 关:窗口淡出,屏幕把它页里的真输入框收走。 */
    public void hide() {
        if (!open) return;
        open = false;
        if (stack.top() != null) stack.top().hidden();
        box.hide();
        screen.rebuild();
    }

    /** 开着(淡出中的不算):开着时它接输入,下面的页不接。 */
    public boolean open() {
        return open;
    }

    /** 开在她的技能页上(从编辑同伴页的"技能"进来):关掉窗口就回到来的那一页。 */
    public void showSkillsOf(UUID her) {
        open = true;
        box.show();
        current = SKILLS;
        stack.reset(new HerSkillsPage(host, her));
        screen.rebuild();
    }

    /** 推进出没的过渡;返回 {@code false} = 已经关完,这一帧不用画。 */
    public boolean advance(long nowMs) {
        return box.advance(nowMs);
    }

    /** 屏幕把控件重搭了(改了窗口大小、换了主题、换了页):各页下一帧重搭自己里面的控件。 */
    public void rebuilt() {
        generation++;
    }

    // ---- 画 ----

    /** @param live 这一帧窗口接不接指针(上面盖着卡时不接) */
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
        frame.begin(s, pal, mx, my, now);
        stack.render(frame, x() + SideNav.WIDTH, y(), w() - SideNav.WIDTH, h());
        nav.render(frame, net.minecraft.client.resources.language.I18n.get("numen.tab.settings"), groups(), current,
                x(), y(), SideNav.WIDTH, h(), this::select);
        int bx = x() + w() - BUTTON_INSET - BUTTON, by = y() + BUTTON_INSET;
        PageKit.iconButton(frame, "win:close", bx, by, "x", null, screen::close);
        var action = stack.top() instanceof SettingsPage top ? top.headerAction() : null;
        if (action != null) {
            PageKit.iconButton(frame, "win:action", bx - BUTTON - 3, by, action.icon(), action.tooltip(), action.run());
        }
        g.disableScissor();
        s.popAlpha();
        String tip = frame.tipAt(mx, my);
        if (tip != null) screen.tip(List.of(Component.literal(tip)), mouseX, mouseY);
    }

    // ---- 事件:先是窗口自己登记的(分区列、图标钮、页头的返回),再是栈顶那一页 ----

    public boolean mouseClicked(double mx, double my, int button) {
        if (!contains(mx, my)) {
            if (button == 0) screen.close();   // 点窗口外面:关
            return true;
        }
        if (stack.mouseClicked(mx, my, button)) return true;   // 页里展开的下拉在最上面,先给页
        return button == 0 && frame.click(mx, my);
    }

    public boolean mouseScrolled(double mx, double my, double amount) {
        return stack.mouseScrolled(mx, my, amount) || frame.scroll(mx, my, amount);
    }

    public boolean mouseDragged(double mx, double my, double dx, double dy) {
        return stack.mouseDragged(mx, my, dx, dy);
    }

    public boolean mouseReleased(double mx, double my, int button) {
        return stack.mouseReleased(mx, my, button);
    }

    public boolean keyPressed(int keyCode, int modifiers) {
        return stack.keyPressed(keyCode, modifiers);
    }

    public boolean charTyped(char ch) {
        return stack.charTyped(ch);
    }

    /** Esc 退一步:页里有可退的先退,推进来的页弹出去;已经在分区页上返回 {@code false}(屏幕关窗口)。 */
    public boolean back() {
        int depth = stack.depth();
        if (!stack.back()) return false;
        if (stack.depth() != depth) screen.rebuild();   // 弹出了一页:屏幕上挂着的真输入框跟着换
        return true;
    }

}
