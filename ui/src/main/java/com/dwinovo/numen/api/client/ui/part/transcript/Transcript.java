package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.Anim;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.AskCards;
import com.dwinovo.numen.api.client.ui.part.Avatar;
import com.dwinovo.numen.api.client.ui.richtext.Doc;
import com.dwinovo.numen.api.client.ui.richtext.RichLayout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 对话流:一块块从上往下排的话与活,照原型。块有六种——气泡({@link BubbleBlock})、清单({@link ChecklistBlock})、
 * 过程({@link ProcessBlock})、提示行与错误卡({@link NoteBlock})、许可卡与提问卡({@link AskCards});
 * 没说过话时正中是招呼页({@link WelcomePage}),翻上去之后底下浮出"回到最新"钮。
 *
 * <p>它只吃"要画哪几块"({@link Model}),不知道会话记录长什么样。这个类管的是把块排成一列的事:滚到哪、贴不贴底、
 * 宽度变了时锚在哪一块、同一个人接连的几块怎么合并(只在第一块标名字与脸、最后一块的气泡带尾角)、
 * 每条话第一次被看见的时刻(新来的飞入)、对话内搜索停在哪、这一点上是哪句话。每种块怎么折、怎么画在它自己的类里。
 */
public final class Transcript {

    // ---- 记录 ----

    /**
     * 一块是谁的。
     *
     * @param key  这个人的标识:连发合并按它认
     * @param name 标在连发第一块上面的名字;不标(就他俩的会话、主人自己的话)是 null
     * @param face 名字前面那张脸;不标名字时用不到
     */
    public record Speaker(String key, String name, Avatar.Face face) {}

    /** 气泡里字的颜色:平常的字、淡的(排着还没送到的)、强调色底上的。 */
    public enum Ink { TEXT, FAINT, ON_ACCENT }

    /** 气泡的底:她的(一层淡底)、主人的(强调色)、排着的(半透的强调色)、只描边没有底(她另一位主人的话)。 */
    public enum Fill { HERS, OWN, QUEUED, OUTLINE }

    /**
     * 读到这句为止的一位:他的小脸贴在这句气泡旁边。
     *
     * @param key 这一位的标识:小脸到位的过渡按它记
     */
    public record Seen(String key, Avatar.Face face) {}

    /** 气泡顶上的引用条:引的是谁的哪一句。 */
    public record Quote(String who, String snippet) {}

    public sealed interface Block permits Bubble, Checklist, Process, Notice, Failure, Card {}

    /**
     * 一句话。
     *
     * @param own    主人自己的:贴右缘
     * @param entry  它是会话记录里的第几条:新来的按它飞入;不飞(在飞的回复、排着的话)是 -1
     * @param raw    原文(搜索、引用、右键用);没有是 null
     * @param saidBy 说这句话的人给人读的名字
     * @param seen   读到这句为止的各位(只在标已读的对话流里有)
     * @param pictures 这句话附的图(编号);屏幕层按编号取图贴成缩略图
     */
    public record Bubble(boolean own, Speaker speaker, Doc body, Ink ink, Fill fill, int entry, String raw, Quote quote,
                         String saidBy, List<Seen> seen, List<String> pictures) implements Block {

        public Bubble {
            seen = List.copyOf(seen);
            pictures = pictures == null ? List.of() : List.copyOf(pictures);
        }

        public Bubble(boolean own, Speaker speaker, Doc body, Ink ink, Fill fill, int entry, String raw, Quote quote,
                      String saidBy, List<Seen> seen) {
            this(own, speaker, body, ink, fill, entry, raw, quote, saidBy, seen, List.of());
        }
    }

    /** 清单里一项到了哪一步。 */
    public enum Check { PENDING, IN_PROGRESS, DONE, CANCELLED }

    /** 对话流里一张缩略图画在哪(绝对坐标):屏幕层按编号贴纹理、点开看大图按它认。 */
    public record PictureSlot(String id, int x, int y, int size) {}

    /**
     * 服务端已经没有的图:这一帧里 {@code gone} 说哪些编号取不到了,它们的格子里写 {@code label};其余的格子留空框,等屏幕层贴纹理。
     */
    public record ClearedPictures(Predicate<String> gone, String label) {}

    public record CheckItem(String text, Check state) {}

    /**
     * 她的一份计划,画成她说的一条清单消息。
     *
     * @param key 这是哪一份清单:每项打勾的过渡按它记
     */
    public record Checklist(Speaker speaker, String key, String header, List<CheckItem> items, int entry) implements Block {}

    /**
     * 过程收起的那一行。
     *
     * @param live   还在想、还在跑:前面是转圈,字上有高光扫过
     * @param clock  后面的时间(在跑的是走动的);没有是空串
     * @param failed 没成:图标与字是失败色
     * @param icon   收了以后前面那枚图标的名字
     */
    public record Head(String label, boolean live, String clock, boolean failed, String icon) {

        /** 她的一段过程:收了是火花,最后一步败了是叉。 */
        public Head(String label, boolean live, String clock, boolean failed) {
            this(label, live, clock, failed, failed ? "x" : "spark");
        }
    }

    /**
     * 步骤线上的一步:一次思考({@code call} 为假,{@code text} 是保留换行的正文),或一次调用({@code text} 是它读作的那一句)。
     *
     * @param id      这次调用的标识(图标的过渡、回执的开合按它记);思考没有
     * @param secs    这一步右边写的用时;没有是空串
     * @param receipt 这次调用的回执原文;还没回来是 null
     */
    public record Step(String id, boolean call, String text, String secs, boolean running, boolean failed, String receipt) {}

