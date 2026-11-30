package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.screen.Nb;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.TextWrap;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.Scroller;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * 一个分区的页:只有标题的页头,下面是这个分区的内容。窗口左边那一列选到它时调一次 {@link #entered}(向库要最新的表、重搭列表)。
 *
 * <p>面板对着一只分享来的同伴时,技能、工具、权限这三页顶上有一句"她用的是创建者的那一份"——哪一页有这一句由
 * {@link #sharedNoteKey} 说,折行与让位在这里做一份。
 */
abstract class SectionPage extends SettingsPage {

    /** 那一句的行距与它下面留的空。 */
    private static final int NOTE_LINE_H = 10;
    private static final int NOTE_GAP = 5;

    SectionPage(Host host) {
        super(host);
    }

    /** 页头上写的名字,也是左边那一列里这一项的名字。 */
    abstract String title();

    /** 选到这个分区。 */
    void entered() {}

    /** 面板对着分享来的同伴时页顶那一句的语言键(参数:她的名字、创建者的名字);这一页没有这一句是 {@code null}。 */
    protected String sharedNoteKey() {
        return null;
    }

    private List<String> sharedNote() {
        String key = sharedNoteKey();
        if (key == null || host.uuid() == null) return List.of();
        var her = NumenRoster.instance().entry(host.uuid());
        if (her == null || !her.sharedWith(ClientCompanions.viewer())) return List.of();
        return TextWrap.wrap(I18n.get(key, her.name(), her.creator().shown()), bodyW(), host.font()::width, 0);
    }

    /** 分区内容的顶边:页头下面,有那一句时再让到它下面。 */
    protected final int contentTop() {
        int lines = sharedNote().size();
        return bodyTop() + (lines == 0 ? 0 : lines * NOTE_LINE_H + NOTE_GAP);
    }

    protected final int contentH() {
        return bodyBottom() - contentTop();
    }

    @Override
    protected final void draw(Frame f) {
        PageKit.title(f, x, y, w, title());
        var g = ((McDrawSurface) f.surface()).graphics();
        int noteY = bodyTop();
        for (String line : sharedNote()) {
            Nb.text(g, host.font(), Component.literal(line), bodyX(), noteY, f.pal().text2());
            noteY += NOTE_LINE_H;
        }
        drawContent(f, HostThemeColors.current(), f.mouseX(), f.mouseY());
    }

    /** 画分区的内容。 */
    protected abstract void drawContent(Frame f, NumenTheme.Colors c, int mouseX, int mouseY);

    // ---- 竖着滚的内容 ----

    /** 竖着滚的那一块的顶边:页头(有那一句时是那一句)下面。 */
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
