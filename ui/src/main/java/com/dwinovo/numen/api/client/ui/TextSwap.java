package com.dwinovo.numen.api.client.ui;

/**
 * 一行字换内容:旧字淡出、换成新字、再淡入(原型的 {@code swapText}:各 140 毫秒的不透明度过渡,曲线是 CSS 默认的 ease)。
 * 时间由调用方注入;减少动效时直接换。
 */
public final class TextSwap {

    /** 淡出、淡入各用多久:原型里写死的 140 毫秒。 */
    public static final int HALF_MS = 140;

    private String shown;
    private String pending;
    private boolean out;
    private final Tween fade = new Tween(1f);

    public TextSwap(String initial) {
        this.shown = initial;
        this.pending = initial;
    }

    /** 此刻该画的字:{@code target} 换了就开始换,换到一半又换了就改去新的。 */
    public String text(String target, long nowMs, boolean reduced) {
        if (reduced) {
            shown = target;
            pending = target;
            out = false;
            fade.snap(1f);
            return shown;
        }
        if (!target.equals(pending)) {
            pending = target;
            if (!target.equals(shown) || out) {
                out = true;
                fade.to(0f, HALF_MS, nowMs, Tween.Curve.CSS);
            }
        }
        if (out && fade.at(nowMs) <= 0f && !fade.running(nowMs)) {
            shown = pending;
            out = false;
            fade.to(1f, HALF_MS, nowMs, Tween.Curve.CSS);
        }
        return shown;
    }

    /** 此刻这行字的不透明度 0..1(先调 {@link #text})。 */
    public float alpha(long nowMs) {
        return fade.at(nowMs);
    }
}
