package com.dwinovo.numen.api.client.ui.page;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.ArrayList;
import java.util.List;

/**
 * 页栈:只管顺序与过渡,不认识页是什么。面板用一个(对话、召唤、编辑同伴),设置窗口的右半边用一个(分区页与推进来的表单)。
 *
 * <p>过渡照原型的 {@code .page}:推入时新页从右边进来,下面那页左退三成并淡出;弹出反过来;换掉栈底是新页淡入(从 .985 长到原大)、
 * 旧页淡出。都走 {@link Ease#T3}。过渡中只有栈顶那一页接事件,正在退场的那一页只是接着画。
 */
public final class PageStack {

    private enum Move { NONE, PUSH, POP, SWAP }

    /** 左退的比例与换栈底时新页起步的缩放。 */
    private static final float BACK_SHIFT = 0.3f;
    private static final float SWAP_FROM = 0.985f;

    private final List<Page> pages = new ArrayList<>();
    /** 正在退场的那一页(弹走的、被盖住的、被换掉的);过渡走完就不画了。 */
    private Page leaving;
    private Move move = Move.NONE;
    /** 过渡的进度 0→1;{@link #pending} = 这一段还没拿到时刻,下一帧才起步。 */
    private final Tween t = new Tween(1f);
    private boolean pending;

    /** 栈里只留这一页,不带过渡(窗口刚打开、面板刚打开)。 */
    public void reset(Page root) {
        leave(top());
        pages.clear();
        pages.add(root);
        leaving = null;
        move = Move.NONE;
        t.snap(1f);
        pending = false;
        root.shown();
    }

    /** 换掉栈底、清掉上面的:新页淡入,原来最上面那一页淡出。 */
    public void swapRoot(Page root) {
        Page old = top();
        leave(old);
        pages.clear();
        pages.add(root);
        begin(Move.SWAP, old);
        root.shown();
    }

    /** 推进一页:它从右边进来,原来的栈顶左退并淡出。 */
    public void push(Page page) {
        Page old = top();
        leave(old);
        pages.add(page);
        begin(Move.PUSH, old);
        page.shown();
    }

    /** 弹出栈顶,露出下面那一页;只剩栈底时不动,返回 {@code false}。 */
    public boolean pop() {
        if (pages.size() <= 1) {
            return false;
        }
        Page old = pages.remove(pages.size() - 1);
        old.hidden();
        begin(Move.POP, old);
        top().shown();
        return true;
    }

    private void leave(Page old) {
        if (old != null) {
            old.hidden();
        }
    }

    private void begin(Move kind, Page old) {
        move = old == null ? Move.NONE : kind;
        leaving = old;
        pending = old != null;
        t.snap(old == null ? 1f : 0f);
    }

    public Page top() {
        return pages.isEmpty() ? null : pages.get(pages.size() - 1);
    }

    public int depth() {
        return pages.size();
    }

    /** 退一步:栈顶那一页自己有可退的先退;没有就弹出它;已经在栈底返回 {@code false}(由拿着页栈的那一层决定关不关)。 */
    public boolean back() {
        Page top = top();
        return top != null && (top.back() || pop());
    }

    /** 画栈顶那一页;过渡没走完时连同正在退场的那一页一起画。 */
    public void render(Frame f, int x, int y, int w, int h) {
        Page top = top();
        if (top == null) {
            return;
        }
        if (pending) {
            pending = false;
            t.to(1f, f.ms(Ease.T3), f.now());
        }
        float k = leaving == null ? 1f : t.at(f.now());
        if (k >= 1f) {
            leaving = null;
            move = Move.NONE;
            top.render(f, x, y, w, h);
            return;
        }
        f.pushClip(x, y, w, h);
        switch (move) {
            case PUSH -> {
                moved(f, leaving, x, y, w, h, -BACK_SHIFT * w * k, 1f, 1f - k);
                moved(f, top, x, y, w, h, w * (1f - k), 1f, 1f);
            }
            case POP -> {
                moved(f, top, x, y, w, h, -BACK_SHIFT * w * (1f - k), 1f, k);
                moved(f, leaving, x, y, w, h, w * k, 1f, 1f);
            }
            default -> {
                moved(f, leaving, x, y, w, h, 0f, 1f, 1f - k);
                moved(f, top, x, y, w, h, 0f, SWAP_FROM + (1f - SWAP_FROM) * k, k);
            }
        }
        f.popClip();
    }

    /** 把一页挪 {@code dx}、绕它的中心缩到 {@code scale}、整体淡到 {@code alpha} 再画。 */
    private static void moved(Frame f, Page page, int x, int y, int w, int h, float dx, float scale, float alpha) {
        if (alpha <= 0.01f) {
            return;
        }
        IDrawSurface s = f.surface();
        s.pushPose();
        s.translate(dx, 0f);
        if (scale != 1f) {
            float cx = x + w / 2f, cy = y + h / 2f;
            s.translate(cx, cy);
            s.scale(scale);
            s.translate(-cx, -cy);
        }
        s.pushAlpha(alpha);
        page.render(f, x, y, w, h);
        s.popAlpha();
        s.popPose();
    }

    // ---- 事件:只给栈顶那一页 ----

    public boolean mouseClicked(double mx, double my, int button) {
        Page top = top();
        return top != null && top.mouseClicked(mx, my, button);
    }

    public boolean mouseScrolled(double mx, double my, double amount) {
        Page top = top();
        return top != null && top.mouseScrolled(mx, my, amount);
    }

    public boolean mouseDragged(double mx, double my, double dx, double dy) {
        Page top = top();
        return top != null && top.mouseDragged(mx, my, dx, dy);
    }

    public boolean mouseReleased(double mx, double my, int button) {
        Page top = top();
        return top != null && top.mouseReleased(mx, my, button);
    }

    public boolean keyPressed(int keyCode, int modifiers) {
        Page top = top();
        return top != null && top.keyPressed(keyCode, modifiers);
    }

    public boolean charTyped(char ch) {
        Page top = top();
        return top != null && top.charTyped(ch);
    }
}
