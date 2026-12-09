package com.dwinovo.numen.api.client.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * 测试用的假画布:不画,只把画了什么记下来(文字、图标名、圆角矩形的位置),字宽按每个字 6 算。
 * 零件与交互上下文的单测验的是"画了哪些东西、登记了哪些可点处",不验像素。
 */
public class RecordingSurface implements IDrawSurface {

    public record Rect(float x, float y, float w, float h, int fill, int stroke) {}

    public record Ring(float cx, float cy, float inner, float outer, float startDeg, float sweepDeg, int argb) {}

    public final List<String> texts = new ArrayList<>();
    public final List<String> icons = new ArrayList<>();
    public final List<Rect> rects = new ArrayList<>();
    public final List<Ring> rings = new ArrayList<>();
    public int scissorDepth;
    public int poseDepth;
    public int alphaDepth;

    @Override public void fillRect(int x, int y, int w, int h, int argb) {
        rects.add(new Rect(x, y, w, h, argb, 0));
    }

    @Override public void fillGradient(int x, int y, int w, int h, int topArgb, int bottomArgb) {
        rects.add(new Rect(x, y, w, h, topArgb, 0));
    }

    @Override public void roundRect(float x, float y, float w, float h, float topLeft, float topRight, float bottomRight,
                                    float bottomLeft, int fillArgb, int strokeArgb, float strokeWidth) {
        rects.add(new Rect(x, y, w, h, fillArgb, strokeArgb));
    }

    @Override public void ring(float cx, float cy, float inner, float outer, float startDeg, float sweepDeg, int argb) {
        rings.add(new Ring(cx, cy, inner, outer, startDeg, sweepDeg, argb));
    }

    @Override public void drawIcon(String icon, float x, float y, float size, int argb, float degrees) {
        icons.add(icon);
    }

    @Override public void drawHead(HeadSkin skin, float x, float y, float size, HeadPose pose, int argb) {}

    @Override public void drawText(String text, int x, int y, int argb, boolean shadow) {
        texts.add(text);
    }

    @Override public int textWidth(String text) {
        return text.length() * 6;
    }

    @Override public int lineHeight() {
        return 10;
    }

    @Override public void pushScissor(int x, int y, int w, int h) {
        scissorDepth++;
    }

    @Override public void popScissor() {
        scissorDepth--;
    }

    @Override public void pushPose() {
        poseDepth++;
    }

    @Override public void translate(float dx, float dy) {}

    @Override public void scale(float k) {}

    @Override public void popPose() {
        poseDepth--;
    }

    @Override public void pushAlpha(float factor) {
        alphaDepth++;
    }

    @Override public void popAlpha() {
        alphaDepth--;
    }

    @Override public float hairline() {
        return 1f;
    }
}
