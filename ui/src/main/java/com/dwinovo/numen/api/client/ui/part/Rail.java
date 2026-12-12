package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.List;

/**
 * 聊天页左边那一条会话列,照原型:顶上是收起的开关与搜索框的框,中间一行行会话(头像、名字、第二行字、右端的一小块),
 * 可以分成几节(每节上面一行淡字的节名),底下"新建"与"设置"。收起时只剩一条 {@link #MINI} 宽的头像道:头像、开关与底部图标
 * 留在同一个横坐标上,宽度动画里它们不动;节名收成头像道上的一小段发丝线。
 *
 * <p>收没收由屏幕层给进来({@link Model#collapsed});点开关只经 {@link Listener#collapse} 报出去。搜索框本身是屏幕层的真输入框,
 * 这里只画它的框,画完用 {@link #searchSlot} 说它该摆在哪。
 */
public final class Rail {

    public static final int FULL = 120;
    public static final int MINI = 36;
    private static final int HEAD_H = 30;
    private static final int ROW_H = 28;
    private static final int SECTION_H = 17;
    private static final int FOOT_ROW_H = 22;
    private static final int FOOT_H = 4 + FOOT_ROW_H + 2 + FOOT_ROW_H + 4;
    private static final int ICON = 10;

    /** 第二行字的颜色:平常是次级色,等你是橙、出错是红。 */
    public enum Tone { NORMAL, WAITING, ERROR }

    /** 行右端那一小块的样子:只是一截淡字,或者一枚带底色的徽标(有新话是强调色、等你是橙、出错是红)。 */
    public enum Badge { NONE, NEW, WAITING, ERROR }

    /** 列里从上往下的一样东西:一行节名,或一行会话。 */
    public sealed interface Entry permits Section, Row {}

    /** 一节的名字:它下面的行属于这一节。 */
    public record Section(String label) implements Entry {}

    /**
     * 一行会话。
     *
     * @param id     这一行的标识:点它时报出去的就是它,过渡也按它记
     * @param avatar 头像;这一行不是谁(一处入口)时是 null,画 {@code icon}
     * @param icon   没有头像时头像格里的图标;有头像时不用
     * @param line   第二行字(她在干什么,或者最后一句话)
     * @param meta   右端那一小块的字;空串 = 没有
     */
    public record Row(String id, Avatar.Model avatar, String icon, String name, String line, Tone tone, String meta,
                      Badge badge, boolean selected) implements Entry {}

    /**
     * @param toggleTip 指着收起开关时的那句提示
     */
    public record Model(List<Entry> entries, boolean collapsed, String newLabel, String settingsLabel, String toggleTip) {}

    public interface Listener {
        void open(String rowId);

        /** 点了底部的"新建";{@code (x, y)} 是那一行的左上角,新建什么的菜单贴着它开。 */
        void add(int x, int y);

        void settings();

        /** 点了收起的开关:想要的新状态。 */
        void collapse(boolean collapsed);
    }

    /** 搜索框的真输入框该摆的矩形;{@code visible} 为假时它不该在场(侧栏收起、或正收到一半)。 */
    public record SearchSlot(int x, int y, int w, int h, boolean visible) {}

    private float scroll;
    private SearchSlot search = new SearchSlot(0, 0, 0, 0, false);

    /** 侧栏这一帧的宽:收起与展开之间走 480 毫秒。 */
    public static float width(Frame f, boolean collapsed) {
        return FULL + (MINI - FULL) * mini(f, collapsed);
    }

    private static float mini(Frame f, boolean collapsed) {
        return f.anim("rail:mini", collapsed ? 1f : 0f, Ease.T3, Tween.Curve.SHEET);
    }

    public SearchSlot searchSlot() {
        return search;
    }

