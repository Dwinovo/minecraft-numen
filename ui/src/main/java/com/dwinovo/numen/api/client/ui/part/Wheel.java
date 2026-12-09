package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.HeadMotion;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 轮盘,照原型的 {@code .wh}:一圈面板色的环,环上顺时针摆着头像(第一位在正上方),圆心一块同色的圆盘。指针朝哪个方向,
 * 那个方向上的一位就被指着:她那一段环染上强调色、头像放大,圆盘上写她的名字与一句近况。指针在圆心附近、或朝着没人的方向,它谁也不指。
 *
 * <p>开的时候整块从略小处弹出来、头像一个接一个冒出来;关没有过渡,不再画它就是没了。零件只管画:指着谁由拿着指针与滚轮的那一边问
 * ({@link Aim}),选了以后做什么也是那一边的事。一个零件对象是一次打开。
 */
public final class Wheel {

    /**
     * 环上的一位。
     *
     * @param key  她是谁:头的动作与过渡按它记
     * @param note 名字下面那一句近况;没有是空串
     */
    public record Slot(String key, Avatar.Model avatar, String name, String note) {}

    /** 头像的边长,被指着时放大到多少倍。 */
    private static final int FACE = 18;
    private static final float POINTED_SCALE = 1.3f;
    /** 环有多宽;圆盘与环之间空多少。 */
    private static final float BAND = 38f;
    private static final float HUB_GAP = 4f;
    /** 指针离圆心这么近时谁也不指。 */
    private static final float DEAD_ZONE = 15f;
    /** 开之前整块的大小。 */
    private static final float SCALE_CLOSED = 0.86f;
    /** 头像冒出来之前的大小;一个比前一个晚多久。 */
    private static final float FACE_HIDDEN = 0.4f;
    private static final int STAGGER_MS = 28;
    /** 圆盘上换人:旧的淡到这个时刻换成新的再淡回来。 */
    private static final int SWAP_MS = 110;
    /** 圆盘上两行字的行高。 */
    private static final int LINE = 11;

    /**
     * {@code count} 位在环上怎么摆:环分成 {@link #places} 格,从正上方起顺时针一格一位。人少时仍是六格(一格 60°),
     * 多于六位就一人一格;格子窄到相邻两个头像(被指着的那个是放大的)要碰上时,环的半径跟着放大。
     *
     * @param places 环分成几格
     * @param radius 头像的中心离圆心多远(环的中线)
     */
    public record Layout(int places, float radius) {

        private static final int MIN_PLACES = 6;
        private static final float MIN_RADIUS = 50f;
        /** 相邻两个头像之间至少空这么多。 */
        private static final float FACE_GAP = 4f;

        public static Layout of(int count) {
            int places = Math.max(MIN_PLACES, count);
            float chord = FACE * POINTED_SCALE + FACE_GAP;
            return new Layout(places, Math.max(MIN_RADIUS, (float) (chord / (2 * Math.sin(Math.PI / places)))));
        }

        /** 一格张多少度。 */
        public float sector() {
            return 360f / places;
        }

        /** 第 {@code i} 位的方向(度,0° 朝正右、90° 朝正下):第一位在正上方。 */
        public float angle(int i) {
            return -90f + i * sector();
        }

        public float inner() {
            return radius - BAND / 2f;
        }

        public float outer() {
            return radius + BAND / 2f;
        }

        public float hub() {
            return inner() - HUB_GAP;
        }
    }

    /**
     * 指针相对圆心在 {@code (dx, dy)} 时指着 {@code count} 位里的哪一位;谁也没指着是 -1。
     */
    public static int pointed(double dx, double dy, int count) {
        if (count <= 0 || Math.hypot(dx, dy) < DEAD_ZONE) return -1;
        Layout l = Layout.of(count);
        double deg = Math.toDegrees(Math.atan2(dy, dx));
        int place = (int) Math.floorMod(Math.round((deg + 90.0) / l.sector()), (long) l.places());
        return place < count ? place : -1;
    }

    /**
     * 一次打开里此刻指着谁。打开时指着的是开之前就选着的那一位;之后指针指到谁就换成谁,滚轮滚一下换到相邻的一位
     * (和原版快捷栏一个方向:往下滚是下一位,到头绕回去)。指针回到圆心、或朝着没人的方向,指着的还是原来那一位。
     *
     * <p>指针只有动了才算数:刚打开、刚滚过滚轮的时候,它得从原地挪开一段才重新说了算——不然停在某一位上的指针会把滚轮刚换的那一位抢回去,
     * 滚滚轮时手带出来的那一点晃动也不该算。
     */
    public static final class Aim {

