package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.TextWrap;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.List;

/**
 * 申请页,照原型:等主人点头的是一张张卡(谁、要什么、一句说明,右下"拒绝""同意"),他发出去还没成的是一组行(行尾"撤回")。
 * 答过的卡收成一行,说结果;没有任何申请时正中一句话。
 *
 * <p>它只吃要画的记录({@link Model}),不知道申请是什么:卡上的字全由拼页的那一边给,点了什么只把卡的标识报出去。
 */
public final class RequestsPage {

    private static final int MAX_W = 286;
    private static final int PAD_X = 8, PAD_TOP = 7, PAD_BOTTOM = 8;
    private static final int LINE_H = 11;
    private static final int BUTTON_H = 18, BUTTON_GAP = 4, BUTTON_TOP = 7, BUTTON_MIN_W = 44;
    private static final int FACE = 18, FACE_GAP = 7;
    private static final int DONE_H = 16;
    private static final int CARD_GAP = 4;
    private static final int SENT_ROW_H = 30;

    /** 一张卡答成了什么;还没答是 {@link #PENDING}。 */
    public enum Outcome { PENDING, ACCEPTED, DECLINED }

    /**
     * 等主人点头的一条。
     *
     * @param id      这一条的标识:点了什么报出去的就是它,收起的过渡也按它记
     * @param settled 答过之后那一行说的话;还没答时用不到
     * @param busy    答复已经发出去、还没回来:两枚钮先不接点击
     */
    public record Card(String id, Avatar.Model avatar, String title, String detail, Outcome outcome, String settled, boolean busy) {}

    /** 主人发出去、还在等别人的一条。 */
    public record Sent(String id, Avatar.Model avatar, String title, String waiting) {}

    public record Model(String awaitingTitle, List<Card> awaiting, String sentTitle, List<Sent> sent, String accept,
                        String decline, String cancel, String emptyTitle, String emptyDetail) {}

    public interface Listener {
        void accept(String id);

        void decline(String id);

        void cancel(String id);
    }

    private float scroll;
    private int content;

    /** 换了一份内容(重新打开这一页):从顶上看起。 */
    public void reset() {
        scroll = 0f;
    }

    /**
     * 画在 {@code (x, y)} 起、{@code w × h} 里。
     *
     * @param topInset 顶上留的空:名字胶囊浮在上面
     */
    public void render(Frame f, Model m, int x, int y, int w, int h, int topInset, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        if (m.awaiting().isEmpty() && m.sent().isEmpty()) {
            int cy = y + h / 2 - LINE_H;
            String title = "§l" + m.emptyTitle();
            f.text(title, x + (w - s.textWidth(title)) / 2, cy, pal.text());
            f.text(m.emptyDetail(), x + (w - s.textWidth(m.emptyDetail())) / 2, cy + LINE_H + 2, pal.text2());
            return;
        }
        int colW = Math.min(MAX_W, w - 4), cx = x + (w - colW) / 2;
        scroll = Math.max(0f, Math.min(scroll, Math.max(0, content - h)));
        f.pushClip(x, y, w, h);
        f.wheel(x, y, w, h, turns -> scroll -= (float) turns * 22f);
        int cy = y + topInset - Math.round(scroll);
        if (!m.awaiting().isEmpty()) {
            cy += PageKit.groupTitle(f, cx, cy - PageKit.GROUP_TITLE_TOP + 2, m.awaitingTitle()) - PageKit.GROUP_TITLE_TOP + 2;
            for (Card card : m.awaiting()) cy += card(f, m, card, cx, cy, colW, on) + CARD_GAP;
        }
        if (!m.sent().isEmpty()) {
            cy += PageKit.groupTitle(f, cx, cy, m.sentTitle());
            int total = m.sent().size() * SENT_ROW_H;
            PageKit.groupFrame(f, cx, cy, colW, total);
            for (int i = 0; i < m.sent().size(); i++) {
                if (i > 0) s.roundRect(cx, cy, colW, f.hairline(), 0f, pal.s3(), 0, 0f);
                sent(f, m, m.sent().get(i), cx, cy, colW, on);
                cy += SENT_ROW_H;
            }
        }
        content = cy + 8 + Math.round(scroll) - y;
        f.popClip();
    }

