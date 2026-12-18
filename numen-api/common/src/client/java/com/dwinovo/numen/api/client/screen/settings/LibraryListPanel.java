package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.screen.PopupMenu;
import com.dwinovo.numen.api.client.ui.Animation;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.TextWrap;
import com.dwinovo.numen.api.client.ui.mc.Sprites;
import com.dwinovo.numen.api.client.ui.widget.Button;
import com.dwinovo.numen.api.client.ui.widget.ConfirmDialog;
import com.dwinovo.numen.api.client.ui.widget.ListView;
import com.dwinovo.numen.api.client.ui.widget.Toggle;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 具名条目库的列表分区(NumenUI):一节一节往下排,右键菜单,删除走 {@link ConfirmDialog} 模态闸。
 * 模型配置/声线/人设/皮肤/工具扩展/技能同构——差异全在构造参数(取数、行文案、删除动作)
 * 与各页声明的节({@link Section}),面板只管几何与交互。
 *
 * <p>样子照原型的设置页({@code .gt}、{@code .grp}、{@code .li}):每一节一行粗体的小标题,下面一个发丝线描边的组——
 * 本节的条目一行一个(名字一行、说明淡字一行),行与行之间一道发丝线,最后一行是"方格里一个加号 + 文字"的新建行;
 * 组下面一两行灰字说明这一节是什么,本节还没有条目时换成空状态的话。页顶的总开关自己一组。
 *
 * <p>点行就是编辑;右键一行弹菜单:编辑、给她用、删除——删除标红放最下面,点了仍先过确认卡。行尾是这一行的开关(库配了的话);
 * 面板对着的那只同伴在用的那条,开关左边挂一枚强调色的勾。换绑、解绑在右键菜单里,即时生效。
 */
public final class LibraryListPanel<T> {

    /** 一行的展示数据(每帧按条目现算,绑定标记等活状态即时反映)。
     *  {@code marked}:null = 没有选中的同伴(不谈绑定);TRUE = 当前同伴在用(行尾勾);FALSE = 没在用。
     *  {@code toggle}=该行有行尾开关(库配了行开关时;插件这种由服务端说这一行能不能翻)。 */
    public record Row(String name, String meta, boolean metaDanger, Boolean marked, boolean toggle) {

        public Row(String name, String meta, boolean metaDanger, Boolean marked) {
            this(name, meta, metaDanger, marked, true);
        }
    }

    /** 新建行:图标 + 文字,点了打开表单。 */
    public record Add(String label, Runnable run) {}

    /**
     * 列表里的一节。{@code title} 空 = 没有节标题(整张表就一节时);{@code about} 是标题下这一节的说明,一直在;{@code emptyAbout}
     * 是本节没有条目时换上的话(都可空);{@code add} 空 = 本节没有新建行;{@code always} = 没有条目也显示本节(显示新建行或空状态的话)。
     */
    public record Section(String id, String title, String about, String emptyAbout, Add add, boolean always) {}

    /** 页顶下拉选择的一个选项:存档里的 id 与给人看的名字。 */
    public record SelectorOption(String id, String label) {}

    /** 一行是什么:页顶的开关行、页顶的下拉选择行、节标题、条目、新建行、节末的说明。 */
    private enum Kind { SWITCH, SELECTOR, HEADING, ITEM, ADD, ABOUT }

    /**
     * 列表里的一行。说明行的 {@code key} 是那段话;条目行的 {@code key} 认条目(新增/删除时淡入淡出靠它对账);{@code leaveAt} 非零 = 条目已经没了,
     * 正在淡出,不再响应点击。
     */
    private record Line<T>(Kind kind, T item, Section section, String key, long leaveAt) {

        boolean live() {
            return kind == Kind.ITEM && leaveAt == 0;
        }
    }

    /** 各种行的高,照原型:条目行(名字加说明两行字)30,新建行与总开关行 24,小标题 21(上面留 10)。 */
    private static final int ITEM_H = 30;
    private static final int ADD_H = 24;
    private static final int SWITCH_H = 24;
    private static final int SELECTOR_H = 24;
    private static final int HEADING_H = PageKit.GROUP_TITLE_H;
    /** 总开关那一组下面留的空。 */
    private static final int SWITCH_GAP = 6;
    /** 说明的行距,与它上面、下面留的空。 */
    private static final int ABOUT_LINE_H = 10;
    private static final int ABOUT_TOP = 5;
    private static final int ABOUT_BOTTOM = 4;
    /** 条目淡入淡出的时长。 */
    private static final long FADE_MS = 160;
    /** 行内容离行左右两缘的距离(原型 .li 的左右内边距)。 */
    private static final int ROW_INSET = 7;
    /** 行尾开关的点击热区:它左边再宽出一截,到行右缘。 */
    private static final int TOGGLE_ZONE = Toggle.W + ROW_INSET + 4;
    /** 行尾那样东西(勾、开关)到文字、彼此之间的间距。 */
    private static final int TAIL_GAP = 6;
    /** 勾与新建行里加号的边长,新建行那个方格的边长。 */
    private static final int ICON = 10;
    private static final int ADD_BOX = 13;
    /** 右键菜单往右长开要留出的宽;右边放不下就往左长(与 NumenScreen 的右键菜单同一个判据值)。 */
    private static final int MENU_ROOM = 120;

