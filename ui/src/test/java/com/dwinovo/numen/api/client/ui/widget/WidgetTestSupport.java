package com.dwinovo.numen.api.client.ui.widget;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenTheme;

import java.util.ArrayList;
import java.util.List;

/** 控件测试公用件:假画布(每字符 6px)+ 主题常量。 */
final class WidgetTestSupport {

    private WidgetTestSupport() {}

    static final NumenTheme.Colors C = NumenTheme.DARK.colors();

    static final class FakeSurface implements IDrawSurface {
        final List<String> texts = new ArrayList<>();
        final List<int[]> rects = new ArrayList<>();
        /** 圆角矩形:取整后的 x、y、w、h,再是底色与描边色。 */
        final List<int[]> rounds = new ArrayList<>();
        /** 每次 drawIcon:{图标名, x, y, size, 转了多少度}。 */
        final List<Object[]> icons = new ArrayList<>();
        int scissorDepth;
        int maxScissorDepth;

        @Override public void fillGradient(int x, int y, int w, int h, int topArgb, int bottomArgb) {}
        @Override public void pushPose() {}
        @Override public void translate(float dx, float dy) {}
        @Override public void scale(float k) {}
        @Override public void popPose() {}
        @Override public void pushAlpha(float factor) {}
        @Override public void popAlpha() {}
        @Override public float hairline() { return 1f; }
        @Override public void fillRect(int x, int y, int w, int h, int argb) {
            rects.add(new int[]{x, y, w, h});
        }
        @Override public void drawText(String t, int x, int y, int argb, boolean shadow) {
            texts.add(t);
        }
        @Override public int textWidth(String t) { return t.length() * 6; }
        @Override public int lineHeight() { return 9; }
        @Override public void pushScissor(int x, int y, int w, int h) {
            scissorDepth++;
            maxScissorDepth = Math.max(maxScissorDepth, scissorDepth);
        }
        @Override public void popScissor() { scissorDepth--; }
        @Override public void roundRect(float x, float y, float w, float h, float tl, float tr, float br, float bl, int fillArgb, int strokeArgb, float strokeWidth) {
            rounds.add(new int[]{Math.round(x), Math.round(y), Math.round(w), Math.round(h), fillArgb, strokeArgb});
        }
        @Override public void drawIcon(String icon, float x, float y, float size, int argb, float degrees) {
            icons.add(new Object[]{icon, x, y, (int) size, degrees});
        }
        @Override public void drawHead(com.dwinovo.numen.api.client.ui.HeadSkin skin, float x, float y, float size, com.dwinovo.numen.api.client.ui.HeadPose pose, int argb) { }
        @Override public void ring(float cx, float cy, float inner, float outer, float startDeg, float sweepDeg, int argb) { }

        void reset() { texts.clear(); rects.clear();
            rounds.clear(); icons.clear(); }
    }
}
