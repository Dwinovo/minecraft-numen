package com.dwinovo.numen.api.client.ui.widget;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;

/**
 * 数据驱动的可滚动列表(站点列表/同伴列表的底盘)。只画可视行(scissor),
 * 滚动为像素级并夹紧;行内容经 {@link RowRenderer} 回调外置——列表管几何
 * 与选择,不知道行里画什么。
 */
public final class ListView<T> extends Widget {

    /** 行渲染回调:坐标已换算好,只管往里画。 */
    public interface RowRenderer<T> {
        void render(IDrawSurface s, NumenTheme.Colors c, T item, int index,
                    int rowX, int rowY, int rowW, int rowH,
                    boolean selected, boolean hovered);
    }

    /** 行内点击回调:行下标 + 点击点相对行左缘的横坐标(行尾图标热区判定用)。
     *  设了它就全权接管行点击(选中与否由回调自己决定),onSelect 不再触发。 */
    public interface RowClick {
        boolean click(int index, double xInRow);
    }

    private List<T> items;
    private final int rowHeight;
    /** 每行各自的高;没给就都是 {@link #rowHeight}。 */
    private IntUnaryOperator heightOf;
    /** 各行顶边相对列表内容顶边的位移,最后多一项是内容总高;每次要用时按此刻的行现算。 */
    private int[] tops = {0};
    /** 悬停底由行自己画(行有自己的形状,比如分组里带圆角的首尾行);列表只管悬停到了哪一行、淡到多少。 */
    private boolean rowsPaintHover;
    private final RowRenderer<T> renderer;
    private final IntConsumer onSelect;
    private RowClick rowClick;
    /** 哪些行会亮悬停底(标题行、说明行这类不是控件的行不亮)。 */
    private IntPredicate hoverable = i -> true;
    private int selectedIndex = -1;
    private double scrollY;
    /** 悬停行与其淡入进度(行悬停底由列表统一画,渲染回调只管内容)。 */
    private int hoverRow = -1;
    private float hoverT;
    private long lastFrameMs = -1;

    public ListView(List<T> items, int rowHeight, RowRenderer<T> renderer, IntConsumer onSelect) {
        this.items = items;
        this.rowHeight = rowHeight;
        this.renderer = renderer;
        this.onSelect = onSelect;
    }

    public ListView<T> rowClick(RowClick rc) {
        this.rowClick = rc;
        return this;
    }

    public ListView<T> hoverable(IntPredicate hoverable) {
        this.hoverable = hoverable;
        return this;
    }

    /** 各行不一样高:{@code heightOf} 按行下标给高。 */
    public ListView<T> rowHeights(IntUnaryOperator heightOf) {
        this.heightOf = heightOf;
        return this;
    }

    /** 悬停底交给行自己画:行的渲染回调拿 {@link #hoverAt} 的进度去画它那个形状的底。 */
    public ListView<T> rowsPaintHover() {
        this.rowsPaintHover = true;
        return this;
    }

    /** 第 {@code index} 行悬停底此刻的进度(0~1);不是悬停的那一行是 0。 */
    public float hoverAt(int index) {
        return index == hoverRow ? hoverT : 0f;
    }

    /** 按此刻的行重算各行的顶边。 */
    private void measure() {
        int n = items.size();
        if (tops.length != n + 1) tops = new int[n + 1];
        for (int i = 0; i < n; i++) {
            tops[i + 1] = tops[i] + (heightOf == null ? rowHeight : heightOf.applyAsInt(i));
        }
    }

    /** 第 {@code index} 行的顶边(屏幕纵坐标)与高。 */
    public int rowTop(int index) {
        measure();
        return y + tops[index] - (int) scrollY;
    }

    public int rowHeight(int index) {
        measure();
        return tops[index + 1] - tops[index];
    }

    /** 像素级滚动位移并夹紧(宿主重建后恢复滚动位,或视口外的滚轮转发)。 */
    public void scrollBy(double px) {
        scrollY = Math.max(0, Math.min(maxScroll(), scrollY + px));
    }

