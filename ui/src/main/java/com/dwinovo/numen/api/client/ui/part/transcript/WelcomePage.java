package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.List;
import java.util.function.Consumer;

/**
 * 招呼页,照原型的空状态:和她还没说过话时,聊天区正中竖排她的大头像、粗体的名字、一句话("人设 · 型号"),下面一列建议。
 * 点一条建议 = 主人把这句话发出去。整页淡入并从下面升上来,第一句话发出去时淡出、不硬切。
 */
final class WelcomePage {

    private static final int FACE = 40;
    private static final int GAP = 6, LINE_GAP = 2, CHIPS_GAP = 9;
    private static final int CHIP_H = 18, CHIP_PAD_H = 9, CHIP_ROW_GAP = 3;
    /** 升上来的那一小段。 */
    private static final int RISE = 6;

    private final Tween shown = new Tween(0f);
    /** 新建的对话流还没画过:第一帧该在就已经在,不淡进来。{@link #reset} 之后来的照常淡入。 */
    private boolean firstFrame = true;
    private boolean on;

    void reset() {
        shown.snap(0f);
    }

    /** 此刻露出几成(这一帧 {@link #update} 之前问,得到的是上一帧的)。 */
    float shown(long now) {
        return shown.at(now);
    }

    /**
     * 这一帧该不该在场;来时走 T3、走时走 T1。返回此刻露出几成。
     */
    float update(Frame f, boolean on) {
        this.on = on;
        if (firstFrame) {
            shown.snap(on ? 1f : 0f);
            firstFrame = false;
        }
        shown.to(on ? 1f : 0f, f.ms(on ? Ease.T3 : Ease.T1), f.now());
        return shown.at(f.now());
    }

    /** 画在 {@code (x, y)} 起、{@code w × h} 的正中。 */
    void draw(Frame f, Transcript.Welcome wl, Lane lane, int y, int h, Consumer<String> say) {
        float e = shown.at(f.now());
        // 淡到这么淡就不画:四边形在这之前已被着色器丢掉,字不能比它们多留几帧
        if (e < 0.1f) return;
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        List<String> chips = wl.suggestions();
        // 40 的头、粗体名字、一句话,下面一列按钮(高 18、横向各 9 的内边距、间隔 3)
        int total = FACE + GAP + Lane.LINE_H + LINE_GAP + Lane.LINE_H + CHIPS_GAP
                + chips.size() * CHIP_H + (chips.size() - 1) * CHIP_ROW_GAP;
        int mid = lane.mid();
        int top = y + Math.max(4, (h - total) / 2) + Math.round(RISE * (1f - e));
        f.pushClip(lane.x(), y, lane.w(), h);
        wl.face().head(s, "welcome:" + wl.key(), wl.busy(), null, f.now(), mid - FACE / 2f, top, FACE,
                PanelPalette.fade(0xFFFFFFFF, e));
        int ty = top + FACE + GAP;
        String bold = "§l" + wl.name();
        s.drawText(bold, mid - s.textWidth(bold) / 2, ty, PanelPalette.fade(pal.text(), e), false);
        ty += Lane.LINE_H + LINE_GAP;
        s.drawText(wl.about(), mid - s.textWidth(wl.about()) / 2, ty, PanelPalette.fade(pal.text2(), e), false);
        int cy = ty + Lane.LINE_H + CHIPS_GAP;
        for (int i = 0; i < chips.size(); i++) {
            String label = chips.get(i);
            int cw = s.textWidth(label) + CHIP_PAD_H * 2;
            int cx = mid - cw / 2;
            // 正在退场的不接指针
            float k = f.hover("welcome:chip:" + i, on && f.over(cx, cy, cw, CHIP_H));
            s.roundRect(cx, cy, cw, CHIP_H, 3f, PanelPalette.fade(pal.s1(), k * e), PanelPalette.fade(pal.s3(), e),
                    f.hairline() * 1.5f);
            s.drawText(label, cx + CHIP_PAD_H, NumenStyle.textTop(cy, CHIP_H), PanelPalette.fade(pal.text(), e), false);
            if (on) f.hit(cx, cy, cw, CHIP_H, () -> say.accept(label));
            cy += CHIP_H + CHIP_ROW_GAP;
        }
        f.popClip();
    }
}