        /** 指针从原地挪开这么远才算动了。 */
        private static final float MOVED = 6f;

        /** 指着的那一位;-1 = 谁也没指着。 */
        private int chosen;
        /** 指针此刻说了不算:它还停在 {@link #atX},{@link #atY} 附近(刚打开时还没见过指针,是 NaN)。 */
        private boolean resting = true;
        private double atX = Double.NaN, atY = Double.NaN;
        /** 攒着的还不满一格的滚动量(触控板一次只给零头)。 */
        private double pending;

        /**
         * @param chosen 开之前就选着的是第几位;-1 = 没有
         */
        public Aim(int chosen) {
            this.chosen = chosen;
        }

        /** 指针相对圆心在 {@code (dx, dy)} 时指着 {@code count} 位里的哪一位;谁也没指着是 -1。 */
        public int pointed(double dx, double dy, int count) {
            if (Double.isNaN(atX)) rest(dx, dy);
            if (resting && Math.hypot(dx - atX, dy - atY) > MOVED) resting = false;
            int byPointer = resting ? -1 : Wheel.pointed(dx, dy, count);
            if (byPointer >= 0) chosen = byPointer;
            return chosen < count ? chosen : -1;
        }

        /**
         * 滚轮滚了 {@code amount}(正的往上、负的往下):攒够一格就从指着的那一位换到相邻的一位;谁也没指着时往下滚从第一位起、
         * 往上滚从最后一位起。
         */
        public void scroll(double amount, double dx, double dy, int count) {
            if (count <= 0) return;
            if (pending != 0 && Math.signum(amount) != Math.signum(pending)) pending = 0;
            pending += amount;
            int whole = (int) pending;
            if (whole == 0) return;
            pending -= whole;
            int step = whole < 0 ? 1 : -1;
            int from = pointed(dx, dy, count);
            chosen = Math.floorMod((from >= 0 ? from : step > 0 ? -1 : 0) + step, count);
            rest(dx, dy);
        }

        private void rest(double dx, double dy) {
            resting = true;
            atX = dx;
            atY = dy;
        }
    }

    /** 一个头像的过渡:冒出来的不透明度、大小。 */
    private static final class Face {
        final Tween opacity = new Tween(0f);
        final Tween scale = new Tween(FACE_HIDDEN);
    }

    private final Tween opacity = new Tween(0f);
    private final Tween scale = new Tween(SCALE_CLOSED);
    private final Tween wedge = new Tween(0f);
    private final Tween wedgeAt = new Tween(0f);
    private final Tween label = new Tween(0f);
    private final Map<String, Face> faces = new HashMap<>();
    private long openedAt = -1;
    /** 圆盘上此刻写着的那一位(-1 = 还没写过),与要换成的那一位、开始换的时刻。 */
    private int shown = -1;
    private int wanted = -1;
    private long swapAt;

    /**
     * @param pointed 指着第几位;-1 = 谁也没指着
     * @param cx,cy   圆心
     */
    public void render(Frame f, List<Slot> slots, int pointed, float cx, float cy) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        long now = f.now();
        if (openedAt < 0) openedAt = now;
        opacity.to(1f, f.ms(Ease.T2), now);
        scale.to(1f, f.ms(Ease.T3), now, Tween.Curve.SPRING);
        Layout l = Layout.of(slots.size());

        s.pushAlpha(opacity.at(now));
        s.pushPose();
        s.translate(cx, cy);
        s.scale(scale.at(now));

        s.ring(0f, 0f, l.inner(), l.outer(), 0f, 360f, pal.panel());
        drawWedge(f, l, pointed);
        s.ring(0f, 0f, 0f, l.hub(), 0f, 360f, pal.panel());
        drawEdges(f, l);
        for (int i = 0; i < slots.size(); i++) drawFace(f, l, slots.get(i), i, i == pointed, cx, cy);
        drawLabel(f, l, slots, pointed);