    /** 画在面板 {@code (px, py)} 起、{@code pw × ph} 的左边那一截里。 */
    public void render(Frame f, Model m, int px, int py, int pw, int ph, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hp = f.hairline();
        float miniT = mini(f, m.collapsed());
        // 侧栏里的字、搜索框淡出淡入:原型里它们的不透明度走 320 毫秒,宽度与箭头翻面走 480
        float labelA = f.anim("rail:label", m.collapsed() ? 0f : 1f, Ease.T2, Tween.Curve.SHEET);
        int w = Math.round(width(f, m.collapsed()));
        f.hit(px, py, w, ph, () -> { });   // 空白处也吞掉点击,不落到后面
        // 底色:整块面板的圆角形状裁到侧栏的宽,左边两角跟着面板
        s.pushScissor(px, py, w, ph);
        s.roundRect(px, py, pw, ph, PageKit.PANEL_R, pal.s1(), 0, 0f);
        s.popScissor();
        s.roundRect(px + w - hp, py, hp, ph, 0f, pal.hair(), 0, 0f);

        // 抬头:收起的开关、搜索框
        int tx = px + 9, ty = py + (HEAD_H - 18) / 2;
        float tH = f.hover("rail:toggle", f.over(tx, ty, 18, 18));
        s.roundRect(tx, ty, 18, 18, 3f, PanelPalette.fade(pal.s2(), tH), 0, 0f);
        f.icon("left", tx + 4, ty + 4, ICON, NumenStyle.mixColor(pal.text2(), pal.text(), tH), 180f * miniT);
        f.hit(tx, ty, 18, 18, () -> on.collapse(!m.collapsed()), m.toggleTip());
        int sx = tx + 18 + 5, sw = px + w - 5 - sx, sh = 17, sy = py + (HEAD_H - sh) / 2;
        if (sw > 12 && labelA > 0.02f) {
            s.roundRect(sx, sy, sw, sh, 4f, 0, PanelPalette.fade(pal.s3(), labelA), hp);
            f.icon("search", sx + 5, sy + (sh - 8) / 2, 8, PanelPalette.fade(pal.text3(), labelA), 0f);
        }
        search = new SearchSlot(sx + 5 + 8 + 4, sy, Math.max(0, sw - 5 - 8 - 4 - 4), sh, sw > 24 && labelA > 0.5f);
        s.roundRect(px, py + HEAD_H - hp, w, hp, 0f, pal.hair(), 0, 0f);

        // 会话行
        int rosterTop = py + HEAD_H, footTop = py + ph - FOOT_H;
        int content = 8;
        for (Entry e : m.entries()) content += e instanceof Row ? ROW_H : SECTION_H;
        scroll = Math.max(0f, Math.min(scroll, Math.max(0, content - (footTop - rosterTop))));
        f.pushClip(px, rosterTop, w, footTop - rosterTop);
        f.wheel(px, rosterTop, w, footTop - rosterTop, turns -> scroll -= (float) turns * ROW_H);
        int y = rosterTop + 4 - Math.round(scroll);
        for (Entry e : m.entries()) {
            int h = e instanceof Row ? ROW_H : SECTION_H;
            if (y + h > rosterTop && y < footTop) {
                if (e instanceof Row row) row(f, row, px + 4, y, w - 8, labelA, m.collapsed(), on);
                else section(f, (Section) e, px + 4, y, w - 8, labelA);
            }
            y += h;
        }
        f.popClip();

        // 底部:新同伴、设置
        s.roundRect(px, footTop, w, hp, 0f, pal.hair(), 0, 0f);
        int newX = px + 4, newY = footTop + 4;
        footRow(f, "new", "plus", m.newLabel(), newX, newY, w - 8, labelA, m.collapsed(), () -> on.add(newX, newY));
        footRow(f, "set", "gear", m.settingsLabel(), px + 4, footTop + 4 + FOOT_ROW_H + 2, w - 8, labelA, m.collapsed(),
                on::settings);
    }

