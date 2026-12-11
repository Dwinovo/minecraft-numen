package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.page.Page;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.UUID;

/**
 * 设置窗口右边的一页(ADR ui 0009):分区页与推进来的表单页都是它。它管三件事——铺底、记住自己的矩形、
 * 在矩形变了或屏幕重搭过控件之后重搭自己里面的控件({@link #build});画什么、接什么事件是子类的。
 *
 * <p>页里的东西落在同一圈内边距上:{@link #bodyX}、{@link #bodyW}、{@link #bodyTop}、{@link #bodyBottom}。
 */
abstract class SettingsPage implements Page {

    /** 页向窗口要的东西。 */
    interface Host {
        Font font();

        /** 面板此刻对着的那只同伴;没对着哪一只是 {@code null}。 */
        UUID uuid();

        /** 让屏幕把控件重搭一遍(真输入框是挂在屏幕上的)。 */
        void rebuild();

        /** 屏幕重搭过几次控件:页拿它判断自己里面的控件是不是该重搭了。 */
        int generation();

        /** 交一段悬停提示,屏幕画在最上面。 */
        void tip(List<Component> lines, int x, int y);

        /** 换了主题:屏幕把自己记着的颜色重读一遍。 */
        void repaintPalette();

        /** 右边推进一页(表单、详情)。 */
        void push(SettingsPage page);

        /** 右边退一页;已经在最底下那一页就关掉窗口。 */
        void pop();
    }

    /** 页里的东西离页左右、离页头下沿、离页底各多远。 */
    private static final int PAD_X = 12;
    protected static final int PAD_TOP = 9;
    private static final int PAD_BOTTOM = 12;

    protected final Host host;
    /** 这一页此刻的矩形(最近一次画的时候给的)。 */
    protected int x, y, w, h;
    private int builtGeneration = -1;

    SettingsPage(Host host) {
        this.host = host;
    }

    @Override
    public final void render(Frame f, int x, int y, int w, int h) {
        boolean moved = x != this.x || y != this.y || w != this.w || h != this.h;
        if (moved || builtGeneration != host.generation()) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            builtGeneration = host.generation();
            build();
        }
        PageKit.pageBody(f.surface(), f.pal(), x, y, w, h);
        draw(f);
    }

    /** 画过一次了(里面的控件搭好了);事件在这之前到的一律不接。 */
    protected final boolean built() {
        return builtGeneration >= 0;
    }

    /** 按此刻的矩形搭好页里的控件。 */
    protected abstract void build();

    /** 画页头与正文;底已经铺好。 */
    protected abstract void draw(Frame f);

    /** 页头右端要不要一个图标钮(库页的重扫);没有是 {@code null}。画与点由窗口管。 */
    LibraryListPanel.HeaderAction headerAction() {
        return null;
    }

    protected final int bodyX() {
        return x + PAD_X;
    }

    protected final int bodyW() {
        return w - 2 * PAD_X;
    }

    protected final int bodyTop() {
        return y + PageKit.HEAD_H + PAD_TOP;
    }

    protected final int bodyBottom() {
        return y + h - PAD_BOTTOM;
    }

    /** 下拉与选择框能用的区域:这一页,窗口比它小时以窗口为界(缩小游戏窗口后弹层仍整块可见)。 */
    protected final UiRoot.Viewport viewport() {
        var win = Minecraft.getInstance().getWindow();
        return UiRoot.Viewport.clip(x, y, w, h, win.getGuiScaledWidth(), win.getGuiScaledHeight());
    }

    /** 给控件用的时刻(控件库的过渡走这只钟)。 */
    protected static long clock() {
        return net.minecraft.util.Util.getMillis();
    }
}
