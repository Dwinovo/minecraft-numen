package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.screen.Nb;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.TextWrap;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.part.PageKit;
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
}
