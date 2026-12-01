package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.frame.Frame;

/**
 * 对话流这一帧的版面:从哪里排起、多宽、是不是多人。每种块据此算自己的左缘与能占的宽,尺寸照原型。
 *
 * @param x     对话流的左缘
 * @param w     对话流的宽
 * @param group 多人会话:她们的块左边留一列放脸,连发的第一块上面标名字
 * @param marks 气泡旁边要标"谁读到这句":气泡给那几张小脸让出一条道,脸到位时什么都不用挪
 */
record Lane(int x, int w, boolean group, boolean marks) {

    static final int LINE_H = 11;
    /** 多人会话里一段话的头:12 的脸 + 名字,下面留 2。 */
    static final int LABEL_H = 14;
    private static final int AV = 12;
    /** 多人会话里她们的块整体缩进:脸宽 12 加 4 的缝。 */
    private static final int WHO_IN = 16;
    private static final int EDGE = 2;
    /** 滚动条宽。 */
    static final int SB_W = 3;
    /** 气泡最宽(原型 214)与里面字离左右边的距离;过程块最宽(原型 259)。 */
    private static final int BUBBLE_MAX = 214;
    static final int PAD_H = 7;
    private static final int PROCESS_MAX_W = 259;
    /** 已读的小脸:8 见方、之间 2,离气泡 3;最多三张,多的写成"+几"。让出的那条道放得下三张加一截数字。 */
    static final int MARK = 8, MARK_GAP = 2, MARK_OFF = 3, MARK_MAX = 3;
    private static final int MARK_LANE = 37;

    /** 她们的块左边留的那一列(放脸);就他俩时不留。 */
    private int faceCol() {
        return group ? WHO_IN : 0;
    }

    /** 她们的块的左缘:脸那一列右边。 */
    int left() {
        return x + EDGE + faceCol();
    }

    /** 主人的气泡贴的右缘。 */
    int right() {
        return x + w;
    }

    /** 居中的东西(提示行、招呼页、"回到最新"钮)的中线:滚动条那一条不算。 */
    int mid() {
        return x + (w - SB_W) / 2;
    }

    /** 一张卡、一块错误卡占的宽:从脸那一列右边铺到滚动条前。 */
    int cardW() {
        return w - EDGE - faceCol() - SB_W - 3;
    }

    int bubbleMaxW() {
        return Math.min(BUBBLE_MAX, cardW() - (marks ? MARK_LANE : 0));
    }

    /** 气泡里一行字最多多宽。 */
    int bubbleInnerW() {
        return bubbleMaxW() - PAD_H * 2;
    }

    int processW() {
        return Math.min(PROCESS_MAX_W, cardW());
    }

    /** 连发第一块上面的头:12 的脸、名字。{@code y} 是这一块的顶边。 */
    void head(Frame f, Placed p, int y) {
        if (!p.labelled) return;
        Transcript.Speaker who = p.speaker();
        who.face().flat(f.surface(), x + EDGE, y, AV);
        f.surface().drawText(who.name(), left(), NumenStyle.textTop(y, AV), f.pal().text(), false);
    }
}
