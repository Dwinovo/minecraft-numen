package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.FadeLayers;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.TextSwap;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.richtext.RichLayout;
import com.dwinovo.numen.api.client.ui.richtext.RichText;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 她干活的过程——刻意长得不像对话:没有气泡的底与描边。收起是一行安静的字(在想、在跑哪一步、已处理多久),点开是一根左边的
 * 竖线串起每一步,每步右边是它用的时间;点一次调用再展开它的回执。一步都没有的只有收起的那一行,点不开;这样的一行收了以后
 * 结果就在行里读,放不下折成几行,行高跟着长。
 *
 * <p>哪几段过程、哪几次调用的回执点开着,是看的人的事,记在这里:开合只随点击变,按展开了几成裁出来,不是硬切。
 */
final class ProcessBlock {

    /** 收起那一行与调用那一行的高、步骤线离块左缘与步骤正文的距离、步骤之间的缝。 */
    static final int HEAD_H = 16;
    private static final int STEP_H = 15;
    private static final int STEP_GAP = 1;
    private static final int RAIL_X = 7;
    private static final int STEP_X = RAIL_X + 9;
    private static final int BODY_PAD = 2, BODY_BOTTOM = 3;
    /** 一步前面的状态图标列。 */
    private static final int ICON_W = 11;
    /** 回执:离步骤文字左缘的内缩,上下的外距,淡底里字离四边的距离。 */
    private static final int DETAIL_IN = 15;
    private static final int RECEIPT_TOP = 1, RECEIPT_BOTTOM = 4, RECEIPT_PAD_V = 4, RECEIPT_PAD_H = 6;
    /** "思考中"的高光扫过一遍用多久。 */
    private static final int SHIMMER_MS = 1400;

    /** 步骤线上排好的一步:{@code y} 离步骤区顶多远;{@code h} 含点开的回执此刻露出的高度。 */
    private static final class Row {
        Transcript.Step step;
        int y, h;
        /** 思考折好的行;调用是 null。 */
        RichLayout.Laid lines;
        /** 调用那一句(截过的);思考是 null。 */
        String line;
        /** 回执的开合键;回执回来了才有。 */
        String detailKey;
        /** 折好的回执;没点开是 null。 */
        RichLayout.Laid receipt;
    }

    static final class Box extends Placed {
        Transcript.Process p;
        /** 展开了几成;露出的步骤区多高;步骤线与每一步占的宽。 */
        float open;
        List<Row> rows = List.of();
        int bodyH;
        int width;
        /** 收起那一行这一帧多高;点不开的一行收了以后折好的结果(别的行是 null,一行截断)。 */
        int headH = HEAD_H;
        RichLayout.Laid sum;

        @Override
        Transcript.Block block() {
            return p;
        }

        @Override
        Transcript.Speaker speaker() {
            return p.speaker();
        }

        @Override
        int entry() {
            return p.entry();
        }
    }

    /** 主人点开的:一段过程,和一次调用的回执。 */
    private final Set<String> expanded = new HashSet<>();
    /** 每个开合此刻展开了几成,走 {@link Ease#T3};里面东西的淡入淡出走 {@link Ease#T2}。收完的从表里去掉。 */
    private final Map<String, Tween> folds = new HashMap<>();
    private final Map<String, Tween> fades = new HashMap<>();
    /** 收起行与每一步前面的图标、收起行说明的层(原型的 .tr-ic>*、.tr-sum>span)。 */
    private final Map<String, FadeLayers> layers = new HashMap<>();
    private final Map<String, String> layerText = new HashMap<>();
    /** 收起行在跑时那句话换了:换字过渡。 */
    private final Map<String, TextSwap> liveSwaps = new HashMap<>();
    /** 这一帧对话里有哪几段过程;上一帧画出来的各在哪、是哪一刻画的。上一帧画了、这一帧没有了的,在原地淡出({@link #drawGone})。 */
    private final Set<String> present = new HashSet<>();
    private final Map<String, Seen> seen = new HashMap<>();
    /** 不接在哪条记录后面的过程行头一次出现的时刻;0 = 打开时就在,不飞入。 */
    private final Map<String, Long> born = new HashMap<>();
    /** 曾经被 place/f.anim 驱动过 headH 的过程行:上一次目标高度、预计收完时刻与上一次 head 状态。 */
    private final Map<String, Integer> headTarget = new HashMap<>();
    private final Map<String, Long> headDoneAt = new HashMap<>();
    private final Map<String, String> headLabel = new HashMap<>();
    private final Map<String, String> headClock = new HashMap<>();
    private final Set<String> headLive = new HashSet<>();