    public void setItems(List<T> items) {
        this.items = items;
        scrollY = Math.min(scrollY, maxScroll());
        if (selectedIndex >= items.size()) selectedIndex = -1;
    }

    public int selectedIndex() { return selectedIndex; }

    public void select(int index) {
        selectedIndex = index >= 0 && index < items.size() ? index : -1;
    }

    public double scrollY() { return scrollY; }

    public double maxScroll() {
        measure();
        return Math.max(0, (double) tops[items.size()] - h);
    }

    /** 可视行区间 [first, last](含端点);空列表返回 {0,-1}。 */
    public int[] visibleRange() {
        if (items.isEmpty() || h <= 0) return new int[]{0, -1};
        int first = indexAt(scrollY);
        int last = indexAt(scrollY + h - 1);
        return new int[]{Math.max(0, first), last < 0 ? items.size() - 1 : last};
    }

    /** 屏幕纵坐标 → 行下标,不在任何行上返回 -1。 */
    public int rowAt(double my) {
        if (my < y || my >= y + h) return -1;
        return indexAt(my - y + scrollY);
    }

    /** 内容里的纵向位移落在哪一行;在所有行之外是 -1。 */
    private int indexAt(double offset) {
        measure();
        int n = items.size();
        if (offset < 0 || offset >= tops[n]) return -1;
        int lo = 0, hi = n - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (tops[mid] <= offset) lo = mid;
            else hi = mid - 1;
        }
        return lo;
    }

    @Override
    public void render(IDrawSurface s, NumenTheme.Colors c, int mouseX, int mouseY, long nowMs) {
        s.pushScissor(x, y, w, h);
        int[] range = visibleRange();
        int hoveredRow = contains(mouseX, mouseY) ? rowAt(mouseY) : -1;
        if (hoveredRow >= 0 && !hoverable.test(hoveredRow)) hoveredRow = -1;
        // 行悬停底统一在这画(短过渡淡入淡出),渲染回调只画内容。
        long dt = lastFrameMs < 0 ? 1000 : nowMs - lastFrameMs;
        lastFrameMs = nowMs;
        if (hoveredRow >= 0 && hoveredRow != hoverRow) {
            hoverRow = hoveredRow;
            hoverT = 0;
        }
        hoverT = NumenStyle.hoverStep(hoverT, hoveredRow == hoverRow && hoveredRow >= 0, dt);
        if (hoverT <= 0f && hoveredRow < 0) hoverRow = -1;
        for (int i = range[0]; i <= range[1]; i++) {
            int rowY = y + tops[i] - (int) scrollY;
            int rowH = tops[i + 1] - tops[i];
            // 选中底与悬停底同一几何(全行高、同宽)——两层错位会露边,看起来像
            // "选中和悬停混在一起"(真机教训);渲染回调只画内容。
            if (i == selectedIndex) {
                s.fillRect(x, rowY, w, rowH, c.selected());
            }
            if (!rowsPaintHover && i == hoverRow && hoverT > 0.01f) {
                int overlay = ((int) (((c.hover() >>> 24) & 0xFF) * hoverT) << 24)
                        | (c.hover() & 0xFFFFFF);
                s.fillRect(x, rowY, w, rowH, overlay);
            }
            renderer.render(s, c, items.get(i), i, x, rowY, w, rowH,
                    i == selectedIndex, i == hoveredRow);
        }
        s.popScissor();

        double max = maxScroll();
        if (max > 0) {   // 滚动条:轨道隐形,只画拇指
            int barH = Math.max(10, (int) ((double) h * h / tops[items.size()]));
            int barY = y + (int) ((h - barH) * (scrollY / max));
            s.fillRect(x + w - NumenStyle.SCROLLBAR_W, barY, NumenStyle.SCROLLBAR_W, barH, c.divider());
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !contains(mx, my)) return false;
        int row = rowAt(my);
        if (row >= 0) {
            if (rowClick != null) return rowClick.click(row, mx - x);
            selectedIndex = row;
            if (onSelect != null) onSelect.accept(row);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (maxScroll() <= 0) return false;
        scrollY = Math.max(0, Math.min(maxScroll(), scrollY - delta * rowHeight));
        return true;
    }
}
