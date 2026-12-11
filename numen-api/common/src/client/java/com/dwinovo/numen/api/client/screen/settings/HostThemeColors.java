package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;

/**
 * 宿主主题 → NumenUI 令牌的桥。内嵌进 G 面板的 NumenUI 组件必须穿宿主的
 * 皮肤(纸面底、金色 CTA、主题化正文色),否则就是客厅里的异色地砖;
 * 独立新式屏幕(如 /numen 设置)才用 NumenTheme 自带配色。
 * 按主题实例记忆化——渲染帧内零分配的纪律不破。
 */
public final class HostThemeColors {

    private static UiTheme cachedTheme;
    private static NumenTheme.Colors cached;

    private HostThemeColors() {}

    public static NumenTheme.Colors current() {
        UiTheme th = UiTheme.current();
        if (th != cachedTheme || cached == null) {
            cachedTheme = th;
            cached = bridge(th);
        }
        return cached;
    }

    private static NumenTheme.Colors bridge(UiTheme th) {
        boolean dark = th.isDark();
        PanelPalette p = PanelPalette.of(dark, PanelPalette.DEFAULT_ACCENT);
        return new NumenTheme.Colors(
                p.solid(),                             // panelBg(下拉弹层底=面板的不透明底)
                p.s1(), p.s3(),                        // sectionBg / divider
                p.text(), p.text2(), p.text3(),        // 文字三级:正文;次级(标签、副标题、说明);最淡的只给占位字、时间戳、置灰
                p.accent(), p.err(), p.ok(), p.waiting(),   // accent/danger/success/warning
                p.s1(), p.s3(),                        // 输入底/描边:新界面的输入框是 s1 底、发丝描边
                p.s2(),                                // hover:指针反馈的叠加色(不是实底)
                PanelPalette.fade(p.accent(), 0.16f),  // selected:强调色淡染
                p.s2(), p.text2(),                     // badge 底/字
                dark ? mix(p.ok(), 0xFF000000, 0.62f)  // toast info:绿系(正常=成功语义)
                     : mix(p.ok(), 0xFFFFFFFF, 0.78f),
                dark ? mix(p.waiting(), 0xFF000000, 0.55f)   // toast warn:暗主题深调/亮主题浅调
                     : mix(p.waiting(), 0xFFFFFFFF, 0.72f),
                dark ? mix(p.err(), 0xFF000000, 0.55f)  // toast error 同理
                     : mix(p.err(), 0xFFFFFFFF, 0.72f),
                p.text());                             // toast 文字跟主题
    }

    private static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000
                | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8)
                | (int) (ab + (bb - ab) * t);
    }
}