    private record Seen(Box box, int y, long at) {}

    /** 主人翻了一个开合。 */
    private final Runnable onToggle;

    ProcessBlock(Runnable onToggle) {
        this.onToggle = onToggle;
    }

    void reset() {
        expanded.clear();
        folds.clear();
        fades.clear();
        layers.clear();
        layerText.clear();
        liveSwaps.clear();
        present.clear();
        seen.clear();
        born.clear();
        headTarget.clear();
        headDoneAt.clear();
        headLabel.clear();
        headClock.clear();
        headLive.clear();
    }

    /** 开合各按主人点开的状态往展开或收起走;收完的从表里去掉。每帧排版之前走一次。 */
    void advance(Frame f) {
        long now = f.now();
        for (String key : expanded) {
            folds.computeIfAbsent(key, k -> new Tween(0f));
            fades.computeIfAbsent(key, k -> new Tween(0f));
        }
        folds.forEach((key, t) -> t.to(expanded.contains(key) ? 1f : 0f, f.ms(Ease.T3), now));
        fades.forEach((key, t) -> t.to(expanded.contains(key) ? 1f : 0f, f.ms(Ease.T2), now));
        folds.entrySet().removeIf(e -> !expanded.contains(e.getKey()) && e.getValue().at(now) <= 0f);
        fades.entrySet().removeIf(e -> !expanded.contains(e.getKey()) && e.getValue().at(now) <= 0f);
    }

    /**
     * 轻量全量同步(O(N),零断行):记下这一帧对话里存在的所有过程块及首次出现时刻,防止滚出视口的过程被误判离场淡出或重播飞入。
     */
    void syncPresence(List<Transcript.Block> blocks, boolean opening, long now) {
        present.clear();
        Set<String> liveLayerKeys = new HashSet<>();
        Set<String> liveTextKeys = new HashSet<>();
        for (Transcript.Block block : blocks) {
            if (block instanceof Transcript.Process pr) {
                String key = pr.key();
                present.add(key);
                if (pr.entry() < 0) born.putIfAbsent(key, opening ? 0L : now);
                liveLayerKeys.add("head:" + key);
                liveLayerKeys.add("sum:" + key);
                liveTextKeys.add(key + ":live");
                liveTextKeys.add(key + ":done");
                for (Transcript.Step st : pr.steps()) {
                    if (st.call() && st.id() != null) liveLayerKeys.add("step:" + st.id());
                }
            }
        }
        // 正在原地淡出的过程行在 drawGone 收尾前仍需保留其图标与文字层。
        for (String key : seen.keySet()) {
            liveLayerKeys.add("head:" + key);
            liveLayerKeys.add("sum:" + key);
            liveTextKeys.add(key + ":live");
            liveTextKeys.add(key + ":done");
        }
        headTarget.keySet().retainAll(present);
        headDoneAt.keySet().retainAll(present);
        headLabel.keySet().retainAll(present);
        headClock.keySet().retainAll(present);
        headLive.retainAll(present);
        layers.keySet().retainAll(liveLayerKeys);
        layerText.keySet().retainAll(liveTextKeys);
        liveSwaps.keySet().retainAll(present);
    }

    int layerMapSize() {
        return layers.size();
    }

    Set<String> presentKeys() {
        return present;
    }

    boolean hasActiveFold(Transcript.Process pr, long now) {
        return !pr.steps().isEmpty() && fold(pr.key(), now) > 0f;
    }

    private float fold(String key, long now) {
        Tween t = folds.get(key);
        return t == null ? 0f : t.at(now);
    }

    private void toggle(String key) {
        if (!expanded.add(key)) expanded.remove(key);
        onToggle.run();
    }

    // ---- 排版 ----

