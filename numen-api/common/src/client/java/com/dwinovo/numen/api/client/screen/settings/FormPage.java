package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;

/**
 * 推进来的表单页(新建与编辑模型配置、声线、人设、工具扩展,粘贴授权地址):页头是"上一页 › 这一页"加返回钮,下面整页是表单。
 * 表单自己画字段与底部那排钮;这一页只给它位置、转事件。退一步:表单里有展开的下拉先收下拉,没有就弹出这一页。
 */
final class FormPage extends SettingsPage {

    /** 一张表单面板:五个表单面板各自接一个进来,没有的那几样事件留着默认。 */
    interface Form {
        /** 按给的矩形搭好控件;{@code window} 是下拉与选择框能用的区域。 */
        void build(int x, int y, int w, int h, UiRoot.Viewport window);

        void render(IDrawSurface s, NumenTheme.Colors c, int mouseX, int mouseY, long nowMs);

        boolean mouseClicked(double mx, double my, int button);

        default boolean mouseScrolled(double mx, double my, double amount) {
            return false;
        }

        default boolean mouseDragged(double mx, double my, double dx, double dy) {
            return false;
        }

        default boolean mouseReleased(double mx, double my, int button) {
            return false;
        }

        boolean keyPressed(int keyCode, int modifiers);

        boolean charTyped(char ch);

        /** 表单里有下拉或选择框开着。 */
        default boolean hasOverlay() {
            return false;
        }

        /** 这一页离开了(保存、取消、换分区):在途的回调作废。 */
        default void closed() {}
    }

    /** 表单底边离页底多远(底部那排钮贴着它)。 */
    private static final int FORM_BOTTOM = 8;

    private final String parent;
    private final String title;
    private final Form form;

    /** @param parent 上一页的名字(面包屑里淡的那一截) */
    FormPage(Host host, String parent, String title, Form form) {
        super(host);
        this.parent = parent;
        this.title = title;
        this.form = form;
    }

    @Override
    protected void build() {
        form.build(bodyX(), bodyTop(), bodyW(), y + h - FORM_BOTTOM - bodyTop(), viewport());
    }

    @Override
    protected void draw(Frame f) {
        PageKit.phead(f, x, y, w, parent, title, host::pop);
        form.render(f.surface(), HostThemeColors.current(), f.mouseX(), f.mouseY(), clock());
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        return built() && form.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double amount) {
        return built() && form.mouseScrolled(mx, my, amount);
    }

    @Override
    public boolean mouseDragged(double mx, double my, double dx, double dy) {
        return built() && form.mouseDragged(mx, my, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        return built() && form.mouseReleased(mx, my, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int modifiers) {
        return built() && form.keyPressed(keyCode, modifiers);
    }

    @Override
    public boolean charTyped(char ch) {
        return built() && form.charTyped(ch);
    }

    @Override
    public boolean back() {
        // 下拉、选择框开着:Esc 只收它们,不收整页
        return built() && form.hasOverlay() && form.keyPressed(KeyCodes.ESCAPE, 0);
    }

    @Override
    public void hidden() {
        form.closed();
    }
}
