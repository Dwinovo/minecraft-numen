package com.dwinovo.numen.api.client.screen.chat;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * 聊天页中间那一块里的东西:她的记录({@link ChatView})、一段聊天({@link RoomView})、申请页({@link RequestsView}),
 * 同一时刻只有一样。屏幕只认这一个面:画在哪、指针与滚轮落在它上面时交给它。
 */
public interface CenterView {

    /**
     * @param topInset 顶上留的空:名字胶囊浮在这一块上面
     */
    void render(GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, int topInset);

    boolean mouseClicked(double mx, double my);

    default boolean mouseDragged(double mx, double my) {
        return false;
    }

    default boolean mouseReleased() {
        return false;
    }

    boolean mouseScrolled(double sy);

    /** 换了内容(或面板不再对着它):上一份内容的一切都忘掉。 */
    void reset();

    /** 贴回最底(主人刚发了一句)。 */
    default void pinToBottom() {
    }

    /** 滑块贴正文区的哪条右缘。 */
    default void scrollbarRight(int x) {
    }
}