    /**
     * @param opening 对话刚打开的那一帧:这时就在的行是历史,不飞入
     */
    Box place(TextCache text, Frame f, Transcript.Process pr, Lane lane, boolean opening) {
        Box p = new Box();
        p.p = pr;
        present.add(pr.key());
        if (pr.entry() < 0) born.putIfAbsent(pr.key(), opening ? 0L : f.now());
        p.width = lane.processW();
        Transcript.Head h = pr.head();
        int headH = HEAD_H;
        if (pr.steps().isEmpty() && !h.live()) {
            p.sum = text.wrap(f.surface(), h.label(), 0, labelRoom(f.surface(), h, p.width));
            headH += (p.sum.rows().size() - 1) * Lane.LINE_H;
        }
        // 这一行从在跑收成结果时,行高走过去,不跳
        p.headH = driveHeadH(f, pr, headH);
        p.open = pr.steps().isEmpty() ? 0f : fold(pr.key(), f.now());
        if (p.open > 0f) p.rows = rows(text, f, pr, p.width);
        int rowsH = 0;
        for (int i = 0; i < p.rows.size(); i++) rowsH += p.rows.get(i).h + (i == p.rows.size() - 1 ? 0 : STEP_GAP);
        p.bodyH = Math.round((rowsH + BODY_PAD + BODY_BOTTOM) * p.open);
        return p;
    }

    /** 静态收起且无步骤无 live 的过程行目标高度测高:不写入 TextCache。 */
    static int measureHeadH(TextCache text, IDrawSurface s, Transcript.Process pr, Lane lane) {
        int headH = HEAD_H;
        Transcript.Head h = pr.head();
        if (pr.steps().isEmpty() && !h.live()) {
            RichLayout.Laid sum = text.measureWrap(s, h.label(), 0, labelRoom(s, h, lane.processW()));
            headH += (sum.rows().size() - 1) * Lane.LINE_H;
        }
        return headH;
    }

    /** 高度计算阶段确定收起行这一帧的实际高度:从未驱动过 headH 动画的冷块直接返回 targetH。 */
    int resolveHeadH(Frame f, Transcript.Process pr, int targetH) {
        String key = pr.key();
        Integer prev = headTarget.get(key);
        if (prev == null) return targetH;
        boolean stateChanged = pr.head().live() != headLive.contains(key)
                || !java.util.Objects.equals(pr.head().label(), headLabel.get(key))
                || !java.util.Objects.equals(pr.head().clock(), headClock.get(key));
        if (prev == targetH && !stateChanged && headDoneAt.getOrDefault(key, 0L) <= f.now()) {
            return targetH;
        }
        return driveHeadH(f, pr, targetH);
    }

    private int driveHeadH(Frame f, Transcript.Process pr, int targetH) {
        String key = pr.key();
        long now = f.now();
        Integer prev = headTarget.put(key, targetH);
        if (pr.head().live()) headLive.add(key); else headLive.remove(key);
        headLabel.put(key, pr.head().label());
        headClock.put(key, pr.head().clock());
        if (prev != null && prev != targetH) {
            headDoneAt.put(key, now + f.ms(Ease.T3));
        } else if (prev == null) {
            headDoneAt.put(key, now);
        }
        return Math.round(f.anim("process:head:h:" + key, targetH, Ease.T3, Tween.Curve.SHEET));
    }

    /** 展开或折叠动画中的过程块轻量测高:不写入 TextCache。 */
    int measureBodyH(TextCache text, Frame f, Transcript.Process pr, Lane lane, int headH) {
        float open = pr.steps().isEmpty() ? 0f : fold(pr.key(), f.now());
        if (open <= 0f) return headH;
        IDrawSurface s = f.surface();
        int w = stepW(lane.processW());
        int rowsH = 0;
        for (int i = 0; i < pr.steps().size(); i++) {
            Transcript.Step st = pr.steps().get(i);
            int rh;
            if (!st.call()) {
                rh = text.measureWrap(s, st.text(), 0, w).rows().size() * Lane.LINE_H + 5;
            } else {
                rh = STEP_H;
                if (st.receipt() != null) {
                    float detail = fold("call#" + st.id(), f.now());
                    if (detail > 0f) {
                        RichLayout.Laid receipt = text.measureWrap(s, st.receipt(), 0, w - DETAIL_IN - RECEIPT_PAD_H * 2);
                        int full = RECEIPT_TOP + receipt.rows().size() * Lane.LINE_H + RECEIPT_PAD_V * 2 + RECEIPT_BOTTOM;
                        rh += Math.round(full * detail);
                    }
                }
            }
            rowsH += rh + (i == pr.steps().size() - 1 ? 0 : STEP_GAP);
        }
        return headH + Math.round((rowsH + BODY_PAD + BODY_BOTTOM) * open);
    }

    /** 过程块本身多高(不含上面的名字)。 */
    static int bodyH(Box p) {
        return p.headH + p.bodyH;
    }