    /** 一张卡;答过了收成一行。返回它这一帧的高。 */
    private static int card(Frame f, Model m, Card c, int x, int y, int w, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int textX = x + PAD_X + FACE + FACE_GAP, textW = w - PAD_X * 2 - FACE - FACE_GAP;
        List<String> detail = TextWrap.wrap(c.detail(), textW, s::textWidth, 0);
        int openH = PAD_TOP + LINE_H + detail.size() * LINE_H + BUTTON_TOP + BUTTON_H + PAD_BOTTOM;
        boolean pending = c.outcome() == Outcome.PENDING;
        // 答过的卡:高度走 480 收到一行,卡里的东西与那一行的字各走 320 交叉淡入淡出(原型的 .coll)
        float open = f.anim("rq:open:" + c.id(), pending ? 1f : 0f, Ease.T3, Tween.Curve.SHEET);
        float body = f.anim("rq:body:" + c.id(), pending ? 1f : 0f, Ease.T2, Tween.Curve.SHEET);
        int h = Math.round(DONE_H + (openH - DONE_H) * open);
        s.roundRect(x, y, w, h, 5f, PanelPalette.fade(pal.s1(), open), PanelPalette.fade(pal.hair(), open), f.hairline());
        f.pushClip(x, y, w, h);
        if (body > 0.02f) {
            s.pushAlpha(body);
            Avatar.plain(f, c.avatar(), "rq:" + c.id(), x + PAD_X, y + PAD_TOP + 1, FACE);
            f.text("§l" + TextClip.fit(s, c.title(), textW), textX, NumenStyle.textTop(y + PAD_TOP, LINE_H), pal.text());
            for (int i = 0; i < detail.size(); i++) {
                f.text(detail.get(i), textX, NumenStyle.textTop(y + PAD_TOP + LINE_H * (i + 1), LINE_H), pal.text2());
            }
            int by = y + PAD_TOP + LINE_H + detail.size() * LINE_H + BUTTON_TOP;
            int aw = Math.max(BUTTON_MIN_W, PageKit.buttonWidth(f, null, m.accept()));
            int dw = Math.max(BUTTON_MIN_W, PageKit.buttonWidth(f, null, m.decline()));
            int ax = x + w - PAD_X - aw, dx = ax - BUTTON_GAP - dw;
            boolean live = pending && !c.busy() && open > 0.98f;
            if (live) {
                PageKit.button(f, "rq:no:" + c.id(), dx, by, dw, BUTTON_H, null, m.decline(), () -> on.decline(c.id()));
                PageKit.primary(f, "rq:yes:" + c.id(), ax, by, aw, BUTTON_H, m.accept(), true, () -> on.accept(c.id()));
            } else {
                // 不接点击的那几帧(答复在路上、正在收起):钮照样在,只是淡一些
                s.pushAlpha(0.55f);
                PageKit.button(f, "rq:no:" + c.id(), dx, by, dw, BUTTON_H, null, m.decline(), () -> { });
                PageKit.primary(f, "rq:yes:" + c.id(), ax, by, aw, BUTTON_H, m.accept(), false, () -> { });
                s.popAlpha();
            }
            s.popAlpha();
        }
        if (body < 0.98f && c.settled() != null) {
            float a = 1f - body;
            boolean yes = c.outcome() == Outcome.ACCEPTED;
            f.icon(yes ? "check" : "x", x + 5, y + (DONE_H - 10) / 2f, 10, PanelPalette.fade(yes ? pal.ok() : pal.err(), a), 0f);
            f.text(TextClip.fit(s, c.settled(), w - 5 - 10 - 5 - 5), x + 5 + 10 + 5, NumenStyle.textTop(y, DONE_H),
                    PanelPalette.fade(pal.text2(), a));
        }
        f.popClip();
        return h;
    }

    private static void sent(Frame f, Model m, Sent row, int x, int y, int w, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        Avatar.plain(f, row.avatar(), "rq:" + row.id(), x + PageKit.ROW_PAD_X, y + (SENT_ROW_H - FACE) / 2, FACE);
        int bw = PageKit.smallButton(f, "rq:cancel:" + row.id(), x + w - PageKit.ROW_PAD_X, y, SENT_ROW_H, m.cancel(),
                () -> on.cancel(row.id()));
        int tx = x + PageKit.ROW_PAD_X + FACE + FACE_GAP, room = x + w - PageKit.ROW_PAD_X - bw - 6 - tx;
        int ty = NumenStyle.textTop(y, SENT_ROW_H, 2, LINE_H);
        f.text(TextClip.fit(s, row.title(), room), tx, ty, pal.text());
        f.text(TextClip.fit(s, row.waiting(), room), tx, ty + LINE_H, pal.text3());
    }
}