    /**
     * 她连着的思考与调用:收起是一行,点开是每一步。一步都没有的只有那一行,点不开:她还在等模型,或者是她的身体自己做的一件事
     * (在做什么、做完的结果都在这一行里读,结果放不下就折行)。
     *
     * @param key   这段过程的标识:开合与各层过渡按它记
     * @param head  收起的那一行
     * @param entry 它接在会话记录的第几条后面:按那一条到的时刻飞入;-1 = 不接在哪一条后面,按它头一次出现的时刻飞入
     */
    public record Process(Speaker speaker, String key, Head head, List<Step> steps, int entry) implements Block {}

    /** 居中的一句提示(换了人设、整理过记忆、定时到点)。 */
    public record Notice(String text) implements Block {}

    /** 一条出了错的消息。 */
    public record Failure(String text) implements Block {}

    /**
     * 一张许可卡或提问卡,算在她的连发里。
     *
     * @param bornAt 它到的时刻:按它飞入;0 = 不飞
     */
    public record Card(Speaker speaker, AskCards.Model card, long bornAt) implements Block {}

    /**
     * 招呼页。
     *
     * @param key 这是谁的招呼页:头的动作按它记
     */
    public record Welcome(String key, Avatar.Face face, boolean busy, String name, String about, List<String> suggestions) {}

    /**
     * 这一帧的对话流。
     *
     * @param group    多人会话:她们的块左边留一列放脸,连发的第一块上面标名字
     * @param marks    气泡旁边标谁读到了哪句
     * @param entries  会话记录此刻一共几条(块的 {@code entry} 是它们里的下标)
     * @param topKey   记录最老那条的标识:更早的一页接到最前面时它会变,视图据此挪开新长出来的高度
     * @param welcome  招呼页;多人会话没有,是 null
     * @param unseen   底下有主人还没看过的话
     * @param settings 错误卡上那枚小按钮的字
     * @param cleared  取不到的图的格子里写什么
     */
    public record Model(List<Block> blocks, boolean group, boolean marks, int entries, String topKey, Welcome welcome,
                        boolean unseen, String settings, ClearedPictures cleared) {}

    public interface Listener {
        /** 点了招呼页上的一条建议。 */
        void say(String suggestion);

        /** 点了错误卡上的"设置"。 */
        void openSettings();

        void openLink(String url);

        /** 翻到了最顶上:要更早的一页。 */
        void reachedTop();
    }

    // ---- 尺寸 ----
    /** 新来的块飞入:从下面 6 升上来、从 .98 放大、淡入(原型的 .enter)。 */
    private static final int ENTER_DY = 6;
    private static final float ENTER_SCALE = 0.98f;
    /** 换了说话人、同一个人接着说,两块之间各留多宽。 */
    private static final int BLOCK_GAP = 8, RUN_GAP = 3;
    private static final int BOT_PAD = 2;
    private static final float SCROLL_RATE = 14f;
    private static final int JUMP = 20, JUMP_INSET = 6;
    private static final int FLASH_MS = 1200;
    /** 本帧临时排版缓存上限:避免同帧测高与视口 place 重复断行,帧结束即丢弃。 */
    private static final int FRAME_LAID_LIMIT = 64;

    private record CheckItemSnap(String text, boolean struck) {}

    private record ChecklistHeight(List<CheckItemSnap> items, int bodyH) {}

    private record ProcessHeadHeight(String label, String clock, boolean live, int headH) {}

    /** 一张卡排好的样子:它的高度问 {@link AskCards}。 */
    private static final class CardBox extends Placed {
        Card c;

        @Override
        Block block() {
            return c;
        }

        @Override
        Speaker speaker() {
            return c.speaker();
        }
    }

    // ---- 状态 ----

    private final Listener on;
    private final AskCards cards;
    private final TextCache text = new TextCache();
    private final ChecklistBlock checklists = new ChecklistBlock();
    private final ProcessBlock processes = new ProcessBlock(this::stayPut);
    private final WelcomePage welcome = new WelcomePage();
    private final SeenMarks seen = new SeenMarks();

    private float scrollPos;
    private int scrollTarget;
    private boolean pinBottom = true;
    private int lastMaxScroll;
    /** 刚打开、刚切进来的第一帧直接落到最底,不从顶上滚下来;之后再平滑。 */
    private boolean snapNext = true;
    private long lastFrameMs;
    private long now;
    /** 上一帧的几何:点击、滚轮、拖滑块按画出来的认。 */
    private int gx, gy, gw, gh;
    private int topInset;
    /** 上一次渲染的块列表(用于 jumpToQuoted 跨视口查询)及全量标量布局数组。 */
    private List<Block> lastBlocks = List.of();
    private boolean[] blockLabelled = new boolean[0];
    private boolean[] blockRunEnd = new boolean[0];
    private int[] blockHeights = new int[0];
    private int[] blockOffsets = new int[0];
    private int[] blockGaps = new int[0];
    private int lastTotalHeight;

    /** 高度缓存失效签名:宽度参数、settings 文案与字体度量变化时清空。 */
    private int cachedBubbleInnerW = -1;
    private int cachedBubbleMaxW = -1;
    private int cachedCardW = -1;
    private int cachedProcessW = -1;
    private String cachedSettings;
    private int cachedLineH = -1;
    private float cachedHairline = -1f;
    private int cachedProbeW = -1;
    private int cachedBoldProbeW = -1;
    private int cachedCjkProbeW = -1;