    /** 不接在哪条记录后面的这一行头一次出现的时刻;打开时就在的、按记录飞入的是 0。 */
    long bornAt(String key) {
        return born.getOrDefault(key, 0L);
    }

    /** 收起那一行的说明放得下多宽:图标、时间、箭头和两边的空之外。 */
    private static int labelRoom(IDrawSurface s, Transcript.Head h, int width) {
        int clockW = h.clock().isEmpty() ? 0 : s.textWidth(h.clock()) + 4;
        return width - 3 - 10 - 4 - clockW - 4 - 10 - 5;
    }

    /** 一步占的宽:块宽去掉左边让给步骤线的和右边留的边。 */
    private static int stepW(int width) {
        return width - STEP_X - 4;
    }

    /**
     * 排出步骤线上的每一步:思考是保留换行折好的淡字,调用是状态加那一句;点开的调用再带上折好的回执,
     * 高度按它展开了几成算。
     */
    private List<Row> rows(TextCache text, Frame f, Transcript.Process pr, int width) {
        IDrawSurface s = f.surface();
        int w = stepW(width);
        int secsW = 0;
        for (Transcript.Step st : pr.steps()) secsW = Math.max(secsW, s.textWidth(st.secs()));
        secsW += secsW > 0 ? 6 : 0;
        List<Row> rows = new ArrayList<>(pr.steps().size());
        int y = 0;
        for (Transcript.Step st : pr.steps()) {
            Row row = new Row();
            row.step = st;
            row.y = y;
            if (!st.call()) {
                row.lines = text.wrap(s, st.text(), 0, w);
                row.h = row.lines.rows().size() * Lane.LINE_H + 5;
            } else {
                row.h = STEP_H;
                if (st.receipt() != null) {
                    row.detailKey = "call#" + st.id();
                    float detail = fold(row.detailKey, f.now());
                    if (detail > 0f) {
                        row.receipt = text.wrap(s, st.receipt(), 0, w - DETAIL_IN - RECEIPT_PAD_H * 2);
                        int full = RECEIPT_TOP + row.receipt.rows().size() * Lane.LINE_H + RECEIPT_PAD_V * 2 + RECEIPT_BOTTOM;
                        row.h += Math.round(full * detail);
                    }
                }
                row.line = TextClip.fit(s, st.text(), w - ICON_W - secsW);
            }
            rows.add(row);
            y += row.h + STEP_GAP;
        }
        return rows;
    }

    // ---- 画 ----

    void draw(Frame f, Box p, Lane lane, int y) {
        IDrawSurface s = f.surface();
        int cx = lane.left();
        lane.head(f, p, y);
        y += p.labelH();
        seen.put(p.p.key(), new Seen(p, y, f.now()));
        head(f, p, cx, y);
        if (!p.p.steps().isEmpty()) f.hit(lane.x(), y, lane.w(), HEAD_H, () -> toggle(p.p.key()));   // 收起那一行整行都能点
        if (p.bodyH > 0) {
            int top = y + HEAD_H;
            f.pushClip(cx, top, p.width, p.bodyH);
            Tween fade = fades.get(p.p.key());
            s.pushAlpha(fade == null ? 0f : fade.at(f.now()));
            s.roundRect(cx + RAIL_X, top + 2, f.hairline(), Math.max(0, p.bodyH - 4), 0f, f.pal().s3(), 0, 0f);
            // 步骤区露出一半以上才接点击
            steps(f, p, lane, cx, top + BODY_PAD, p.open >= 0.5f);
            s.popAlpha();
            f.popClip();
        }
    }

    /**
     * 上一帧还在、这一帧已经不在对话里的过程行(她开口了、被打断了):那一行在原地淡出,不硬切。接替它的气泡已经盖住的
     * 那一截不画——她的话从左边长出来,把这一行推走,两行字不叠在一起。
     *
     * @param coveredTo 给一行的顶边与高,回答这一行从左起已经被这一帧的气泡盖到哪(没被盖就是它的左边或更左)
     */
    void drawGone(Frame f, Lane lane, java.util.function.IntBinaryOperator coveredTo) {
        long now = f.now();
        int fade = f.ms(Ease.T1);
        // 还在对话里的:这一帧画了的留着(下一帧拿它比),没画的(滚出视野了)忘掉;不在对话里的:淡完了忘掉
        seen.entrySet().removeIf(e -> present.contains(e.getKey()) ? e.getValue().at() != now : now - e.getValue().at() >= fade);
        born.keySet().retainAll(present);
        for (Map.Entry<String, Seen> e : seen.entrySet()) {
            if (present.contains(e.getKey())) continue;
            Seen gone = e.getValue();
            int from = Math.max(lane.left(), coveredTo.applyAsInt(gone.y(), gone.box().headH));
            int right = lane.left() + gone.box().width;
            if (from >= right) continue;
            f.pushClip(from, gone.y(), right - from, gone.box().headH);
            f.surface().pushAlpha(1f - (now - gone.at()) / (float) fade);
            head(f, gone.box(), lane.left(), gone.y());
            f.surface().popAlpha();
            f.popClip();
        }
    }