    private final UiRoot ui = new UiRoot();
    private final ConfirmDialog confirm = new ConfirmDialog();
    private final PopupMenu menu = new PopupMenu(Minecraft.getInstance().font);
    /** 右键点在哪:菜单开着时这一行一直亮着悬停底(Telegram 的右键菜单也这样指明作用在哪一行)。 */
    private int menuX, menuY;
    /** 列表页轻回执(四层提示制式第③层):删除/克隆/签名成功一句话,自动淡出。
     *  跨 build 持久(host.rebuild 不吞在途消息)。 */
    private final com.dwinovo.numen.api.client.ui.widget.InlineAlert notice =
            new com.dwinovo.numen.api.client.ui.widget.InlineAlert();
    private final Supplier<List<T>> source;
    private final Function<T, Row> rowOf;
    /** 条目属于哪一节({@link Section#id});每次重读时现取节的清单。 */
    private Function<T, String> groupOf;
    private Supplier<List<Section>> sections = List::of;
    /** 某一行右键菜单里除了通用几项以外的(如采用自带内容的新版)。 */
    private Function<T, List<PopupMenu.Item>> extraMenu;
    private final Function<T, String> deleteMessage;
    private final Consumer<T> onDeleteConfirmed;
    private final Consumer<T> onEdit;

    // 可选的标题行全局开关(声线库的"启用语音")。
    private String toggleLabelKey;
    private Supplier<Boolean> toggleGet;
    private Consumer<Boolean> toggleSet;
    // 可选的页顶下拉选择行(人设页的"聊天框显示"):只在当前有选中同伴时配上。
    private String selectorLabelKey;
    private Supplier<List<SelectorOption>> selectorOptions;
    private Supplier<String> selectorCurrent;
    private Consumer<String> selectorPick;
    /** 可选的行首图标回调(皮肤库的脸预览);MC 专属绘制经 McDrawSurface 降级取原生画布。 */
    public interface RowIcon<T> {
        void draw(IDrawSurface s, T item, int x, int y, int size);
    }

    private RowIcon<T> rowIcon;
    private int rowIconSize;

    /** 可选的行尾自绘(技能库里带着它的同伴的脸):从右缘 {@code right} 往左画,行的竖直中线在 {@code cy};返回画了多宽。 */
    public interface RowTail<T> {
        int draw(IDrawSurface s, T item, int right, int cy);
    }

    private RowTail<T> rowTail;
    /** 点一行进它的下一页(技能的详情);有它时点行不是"编辑",右键菜单里也没有"编辑"。 */
    private Consumer<T> onOpen;
    /** 行内开关的滑动动画:一次只翻一行,记住它并逐帧趋近(其余行取静态位置)。
     *  行控件实例进不了 ListView 的渲染回调,动画状态只能由面板自己拿着。 */
    private int animRow = -1;
    private float animKnob;
    private long lastAnimMs = -1;
    // 可选的行内开关(MCP 服务器的启停):画在行右端。
    private java.util.function.Predicate<T> toggleOn;
    private Consumer<T> toggleFlip;
    // 可选的绑定动作:给当前同伴用;onUnbind 为 null 的库不许解绑(必须有一个)。
    private Consumer<T> onBind;
    private Consumer<T> onUnbind;
    /** 页头右端的图标钮:画与点击都归宿主(设置窗口)。 */
    public record HeaderAction(String icon, String tooltip, Runnable run) {}

    private HeaderAction headerAction;
    // 可选的标题行附加文字钮(MCP 的"粘贴授权地址")。
    private String titleActionLabel;
    private Runnable titleAction;

    private ListView<Line<T>> list;
    private List<T> entries = List.of();
    private List<Line<T>> lines = List.of();
    /** 这张表在客户端的版本(服务端推来一张、或本地先画了删除就变);没有 = 本地的库,只在动作之后刷新。 */
    private java.util.function.LongSupplier version;
    private java.util.function.LongSupplier revision;
    private Supplier<String> problem;
    private long seenVersion;
    private long seenRevision;
    /** 条目新增/删除的淡入淡出:认条目的 key → 它出现的时刻;时钟取最近一帧的。 */
    private final java.util.Map<String, Long> enteredAt = new java.util.HashMap<>();
    private long clock;
    private int listW;
    private int dimX, dimY, dimW, dimH;