        s.popPose();
        s.popAlpha();
    }

    /** 环的内外两条边与圆盘的边各描一道发丝线:面板色的东西都靠这一道从世界里分出来,和胶囊的描边是同一个颜色。 */
    private static void drawEdges(Frame f, Layout l) {
        IDrawSurface s = f.surface();
        int line = PageKit.outline(f.pal());
        float hair = f.hairline();
        s.ring(0f, 0f, l.outer() - hair, l.outer(), 0f, 360f, line);
        s.ring(0f, 0f, l.inner(), l.inner() + hair, 0f, 360f, line);
        s.ring(0f, 0f, l.hub() - hair, l.hub(), 0f, 360f, line);
    }

    /** 被指着的那一段环:淡入淡出,换人时沿最近的方向转过去;看不见的时候直接摆到要去的地方,再出现时不从老地方转来。 */
    private void drawWedge(Frame f, Layout l, int pointed) {
        long now = f.now();
        if (pointed >= 0) {
            float to = l.angle(pointed);
            if (wedge.at(now) <= 0.01f && wedge.target() == 0f) {
                wedgeAt.snap(to);
            } else {
                float from = wedgeAt.target();
                float turn = ((to - from) % 360f + 540f) % 360f - 180f;
                wedgeAt.to(from + turn, f.ms(Ease.T3), now);
            }
        }
        wedge.to(pointed >= 0 ? 1f : 0f, f.ms(Ease.T2), now);
        float a = wedge.at(now);
        if (a <= 0.01f) return;
        f.surface().ring(0f, 0f, l.inner(), l.outer(), wedgeAt.at(now) - l.sector() / 2f, l.sector(),
                PanelPalette.fade(f.pal().accent(), 0.26f * a));
    }

    private void drawFace(Frame f, Layout l, Slot slot, int i, boolean pointed, float cx, float cy) {
        IDrawSurface s = f.surface();
        long now = f.now();
        Face face = faces.computeIfAbsent(slot.key(), k -> new Face());
        boolean out = now >= openedAt + (long) i * f.ms(STAGGER_MS);
        face.opacity.to(out ? 1f : 0f, f.ms(Ease.T2), now);
        face.scale.to(!out ? FACE_HIDDEN : pointed ? POINTED_SCALE : 1f, f.ms(Ease.T3), now, Tween.Curve.SPRING);
        float a = face.opacity.at(now);
        if (a <= 0.01f) return;
        double rad = Math.toRadians(l.angle(i));
        float ax = (float) (Math.cos(rad) * l.radius()), ay = (float) (Math.sin(rad) * l.radius());
        HeadMotion.Look look = pointed ? HeadMotion.lookAt(f.mouseX() - (cx + ax), f.mouseY() - (cy + ay), FACE) : null;
        s.pushAlpha(a);
        s.pushPose();
        s.translate(ax, ay);
        s.scale(face.scale.at(now));
        Avatar.draw(f, slot.avatar(), "wheel:" + slot.key(), -FACE / 2, -FACE / 2, FACE, look);
        s.popPose();
        s.popAlpha();
    }

    /** 圆盘上的两行:粗体的名字、一句近况。换人时旧的先淡掉、换成新的再淡回来;谁也没指着就淡掉。 */
    private void drawLabel(Frame f, Layout l, List<Slot> slots, int pointed) {
        IDrawSurface s = f.surface();
        long now = f.now();
        if (pointed != wanted) {
            wanted = pointed;
            swapAt = now;
            if (pointed != shown) label.to(0f, f.ms(Ease.T1), now);
        }
        if (wanted >= 0 && wanted != shown && now >= swapAt + f.ms(SWAP_MS)) shown = wanted;
        if (wanted >= 0 && wanted == shown) label.to(1f, f.ms(Ease.T1), now);
        float a = label.at(now);
        if (shown < 0 || shown >= slots.size() || a <= 0.01f) return;
        Slot slot = slots.get(shown);
        boolean two = !slot.note().isEmpty();
        // 两行字要落在圆盘里:按离圆心一行远的那条弦量宽
        int room = (int) Math.floor(2 * Math.sqrt(Math.max(0f, l.hub() * l.hub() - LINE * LINE))) - 2;
        int top = two ? -LINE : -LINE / 2;
        String name = TextClip.fit(s, "§l" + slot.name(), room);
        f.text(name, -s.textWidth(name) / 2, NumenStyle.textTop(top, LINE), PanelPalette.fade(f.pal().text(), a));
        if (two) {
            String note = TextClip.fit(s, slot.note(), room);
            f.text(note, -s.textWidth(note) / 2, NumenStyle.textTop(top + LINE, LINE), PanelPalette.fade(f.pal().text2(), a));
        }
    }
}