    /**
     * 收起的那一行(原型的 tr-head):左边一枚状态图标(在跑是转圈、收了是这一行自己的那枚),字(在跑的有高光扫过)、时间,
     * 右边一个箭头(收起朝右,点开朝下)。悬停时这一串一层淡底。一步都没有的没有箭头,也没有悬停的底——没有可点开的;
     * 它收了以后的结果折成几行({@link Box#sum}):一行放得下时间紧跟在字后面,折了行就占满放得下的宽、时间靠在右端。
     */
    private void head(Frame f, Box p, int cx, int y) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        long now = f.now();
        Transcript.Head h = p.p.head();
        String key = p.p.key();
        boolean reduced = f.reducedMotion();
        // 图标、说明、时间、箭头一串排,间隔 4,左 3 右 5
        String liveText = h.label();
        if (h.live()) liveText = liveSwaps.computeIfAbsent(key, k -> new TextSwap(h.label())).text(h.label(), now, reduced);
        int tx = cx + 3 + 10 + 4;
        int clockW = h.clock().isEmpty() ? 0 : s.textWidth(h.clock()) + 4;
        String lab = TextClip.fit(s, h.live() ? liveText : h.label(), labelRoom(s, h, p.width));
        int labW = p.sum == null ? s.textWidth(lab) : p.sum.rows().size() > 1 ? labelRoom(s, h, p.width) : p.sum.width();
        int chevX = tx + labW + clockW + 4;
        int contentW = chevX + 10 + 5 - cx;
        boolean foldable = !p.p.steps().isEmpty();
        float hv = f.anim("process:head:" + key, foldable && f.over(cx, y, contentW, HEAD_H) ? 1f : 0f, Ease.T1, Tween.Curve.SHEET);
        if (hv > 0.01f) s.roundRect(cx, y, contentW, HEAD_H, 3f, PanelPalette.fade(pal.text(), 0.06f * hv), 0, 0f);
        int iconY = y + (HEAD_H - 10) / 2;
        // 图标一枚枚轮流:进场淡入、弹簧放大,退场反着走(.tr-ic>*)
        String icon = h.live() ? "spinner" : h.icon();
        for (FadeLayers.View v : layers.computeIfAbsent("head:" + key, k -> new FadeLayers()).update(icon, now, reduced)) {
            float d = 10 * v.scale();
            int color = h.failed() && !v.name().equals("spinner") ? pal.err() : pal.text2();
            s.drawIcon(v.name(), cx + 3 + (10 - d) / 2f, iconY + (10 - d) / 2f, d, PanelPalette.fade(color, v.opacity()),
                    v.name().equals("spinner") ? Ease.spin(now) : 0f);
        }
        // 说明:在跑的那句与收起后的那句各是一层,淡入淡出、往下偏一点再回来(.tr-sum>span)
        int ty = NumenStyle.textTop(y, HEAD_H);
        String layerName = h.live() ? "live" : "done";
        layerText.put(key + ":" + layerName, lab);
        layerText.putIfAbsent(key + ":" + (h.live() ? "done" : "live"), "");
        f.pushClip(cx, y, p.width, p.headH);   // 行高还在长的那几帧,没露出来的行不画到下一块上
        for (FadeLayers.View v : layers.computeIfAbsent("sum:" + key, k -> new FadeLayers()).update(layerName, now, reduced)) {
            String text = layerText.getOrDefault(key + ":" + v.name(), "");
            if (text.isEmpty()) continue;
            s.pushAlpha(v.opacity());
            int ink = h.failed() ? pal.err() : pal.text2();
            if (v.name().equals("live")) {
                s.pushAlpha(liveSwaps.containsKey(key) ? liveSwaps.get(key).alpha(now) : 1f);
                shimmer(s, text, tx, Math.round(ty + v.dy()), pal.text2(), pal.text(), now);
                s.popAlpha();
            } else if (p.sum != null) {
                RichText.paint(s, p.sum, tx, Math.round(ty + v.dy()), Lane.LINE_H, ink, ink);
            } else {
                s.drawText(text, tx, Math.round(ty + v.dy()), ink, false);
            }
            s.popAlpha();
        }
        f.popClip();
        // 时间跟在说明后面;说明换了一句(在跑的收成结果)宽度变了,它滑过去
        if (!h.clock().isEmpty()) {
            float after = f.anim("process:head:clock:" + key, labW, Ease.T2, Tween.Curve.SHEET);
            s.drawText(h.clock(), tx + Math.round(after) + 4, ty, pal.text3(), false);
        }
        if (foldable) s.drawIcon("right", chevX, iconY, 10, pal.text3(), 90f * p.open);
    }

    /** 一段字,一道高光从左扫到右:每个字在 {@code base} 与 {@code hi} 之间按离高光多远取色。 */
    private static void shimmer(IDrawSurface s, String text, int x, int y, int base, int hi, long now) {
        int n = text.codePointCount(0, text.length());
        float pos = (now % SHIMMER_MS) / (float) SHIMMER_MS * (n + 6) - 3;
        int i = 0;
        for (int at = 0; at < text.length(); i++) {
            int cp = text.codePointAt(at);
            String ch = new String(Character.toChars(cp));
            float k = Math.max(0f, 1f - Math.abs(i - pos) / 3f);
            s.drawText(ch, x, y, lerp(base, hi, k), false);
            x += s.textWidth(ch);
            at += Character.charCount(cp);
        }
    }

    private static int lerp(int a, int b, float k) {
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int ca = a >>> shift & 0xFF, cb = b >>> shift & 0xFF;
            out |= Math.round(ca + (cb - ca) * k) << shift;
        }
        return out;
    }

    /** 步骤区里的各步,{@code top} 是第一步的顶边。点一次调用翻它的回执,整行都算。 */
    private void steps(Frame f, Box p, Lane lane, int cx, int top, boolean clickable) {
        int sx = cx + STEP_X;
        int sw = stepW(p.width);
        for (Row r : p.rows) {
            step(f, r, sx, top + r.y, sw);
            if (clickable && r.detailKey != null) f.hit(lane.x(), top + r.y, lane.w(), STEP_H, () -> toggle(r.detailKey));
        }
    }

    private void step(Frame f, Row r, int x, int y, int w) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        long now = f.now();
        Transcript.Step st = r.step;
        if (!st.call()) {
            RichText.paint(s, r.lines, x, y + 1, Lane.LINE_H, pal.text2(), pal.accent());
            return;
        }
        String icon = st.running() ? "spinner" : st.failed() ? "x" : "check";
        for (FadeLayers.View v : layers.computeIfAbsent("step:" + st.id(), k -> new FadeLayers()).update(icon, now, f.reducedMotion())) {
            float d = 10 * v.scale();
            int color = v.name().equals("spinner") ? pal.accent() : v.name().equals("x") ? pal.err() : pal.ok();
            s.drawIcon(v.name(), x + (10 - d) / 2f, y + 2 + (10 - d) / 2f, d, PanelPalette.fade(color, v.opacity()),
                    v.name().equals("spinner") ? Ease.spin(now) : 0f);
        }
        int ty = NumenStyle.textTop(y, STEP_H);
        s.drawText(r.line, x + ICON_W, ty, st.failed() ? pal.err() : pal.text(), false);
        if (!st.secs().isEmpty()) s.drawText(st.secs(), x + w - s.textWidth(st.secs()), ty, pal.text3(), false);
        if (r.h > STEP_H && r.receipt != null) {
            // 点开的内容:回执原文,淡底一块(圆角 4),长行已折
            f.pushClip(x, y + STEP_H, w, r.h - STEP_H);
            int dx = x + DETAIL_IN, top = y + STEP_H + RECEIPT_TOP;
            s.roundRect(dx, top, w - DETAIL_IN, r.receipt.rows().size() * Lane.LINE_H + RECEIPT_PAD_V * 2, 4f, pal.s1(), 0, 0f);
            RichText.paint(s, r.receipt, dx + RECEIPT_PAD_H, top + RECEIPT_PAD_V + 1, Lane.LINE_H, pal.text2(), pal.accent());
            f.popClip();
        }
    }
}