    public LibraryListPanel(Supplier<List<T>> source, Function<T, Row> rowOf,
                            Function<T, String> deleteMessage,
                            Consumer<T> onDeleteConfirmed,
                            Consumer<T> onEdit) {
        this.source = source;
        this.rowOf = rowOf;
        this.deleteMessage = deleteMessage;
        this.onDeleteConfirmed = onDeleteConfirmed;
        this.onEdit = onEdit;
    }

    /** 整张表就一节的那一节的 id。 */
    private static final String ONLY = "";

    public LibraryListPanel<T> withToggle(String labelKey, Supplier<Boolean> get, Consumer<Boolean> set) {
        this.toggleLabelKey = labelKey;
        this.toggleGet = get;
        this.toggleSet = set;
        return this;
    }

    /** 页顶的下拉选择行:标签、可选项、此刻选中的 id、选中后做什么。 */
    public LibraryListPanel<T> withSelector(String labelKey, Supplier<List<SelectorOption>> options,
                                            Supplier<String> current, Consumer<String> pick) {
        this.selectorLabelKey = labelKey;
        this.selectorOptions = options;
        this.selectorCurrent = current;
        this.selectorPick = pick;
        return this;
    }

    /**
     * 内容库的列表:一张表一节,没有节标题,条目排在新建行上面。各页只给自己的新建行文案、空状态的话和新建动作;
     * {@code addKey} 为空 = 这库不能新建(技能)。
     */
    public LibraryListPanel<T> withList(String addKey, String emptyKey, Runnable onAdd) {
        return withSections(e -> ONLY, () -> List.of(new Section(ONLY, null, null, t(emptyKey),
                addKey == null ? null : new Add(t(addKey), onAdd), true)));
    }

    /** 条目按节排开:{@code groupOf} 给每个条目所在节的 id,节的清单与顺序由 {@code sections} 定。 */
    public LibraryListPanel<T> withSections(Function<T, String> groupOf, Supplier<List<Section>> sections) {
        this.groupOf = groupOf;
        this.sections = sections;
        return this;
    }

    /** 右键菜单里再加几项(在通用几项的前面,与它们之间一道分隔线)。 */
    public LibraryListPanel<T> withMenu(Function<T, List<PopupMenu.Item>> extra) {
        this.extraMenu = extra;
        return this;
    }

    /** 行内启停开关(行右端的小开关;有编辑的库行体点击仍=编辑,没有的整行都是开关)。 */
    public LibraryListPanel<T> withRowToggle(java.util.function.Predicate<T> isOn, Consumer<T> flip) {
        this.toggleOn = isOn;
        this.toggleFlip = flip;
        return this;
    }

    /** 鼠标悬停的行条目(仅行体,行尾开关热区不算)——宿主 render 末尾取来画 tooltip。 */
    public T entryAtBody(double mx, double my) {
        if (list == null || ui.hasOverlay()) return null;
        int row = list.rowAt(my);
        if (row < 0 || row >= lines.size() || !list.contains(mx, my) || !lines.get(row).live()) return null;
        if (toggleOn != null && mx - list.x() >= listW - TOGGLE_ZONE) return null;
        return lines.get(row).item();
    }

    /** 点一行进它的下一页(行尾一枚 ›)。 */
    public LibraryListPanel<T> withOpen(Consumer<T> open) {
        this.onOpen = open;
        return this;
    }

    /** 行尾自绘的一截(在开关、勾的左边)。 */
    public LibraryListPanel<T> withRowTail(RowTail<T> tail) {
        this.rowTail = tail;
        return this;
    }

    /** 行首图标列(条目自绘,如皮肤脸);行内容右移让位。 */
    public LibraryListPanel<T> withRowIcon(int size, RowIcon<T> icon) {
        this.rowIconSize = size;
        this.rowIcon = icon;
        return this;
    }

    /**
     * 列表读的是这一种库的表:它的版本一变这一帧就重读,没变就一直用手里这份;答复带着"没办成"的原因时
     * (存不下、排不进队……)在列表顶上亮一条错误,不让玩家以为办成了。
     */
    public LibraryListPanel<T> following(String kind) {
        var library = ClientCompanions.library();
        this.version = () -> library.version(kind);
        this.revision = () -> library.revision(kind);
        this.problem = () -> library.problem(kind);
        return this;
    }

