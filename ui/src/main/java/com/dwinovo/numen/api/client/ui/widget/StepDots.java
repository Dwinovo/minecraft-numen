package com.dwinovo.numen.api.client.ui.widget;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.TextSwap;
import com.dwinovo.numen.api.client.ui.Tween;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * 几档里选一档的一行,档位从左到右由小到大。它不是输入框,所以不描边,是一条淡底(指针停在上面亮一档):左边写当前这一档的名字、
 * 后面一小段更淡的说明,右端一枚凹进去的药丸,里面每档一颗小点、当前档是一颗大的钮。点哪一档、或按住拖过去,就是哪一档;
 * 钮滑过去,左边的字淡出再淡入。
 */
public final class StepDots extends Widget {

    /** 一档:名字,和一小段说明(没有是空串)。 */
    public record Step(String label, String detail) {}

    private static final int PILL_H = 11;
    private static final float DOT = 3f;
    private static final float KNOB = 7f;
    /** 相邻两档的间距:钮的直径加 2。 */
    private static final int PITCH = 9;
    /** 药丸里两头留的边。 */
    private static final int PAD = 3;
    /** 药丸离这一行右边多远(与 {@link PickField} 的箭头同一个数)。 */
    private static final int INSET = 4;
    /** 名字与说明之间、字与药丸之间空多少。 */
    private static final int GAP = 6;

    private final List<Step> steps;
    private final IntConsumer onSelect;
    private int selected;
    private boolean dragging;
    /** 钮在第几档上(小数是滑在两档之间)。 */
    private final Tween knob;
    private final TextSwap label;
    private final TextSwap detail;
    /** 悬停进度(0~1,和别的控件同一种收放)。 */
    private float hoverT;
    private long lastFrameMs = -1;

    /** @param steps 至少一档 */
    public StepDots(List<Step> steps, int selected, IntConsumer onSelect) {
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("no steps to choose from");
        }
        this.steps = List.copyOf(steps);
        this.selected = Math.max(0, Math.min(steps.size() - 1, selected));
        this.onSelect = onSelect;
        this.knob = new Tween(this.selected);
        this.label = new TextSwap(steps.get(this.selected).label());
        this.detail = new TextSwap(steps.get(this.selected).detail());
    }

    public int selected() {
        return selected;
    }

    private int pillW() {
        return (steps.size() - 1) * PITCH + Math.round(KNOB) + 2 * PAD;
    }

    private int pillX() {
        return x + w - INSET - pillW();
    }

    /** 第 {@code at} 档(可以是小数)的中心在哪。 */
    private float centerX(float at) {
        return pillX() + PAD + KNOB / 2f + at * PITCH;
    }

    /** 指针的横坐标落在哪一档的那一格里;药丸两头以外的归到最近的一档。 */
    private int stepAt(double mx) {
        int i = (int) Math.floor((mx - (centerX(0) - PITCH / 2f)) / PITCH);
        return Math.max(0, Math.min(steps.size() - 1, i));
    }

    private boolean overPill(double mx, double my) {
        return contains(mx, my) && mx >= pillX() && mx < pillX() + pillW();
    }

    @Override
    public void render(IDrawSurface s, NumenTheme.Colors c, int mouseX, int mouseY, long nowMs) {
        long dt = lastFrameMs < 0 ? 1000 : nowMs - lastFrameMs;
        lastFrameMs = nowMs;
        hoverT = NumenStyle.hoverStep(hoverT, enabled && contains(mouseX, mouseY), dt);
        if (!enabled) s.pushAlpha(0.4f);
        s.roundRect(x, y, w, h, NumenStyle.R_CONTROL, NumenStyle.mixColor(c.sectionBg(), c.hover(), hoverT), 0, 0f);

        // 药丸是这条底上凹进去的一槽:拿面板的底色盖回去一半
        int px = pillX();
        float cy = y + h / 2f;
        s.roundRect(px, cy - PILL_H / 2f, pillW(), PILL_H, PILL_H / 2f, PanelPalette.fade(c.panelBg(), 0.55f), 0, 0f);
        int over = enabled && overPill(mouseX, mouseY) ? stepAt(mouseX) : -1;
        for (int i = 0; i < steps.size(); i++) {
            s.roundRect(centerX(i) - DOT / 2f, cy - DOT / 2f, DOT, DOT, DOT / 2f,
                    i == over ? c.textSecondary() : c.textMuted(), 0, 0f);
        }
        knob.to(selected, Ease.T1, nowMs);
        s.roundRect(centerX(knob.at(nowMs)) - KNOB / 2f, cy - KNOB / 2f, KNOB, KNOB, KNOB / 2f, c.textPrimary(), 0, 0f);

        Step cur = steps.get(selected);
        int left = x + NumenStyle.FIELD_PAD + 1, right = px - GAP, ty = NumenStyle.textTop(y, h);
        String name = TextClip.fit(s, label.text(cur.label(), nowMs, false), Math.max(0, right - left));
        s.drawText(name, left, ty, PanelPalette.fade(c.textPrimary(), label.alpha(nowMs)), false);
        int noteX = left + s.textWidth(name) + GAP;
        String note = TextClip.fit(s, detail.text(cur.detail(), nowMs, false), Math.max(0, right - noteX));
        if (!note.isEmpty()) {
            s.drawText(note, noteX, ty, PanelPalette.fade(c.textMuted(), detail.alpha(nowMs)), false);
        }
        if (!enabled) s.popAlpha();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !enabled || !overPill(mx, my)) return false;
        dragging = true;
        pick(stepAt(mx));
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, double dx, double dy) {
        if (!dragging) return false;
        pick(stepAt(mx));
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (!dragging) return false;
        dragging = false;
        return true;
    }

    private void pick(int step) {
        if (step != selected) {
            selected = step;
            onSelect.accept(step);
        }
    }
}
