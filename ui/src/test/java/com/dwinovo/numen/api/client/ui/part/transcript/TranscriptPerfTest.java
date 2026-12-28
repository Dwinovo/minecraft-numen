package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.HeadMotion;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RecordingSurface;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.AskCards;
import com.dwinovo.numen.api.client.ui.part.Avatar;
import com.dwinovo.numen.api.client.ui.richtext.Doc;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 长对话流两层优化的确定性无头测试。 */
class TranscriptPerfTest {

    private static final PanelPalette PAL = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);
    private static final NumenTheme.Colors COLORS = NumenTheme.DARK.colors();
    private static final int W = 300, H = 200, TOP = 2;

    private final RecordingSurface surface = new RecordingSurface();
    private final Frame frame = new Frame(ms -> ms);

    private final Avatar.Face face = new Avatar.Face() {
        @Override
        public void head(IDrawSurface s, String place, boolean busy, HeadMotion.Look look, long nowMs, float x, float y,
                         float size, int tint) {
        }

        @Override
        public void flat(IDrawSurface s, int x, int y, int size) {
        }
    };

    private final Transcript transcript = new Transcript(new Transcript.Listener() {
        @Override public void say(String suggestion) {}
        @Override public void openSettings() {}
        @Override public void openLink(String url) {}
        @Override public void reachedTop() {}
    }, new AskCards.Listener() {
        @Override public void deny(Object key, String reason) {}
        @Override public void allowAlways(Object key) {}
        @Override public void allowOnce(Object key) {}
        @Override public void pick(Object key, int option) {}
        @Override public void other(Object key, String text) {}
        @Override public void submit(Object key) {}
        @Override public void next(Object key) {}
        @Override public void decline(Object key) {}
        @Override public void back(Object key) {}
    }, () -> null, () -> COLORS);

    private Transcript.Speaker speaker(String key, String name) {
        return new Transcript.Speaker(key, name, face);
    }

    private Transcript.Bubble bubble(Transcript.Speaker who, boolean own, String text, int entry,
                                     Transcript.Quote quote, List<String> pictures) {
        return new Transcript.Bubble(own, who, Doc.plain(text), own ? Transcript.Ink.ON_ACCENT : Transcript.Ink.TEXT,
                own ? Transcript.Fill.OWN : Transcript.Fill.HERS, entry, text, quote, who.key(), List.of(), pictures);
    }

    private static Transcript.Model model(List<Transcript.Block> blocks, int entries, String topKey) {
        return new Transcript.Model(blocks, false, false, entries, topKey, null, false, "Settings",
                new Transcript.ClearedPictures(id -> false, ""));
    }

    private void render(Transcript.Model m, long now) {
        render(m, W, H, now);
    }

    private void render(Transcript.Model m, int w, int h, long now) {
        surface.texts.clear();
        surface.icons.clear();
        surface.rects.clear();
        frame.begin(surface, PAL, 0, 0, now);
        transcript.render(frame, m, 0, 0, w, h, TOP);
    }

    private List<Transcript.Block> mixedBlocks(int count) {
        Transcript.Speaker ember = speaker("ember", null);
        Transcript.Speaker owner = speaker("owner", null);
        List<Transcript.Block> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int mod = i % 10;
            if (mod == 3) {
                out.add(new Transcript.Notice("Notice #" + i + " context switched"));
            } else if (mod == 5) {
                out.add(new Transcript.Process(ember, "proc-" + i,
                        new Transcript.Head("Done task #" + i, false, "0:03", false), List.of(), i));
            } else if (mod == 7) {
                out.add(new Transcript.Checklist(ember, "plan-" + i, "Plan #" + i,
                        List.of(new Transcript.CheckItem("Step A " + i, Transcript.Check.DONE),
                                new Transcript.CheckItem("Step B " + i, Transcript.Check.PENDING)), i));
            } else if (mod == 9) {
                out.add(new Transcript.Failure("Error #" + i + ": timeout reached"));
            } else {
                boolean own = i % 2 == 0;
                out.add(bubble(own ? owner : ember, own,
                        "Message #" + i + " with enough distinct text to avoid accidental deduplication.", i, null, List.of()));
            }
        }
        return out;
    }

    // ---- T1: 1,025 与 5,000 块混合聊天稳态滚动 ----

    @Test
    void boundedHeightCachesKeepALongUnchangedHistoryWarm() {
        var who = speaker("owner", null);
        List<Transcript.Block> rows = new ArrayList<>();
        for (int i = 0; i < Transcript.HEIGHT_LIMIT + 301; i++) {
            rows.add(bubble(who, false, "long unique history " + i, i, null, List.of()));
        }
        var m = model(rows, rows.size(), "top");
        render(m, 0);
        assertTrue(transcript.bubbleTextSizes.size() <= Transcript.HEIGHT_LIMIT);
        long first = transcript.textCache().layoutCount();
        render(m, 20);
        assertEquals(first, transcript.textCache().layoutCount());
    }

    @Test
    void steadyStateFramesFor1025MixedBlocksDoNotRelayout() {
        List<Transcript.Block> blocks = mixedBlocks(1025);
        Transcript.Model m = model(blocks, blocks.size(), "k0");
        render(m, 0);

        assertTrue(transcript.textCache().laidSize() <= 1024);
        assertTrue(transcript.textCache().plainsSize() <= 1024);
        assertTrue(transcript.textCache().laidSize() < 128, "cold blocks must not flood TextCache.laid");

        int baseTotal = transcript.totalHeight();
        int baseScroll = transcript.scrollTarget();
        long before = transcript.textCache().layoutCount();
        for (int i = 1; i <= 20; i++) {
            render(m, i * 16L);
        }
        assertEquals(before, transcript.textCache().layoutCount(), "steady-state frames must trigger zero layouts");
        assertEquals(baseTotal, transcript.totalHeight());
        assertEquals(baseScroll, transcript.scrollTarget());
    }

    @Test
    void steadyStateAndSmallScrollFor5000MixedBlocksOnlyLayOutNewlyExposedBlocks() {
        List<Transcript.Block> blocks = mixedBlocks(5000);
        Transcript.Model m = model(blocks, blocks.size(), "k0");
        render(m, 0);

        assertTrue(transcript.textCache().laidSize() < 128, "cold 5000 blocks must not evict hot viewport");
        assertTrue(transcript.textCache().plainsSize() < 128);

        long beforeSteady = transcript.textCache().layoutCount();
        for (int i = 1; i <= 20; i++) {
            render(m, i * 16L);
        }
        assertEquals(beforeSteady, transcript.textCache().layoutCount(), "steady-state 5000-block frames must trigger zero layouts");

        // 小幅上滚露出少量新块:仅这些新进视口的块触发断行
        long beforeScroll = transcript.textCache().layoutCount();
        transcript.scroll(2);
        render(m, 21 * 16L);
        long delta = transcript.textCache().layoutCount() - beforeScroll;
        assertTrue(delta > 0 && delta <= 12, "only newly exposed blocks should lay out, actual=" + delta);

        // 等平滑滚动完全停稳后再次验证稳态:0 次断行
        for (int i = 22; i <= 50; i++) {
            render(m, i * 16L);
        }
        long afterExpose = transcript.textCache().layoutCount();
        for (int i = 51; i <= 65; i++) {
            render(m, i * 16L);
        }
        assertEquals(afterExpose, transcript.textCache().layoutCount());
    }

    // ---- T2: 上翻 prepend 50 块锚点不跳 ----

    @Test
    void prependingOlderBlocksKeepsViewAnchored() {
        Transcript.Speaker ember = speaker("ember", null);
        List<Transcript.Block> initial = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            initial.add(bubble(ember, false, "History item " + i, i, null, List.of()));
        }
        Transcript.Model m1 = model(initial, initial.size(), "orig-0");
        render(m1, 0);

        transcript.scroll(12);
        for (int i = 1; i <= 40; i++) {
            render(m1, i * 16L);
        }
        assertFalse(transcript.pinned());
        int anchorIdx = transcript.anchorIndex();
        assertTrue(anchorIdx > 0);
        int oldTotal = transcript.totalHeight();
        int oldScreenY = transcript.offsetOf(anchorIdx) - Math.round(transcript.scrollPos());
        int oldTarget = transcript.scrollTarget();

        List<Transcript.Block> prepended = new ArrayList<>(250);
        for (int i = 0; i < 50; i++) {
            prepended.add(bubble(ember, false, "Older page item " + i, i, null, List.of()));
        }
        for (int i = 0; i < initial.size(); i++) {
            Transcript.Bubble b = (Transcript.Bubble) initial.get(i);
            prepended.add(bubble(ember, false, b.raw(), i + 50, null, List.of()));
        }
        Transcript.Model m2 = model(prepended, prepended.size(), "older-0");
        render(m2, 41 * 16L);

        int grew = transcript.totalHeight() - oldTotal;
        assertTrue(grew > 0);
        assertEquals(oldTarget + grew, transcript.scrollTarget());
        int newScreenY = transcript.offsetOf(anchorIdx + 50) - Math.round(transcript.scrollPos());
        assertEquals(oldScreenY, newScreenY, "anchored block must stay at the exact same screen Y");
    }

    @Test
    void aCjkOnlyFontChangeInvalidatesTheCachedLineBreaks() {
        var m = model(List.of(bubble(speaker("ember", null), false,
                "中文任务进度".repeat(12), 0, null, List.of())), 1, "k0");
        render(m, 0);
        int before = transcript.blockHeightAt(0);
        RecordingSurface changed = new RecordingSurface() {
            @Override public int textWidth(String text) {
                return super.textWidth(text) + 9 * (int) text.chars().filter(ch -> ch >= 0x4e00).count();
            }
        };
        frame.begin(changed, PAL, 0, 0, 16);
        transcript.render(frame, m, 0, 0, W, H, TOP);
        int after = transcript.blockHeightAt(0);
        assertTrue(after > before);
        transcript.reset();
        frame.begin(changed, PAL, 0, 0, 32);
        transcript.render(frame, m, 0, 0, W, H, TOP);
        assertEquals(transcript.blockHeightAt(0), after);
    }

    @Test
    void changedFontAtTheSameWidthReflowsVisibleTextExactlyLikeAColdLayout() {
        Transcript.Model m = model(List.of(bubble(speaker("ember", null), false,
                "When a font changes, a visible message needs its line breaks recalculated.", 0, null, List.of())), 1, "k0");
        render(m, 0);
        int originalHeight = transcript.blockHeightAt(0);

        RecordingSurface wider = new RecordingSurface() {
            @Override public int textWidth(String text) { return super.textWidth(text) * 2; }
        };
        frame.begin(wider, PAL, 0, 0, 16);
        transcript.render(frame, m, 0, 0, W, H, TOP);
        int switchedHeight = transcript.blockHeightAt(0);
        List<String> switchedLines = List.copyOf(wider.texts);

        transcript.reset();
        wider.texts.clear();
        frame.begin(wider, PAL, 0, 0, 32);
        transcript.render(frame, m, 0, 0, W, H, TOP);
        assertTrue(transcript.blockHeightAt(0) > originalHeight);
        assertEquals(transcript.blockHeightAt(0), switchedHeight);
        assertEquals(wider.texts, switchedLines);
    }

    // ---- T3: 宽度连续变化 reflow(贴底 + 未贴底) ----

    @Test
    void continuousWidthReflowKeepsPinnedAndAnchoredViewsStable() {
        Transcript.Speaker ember = speaker("ember", null);
        List<Transcript.Block> blocks = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            blocks.add(bubble(ember, false,
                    "Wrapping sentence #" + i + " alpha beta gamma delta epsilon zeta eta theta iota.", i, null, List.of()));
        }
        Transcript.Model m = model(blocks, blocks.size(), "k0");

        // 贴底场景
        int[] widths = {320, 280, 240, 200, 260, 320};
        long now = 0;
        for (int w : widths) {
            render(m, w, H, now);
            now += 16;
            assertTrue(transcript.pinned());
            assertEquals(transcript.lastMaxScroll(), transcript.scrollTarget());
        }

        // 未贴底场景:停稳后连续变宽,锚点相对视图顶部位置保持不变
        transcript.scroll(20);
        for (int i = 0; i < 40; i++) {
            render(m, 320, H, now);
            now += 16;
        }
        assertFalse(transcript.pinned());
        int anchorIdx = transcript.anchorIndex();
        assertTrue(anchorIdx >= 0);
        int expectedScreenY = transcript.offsetOf(anchorIdx) - transcript.scrollTarget();

        int[] reflowWidths = {270, 220, 180, 230, 300};
        for (int w : reflowWidths) {
            render(m, w, H, now);
            now += 16;
            int actualScreenY = transcript.offsetOf(anchorIdx) - transcript.scrollTarget();
            assertEquals(expectedScreenY, actualScreenY, "anchor screen Y drifted at width=" + w);
        }
    }

    // ---- T4: Process 展开/折叠、回执开合与 live 转结果动画 ----

    @Test
    void processFoldReceiptAndHeadAnimationsUpdateHeightAndSettleStatic() {
        Transcript.Speaker ember = speaker("ember", null);
        Transcript.Process proc = new Transcript.Process(ember, "p1",
                new Transcript.Head("2 steps", false, "1:03", false),
                List.of(new Transcript.Step(null, false, "thinking line", "", false, false, null),
                        new Transcript.Step("c1", true, "Run command", "14s", false, false,
                                "receipt line 1\nreceipt line 2\nreceipt line 3\nreceipt line 4")),
                0);
        Transcript.Model m = model(List.of(proc), 1, "k0");
        render(m, 0);
        int collapsedH = transcript.blockHeightAt(0);
        assertEquals(ProcessBlock.HEAD_H, collapsedH);

        // 展开过程
        assertTrue(transcript.click(frame, 10, TOP + 5));
        render(m, 16);
        render(m, 16 + Ease.T3 / 2);
        int midExpandH = transcript.blockHeightAt(0);
        render(m, 16 + Ease.T3);
        int fullExpandH = transcript.blockHeightAt(0);
        assertTrue(midExpandH > collapsedH && midExpandH < fullExpandH,
                "mid=" + midExpandH + ", collapsed=" + collapsedH + ", full=" + fullExpandH);

        // 展开回执(收起行 16 + 外距 2 + 思考 16 + 缝 1 + 偏移 5)
        assertTrue(transcript.click(frame, 50, TOP + 16 + 2 + 17 + 5));
        render(m, 32 + Ease.T3);
        render(m, 32 + Ease.T3 + Ease.T3 / 2);
        int midReceiptH = transcript.blockHeightAt(0);
        render(m, 32 + 2 * Ease.T3);
        int fullReceiptH = transcript.blockHeightAt(0);
        assertTrue(midReceiptH > fullExpandH && midReceiptH < fullReceiptH,
                "midReceipt=" + midReceiptH + ", fullExpand=" + fullExpandH + ", fullReceipt=" + fullReceiptH);

        // 收起过程并等待动画归零,恢复静态命中
        assertTrue(transcript.click(frame, 10, TOP + 5));
        render(m, 48 + 2 * Ease.T3);
        render(m, 48 + 3 * Ease.T3);
        assertEquals(collapsedH, transcript.blockHeightAt(0));
        long beforeStatic = transcript.textCache().layoutCount();
        for (int i = 1; i <= 5; i++) {
            render(m, 48 + 3 * Ease.T3 + i * 16L);
        }
        assertEquals(beforeStatic, transcript.textCache().layoutCount(), "collapsed process must return to static cache hit");

        // 无步骤 live Process 收成多行结果:行高平滑过渡,结束后恢复静态命中
        Transcript.Process live = new Transcript.Process(ember, "live1",
                new Transcript.Head("Working", true, "0:05", false), List.of(), -1);
        Transcript.Model liveModel = model(List.of(live), 0, "k0");
        render(liveModel, 1000);
        assertEquals(ProcessBlock.HEAD_H, transcript.blockHeightAt(0));

        String longResult = "Finished task with a long summary spanning multiple lines inside the transcript row.";
        Transcript.Process done = new Transcript.Process(ember, "live1",
                new Transcript.Head(longResult, false, "0:12", false, "check"), List.of(), -1);
        Transcript.Model doneModel = model(List.of(done), 0, "k0");
        render(doneModel, 1016);
        render(doneModel, 1016 + Ease.T3 / 2);
        int midHeadH = transcript.blockHeightAt(0);
        render(doneModel, 1016 + Ease.T3);
        int fullHeadH = transcript.blockHeightAt(0);
        assertTrue(fullHeadH > ProcessBlock.HEAD_H);
        assertTrue(midHeadH > ProcessBlock.HEAD_H && midHeadH < fullHeadH,
                "midHead=" + midHeadH + ", fullHead=" + fullHeadH);

        long beforeDoneStatic = transcript.textCache().layoutCount();
        for (int i = 1; i <= 5; i++) {
            render(doneModel, 1016 + Ease.T3 + i * 16L);
        }
        assertEquals(beforeDoneStatic, transcript.textCache().layoutCount());
    }

    @Test
    void processHeadHeightCacheSeparatesLiveAndSettledStates() {
        Transcript.Speaker ember = speaker("ember", null);
        String longText = "Finished task with a long summary spanning multiple lines inside the transcript row.";
        Transcript.Process live = new Transcript.Process(ember, "proc-live-toggle",
                new Transcript.Head(longText, true, "0:08", false), List.of(), -1);
        Transcript.Process settled = new Transcript.Process(ember, "proc-live-toggle",
                new Transcript.Head(longText, false, "0:08", false), List.of(), -1);

        render(model(List.of(live), 0, "k0"), 100);
        int liveH = transcript.blockHeightAt(0);
        assertEquals(ProcessBlock.HEAD_H, liveH);

        // Same key, label, clock, and width; only Head.live flips from true to false.
        render(model(List.of(settled), 0, "k0"), 116);
        render(model(List.of(settled), 0, "k0"), 116 + Ease.T3);
        int settledH = transcript.blockHeightAt(0);
        assertTrue(settledH > liveH, "settled long header must remeasure instead of reusing live height");

        // Flip back to live: must not reuse the wrapped settled height.
        render(model(List.of(live), 0, "k0"), 132 + Ease.T3);
        render(model(List.of(live), 0, "k0"), 132 + 2 * Ease.T3);
        assertEquals(liveH, transcript.blockHeightAt(0));
    }

    // ---- T5: 视口外 Process 与已打勾 Checklist 滚出再滚回不淡出/飞入/重播打勾 ----

    @Test
    void offscreenProcessAndChecklistDoNotFadeReenterOrRetick() {
        Transcript.Speaker ember = speaker("ember", null);
        List<Transcript.Block> blocks = new ArrayList<>();
        blocks.add(new Transcript.Process(ember, "top-proc",
                new Transcript.Head("Earlier work", false, "0:09", false), List.of(), -1));
        blocks.add(new Transcript.Checklist(ember, "top-plan", "Plan",
                List.of(new Transcript.CheckItem("Finished step", Transcript.Check.DONE)), 0));
        for (int i = 0; i < 60; i++) {
            blocks.add(bubble(ember, false, "Filler " + i, i + 1, null, List.of()));
        }
        Transcript.Model m = model(blocks, 61, "k0");

        // 打开时停在最底,顶部两块都在视口外
        render(m, 0);

        // 滚到顶:历史 Process 立即出现(不飞入),历史已打勾 Checklist 直接画满格白勾
        transcript.scroll(1000);
        for (int i = 1; i <= 40; i++) {
            render(m, i * 16L);
        }
        assertTrue(surface.texts.contains("0:09"));
        assertTrue(countWhiteTickPixels() >= 5, "history DONE checklist item must show full tick pixels");

        // 滚回最底停留多帧:视口外 Process 绝不触发淡出
        transcript.pinToBottom();
        for (int i = 41; i <= 55; i++) {
            render(m, i * 16L);
            assertFalse(surface.texts.contains("0:09"), "offscreen process must not fade out at bottom");
        }

        // 再次滚回顶:Process 不重播飞入,Checklist 不重播打勾填色
        transcript.scroll(1000);
        for (int i = 56; i <= 95; i++) {
            render(m, i * 16L);
        }
        assertTrue(surface.texts.contains("0:09"));
        assertTrue(countWhiteTickPixels() >= 5, "returning DONE checklist item must not replay tick fill");
    }

    private long countWhiteTickPixels() {
        return surface.rects.stream()
                .filter(r -> r.w() == 1f && r.h() == 1f && r.fill() == PanelPalette.ON_ACCENT)
                .count();
    }

    // ---- T6: 1,025+ 历史块下流式末尾气泡逐字更新 30 帧 ----

    @Test
    void streamingTailBubbleOnlyRelaysOutTailAcross1025HistoryBlocks() {
        Transcript.Speaker ember = speaker("ember", null);
        List<Transcript.Block> history = mixedBlocks(1025);
        List<Transcript.Block> frameBlocks = new ArrayList<>(history);
        StringBuilder stream = new StringBuilder("Streaming start");
        frameBlocks.add(bubble(ember, false, stream.toString(), -1, null, List.of()));
        render(model(frameBlocks, history.size(), "k0"), 0);

        long before = transcript.textCache().layoutCount();
        for (int i = 1; i <= 30; i++) {
            stream.append(" w").append(i);
            frameBlocks.set(frameBlocks.size() - 1, bubble(ember, false, stream.toString(), -1, null, List.of()));
            long frameStart = transcript.textCache().layoutCount();
            render(model(frameBlocks, history.size(), "k0"), i * 16L);
            assertEquals(1, transcript.textCache().layoutCount() - frameStart,
                    "frame " + i + " must lay out only the streaming tail bubble once");
        }
        assertEquals(30, transcript.textCache().layoutCount() - before);
    }

    // ---- T7: 新消息飞入动画正常、会话打开历史不飞入 ----

    @Test
    void newMessagesFlyInWhileOpeningHistoryDoesNot() {
        Transcript.Speaker ember = speaker("ember", null);
        List<Transcript.Block> initial = List.of(
                bubble(ember, false, "hist0", 0, null, List.of()),
                bubble(ember, false, "hist1", 1, null, List.of()),
                bubble(ember, false, "hist2", 2, null, List.of()));
        render(model(initial, 3, "k0"), 0);
        assertTrue(surface.texts.containsAll(List.of("hist0", "hist1", "hist2")));

        List<Transcript.Block> withNew = new ArrayList<>(initial);
        withNew.add(bubble(ember, false, "arriving", 3, null, List.of()));
        Transcript.Model m2 = model(withNew, 4, "k0");
        render(m2, 100);
        assertFalse(surface.texts.contains("arriving"), "newly arrived bubble waits on arrival frame");

        render(m2, 100 + Ease.T3 / 2);
        assertTrue(surface.texts.contains("arriving"));
        assertEquals(0, surface.poseDepth);
        assertEquals(0, surface.alphaDepth);
    }

    // ---- T8: reset() 彻底清缓存、无跨会话污染 ----

    @Test
    void resetClearsAllCachesAndPreventsCrossSessionContamination() {
        Transcript.Speaker ember = speaker("ember", null);
        List<Transcript.Block> sessionA = mixedBlocks(1050);
        Transcript.Model mA = model(sessionA, sessionA.size(), "a0");
        render(mA, 0);
        transcript.scroll(5);
        render(mA, 16);

        assertTrue(transcript.bubbleTextSizes.size() > 0);
        assertTrue(transcript.noticeHeights.size() > 0);
        assertTrue(transcript.checklistHeights.size() > 0);
        assertTrue(transcript.processHeadHeights.size() > 0);
        assertTrue(transcript.textCache().laidSize() > 0);

        transcript.reset();

        assertEquals(0, transcript.bubbleTextSizes.size());
        assertEquals(0, transcript.noticeHeights.size());
        assertEquals(0, transcript.failureHeights.size());
        assertEquals(0, transcript.checklistHeights.size());
        assertEquals(0, transcript.processHeadHeights.size());
        assertEquals(0, transcript.textCache().laidSize());
        assertEquals(0, transcript.textCache().plainsSize());
        assertEquals(0, transcript.totalHeight());
        assertEquals(0, transcript.scrollTarget());
        assertEquals(0f, transcript.scrollPos());
        assertEquals(-1, transcript.anchorIndex());
        assertEquals(0, transcript.anchorOffset());
        assertEquals(-1, transcript.flashIndex());
        assertTrue(transcript.pinned());

        // 会话 B 复用相同 Process key:不应继承会话 A 的高度或滚动状态
        Transcript.Model mB = model(List.of(
                new Transcript.Process(ember, "proc-5", new Transcript.Head("Brand new", false, "0:01", false), List.of(), 0),
                bubble(ember, false, "Session B hello", 1, null, List.of())), 2, "b0");
        render(mB, 200);
        assertTrue(surface.texts.contains("Session B hello"));
        assertTrue(transcript.pinned());
        assertEquals(ProcessBlock.HEAD_H, transcript.blockHeightAt(0));
    }

    // ---- T9: jumpToQuoted 跨视口命中视口外目标 ----

    @Test
    void jumpToQuotedHitsTargetOutsideViewport() {
        Transcript.Speaker ember = speaker("ember", null);
        List<Transcript.Block> blocks = new ArrayList<>();
        String targetRaw = "Original secret message from long ago that scrolled far away";
        blocks.add(bubble(ember, false, "First line", 0, null, List.of()));
        blocks.add(bubble(ember, false, targetRaw, 1, null, List.of()));
        for (int i = 2; i < 119; i++) {
            blocks.add(bubble(ember, false, "Spacer " + i, i, null, List.of()));
        }
        blocks.add(bubble(ember, false, "Replying now", 119,
                new Transcript.Quote(ember.key(), "Original secret message…"), List.of()));
        Transcript.Model m = model(blocks, blocks.size(), "k0");
        render(m, 0);

        assertFalse(surface.texts.contains(targetRaw), "target must start outside the viewport");
        int lastH = transcript.blockHeightAt(119);
        int quoteY = H - 2 - lastH + BubbleBlock.PAD_TOP + 8;
        assertTrue(transcript.click(frame, 40, quoteY));
        assertEquals(1, transcript.flashIndex());
        assertFalse(transcript.pinned());
        assertEquals(Math.max(0, transcript.offsetOf(1) - H / 3), transcript.scrollTarget());

        for (int i = 1; i <= 60; i++) {
            render(m, i * 16L);
        }
        assertTrue(surface.texts.stream().anyMatch(t -> t.contains("Original secret")));
    }

    // ---- T10: measureBodyH 与 BubbleBlock.place 高度 100% 相等(含 quote + 多图) ----

    @Test
    void measureBodyHMatchesPlaceHeightWithQuoteAndMultiplePictures() {
        Transcript.Speaker ember = speaker("ember", null);
        List<String> bodies = List.of(
                "",
                "hi",
                "A medium line of text inside a bubble",
                "Longer wrapping body text that fills multiple rows inside narrow and wide chat lanes alike.");
        List<Transcript.Quote> quotes = List.of(
                new Transcript.Quote("Ember", "short"),
                new Transcript.Quote("Ember", "A much wider quoted snippet that widens the bubble maxLineW and shifts picture columns"));
        int[] picCounts = {1, 2, 3, 4, 7, 10};
        int[] widths = {160, 220, 300, 420};

        TextCache cache = new TextCache();
        for (int w : widths) {
            Lane lane = new Lane(0, w, false, false);
            for (String body : bodies) {
                for (Transcript.Quote quote : quotes) {
                    for (int picCount : picCounts) {
                        List<String> pics = new ArrayList<>(picCount);
                        for (int i = 0; i < picCount; i++) pics.add("img-" + i);
                        Transcript.Bubble b = bubble(ember, false, body, 0, quote, pics);

                        int laidBefore = cache.laidSize();
                        int plainsBefore = cache.plainsSize();
                        int measured = BubbleBlock.measureBodyH(cache, surface, b, lane);
                        assertEquals(laidBefore, cache.laidSize(), "measureBodyH must not write TextCache.laid");
                        assertEquals(plainsBefore, cache.plainsSize(), "measureBodyH must not write TextCache.plains");

                        int placed = BubbleBlock.bodyH(BubbleBlock.place(cache, surface, b, lane));
                        assertEquals(placed, measured,
                                "mismatch at w=" + w + ", bodyLen=" + body.length() + ", pics=" + picCount);
                        cache.clear();
                    }
                }
            }
        }
    }
}