    /**
     * 绑定:{@code onBind} 把该条目给当前同伴用(即时生效);{@code onUnbind} 为 null 表示这库
     * 不许解绑(如模型档案——同伴必须有一个端点)。只在 Row.marked 非 null(= 有同伴被选中)的行
     * 出现在右键菜单里。
     */
    public LibraryListPanel<T> withBind(Consumer<T> onBind, Consumer<T> onUnbind) {
        this.onBind = onBind;
        this.onUnbind = onUnbind;
        return this;
    }

    /** 抬头右端的图标钮(如人格、技能库的 ↻ 重扫)。 */
    public LibraryListPanel<T> withHeaderAction(String icon, String tooltip, Runnable run) {
        this.headerAction = new HeaderAction(icon, tooltip, run);
        return this;
    }

    public HeaderAction headerAction() {
        return headerAction;
    }

    /** 标题行附加按钮(右端的文字钮)。 */
    public LibraryListPanel<T> withTitleAction(String label, Runnable action) {
        this.titleActionLabel = label;
        this.titleAction = action;
        return this;
    }

    /** {@code x,y} = 标题行左上;{@code dim*} = 删除确认的暗幕覆盖区(整块设置面板)。 */
    public void build(int x, int y, int w, int h, int dimX, int dimY, int dimW, int dimH) {
        this.dimX = dimX;
        this.dimY = dimY;
        this.dimW = dimW;
        this.dimH = dimH;
        this.listW = w;
        double keepScroll = list != null ? list.scrollY() : 0;
        ui.clear();
        menu.closeOverlay();   // 浮层通道随重建清空了,开着的菜单跟着收起(淡出)

        // 这一页叫什么写在页头上,全局开关是列表第一行,新建在各节里(见 Section.add);
        // 只有文字附加钮才留一行抬头
        var font = Minecraft.getInstance().font;
        boolean headerRow = titleAction != null;
        if (titleAction != null) {
            // 宽随文案实测(写死会被长文案穿底/盖住邻钮)。
            int aw = Math.max(18, font.width(titleActionLabel) + 12);
            Button act = ui.add(new Button(titleActionLabel, Button.Style.NORMAL, () -> {
                titleAction.run();
                refresh();   // 动作(重扫等)可能改变条目集,当场刷新
            }));
            act.setBounds(x + w - aw, y, aw, NumenStyle.HEADER_H);
        }

        int body = headerRow ? NumenStyle.bodyTop(y) : y;

        list = ui.add(new ListView<Line<T>>(lines, ITEM_H, this::renderRow, null)
                .rowHeights(this::heightOf)
                .rowsPaintHover()
                .hoverable(i -> i < lines.size() && (switch (lines.get(i).kind()) {
                    case SWITCH, SELECTOR, ADD -> true;
                    case ITEM -> lines.get(i).live();
                    case HEADING, ABOUT -> false;
                }))
                .rowClick(this::rowClicked));
        list.setBounds(x, body, w, y + h - body);
        ui.add(notice).setBounds(x, body + 2, w, 24);   // 列表顶部悬浮,永不参与命中
        refresh();
        list.scrollBy(keepScroll);   // 重建(换主题/改窗口)不丢滚动位
    }

    /** 列表页操作回执:成功绿胶囊 2.5s 自动淡出(宿主的异步动作完成后也可投递)。 */
    public void noticeSuccess(String message) {
        notice.show(com.dwinovo.numen.api.client.ui.widget.InlineAlert.Severity.SUCCESS, message, 2_500);
    }

    public void render(IDrawSurface s, NumenTheme.Colors c, int mx, int my, long nowMs) {
        if (list == null) return;
        clock = nowMs;
        if (version != null && version.getAsLong() != seenVersion) {
            boolean pushed = revision != null && revision.getAsLong() != seenRevision;
            refresh();   // 服务端推来了新表,这一帧就跟上
            if (pushed && problem.get() != null) {
                notice.show(com.dwinovo.numen.api.client.ui.widget.InlineAlert.Severity.ERROR, problem.get());
            }
        }
        dropFadedOut(nowMs);
        advanceRowToggleAnim(nowMs);
        // 菜单开着:底下的行按右键那一点取悬停,被右键的那一行一直亮着;菜单自己按真实指针走
        boolean menuUp = menu.isOpen();
        ui.renderContent(s, c, menuUp ? menuX : mx, menuUp ? menuY : my, nowMs);
        ui.renderOverlayLayer(s, c, mx, my, nowMs);
    }

    private boolean isOn(Line<T> line) {
        return line.kind() == Kind.SWITCH ? toggleGet.get() : toggleOn.test(line.item());
    }