    /** 标量高度按访问顺序淘汰。前一帧同位置的不可变气泡直接沿用高度，避免长历史冲刷视口。 */
    static final int HEIGHT_LIMIT = 4096;
    private boolean heightsValid;
    private boolean[] previousLabels = new boolean[0];
    private static <K, V> Map<K, V> boundedHeights() {
        return new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > HEIGHT_LIMIT;
            }
        };
    }

    final Map<Doc, Long> bubbleTextSizes = boundedHeights();
    final Map<String, Integer> noticeHeights = boundedHeights();
    final Map<String, Integer> failureHeights = boundedHeights();
    final Map<String, ChecklistHeight> checklistHeights = boundedHeights();
    final Map<String, ProcessHeadHeight> processHeadHeights = boundedHeights();
    /** 这一帧画出来的气泡,连同它是第几块:点中、引用、搜索按画出来的认。 */
    private final List<BubbleBlock.Box> drawn = new ArrayList<>();
    private final List<Integer> drawnIndex = new ArrayList<>();
    /** 这一帧画出来的缩略图格子(绝对坐标):屏幕层贴纹理、点开看大图按它们认。 */
    private final List<PictureSlot> pictureSlots = new ArrayList<>();

    /** 滚动条只在滚动时和指针在对话流上时出现,淡入淡出走 {@link Ease#T2}。 */
    private final Tween barT = new Tween(0f);
    private long lastScrollMs;
    /** 滑块贴哪条右缘(宿主给的正文区右缘);-1 = 对话流自己的右缘。 */
    private int barRight = -1;
    /** 正拖着滑块;{@code barGrab} 是按下时指针离滑块顶边多远。 */
    private boolean barDragging;
    private int barGrab;

    private final Tween jumpT = new Tween(0f);

    /** 每条记录第一次被看见的时刻(与记录同序);0 = 打开时就有的历史,不飞入。 */
    private final List<Long> born = new ArrayList<>();
    /** 招呼页正在退场时,新内容的飞入从它退完的那一刻起算。 */
    private long holdUntil;

    /** 更早的一页接到最前面时,上一帧最老那条的标识与内容总高。 */
    private String topKey;
    private int topContent;
    /** 这一帧顶上第一块看得见的是第几块、它在内容里的位置,以及这一帧一共几块:宽度变了重排时拿它定住视图。 */
    private int anchorIndex = -1;
    private int anchorOffset;
    private int anchorCount;

    /** 刚跳到的那一块闪一下:哪一块、什么时候开始闪。 */
    private int flashIndex = -1;
    private long flashAt;

    /**
     * @param cardEvents   主人在许可卡、提问卡上做的事
     * @param liveQuestion 此刻挂着的提问,没有给 null
     * @param fieldColors  卡里那个真输入框用的控件配色
     */
    public Transcript(Listener on, AskCards.Listener cardEvents, Supplier<AskCards.Question> liveQuestion,
                      Supplier<NumenTheme.Colors> fieldColors) {
        this.on = on;
        this.cards = new AskCards(cardEvents, liveQuestion, fieldColors);
    }

    /** 对话流里的卡:宿主把键盘交给它,往它的输入框里装剪贴板与真输入框的工厂。 */
    public AskCards cards() {
        return cards;
    }

    /** 换了会话:上一个会话的一切都忘掉,连同它上一帧画出来的样子。 */
    public void reset() {
        gx = gy = gw = gh = 0;
        topInset = 0;
        lastBlocks = List.of();
        blockLabelled = new boolean[0];
        previousLabels = new boolean[0];
        blockRunEnd = new boolean[0];
        blockHeights = new int[0];
        blockOffsets = new int[0];
        blockGaps = new int[0];
        lastTotalHeight = 0;
        clearHeightCaches();
        cachedBubbleInnerW = cachedBubbleMaxW = cachedCardW = cachedProcessW = -1;
        cachedSettings = null;
        cachedLineH = -1;
        cachedHairline = -1f;
        cachedProbeW = cachedBoldProbeW = cachedCjkProbeW = -1;
        drawn.clear();
        drawnIndex.clear();
        pictureSlots.clear();
        lastMaxScroll = 0;
        jumpT.snap(0f);
        barT.snap(0f);
        barDragging = false;
        scrollPos = 0;
        scrollTarget = 0;
        pinBottom = true;
        snapNext = true;
        topKey = null;
        topContent = 0;
        anchorIndex = -1;
        anchorOffset = 0;
        anchorCount = 0;
        flashIndex = -1;
        flashAt = 0;
        lastFrameMs = 0;
        born.clear();
        holdUntil = 0;
        text.clear();
        checklists.reset();
        processes.reset();
        welcome.reset();
        seen.reset();
        cards.reset();
    }

    private void clearHeightCaches() {
        heightsValid = false;
        bubbleTextSizes.clear();
        noticeHeights.clear();
        failureHeights.clear();
        checklistHeights.clear();
        processHeadHeights.clear();
    }

    /** 贴回最底(主人刚发了一句、点了"回到最新")。 */
    public void pinToBottom() {
        pinBottom = true;
    }

    /** 视图此刻是不是停在最底。 */
    public boolean pinned() {
        return pinBottom;
    }

    /** 滑块贴正文区的哪条右缘。 */
    public void scrollbarRight(int x) {
        barRight = x;
    }

    /** 主人翻了一个开合:视图留在原处,长出来的高度往下推,不再跟着底走。 */
    private void stayPut() {
        pinBottom = false;
        scrollTarget = Math.round(scrollPos);
    }

    /** 内容里离顶 {@code off} 的那一处停到对话流上三分之一处。 */
    private void scrollToOffset(int off) {
        scrollTarget = clamp(off - gh / 3, 0, lastMaxScroll);
        pinBottom = scrollTarget >= lastMaxScroll;
        lastScrollMs = now;
    }

    // ---- 画 ----

    /**
     * 画在 {@code (x, y)} 起、{@code w × h} 里。
     *
     * @param topInset 对话顶上留的空:名字胶囊浮在对话上面,最早的话从它下面开始排
     */
    public void render(Frame f, Model m, int x, int y, int w, int h, int topInset) {
        now = f.now();
        float dt = lastFrameMs == 0 ? 0.016f : Math.min(0.1f, Math.max(0f, (now - lastFrameMs) / 1000f));
        lastFrameMs = now;
        this.topInset = topInset;
        Lane lane = new Lane(x, w, m.group(), m.marks());
        cards.beginFrame();
        processes.advance(f);
        // 新来的记录记下第一次被看见的时刻,画的时候按它飞入;打开时就在的历史不飞
        if (born.size() > m.entries()) born.clear();   // 记录被清了:从头记
        // 招呼页已经完整摆在那里时来的第一句是新话,要飞入;否则是刚打开就在的历史
        boolean opening = born.isEmpty() && welcome.shown(now) < 1f;
        while (born.size() < m.entries()) born.add(opening ? 0L : now);

        boolean reflow = gw != 0 && w != gw;
        gx = x;
        gy = y;
        gw = w;
        gh = h;

        List<Block> blocks = m.blocks();
        int n = blocks.size();
        List<Block> previous = lastBlocks;
        int[] priorHeights = blockHeights;
        boolean[] priorLabels = blockLabelled;
        blockLabelled = previousLabels;
        previousLabels = priorLabels;
        if (blockLabelled.length < n) blockLabelled = new boolean[n];
        lastBlocks = blocks;
        ensureArrays(n);
        syncHeightCacheSignature(f.surface(), lane, m.settings());

        // 第 1 步:轻量全量同步(O(N),零断行)
        seen.update(blocks, now);
        processes.syncPresence(blocks, opening, now);
        Set<String> liveChecklists = new HashSet<>();
        Set<String> liveTickKeys = new HashSet<>();
        for (int i = 0; i < n; i++) {
            Block block = blocks.get(i);
            if (block instanceof Checklist c) {
                checklists.settle(c, opening, now, liveTickKeys);
                liveChecklists.add(c.key());
            }
            // 连发合并:同一个人接连的块只在第一块标名字与脸,最后一块的气泡带尾角;提示行、错误卡把连发断开
            Speaker who = speakerOf(block);
            if (who == null) {
                blockLabelled[i] = false;
                blockRunEnd[i] = false;
            } else {
                Speaker before = i > 0 ? speakerOf(blocks.get(i - 1)) : null;
                Speaker after = i + 1 < n ? speakerOf(blocks.get(i + 1)) : null;
                blockLabelled[i] = who.name() != null && (before == null || !before.key().equals(who.key()));
                blockRunEnd[i] = after == null || !after.key().equals(who.key());
            }
            blockGaps[i] = i + 1 >= n ? BLOCK_GAP : gapBetween(block, blocks.get(i + 1));
        }
        checklistHeights.keySet().retainAll(liveChecklists);
        checklists.retainKeys(liveTickKeys);
        processHeadHeights.keySet().retainAll(processes.presentKeys());

        // 第 2 步:全量高度与前缀和(冷块测高不写入 TextCache;帧局部小表避免同帧测高与视口 place 重复断行)
        Map<Doc, RichLayout.Laid> frameLaid = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Doc, RichLayout.Laid> eldest) {
                return size() > FRAME_LAID_LIMIT;
            }
        };
        int off = topInset;
        int sum = topInset + BOT_PAD;
        for (int i = 0; i < n; i++) {
            int labelH = blockLabelled[i] ? Lane.LABEL_H : 0;
            Block current = blocks.get(i);
            boolean reuse = heightsValid && i < previous.size() && i < priorHeights.length && i < priorLabels.length
                    && (current instanceof Bubble || current instanceof Notice || current instanceof Failure)
                    && current.equals(previous.get(i)) && priorLabels[i] == blockLabelled[i];
            int bh = reuse ? priorHeights[i] : measureBlockHeight(f, m, lane, current, labelH, frameLaid);
            blockHeights[i] = bh;
            blockOffsets[i] = off;
            off += bh + blockGaps[i];
            sum += bh + (i + 1 < n ? blockGaps[i] : 0);
        }
        heightsValid = true;
        lastTotalHeight = sum;

        boolean prepended = keepViewOnPrepend(m.topKey());

        boolean greeting = m.welcome() != null && n == 0;
        float welcomeShown = welcome.update(f, greeting);
        // 招呼页还在退场时新内容等着,两者不叠在一起
        if (welcomeShown > 0f && !greeting) holdUntil = now;

        renderBlocks(f, m, lane, y, h, dt, reflow && !prepended, opening, frameLaid);
        seen.drawLeaving(f);
        if (welcomeShown > 0f && m.welcome() != null) welcome.draw(f, m.welcome(), lane, y, h, on::say);
        renderJump(f, lane, y, h, m.unseen());
    }

    // ---- 排成一列 ----

    private void ensureArrays(int n) {
        if (blockHeights.length >= n) return;
        int cap = Math.max(n, Math.max(64, blockHeights.length * 2));
        blockLabelled = new boolean[cap];
        blockRunEnd = new boolean[cap];
        blockHeights = new int[cap];
        blockOffsets = new int[cap];
        blockGaps = new int[cap];
    }

    private void syncHeightCacheSignature(IDrawSurface s, Lane lane, String settings) {
        int bubbleInnerW = lane.bubbleInnerW();
        int bubbleMaxW = lane.bubbleMaxW();
        int cardW = lane.cardW();
        int processW = lane.processW();
        int lineH = s.lineHeight();
        float hairline = s.hairline();
        int probeW = s.textWidth("Mg");
        int cjkProbeW = s.textWidth("中文。");
        int boldProbeW = s.textWidth("§lM");
        boolean metricsChanged = lineH != cachedLineH || Float.compare(hairline, cachedHairline) != 0
                || probeW != cachedProbeW || boldProbeW != cachedBoldProbeW || cjkProbeW != cachedCjkProbeW;
        // 排版缓存的键包含宽度但不含字体度量。换字体后测高和绘制都要重新断行。
        if (metricsChanged) text.clear();
        if (bubbleInnerW != cachedBubbleInnerW || bubbleMaxW != cachedBubbleMaxW
                || cardW != cachedCardW || processW != cachedProcessW
                || !Objects.equals(settings, cachedSettings) || metricsChanged) {
            clearHeightCaches();
            cachedBubbleInnerW = bubbleInnerW;
            cachedBubbleMaxW = bubbleMaxW;
            cachedCardW = cardW;
            cachedProcessW = processW;
            cachedSettings = settings;
            cachedLineH = lineH;
            cachedHairline = hairline;
            cachedProbeW = probeW;
            cachedBoldProbeW = boldProbeW;
            cachedCjkProbeW = cjkProbeW;
        }
    }

    private static Speaker speakerOf(Block block) {
        if (block instanceof Bubble b) return b.speaker();
        if (block instanceof Checklist c) return c.speaker();
        if (block instanceof Process p) return p.speaker();
        if (block instanceof Card c) return c.speaker();
        return null;
    }

    private static int gapBetween(Block a, Block b) {
        Speaker sa = speakerOf(a), sb = speakerOf(b);
        return sa != null && sb != null && sa.key().equals(sb.key()) ? RUN_GAP : BLOCK_GAP;
    }

    private int measureBlockHeight(Frame f, Model m, Lane lane, Block block, int labelH,
                                   Map<Doc, RichLayout.Laid> frameLaid) {
        IDrawSurface s = f.surface();
        if (block instanceof Bubble b) {
            int innerW = lane.bubbleInnerW();
            long packed = bubbleTextSize(s, b.body(), innerW, frameLaid);
            return labelH + BubbleBlock.bodyH(s, b, (int) (packed >>> 32), (int) packed, innerW);
        }
        if (block instanceof Checklist c) {
            return labelH + checklistBodyH(s, c, lane);
        }
        if (block instanceof Process p) {
            return labelH + processBodyH(f, p, lane);
        }
        if (block instanceof Notice n) {
            Integer cached = noticeHeights.get(n.text());
            if (cached != null) return cached;
            int h = NoteBlock.measureH(text, s, n, lane);
            noticeHeights.put(n.text(), h);
            return h;
        }
        if (block instanceof Failure e) {
            Integer cached = failureHeights.get(e.text());
            if (cached != null) return cached;
            int h = NoteBlock.measureH(text, s, e, lane, m.settings());
            failureHeights.put(e.text(), h);
            return h;
        }
        Card c = (Card) block;
        return labelH + cards.height(f, c.card(), lane.cardW());
    }

    private long bubbleTextSize(IDrawSurface s, Doc body, int innerW, Map<Doc, RichLayout.Laid> frameLaid) {
        Long cached = bubbleTextSizes.get(body);
        if (cached != null) return cached;
        RichLayout.Laid laid = text.measureLay(s, body, innerW);
        frameLaid.put(body, laid);
        long packed = ((long) laid.rows().size() << 32) | (laid.width() & 0xFFFFFFFFL);
        bubbleTextSizes.put(body, packed);
        return packed;
    }

    private int checklistBodyH(IDrawSurface s, Checklist c, Lane lane) {
        ChecklistHeight cached = checklistHeights.get(c.key());
        if (cached != null && matchesChecklist(cached.items(), c.items())) return cached.bodyH();
        int bodyH = ChecklistBlock.measureBodyH(text, s, c, lane);
        List<CheckItemSnap> snap = new ArrayList<>(c.items().size());
        for (CheckItem it : c.items()) snap.add(new CheckItemSnap(it.text(), ChecklistBlock.struck(it)));
        checklistHeights.put(c.key(), new ChecklistHeight(snap, bodyH));
        return bodyH;
    }

    private static boolean matchesChecklist(List<CheckItemSnap> snap, List<CheckItem> items) {
        if (snap.size() != items.size()) return false;
        for (int i = 0; i < snap.size(); i++) {
            CheckItemSnap a = snap.get(i);
            CheckItem b = items.get(i);
            if (!a.text().equals(b.text()) || a.struck() != ChecklistBlock.struck(b)) return false;
        }
        return true;
    }

    private int processBodyH(Frame f, Process p, Lane lane) {
        long now = f.now();
        int headH;
        if (!p.steps().isEmpty()) {
            headH = ProcessBlock.HEAD_H;
        } else {
            Head h = p.head();
            ProcessHeadHeight cached = processHeadHeights.get(p.key());
            int targetH;
            if (cached != null && Objects.equals(cached.label(), h.label())
                    && Objects.equals(cached.clock(), h.clock()) && cached.live() == h.live()) {
                targetH = cached.headH();
            } else {
                targetH = ProcessBlock.measureHeadH(text, f.surface(), p, lane);
                processHeadHeights.put(p.key(), new ProcessHeadHeight(h.label(), h.clock(), h.live(), targetH));
            }
            headH = processes.resolveHeadH(f, p, targetH);
        }
        return processes.hasActiveFold(p, now) ? processes.measureBodyH(text, f, p, lane, headH) : headH;
    }

    private Placed placeOne(Frame f, Model m, Lane lane, int i, boolean opening,
                            Map<Doc, RichLayout.Laid> frameLaid) {
        IDrawSurface s = f.surface();
        Block block = lastBlocks.get(i);
        Placed p;
        if (block instanceof Bubble b) {
            p = BubbleBlock.place(text, s, b, lane, frameLaid);
        } else if (block instanceof Checklist c) {
            p = checklists.place(text, s, c, lane);
        } else if (block instanceof Process pr) {
            p = processes.place(text, f, pr, lane, opening);
        } else if (block instanceof Notice n) {
            p = NoteBlock.place(text, s, n, lane);
        } else if (block instanceof Failure e) {
            p = NoteBlock.place(text, s, e, lane, m.settings());
        } else {
            CardBox box = new CardBox();
            box.c = (Card) block;
            p = box;
        }
        p.labelled = blockLabelled[i];
        p.runEnd = blockRunEnd[i];
        p.height = blockHeights[i];
        return p;
    }

    /** 第 {@code index} 块的顶边离内容顶多远。 */
    int offsetOf(int index) {
        int n = lastBlocks.size();
        if (n == 0 || index <= 0) return topInset;
        if (index >= n) return Math.max(topInset, lastTotalHeight - BOT_PAD);
        return blockOffsets[index];
    }

    int totalHeight() {
        return lastTotalHeight;
    }

    /** 二分查找第一个底边严格大于 {@code threshold} 的块下标;不存在返回 -1。 */
    private int findFirstAfter(int threshold, int n) {
        int lo = 0, hi = n - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (blockOffsets[mid] + blockHeights[mid] > threshold) {
                ans = mid;
                hi = mid - 1;
            } else {
                lo = mid + 1;
            }
        }
        return ans;
    }

    /**
     * 更早的一页接到了记录最前面:内容从上面长高了,视图按长出的高度往下挪,主人正读的那条留在原处。
     * 停在最底的(新话从下面来)不挪,那边本来就跟着底走。
     */
    private boolean keepViewOnPrepend(String key) {
        int content = totalHeight();
        boolean shifted = false;
        if (!pinBottom && topKey != null && key != null && !key.equals(topKey) && content > topContent) {
            int grew = content - topContent;
            scrollTarget += grew;
            scrollPos += grew;
            shifted = true;
        }
        topKey = key;
        topContent = content;
        return shifted;
    }

    /**
     * 对话区的宽度变了(侧栏收放、资料面板开合,一帧一帧地变):字重新折行,内容的高度跟着变。视图不跟着滑过去——
     * 停在最底的还贴着底;翻上去看的,顶上正看着的那一块留在原处。
     */
    private void keepViewOnReflow(int max) {
        int shift;
        if (pinBottom) {
            shift = max - lastMaxScroll;
        } else if (anchorIndex >= 0 && lastBlocks.size() == anchorCount) {
            shift = offsetOf(anchorIndex) - anchorOffset;
        } else {
            return;
        }
        scrollPos += shift;
        scrollTarget += shift;
    }

    private void renderBlocks(Frame f, Model m, Lane lane, int y, int h, float dt, boolean reflow, boolean opening,
                              Map<Doc, RichLayout.Laid> frameLaid) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int x = lane.x(), w = lane.w();
        drawn.clear();
        drawnIndex.clear();
        pictureSlots.clear();
        int max = Math.max(0, totalHeight() - h);
        if (reflow) keepViewOnReflow(max);
        lastMaxScroll = max;
        if (pinBottom) scrollTarget = lastMaxScroll;
        scrollTarget = clamp(scrollTarget, 0, lastMaxScroll);
        if (snapNext) {
            scrollPos = scrollTarget;
            snapNext = false;
        }
        scrollPos = Anim.approach(scrollPos, scrollTarget, SCROLL_RATE, dt);

        int roundedScroll = Math.round(scrollPos);
        int n = lastBlocks.size();
        anchorIndex = findFirstAfter(topInset + roundedScroll, n);
        anchorOffset = anchorIndex >= 0 ? blockOffsets[anchorIndex] : 0;
        anchorCount = n;

        int firstVis = findFirstAfter(roundedScroll, n);
        int visBottom = roundedScroll + h;
        f.pushClip(x, y, w, h);   // 露在对话区外面的那一截不接指针
        if (firstVis >= 0) {
            for (int i = firstVis; i < n && blockOffsets[i] < visBottom; i++) {
                int cy = y + blockOffsets[i] - roundedScroll;
                Placed b = placeOne(f, m, lane, i, opening, frameLaid);
                if (drawBlock(f, m, lane, b, i, cy) && b instanceof BubbleBlock.Box bubble) {
                    drawn.add(bubble);
                    drawnIndex.add(i);
                    pictureSlots.addAll(bubble.pictureSlots);
                    long since = now - flashAt;
                    if (i == flashIndex && since < FLASH_MS) {
                        // 刚跳到的那句:盖一层强调色,先亮后退
                        int a = Math.round(0x60 * (1f - since / (float) FLASH_MS));
                        s.fillRect(bubble.x, bubble.y, bubble.w, bubble.h, (pal.accent() & 0xFFFFFF) | (a << 24));
                    }
                }
            }
        }
        // 刚离场的过程行在原地淡出;这一帧的气泡盖住它的那一截不画
        processes.drawGone(f, lane, (top, height) -> {
            int to = x;
            for (BubbleBlock.Box bubble : drawn) {
                if (bubble.y < top + height && bubble.y + bubble.h > top) to = Math.max(to, bubble.x + bubble.w);
            }
            return to;
        });
        f.popClip();

        boolean overBody = f.mouseX() >= x && f.mouseX() < barX() + Lane.SB_W && f.mouseY() >= y && f.mouseY() < y + h;
        boolean wantBar = lastMaxScroll > 0
                && (overBody || barDragging || now - lastScrollMs < 800 || Math.abs(scrollPos - scrollTarget) > 0.5f);
        barT.to(wantBar ? 1f : 0f, f.ms(Ease.T2), now);
        float barShown = barT.at(now);
        if (barShown > 0.05f && lastMaxScroll > 0) {
            // 只有滑块,没有槽,贴正文区右缘;半透明的灰,随出没淡入淡出
            int a = Math.round(0x80 * barShown);
            s.fillRect(barX(), thumbY(), Lane.SB_W, thumbH(), (a << 24) | (pal.text2() & 0xFFFFFF));
        }
    }

    /**
     * 画一块;新来的飞入:从下面升上来、同时淡入,整块一起动——框、脸、字用同一个不透明度。
     * 还没轮到它出场(招呼页还在退)时不画,返回 false。
     */
    private boolean drawBlock(Frame f, Model m, Lane lane, Placed b, int index, int y) {
        IDrawSurface s = f.surface();
        int entry = b.entry();
        // 卡不是记录里的一条:按它到的时刻飞入
        long bornAt = b instanceof CardBox c ? c.c.bornAt() : entry >= 0 && entry < born.size() ? born.get(entry)
                : b instanceof ProcessBlock.Box p ? processes.bornAt(p.p.key()) : 0L;
        float e = 1f;
        if (bornAt > 0) {
            long age = now - Math.max(bornAt, holdUntil);
            if (age <= 0) return false;
            int enter = f.ms(Ease.T3);
            if (age < enter) e = Ease.sheet(age / (float) enter);
        }
        if (e < 1f) {
            // 缩放以这一行的中心为原点
            float cx = lane.x() + (lane.w() - Lane.SB_W) / 2f, cy = y + b.height / 2f, k = ENTER_SCALE + (1f - ENTER_SCALE) * e;
            s.pushPose();
            s.translate(0, ENTER_DY * (1f - e));
            s.translate(cx, cy);
            s.scale(k);
            s.translate(-cx, -cy);
            s.pushAlpha(Math.max(0.05f, e));
        }
        if (b instanceof BubbleBlock.Box bubble) {
            BubbleBlock.draw(f, bubble, lane, y, m.cleared());
            seen.draw(f, bubble);
        } else if (b instanceof ChecklistBlock.Box c) {
            checklists.draw(f, c, lane, y);
        } else if (b instanceof ProcessBlock.Box p) {
            processes.draw(f, p, lane, y);
        } else if (b instanceof CardBox c) {
            lane.head(f, c, y);
            cards.draw(f, c.c.card(), lane.left(), y + c.labelH(), lane.cardW());
        } else if (b.block() instanceof Notice) {
            NoteBlock.notice(f, (NoteBlock.Box) b, lane, y);
        } else {
            NoteBlock.failure(f, (NoteBlock.Box) b, lane, y, m.settings(), String.valueOf(index), on::openSettings);
        }
        if (e < 1f) {
            s.popAlpha();
            s.popPose();
        }
        return true;
    }

    private int barX() {
        return (barRight > 0 ? barRight : gx + gw) - Lane.SB_W;
    }

    private int thumbH() {
        if (gh <= 0) return 0;
        long total = (long) gh + Math.max(0, lastMaxScroll);
        if (total <= 0) return gh;
        return Math.min(gh, Math.max(12, (int) ((long) gh * gh / total)));
    }

    private int thumbY() {
        int th = thumbH();
        double ratio = lastMaxScroll <= 0 ? 0.0 : Math.max(0.0, Math.min(1.0, scrollPos / lastMaxScroll));
        return gy + (int) Math.round((gh - th) * ratio);
    }

    /**
     * "回到最新"钮:翻上去超过半屏、或底下有没看过的话就浮出。圆钮,面和发丝线与名字胶囊同一套(实色面、s2 发丝线,不带阴影),
     * 里面一枚向下的箭头,在对话流底边正中、贴着输入框上面;出现与退场是淡入淡出加往上浮一小段。
     */
    private void renderJump(Frame f, Lane lane, int y, int h, boolean unseen) {
        boolean want = lastMaxScroll - scrollTarget > h / 2 || unseen;
        jumpT.to(want ? 1f : 0f, f.ms(Ease.T3), now);
        float shown = jumpT.at(now);
        if (shown <= 0.1f) return;   // 淡到这么淡四边形已被着色器丢掉,别留着画
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int jx = lane.mid() - JUMP / 2;
        int jy = y + h - JUMP - JUMP_INSET + Math.round(ENTER_DY * (1f - shown));
        s.pushAlpha(shown);
        s.roundRect(jx, jy, JUMP, JUMP, JUMP / 2f, pal.solid(), pal.s2(), f.hairline());
        s.drawIcon("right", jx + (JUMP - 10) / 2, jy + (JUMP - 10) / 2, 10, pal.text3(), 90f);
        s.popAlpha();
        if (shown > 0.5f) f.hit(jx, jy, JUMP, JUMP, this::pinToBottom);
    }

    // ---- 输入 ----

    /** 滚轮转了 {@code turns} 格(往上为正)。 */
    public void scroll(double turns) {
        lastScrollMs = now;
        scrollTarget = clamp((int) (scrollTarget - turns * Lane.LINE_H * 3), 0, lastMaxScroll);
        pinBottom = scrollTarget >= lastMaxScroll;
        if (turns > 0 && scrollTarget == 0) on.reachedTop();
    }

    /**
     * 点击:卡里的输入框、滚动条、这一帧登记的可点处(卡上的按钮、过程的开合、错误卡的"设置"、建议、"回到最新")、
     * 链接、引用条。落在其中一样上返回 true。
     */
    public boolean click(Frame f, double mx, double my) {
        if (cards.clickField(mx, my)) return true;
        // 滚动条那一列:按在滑块上开始拖;按在空处滑块先跳到指针下再开始拖
        if (lastMaxScroll > 0 && mx >= barX() - 2 && mx < barX() + Lane.SB_W + 2 && my >= gy && my < gy + gh) {
            int th = thumbH();
            int ty = thumbY();
            if (my < ty || my >= ty + th) {
                scrollTo((float) (my - gy - th / 2.0) / Math.max(1, gh - th) * lastMaxScroll);
                ty = thumbY();
            }
            barGrab = (int) my - ty;
            barDragging = true;
            lastScrollMs = now;
            return true;
        }
        if (f.click(mx, my)) return true;
        if (gw == 0 || mx < gx || mx >= gx + gw || my < gy || my >= gy + gh) return false;
        for (int i = 0; i < drawn.size(); i++) {
            BubbleBlock.Box b = drawn.get(i);
            if (mx < b.x || mx >= b.x + b.w) continue;
            // 正文里的链接
            if (mx >= b.x + Lane.PAD_H && my >= b.textTop()) {
                String url = b.text.linkAt((int) ((my - b.textTop()) / Lane.LINE_H), (int) (mx - b.x - Lane.PAD_H));
                if (url != null) {
                    on.openLink(url);
                    return true;
                }
            }
            // 气泡顶上的引用条:跳回被引的那句
            Quote q = b.b.quote();
            if (q != null && my >= b.y && my < b.y + BubbleBlock.PAD_TOP + BubbleBlock.QUOTE_H) {
                jumpToQuoted(drawnIndex.get(i), q);
                return true;
            }
        }
        return false;
    }

    /** 直接跳到某个滚动位置(拖滑块、点槽):不走趋近,手在哪滑块就在哪。 */
    private void scrollTo(float target) {
        scrollTarget = clamp(Math.round(target), 0, lastMaxScroll);
        scrollPos = scrollTarget;
        pinBottom = scrollTarget >= lastMaxScroll;
        lastScrollMs = now;
    }

    /** 拖滑块:按下时按住的那一点相对滑块的位置不变。 */
    public boolean dragged(double mx, double my) {
        if (!barDragging) return false;
        float span = Math.max(1, gh - thumbH());
        scrollTo((float) (my - barGrab - gy) / span * lastMaxScroll);
        return true;
    }

    public boolean released() {
        if (!barDragging) return false;
        barDragging = false;
        return true;
    }

    /** 指针下那句话;不在哪句话上(或那句没有原文)是 null。只认对话流可见区里的。 */
    public Bubble bubbleAt(double mx, double my) {
        if (mx < gx || mx >= gx + gw || my < gy || my >= gy + gh) return null;
        for (BubbleBlock.Box b : drawn) {
            if (b.b.raw() != null && mx >= b.x && mx < b.x + b.w && my >= b.y && my < b.y + b.h) return b.b;
        }
        return null;
    }

    /** 这一帧画出来的缩略图格子;完全在可见区外的气泡没有。 */
    public List<PictureSlot> pictureSlots() {
        return List.copyOf(pictureSlots);
    }

    /** 指针下那张缩略图;不在哪张上是 null。只认对话流可见区里的。 */
    public PictureSlot pictureAt(double mx, double my) {
        if (mx < gx || mx >= gx + gw || my < gy || my >= gy + gh) return null;
        for (PictureSlot p : pictureSlots) {
            if (mx >= p.x() && mx < p.x() + p.size() && my >= p.y() && my < p.y() + p.size()) return p;
        }
        return null;
    }

    /**
     * 从第 {@code from} 块往回找被引的那句(说话的人对得上、原文以引的那截开头),找到就把它滚到对话流上三分之一处、
     * 闪一下。引的那截是压成一行、截短过的,所以比的是开头。找不到就不动。
     */
    private void jumpToQuoted(int from, Quote q) {
        String head = q.snippet().endsWith("…") ? q.snippet().substring(0, q.snippet().length() - 1) : q.snippet();
        for (int j = Math.min(from, lastBlocks.size()) - 1; j >= 0; j--) {
            if (!(lastBlocks.get(j) instanceof Bubble b) || b.raw() == null) continue;
            String flat = b.raw().replace('\r', ' ').replace('\n', ' ').strip();
            if (!q.who().equals(b.saidBy()) || !flat.startsWith(head)) continue;
            scrollToOffset(offsetOf(j));
            flashIndex = j;
            flashAt = now;
            return;
        }
    }

    TextCache textCache() {
        return text;
    }

    int scrollTarget() {
        return scrollTarget;
    }

    float scrollPos() {
        return scrollPos;
    }

    int lastMaxScroll() {
        return lastMaxScroll;
    }

    int anchorIndex() {
        return anchorIndex;
    }

    int anchorOffset() {
        return anchorOffset;
    }

    int flashIndex() {
        return flashIndex;
    }

    int blockHeightAt(int index) {
        return blockHeights[index];
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
