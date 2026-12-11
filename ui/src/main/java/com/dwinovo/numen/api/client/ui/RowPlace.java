package com.dwinovo.numen.api.client.ui;

/**
 * 一行在它那一组里的位置。组是一圈圆角的框,行画在框里面:第一行挨着框的顶边与上面两个角,最后一行挨着底边与下面两个角,
 * 中间的行上下都是别的行。行的底与线照这个让开框(见 {@link NumenStyle#groupRow})。
 */
public enum RowPlace {
    /** 组里只有这一行。 */
    ONLY,
    FIRST,
    MIDDLE,
    LAST;

    /** {@code count} 行里的第 {@code index} 行(从 0 数)。 */
    public static RowPlace of(int index, int count) {
        boolean top = index == 0, bottom = index == count - 1;
        return top && bottom ? ONLY : top ? FIRST : bottom ? LAST : MIDDLE;
    }

    /** 挨着框的顶边。 */
    public boolean top() {
        return this == ONLY || this == FIRST;
    }

    /** 挨着框的底边。 */
    public boolean bottom() {
        return this == ONLY || this == LAST;
    }
}