    /** 帧间隔归一化的趋近(与 Toggle 组件同一节律);到位即释放动画行。 */
    private void advanceRowToggleAnim(long nowMs) {
        long dt = lastAnimMs < 0 ? 16 : nowMs - lastAnimMs;
        lastAnimMs = nowMs;
        if (animRow < 0 || animRow >= lines.size() || !(lines.get(animRow).live() || lines.get(animRow).kind() == Kind.SWITCH)) {
            animRow = -1;
            return;
        }
        float target = isOn(lines.get(animRow)) ? 1f : 0f;
        float speed = Math.min(1f, dt / 16f * 0.35f);
        animKnob = com.dwinovo.numen.api.client.ui.Animation.lerpTo(animKnob, target, speed, 0.01f);
        if (Math.abs(animKnob - target) < 0.01f) animRow = -1;
    }

    /** 左键照常分发;右键在一行上弹出这一行的菜单。 */
    public boolean mouseClicked(double mx, double my, int button) {
        if (list == null) return false;
        if (button != 1) return ui.mouseClicked(mx, my, button);
        if (ui.hasOverlay()) {
            // 菜单开着:右键点在菜单外就是收起(同左键);确认卡开着:卡上的键只认左键,右键吞掉
            return !menu.isOpen() || ui.mouseClicked(mx, my, button);
        }
        int index = list.contains(mx, my) ? list.rowAt(my) : -1;
        if (index < 0 || index >= lines.size() || !lines.get(index).live()) return false;
        List<PopupMenu.Item> items = menuItems(lines.get(index).item());
        if (items.isEmpty()) return false;
        menuX = (int) mx;
        menuY = (int) my;
        int screenW = Minecraft.getInstance().getWindow().getGuiScaledWidth();
        menu.open(ui, items, menuX, menuY, mx + MENU_ROOM < screenW);
        return true;
    }

    public boolean mouseScrolled(double mx, double my, double delta) {
        return list != null && ui.mouseScrolled(mx, my, delta);
    }

    /** ESC 收起菜单、关删除确认(= 取消);其余键列表不吃。 */
    public boolean keyPressed(int keyCode, int modifiers) {
        return list != null && ui.keyPressed(keyCode, modifiers);
    }

    // ---- 内部 ----

    /** 重读条目换进列表:动作之后、建面板时,以及跟着的那种库版本变了的那一帧。 */
    private void refresh() {
        if (version != null) {
            seenVersion = version.getAsLong();
            seenRevision = revision.getAsLong();
        }
        entries = source.get();
        List<Line<T>> next = new ArrayList<>();
        if (selectorOptions != null) next.add(new Line<>(Kind.SELECTOR, null, null, null, 0));
        if (toggleGet != null) next.add(new Line<>(Kind.SWITCH, null, null, null, 0));
        for (Section sec : sections.get()) {
            List<T> mine = new ArrayList<>();
            for (T e : entries) {
                if (sec.id().equals(groupOf.apply(e))) mine.add(e);
            }
            if (mine.isEmpty() && !sec.always() && sec.add() == null) continue;
            if (sec.title() != null) next.add(new Line<>(Kind.HEADING, null, sec, null, 0));
            for (T e : mine) {
                next.add(new Line<>(Kind.ITEM, e, sec, keyOf(e), 0));
            }
            if (sec.add() != null) next.add(new Line<>(Kind.ADD, null, sec, null, 0));
            String about = mine.isEmpty() && sec.emptyAbout() != null ? sec.emptyAbout() : sec.about();
            if (about != null) next.add(new Line<>(Kind.ABOUT, null, sec, about, 0));
        }
        fadeChanges(next);
        lines = next;
        list.setItems(lines);
    }

    /** 条目的身份:同一节里的名字(开关一翻条目内容会变,身份不能跟着变)。 */
    private String keyOf(T e) {
        return groupOf.apply(e) + " " + rowOf.apply(e).name();
    }

    /**
     * 新出现的条目淡入,没了的条目留一个淡出的影子(不响应点击)再收走。
     * 上一份列表里还没有条目时(页面刚开、数据刚到)不做,整页一起出现。
     */
    private void fadeChanges(List<Line<T>> next) {
        long now = net.minecraft.util.Util.getMillis();
        boolean hadItems = lines.stream().anyMatch(l -> l.kind() == Kind.ITEM);
        java.util.Set<String> before = new java.util.HashSet<>();
        for (Line<T> l : lines) {
            if (l.kind() == Kind.ITEM && l.leaveAt() == 0) before.add(l.key());
        }
        java.util.Set<String> after = new java.util.HashSet<>();
        for (Line<T> l : next) {
            if (l.kind() == Kind.ITEM) {
                after.add(l.key());
                if (hadItems && !before.contains(l.key())) enteredAt.put(l.key(), now);
            }
        }
        enteredAt.values().removeIf(t -> now - t > FADE_MS);
        for (int i = 0; i < lines.size(); i++) {
            Line<T> l = lines.get(i);
            if (l.kind() != Kind.ITEM || after.contains(l.key())) continue;
            long leaveAt = l.leaveAt() != 0 ? l.leaveAt() : now;
            if (now - leaveAt >= FADE_MS) continue;
            next.add(Math.min(i, next.size()), new Line<>(Kind.ITEM, l.item(), l.section(), l.key(), leaveAt));
        }
    }

