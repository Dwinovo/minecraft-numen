package com.dwinovo.numen.api.client.ui;

/**
 * 新界面的颜色:一层 94% 不透明的底,上面只叠几档白(夜间)或黑(日间)的透明度,字三档灰,状态三色,一个强调色。
 * 层级靠叠加的透明度与发丝线,不靠另起颜色——换主题只换这一张表。
 *
 * @param panel  面板底(94% 不透明)
 * @param solid  不透明的面板色:名字胶囊、对话顶上的渐隐
 * @param s1     最淡的一层叠加:行悬停、侧栏底、输入框底
 * @param s2     中一层:选中行、她的气泡、按钮
 * @param s3     最深的一层:描边、滚动条
 * @param hair   发丝分隔线
 * @param text   正文
 * @param text2  次级字
 * @param text3  最淡的字(占位、时间、值)
 * @param ok     成功
 * @param waiting 等你
 * @param err    出错
 * @param accent 强调色(主人的气泡、勾、发送键)
 */
public record PanelPalette(int panel, int solid, int s1, int s2, int s3, int hair,
                           int text, int text2, int text3, int ok, int waiting, int err, int accent) {

    /** 默认强调色:iOS 蓝。 */
    public static final int DEFAULT_ACCENT = 0xFF0A84FF;
    /** 强调色底上的字。 */
    public static final int ON_ACCENT = 0xFFFFFFFF;

    public static PanelPalette of(boolean dark, int accent) {
        return dark
                ? new PanelPalette(0xF01C1C1F, 0xFF1C1C1F, 0x0FFFFFFF, 0x1AFFFFFF, 0x2BFFFFFF, 0x17FFFFFF,
                        0xFFF3F3F5, 0xFFA2A2AA, 0xFF6C6C74, 0xFF32D74B, 0xFFFF9F0A, 0xFFFF453A, accent)
                : new PanelPalette(0xF0F8F8FA, 0xFFF8F8FA, 0x0B000000, 0x13000000, 0x21000000, 0x17000000,
                        0xFF111114, 0xFF6A6A72, 0xFFA0A0A8, 0xFF34C759, 0xFFFF9500, 0xFFFF3B30, accent);
    }

    /** 颜色 {@code argb} 的不透明度再乘 {@code k}(淡入淡出)。 */
    public static int fade(int argb, float k) {
        int a = Math.round((argb >>> 24) * Math.max(0f, Math.min(1f, k)));
        return (argb & 0xFFFFFF) | (a << 24);
    }
}
