package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.Avatar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 已读的小脸:谁读到哪句,谁的脸就贴在那句气泡旁边——别人的话贴右边,主人自己的贴左边,都在气泡朝里的那一侧。
 * 最多三张,多的写成"+几"。气泡给它们让着一条道({@link Lane#marks}),所以脸到位、离开时别的东西都不动。
 *
 * <p>一张脸到了一句新的话旁边,是从小放大弹进来的;它离开的那一处同时缩小淡出。刚打开时就在的不动。
 */
final class SeenMarks {

    private static final float FROM = 0.2f;

    /** 上一帧画出来的一张脸:它不在了的那一刻,就在这里淡出。 */
    private record Drawn(Avatar.Face face, int x, int y) {}

    private record Leaving(Avatar.Face face, int x, int y, long since) {}

    /** 每张脸(谁、在哪句旁边)第一次出现的时刻;0 = 打开时就在。 */
    private final Map<String, Long> born = new HashMap<>();
    private final Map<String, Drawn> drawn = new HashMap<>();
    private final List<Leaving> leaving = new ArrayList<>();
    private boolean armed;

    void reset() {
        born.clear();
        drawn.clear();
        leaving.clear();
        armed = false;
    }

    private static String id(Transcript.Bubble bubble, Transcript.Seen seen) {
        return seen.key() + "@" + bubble.entry();
    }

    /** 这一帧的对话流里有哪些小脸:新出现的从这一刻起弹进来,不在了的从它上一帧所在的地方淡出。 */
    void update(List<Transcript.Block> blocks, long now) {
        Set<String> live = new HashSet<>();
        for (Transcript.Block block : blocks) {
            if (!(block instanceof Transcript.Bubble bubble)) continue;
            for (Transcript.Seen seen : bubble.seen()) {
                String id = id(bubble, seen);
                live.add(id);
                born.putIfAbsent(id, armed ? now : 0L);
            }
        }
        for (Map.Entry<String, Drawn> was : drawn.entrySet()) {
            if (!live.contains(was.getKey())) {
                leaving.add(new Leaving(was.getValue().face(), was.getValue().x(), was.getValue().y(), now));
            }
        }
        born.keySet().retainAll(live);
        drawn.clear();
        armed = true;
    }

    /** 画这句气泡旁边的小脸;{@code p} 的面这一帧已经画过(位置在它身上)。 */
    void draw(Frame f, BubbleBlock.Box p) {
        List<Transcript.Seen> seen = p.b.seen();
        if (seen.isEmpty()) return;
        IDrawSurface s = f.surface();
        boolean own = p.b.own();
        int y = p.y + p.h - 2 - Lane.MARK;
        int shown = Math.min(seen.size(), Lane.MARK_MAX);
        for (int i = 0; i < shown; i++) {
            Transcript.Seen one = seen.get(i);
            int step = i * (Lane.MARK + Lane.MARK_GAP);
            int x = own ? p.x - Lane.MARK_OFF - Lane.MARK - step : p.x + p.w + Lane.MARK_OFF + step;
            String id = id(p.b, one);
            drawn.put(id, new Drawn(one.face(), x, y));
            long at = born.getOrDefault(id, 0L);
            int enter = f.ms(Ease.T3);
            float t = at == 0L || enter <= 0 ? 1f : Math.min(1f, (f.now() - at) / (float) enter);
            face(s, one.face(), x, y, t >= 1f ? 1f : FROM + (1f - FROM) * Ease.spring(t), Math.min(1f, t * 3f));
        }
        if (seen.size() > shown) {
            String more = "+" + (seen.size() - shown);
            int edge = shown * (Lane.MARK + Lane.MARK_GAP);
            int x = own ? p.x - Lane.MARK_OFF - edge - s.textWidth(more) : p.x + p.w + Lane.MARK_OFF + edge;
            f.text(more, x, y, f.pal().text3());
        }
    }

    /** 刚离开的脸在原处缩小淡出。 */
    void drawLeaving(Frame f) {
        int exit = f.ms(Ease.T1);
        leaving.removeIf(gone -> f.now() - gone.since() >= exit);
        for (Leaving gone : leaving) {
            float t = (f.now() - gone.since()) / (float) exit;
            face(f.surface(), gone.face(), gone.x(), gone.y(), 1f - (1f - FROM) * t, 1f - t);
        }
    }

    private static void face(IDrawSurface s, Avatar.Face face, int x, int y, float scale, float alpha) {
        if (alpha <= 0.02f) return;
        boolean moving = scale != 1f || alpha < 1f;
        if (moving) {
            float cx = x + Lane.MARK / 2f, cy = y + Lane.MARK / 2f;
            s.pushPose();
            s.translate(cx, cy);
            s.scale(scale);
            s.translate(-cx, -cy);
            s.pushAlpha(alpha);
        }
        face.flat(s, x, y, Lane.MARK);
        if (moving) {
            s.popAlpha();
            s.popPose();
        }
    }
}