    /** 淡出完了的影子收走。 */
    private void dropFadedOut(long now) {
        if (lines.stream().noneMatch(l -> l.leaveAt() != 0 && now - l.leaveAt() >= FADE_MS)) return;
        lines = lines.stream().filter(l -> l.leaveAt() == 0 || now - l.leaveAt() < FADE_MS).toList();
        list.setItems(lines);
    }

    /** 这一行此刻的不透明度:新条目淡入,没了的条目淡出。 */
    private float alphaOf(Line<T> line) {
        if (line.leaveAt() != 0) return 1f - Animation.progress(clock - line.leaveAt(), FADE_MS);
        Long since = enteredAt.get(line.key());
        return since == null ? 1f : Animation.progress(clock - since, FADE_MS);
    }

    /** 第 {@code index} 行多高。 */
    private int heightOf(int index) {
        Line<T> line = lines.get(index);
        return switch (line.kind()) {
            case SWITCH -> SWITCH_H + SWITCH_GAP;
            case SELECTOR -> SELECTOR_H + SWITCH_GAP;
            case HEADING -> HEADING_H;
            case ITEM -> rowOf.apply(line.item()).meta() == null ? ADD_H : ITEM_H;   // 没有说明的条目是一行字
            case ADD -> ADD_H;
            case ABOUT -> ABOUT_TOP + aboutLines(line.key()).size() * ABOUT_LINE_H + ABOUT_BOTTOM;
        };
    }

    /** 说明折成至多两行。 */
    private List<String> aboutLines(String text) {
        return TextWrap.wrap(text, listW - 2, Minecraft.getInstance().font::width, 2);
    }

    /** 这一行是不是组里的行(条目、新建行连成一组;总开关自己一组)。 */
    private static boolean grouped(Kind kind) {
        return kind == Kind.ITEM || kind == Kind.ADD;
    }

    private void renderRow(IDrawSurface s, NumenTheme.Colors c, Line<T> line, int index,
                           int rx, int ry, int rw, int rh, boolean selected, boolean hovered) {
        switch (line.kind()) {
            case SWITCH -> {
                // 页顶的总开关:自己一组,一行文字加行尾的开关,整行可点
                groupRow(s, c, index, index, index, rx, ry, rw, SWITCH_H);
                float knob = index == animRow ? animKnob : (toggleGet.get() ? 1f : 0f);
                int tx0 = rx + rw - ROW_INSET - Toggle.W;
                Toggle.paint(s, c, tx0, ry + (SWITCH_H - Toggle.H) / 2, knob, true);
                s.drawText(TextClip.fit(s, t(toggleLabelKey), tx0 - TAIL_GAP - rx - ROW_INSET), rx + ROW_INSET,
                        NumenStyle.textTop(ry, SWITCH_H), c.textPrimary(), false);
            }
            case SELECTOR -> {
                groupRow(s, c, index, index, index, rx, ry, rw, SELECTOR_H);
                int labelX = rx + ROW_INSET;
                int chevronX = rx + rw - ROW_INSET - ICON;
                s.drawIcon("down", chevronX, ry + (SELECTOR_H - ICON) / 2f, ICON, c.textMuted());
                String label = t(selectorLabelKey);
                int valueRight = chevronX - TAIL_GAP;
                String current = selectorLabel();
                String shown = TextClip.fit(s, current, Math.max(0, valueRight - labelX - s.textWidth(label) - 8));
                int ty = NumenStyle.textTop(ry, SELECTOR_H);
                s.drawText(TextClip.fit(s, label, Math.max(0, valueRight - labelX - s.textWidth(shown) - 8)),
                        labelX, ty, c.textPrimary(), false);
                s.drawText(shown, valueRight - s.textWidth(shown), ty, c.textSecondary(), false);
            }
            case HEADING -> s.drawText("§l" + TextClip.fit(s, line.section().title(), rw - 2), rx + 1, ry + PageKit.GROUP_TITLE_TOP,
                    c.textPrimary(), false);
            case ADD -> {
                groupRow(s, c, index, groupStart(index), groupEnd(index), rx, ry, rw, rh);
                renderAdd(s, c, line.section().add().label(), list.hoverAt(index), rx, ry, rw, rh);
            }
            case ABOUT -> {
                List<String> wrapped = aboutLines(line.key());
                for (int i = 0; i < wrapped.size(); i++) {
                    s.drawText(wrapped.get(i), rx + 1, ry + ABOUT_TOP + i * ABOUT_LINE_H, c.textMuted(), false);
                }
            }
            case ITEM -> {
                groupRow(s, c, index, groupStart(index), groupEnd(index), rx, ry, rw, rh);
                float alpha = alphaOf(line);
                s.pushAlpha(alpha);
                renderItem(s, c, line.item(), index, rx, ry, rw, rh);
                s.popAlpha();
            }
        }
    }

