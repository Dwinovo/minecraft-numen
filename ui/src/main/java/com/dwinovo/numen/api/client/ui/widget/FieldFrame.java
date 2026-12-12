package com.dwinovo.numen.api.client.ui.widget;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;

/**
 * 字段的框——字段外观的唯一一种(原型的 .field,见 {@link NumenStyle#fieldFrame}):一圈发丝线、没有底;指针停在上面描边深一档,
 * 聚焦时描边走到最淡的字色、外面多一圈淡的。输入框、多行输入框、选择类字段({@link PickField}、{@link Dropdown} 的字段态)
 * 都只画它。出错换危险色的描边。
 *
 * <p>时间由调用方按帧给,本类不读钟。
 */
final class FieldFrame {

    private static final long MS = 160;

    /** 聚焦的进度 0~1。 */
    private float t;
    private long lastMs = -1;

    /**
     * @param active 聚焦着(或下拉开着)
     * @param hot    指针停在上面
     */
    void draw(IDrawSurface s, NumenTheme.Colors c, int x, int y, int w, int h,
              boolean active, boolean hot, boolean error, long nowMs) {
        float step = lastMs < 0 ? 0f : Math.max(0, nowMs - lastMs) / (float) MS;
        lastMs = nowMs;
        t = active ? Math.min(1f, t + step) : Math.max(0f, t - step);
        if (error) {
            s.roundRect(x, y, w, h, NumenStyle.R_CONTROL, 0, c.danger(), s.hairline());
            return;
        }
        int rest = hot ? NumenStyle.mixColor(c.inputBorder(), c.textMuted(), 0.5f) : c.inputBorder();
        NumenStyle.fieldFrame(s, x, y, w, h, rest, c.textMuted(), c.textPrimary(), t);
    }
}
