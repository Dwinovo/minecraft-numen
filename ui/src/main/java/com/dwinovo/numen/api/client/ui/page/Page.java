package com.dwinovo.numen.api.client.ui.page;

import com.dwinovo.numen.api.client.ui.frame.Frame;

/**
 * 页的契约:面板里的每一页、设置窗口右边的每一页都只实现这一组方法。页自己铺底、自己排版;放在哪一层、怎么进退场是
 * {@link PageStack} 的事,页不知道。
 *
 * <p>事件的返回值都是"我吃掉了"。坐标与画的时候是同一套(页栈在过渡中不转发事件,所以页收到的事件一定落在它没有位移的时候)。
 */
public interface Page {

    /** 画这一帧:{@code f} 是这一帧的交互上下文(画布、调色表、指针、时刻),矩形是这一页的位置。 */
    void render(Frame f, int x, int y, int w, int h);

    default boolean mouseClicked(double mx, double my, int button) {
        return false;
    }

    default boolean mouseScrolled(double mx, double my, double amount) {
        return false;
    }

    default boolean mouseDragged(double mx, double my, double dx, double dy) {
        return false;
    }

    default boolean mouseReleased(double mx, double my, int button) {
        return false;
    }

    default boolean keyPressed(int keyCode, int modifiers) {
        return false;
    }

    default boolean charTyped(char ch) {
        return false;
    }

    /**
     * 退一步:页里还有可退的(展开的下拉、开着的菜单、没关的确认)就自己退并返回 {@code true};没有就返回 {@code false},
     * 由拿着它的页栈把这一页弹出去。
     */
    default boolean back() {
        return false;
    }

    /** 这一页到了栈顶(刚推进来,或上面那页弹走了)。 */
    default void shown() {}

    /** 这一页离开了栈顶(被盖住,或被弹走、换掉)。弹走与换掉之后不会再回来。 */
    default void hidden() {}
}