    private int groupStart(int index) {
        int i = index;
        while (i > 0 && grouped(lines.get(i - 1).kind())) i--;
        return i;
    }

    private int groupEnd(int index) {
        int i = index;
        while (i + 1 < lines.size() && grouped(lines.get(i + 1).kind())) i++;
        return i;
    }

    /**
     * 组里的一行:指着时一层 s1(首尾两行跟着组的圆角),与上一行之间一道发丝线,再画这一组的发丝线框——整组的框裁到这一行里,
     * 每行各画自己那一段,滚动、淡出时框跟着行走。
     */
    private void groupRow(IDrawSurface s, NumenTheme.Colors c, int index, int first, int last, int rx, int ry, int rw, int rh) {
        float r = NumenStyle.R_CONTROL;
        float top = index == first ? r : 0f, bottom = index == last ? r : 0f;
        float hv = list.hoverAt(index);
        if (hv > 0.01f) {
            s.roundRect(rx, ry, rw, rh, top, top, bottom, bottom, PanelPalette.fade(c.sectionBg(), hv), 0, 0f);
        }
        if (index > first) {
            s.roundRect(rx, ry, rw, s.hairline(), 0f, c.divider(), 0, 0f);
        }
        int groupTop = list.rowTop(first);
        int groupBottom = index == last ? ry + rh : list.rowTop(last) + list.rowHeight(last);
        s.pushScissor(rx, ry, rw, rh);
        s.roundRect(rx, groupTop, rw, groupBottom - groupTop, r, 0, c.divider(), s.hairline());
        s.popScissor();
    }

    /** 条目行:名字一行、说明淡字一行;行尾是开关,在用的那条开关左边一枚强调色的勾。 */
    private void renderItem(IDrawSurface s, NumenTheme.Colors c, T e, int index, int rx, int ry, int rw, int rh) {
        Row row = rowOf.apply(e);
        int tx = rx + ROW_INSET;
        if (rowIcon != null) {
            rowIcon.draw(s, e, tx, ry + (rh - rowIconSize) / 2, rowIconSize);
            tx += rowIconSize + 5;
        }
        int tail = rx + rw - ROW_INSET;   // 行尾那样东西的右缘
        if (toggleOn != null && row.toggle()) {
            float knob = index == animRow ? animKnob : (toggleOn.test(e) ? 1f : 0f);
            Toggle.paint(s, c, tail - Toggle.W, ry + (rh - Toggle.H) / 2, knob, true);
            tail -= Toggle.W + TAIL_GAP;
        }
        if (Boolean.TRUE.equals(row.marked())) {
            // 面板对着的那只同伴在用这一条
            s.drawIcon(Sprites.CHECK, tail - ICON, ry + (rh - ICON) / 2f, ICON, c.accent());
            tail -= ICON + TAIL_GAP;
        }
        if (onOpen != null) {
            // 点了会进下一页的行:行尾一枚淡的 ›
            s.drawIcon("right", tail - ICON, ry + (rh - ICON) / 2f, ICON, c.textMuted());
            tail -= ICON + TAIL_GAP;
        }
        if (rowTail != null) {
            int used = rowTail.draw(s, e, tail, ry + rh / 2);
            if (used > 0) tail -= used + TAIL_GAP;
        }
        int textW = tail - tx;
        String name = TextClip.fit(s, row.name() == null ? "" : row.name(), textW);
        if (row.meta() == null) {
            s.drawText(name, tx, NumenStyle.textTop(ry, rh), c.textPrimary(), false);
            return;
        }
        int ty = NumenStyle.textTop(ry, rh, 2, 11);
        s.drawText(name, tx, ty, c.textPrimary(), false);
        s.drawText(TextClip.fit(s, row.meta(), textW), tx, ty + 11, row.metaDanger() ? c.danger() : c.textMuted(), false);
    }

