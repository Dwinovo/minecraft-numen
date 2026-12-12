package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.Scroller;

/**
 * 一个分区的页:只有标题的页头,下面是这个分区的内容。窗口左边那一列选到它时调一次 {@link #entered}(向库要最新的表、重搭列表)。
 */
abstract class SectionPage extends SettingsPage {

    SectionPage(Host host) {
        super(host);
    }

    /** 页头上写的名字,也是左边那一列里这一项的名字。 */
    abstract String title();

    /** 选到这个分区。 */
    void entered() {}

    /** 分区内容的顶边:页头下面。 */
    protected final int contentTop() {
        return bodyTop();
    }

    protected final int contentH() {
        return bodyBottom() - contentTop();
    }

    @Override
    protected final void draw(Frame f) {
        PageKit.title(f, x, y, w, title());
        drawContent(f, HostThemeColors.current(), f.mouseX(), f.mouseY());
    }

    /** 画分区的内容。 */
    protected abstract void drawContent(Frame f, NumenTheme.Colors c, int mouseX, int mouseY);

    // ---- 竖着滚的内容 ----

    /** 竖着滚的那一块的顶边:页头下面。 */
    protected final int scrollTop() {
        return contentTop() - PAD_TOP;
    }

    /** 开始画竖着滚的内容:视口从 {@link #scrollTop} 到 {@code bottom}。返回内容第一行的顶边;画完交给 {@link Scroller#end}。 */
    protected final int scroll(Frame f, Scroller scroller, int bottom) {
        return scroller.begin(f, x, scrollTop(), w, bottom - scrollTop()) + PAD_TOP;
    }

    /** 这一点在竖着滚的那一块里(滚出视口的控件坐标上还在,不能接点击)。 */
    protected final boolean inScroll(double my, int bottom) {
        return my >= scrollTop() && my < bottom;
    }

    // ---- 底部那一条(保存、复制接入提示词) ----

    /** 底部那一条的高,与里面的钮的高。 */
    protected static final int FOOT_H = 33;
    protected static final int FOOT_BUTTON_H = 18;

    /** 底部那一条的顶边(内容到这里为止)。 */
    protected final int footTop() {
        return y + h - FOOT_H;
    }

    /** 画底部那一条:一道发丝线铺满页宽。返回里面的钮的顶边;钮的左右与内容对齐。 */
    protected final int foot(Frame f) {
        f.surface().roundRect(x, footTop(), w, f.hairline(), 0f, f.pal().hair(), 0, 0f);
        return footTop() + 7;
    }
}
