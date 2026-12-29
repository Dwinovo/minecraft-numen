package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.Scroller;

import java.util.List;
import java.util.function.Supplier;

/**
 * 库里一条的只读页:先是一组行——从哪来、能对它做什么(复制、打开文件夹、删除),它的内容在最后,因为内容可以很长,
 * 点得动的不该被它挤到要滚才看得见。插件带来的条目、读不通的条目、技能(技能是目录,改它拿编辑器改文件)点开都是它;
 * 主人自己的、能在界面里改的条目点开是表单({@link FormPage})。
 */
class EntryPage extends SettingsPage {

    /** 组里的一行:一件事实(名字与值),或一个点得动的动作({@code run} 不是 {@code null});{@code danger} 是红字(删除)。 */
    record Line(String key, String label, String value, boolean danger, Runnable run) {

        static Line fact(String key, String label, String value) {
            return new Line(key, label, value, false, null);
        }

        static Line action(String key, String label, Runnable run) {
            return new Line(key, label, null, false, run);
        }

        static Line danger(String key, String label, Runnable run) {
            return new Line(key, label, null, true, run);
        }
    }

    private final String parent;
    private final String title;
    private final String heading;
    private final String about;
    private final Supplier<List<Line>> lines;
    private final Scroller scroller = new Scroller();

    /**
     * @param parent  页头上返回去的那一页叫什么
     * @param heading 它的内容的小标题
     * @param about   它的内容
     * @param lines   那一组行,每帧现问
     */
    EntryPage(Host host, String parent, String title, String heading, String about, Supplier<List<Line>> lines) {
        super(host);
        this.parent = parent;
        this.title = title;
        this.heading = heading;
        this.about = about;
        this.lines = lines;
    }

    @Override
    protected void build() {}

    @Override
    protected final void draw(Frame f) {
        PageKit.phead(f, x, y, w, parent, title, host::pop);
        int gx = bodyX(), gw = bodyW();
        int cy = scroller.begin(f, x, y + PageKit.HEAD_H, w, h - PageKit.HEAD_H) + PAD_TOP;
        int top = cy;
        List<Line> rows = lines.get();
        for (int i = 0; i < rows.size(); i++) {
            Line row = rows.get(i);
            RowPlace place = RowPlace.of(i, rows.size());
            cy += row.run() == null
                    ? PageKit.navRow(f, "entry:" + row.key(), gx, cy, gw, null, row.label(), null, row.value(), false, place, null)
                    : PageKit.actionRow(f, "entry:" + row.key(), gx, cy, gw, row.label(),
                            row.danger() ? HostThemeColors.current().danger() : f.pal().text(), place, row.run());
        }
        PageKit.groupFrame(f, gx, top, gw, cy - top);
        cy = more(f, gx, cy, gw);
        cy += PageKit.groupTitle(f, gx, cy, heading);
        cy += PageKit.paragraph(f, gx + 1, cy, gw - 2, about, f.pal().text2());
        scroller.end(f, cy + 10);
    }

    /** 那一组行与它的内容之间还有的行;返回画到了哪。 */
    protected int more(Frame f, int gx, int cy, int gw) {
        return cy;
    }
}