    private static void footRow(Frame f, String key, String icon, String label, int x, int y, int w, float labelA,
                                boolean collapsed, Runnable run) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float h = f.hover("rail:foot:" + key, f.over(x, y, w, FOOT_ROW_H));
        int ix = x + 5, iy = y + (FOOT_ROW_H - 18) / 2;
        // 展开时整行亮;收起时只亮那个 18 的图标格
        s.roundRect(x, y, w, FOOT_ROW_H, 3f, PanelPalette.fade(pal.s2(), h * labelA), 0, 0f);
        s.roundRect(ix, iy, 18, 18, 3f, PanelPalette.fade(pal.s2(), h * (1f - labelA)), 0, 0f);
        int ink = NumenStyle.mixColor(pal.text2(), pal.text(), h);
        f.icon(icon, ix + 4, iy + 4, ICON, ink, 0f);
        if (labelA > 0.02f) {
            f.text(TextClip.fit(s, label, x + w - 5 - (ix + 18 + 6)), ix + 18 + 6, NumenStyle.textTop(y, FOOT_ROW_H),
                    PanelPalette.fade(ink, labelA));
        }
        f.hit(x, y, w, FOOT_ROW_H, run, collapsed ? label : null);
    }

    /** 节名:最淡的字,贴着这一格的底;收起时换成头像道上一小段发丝线。 */
    private static void section(Frame f, Section section, int x, int y, int w, float labelA) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        if (labelA > 0.02f) {
            f.text(TextClip.fit(s, section.label(), w - 10), x + 5, y + SECTION_H - 3 - 8, PanelPalette.fade(pal.text3(), labelA));
        }
        if (labelA < 0.98f) {
            s.roundRect(x + 5, y + 9, 18, f.hairline(), 0f, PanelPalette.fade(pal.s3(), 1f - labelA), 0, 0f);
        }
    }

    private static void row(Frame f, Row row, int x, int y, int w, float labelA, boolean collapsed, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        boolean hot = f.over(x, y, w, ROW_H);
        float h = f.hover("rail:row:" + row.id(), hot);
        float selT = f.anim("rail:rowsel:" + row.id(), row.selected() ? 1f : 0f, Ease.T1, Tween.Curve.SHEET);
        s.roundRect(x, y, w, ROW_H, 3f, NumenStyle.mixColor(PanelPalette.fade(pal.s1(), h), pal.s2(), selT), 0, 0f);
        int ax = x + 5, ay = y + (ROW_H - 18) / 2;
        if (row.avatar() != null) {
            Avatar.draw(f, row.avatar(), "row:" + row.id(), ax, ay, 18, hot ? Avatar.lookAt(f, ax, ay, 18) : null);
        } else {
            // 一处入口:头像格里是一枚图标;有事等主人时这一格是橙的
            boolean waiting = row.tone() == Tone.WAITING;
            s.roundRect(ax, ay, 18, 18, 3f, waiting ? PanelPalette.fade(pal.waiting(), 0.15f) : pal.s2(), 0, 0f);
            f.icon(row.icon(), ax + 4, ay + 4, ICON, waiting ? pal.waiting() : pal.text2(), 0f);
        }
        if (labelA > 0.02f) {
            int metaW = metaWidth(s, row);
            int tx = ax + 18 + 6, room = x + w - 5 - tx - (metaW > 0 ? metaW + 6 : 0);
            int sub = switch (row.tone()) {
                case WAITING -> pal.waiting();
                case ERROR -> pal.err();
                case NORMAL -> pal.text2();
            };
            int ty = NumenStyle.textTop(y, ROW_H, 2, 11);
            // 名字是粗体画的:按粗体的宽来截,不然会压到右端那一小块上
            f.text(TextClip.fit(s, "§l" + row.name(), room), tx, ty, PanelPalette.fade(pal.text(), labelA));
            f.text(TextClip.fit(s, row.line(), room), tx, ty + 11, PanelPalette.fade(sub, labelA));
            meta(s, pal, row, x + w - 5 - metaW, y + 5, metaW, labelA);
        }
        f.hit(x, y, w, ROW_H, () -> on.open(row.id()), collapsed ? row.name() : null);
    }

    private static int metaWidth(IDrawSurface s, Row row) {
        if (row.meta().isEmpty()) return 0;
        return row.badge() != Badge.NONE ? Math.max(12, s.textWidth(row.meta()) + 6) : s.textWidth(row.meta());
    }

    /** 行右端那一小块(原型的 metaHTML):徽标是 12 高的药丸、白字居中;不是徽标就是一截最淡的字。 */
    private static void meta(IDrawSurface s, PanelPalette pal, Row row, int x, int y, int w, float alpha) {
        if (row.meta().isEmpty() || alpha <= 0.02f) return;
        if (row.badge() == Badge.NONE) {
            s.drawText(row.meta(), x, y, PanelPalette.fade(pal.text3(), alpha), false);
            return;
        }
        int fill = switch (row.badge()) {
            case WAITING -> pal.waiting();
            case ERROR -> pal.err();
            default -> pal.accent();
        };
        s.roundRect(x, y, w, 12, 6f, PanelPalette.fade(fill, alpha), 0, 0f);
        s.drawText(row.meta(), x + (w - s.textWidth(row.meta())) / 2, NumenStyle.textTop(y, 12), PanelPalette.fade(PanelPalette.ON_ACCENT, alpha),
                false);
    }
}