    /** 新建行:发丝线描边的小方格里一个加号,右边一行字;指着时字与加号亮一档(原型的 .li.add)。 */
    private static void renderAdd(IDrawSurface s, NumenTheme.Colors c, String label, float hover, int rx, int ry, int rw, int rh) {
        int ink = NumenStyle.mixColor(c.textSecondary(), c.textPrimary(), hover);
        int bx = rx + ROW_INSET, by = ry + (rh - ADD_BOX) / 2;
        s.roundRect(bx, by, ADD_BOX, ADD_BOX, NumenStyle.R_CONTROL, 0, c.divider(), s.hairline());
        s.drawIcon("plus", bx + (ADD_BOX - ICON) / 2f, by + (ADD_BOX - ICON) / 2f, ICON, ink);
        int tx = bx + ADD_BOX + 6;
        s.drawText(TextClip.fit(s, label, rx + rw - ROW_INSET - tx), tx, NumenStyle.textTop(ry, rh), ink, false);
    }

    private String selectorLabel() {
        String current = selectorCurrent.get();
        for (SelectorOption option : selectorOptions.get()) {
            if (option.id().equals(current)) return option.label();
        }
        return "";
    }

    private void openSelectorMenu(int index) {
        String current = selectorCurrent.get();
        List<PopupMenu.Item> items = new ArrayList<>();
        for (SelectorOption option : selectorOptions.get()) {
            items.add(PopupMenu.Item.choice(option.label(), option.id().equals(current), () -> {
                selectorPick.accept(option.id());
                refresh();
            }));
        }
        if (items.isEmpty()) return;
        menuX = list.x();
        menuY = list.rowTop(index) + heightOf(index);
        menu.open(ui, items, menuX, menuY, true, listW);
    }

    private boolean rowClicked(int index, double xInRow) {
        if (index < 0 || index >= lines.size()) return false;
        Line<T> line = lines.get(index);
        if (line.kind() == Kind.SWITCH) {
            animRow = index;                                  // 从翻转前的位置起步滑动
            animKnob = toggleGet.get() ? 1f : 0f;
            toggleSet.accept(!toggleGet.get());
            return true;
        }
        if (line.kind() == Kind.SELECTOR) {
            openSelectorMenu(index);
            return true;
        }
        if (line.kind() == Kind.ADD) {
            line.section().add().run().run();
            return true;
        }
        if (!line.live()) return false;
        T e = line.item();
        if (toggleOn != null && rowOf.apply(e).toggle() && (onEdit == null || xInRow >= listW - TOGGLE_ZONE)) {
            // 点开关翻转;没有编辑的库(技能)整行都是开关——Telegram 设置里带开关的行点哪儿都翻
            animRow = index;                                  // 从翻转前的位置起步滑动
            animKnob = toggleOn.test(e) ? 1f : 0f;
            toggleFlip.accept(e);
            return true;
        }
        if (onOpen != null) onOpen.accept(e);
        else if (onEdit != null) onEdit.accept(e);
        return true;
    }

    /** 这一行的右键菜单:编辑、给她用/不再使用,删除标红放最下面、前面一道分隔线。 */
    private List<PopupMenu.Item> menuItems(T e) {
        Row row = rowOf.apply(e);
        List<PopupMenu.Item> items = new ArrayList<>();
        if (extraMenu != null) {
            items.addAll(extraMenu.apply(e));
            if (!items.isEmpty()) items.add(PopupMenu.SEPARATOR);
        }
        if (onEdit != null) {
            items.add(new PopupMenu.Item(Sprites.EDIT, t(ModLanguageData.Keys.EDIT_TITLE), false,
                    () -> onEdit.accept(e)));
        }
        if (onBind != null && row.marked() != null) {
            if (!row.marked()) {
                items.add(new PopupMenu.Item(Sprites.CHECK, t("numen.menu.use"), false, () -> {
                    onBind.accept(e);
                    refresh();
                    noticeSuccess(net.minecraft.network.chat.Component
                            .translatable("numen.gui.list.bound", row.name()).getString());
                }));
            } else if (onUnbind != null) {
                items.add(new PopupMenu.Item(Sprites.CHECK, t("numen.menu.stop_using"), false, () -> {
                    onUnbind.accept(e);
                    refresh();
                    noticeSuccess(t("numen.gui.list.bind_cleared"));
                }));
            }
        }
        if (deleteMessage != null) {
            if (!items.isEmpty()) items.add(PopupMenu.SEPARATOR);
            items.add(new PopupMenu.Item(Sprites.DELETE, t("numen.dismiss.delete"), true, () -> askDelete(e)));
        }
        return items;
    }

    private void askDelete(T e) {
        confirm.open(ui, dimX, dimY, dimW, dimH, deleteMessage.apply(e),
                t(ModLanguageData.Keys.GUI_SETTINGS_CANCEL), t("numen.dismiss.delete"),
                () -> {
                    String name = rowOf.apply(e).name();
                    onDeleteConfirmed.accept(e);
                    refresh();
                    noticeSuccess(net.minecraft.network.chat.Component
                            .translatable("numen.gui.list.deleted", name).getString());
                });
    }

    private static String t(String key) {
        return I18n.get(key);
    }
}
