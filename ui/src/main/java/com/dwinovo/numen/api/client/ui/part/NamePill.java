package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

/**
 * 浮在对话上面的名字胶囊,照原型的 {@code .chead}:一颗头、粗体的名字,居中在对话那一块的顶上;悬停时长出一枚箭头
 * (资料面板已经开着时只加深),点它开关资料面板。它后面、对话的顶上是一道从面板实色到全透的渐隐,字不会在胶囊后面硬切。
 */
public final class NamePill {

    private NamePill() {}

    public static final int HEIGHT = 20;
    public static final int TOP = 6;
    private static final int NAME_MAX = 132;
    private static final int FADE_H = 16;

    /**
     * @param key      这是谁的胶囊:头的动作按它记
     * @param avatar   头像;这一页不是谁(一处入口)时是 null,画 {@code lead}
     * @param lead     没有头像时头像那一格里的图标;有头像时不用
     * @param note     名字后面一截最淡的字(群的人数);没有是 null
     * @param icon     名字后面的一枚小图标(只是看着、不在里面的聊天);没有是 null
     * @param paneOpen 资料面板开着:悬停不再长箭头
     */
    public record Model(String key, Avatar.Model avatar, String lead, String name, String note, String icon, boolean paneOpen) {}

    /**
     * 画在对话那一块({@code mainX} 起、宽 {@code mainW})的顶上;{@code top} 是面板的上缘。
     */
    public static void render(Frame f, Model m, int mainX, int mainW, int top, Runnable toggle) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        String name = TextClip.fit(s, m.name(), NAME_MAX);
        int nameW = s.textWidth("§l" + name);
        float cx = mainX + mainW / 2f;
        // 原型的 .msgwrap::before:顶上 16 高,从面板的实色渐变到全透
        s.fillGradient(mainX, top, mainW, FADE_H, pal.solid(), PanelPalette.fade(pal.solid(), 0f));
        int noteW = m.note() == null ? 0 : 4 + s.textWidth(m.note());
        int iconW = m.icon() == null ? 0 : 4 + 9;
        int baseW = 3 + 14 + 5 + nameW + noteW + iconW + 5 - 5 + 8;
        // 胶囊的箭头:悬停且资料面板没开才长出来;感应区比胶囊左右各宽 8,箭头长出来时指针不会掉出去
        boolean near = pointerIn(f, cx - baseW / 2f - 8, top + TOP, baseW + 16, HEIGHT);
        // 原型的 .chev:宽度与外距走 320 毫秒(一共撑开 11),它自己的不透明度走 160
        float chevW = f.anim("pill:chev:w", near && !m.paneOpen() ? 1f : 0f, Ease.T2, Tween.Curve.SHEET);
        float chev = f.anim("pill:chev:a", near && !m.paneOpen() ? 1f : 0f, Ease.T1, Tween.Curve.SHEET);
        float w = baseW + 11 * chevW;
        float x = cx - w / 2f, y = top + TOP;
        float h = f.hover("pill", pointerIn(f, x, y, w, HEIGHT));
        // 实色的面、一圈发丝线,不带阴影
        s.roundRect(x, y, w, HEIGHT, 5f, pal.solid(), pal.s2(), f.hairline());
        s.roundRect(x, y, w, HEIGHT, 5f, PanelPalette.fade(pal.s1(), h), 0, 0f);
        if (m.avatar() != null) {
            Avatar.plain(f, m.avatar(), "pill:" + m.key(), Math.round(x + 3), Math.round(y + 3), 14);
        } else {
            s.roundRect(Math.round(x + 3), Math.round(y + 3), 14, 14, 3f, pal.s2(), 0, 0f);
            f.icon(m.lead(), Math.round(x + 3) + 2.5f, Math.round(y + 3) + 2.5f, 9, pal.text2(), 0f);
        }
        int nameX = Math.round(x + 3 + 14 + 5);
        f.text("§l" + name, nameX, NumenStyle.textTop(Math.round(y), HEIGHT), pal.text());
        if (m.note() != null) f.text(m.note(), nameX + nameW + 4, NumenStyle.textTop(Math.round(y), HEIGHT), pal.text3());
        if (m.icon() != null) f.icon(m.icon(), nameX + nameW + noteW + 4, Math.round(y + (HEIGHT - 9) / 2f), 9, pal.text3(), 0f);
        if (chev > 0.02f) {
            f.icon("right", Math.round(x + w - 8 - 7 - 1), Math.round(y + (HEIGHT - 8) / 2f), 8,
                    PanelPalette.fade(pal.text3(), chev), 0f);
        }
        f.hit(Math.round(x), Math.round(y), Math.round(w), HEIGHT, toggle);
    }

    /** 指针在不在一个边界不落在整数上的矩形里。 */
    private static boolean pointerIn(Frame f, float x, float y, float w, float h) {
        return f.mouseX() >= x && f.mouseX() < x + w && f.mouseY() >= y && f.mouseY() < y + h;
    }
}
