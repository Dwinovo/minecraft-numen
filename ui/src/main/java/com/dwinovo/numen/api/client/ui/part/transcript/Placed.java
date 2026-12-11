package com.dwinovo.numen.api.client.ui.part.transcript;

/**
 * 排好的一块:这一帧按这一刻的宽度折好的行与高度。每种块有自己的一种(带着它折好的东西)。
 */
abstract class Placed {

    /** 连发的第一块、要标名字与脸;连发的最后一块(气泡带尾角)。由对话流按相邻两块的说话人算。 */
    boolean labelled, runEnd;
    /** 这一块连同它上面的名字一共多高。 */
    int height;

    abstract Transcript.Block block();

    /** 这一块是谁的;提示行、错误卡不是谁的,是 null(它们把连发断开)。 */
    Transcript.Speaker speaker() {
        return null;
    }

    /** 飞入按会话记录里的第几条的时刻算;不按记录飞的是 -1。 */
    int entry() {
        return -1;
    }

    /** 名字那一行占的高:标了才有。 */
    int labelH() {
        return labelled ? Lane.LABEL_H : 0;
    }
}
