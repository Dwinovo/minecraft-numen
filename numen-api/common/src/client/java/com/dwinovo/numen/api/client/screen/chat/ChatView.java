package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.agent.conversation.Quote;
import com.dwinovo.numen.api.agent.conversation.Transcript.Entry;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.PictureRef;
import com.dwinovo.numen.api.agent.llm.QueryMarkup;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.agent.tool.Asking;
import com.dwinovo.numen.api.agent.tool.NumenTool;
import com.dwinovo.numen.api.agent.tool.TodoTool;
import com.dwinovo.numen.api.agent.tool.ToolLine;
import com.dwinovo.numen.api.agent.tool.ToolRegistry;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.client.agent.ActivityWords;
import com.dwinovo.numen.api.client.agent.CauseWords;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.agent.ConversationStatus;
import com.dwinovo.numen.api.client.agent.ConversationStatuses;
import com.dwinovo.numen.api.client.agent.Conversations;
import com.dwinovo.numen.api.client.agent.KnownSkins;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.agent.ToolWords;
import com.dwinovo.numen.api.client.chat.ChatDisplayModes;
import com.dwinovo.numen.api.client.consent.ConsentCards;
import com.dwinovo.numen.api.client.data.ClientNumenState;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.picture.PictureTextures;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.screen.settings.HostThemeColors;
import com.dwinovo.numen.api.client.seat.ClientSeats;
import com.dwinovo.numen.api.client.skin.CompanionFace;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.markdown.Markdown;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.McTextInput;
import com.dwinovo.numen.api.client.ui.mc.Scissors;
import com.dwinovo.numen.api.client.ui.part.transcript.Transcript;
import com.dwinovo.numen.api.client.ui.richtext.Doc;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.contact.ChatBlock;
import com.dwinovo.numen.api.mind.LoopHost;
import com.dwinovo.numen.api.mind.TurnOrigin;
import com.dwinovo.numen.api.seat.SeatClient;
import com.dwinovo.numen.api.task.BodyHold;
import com.dwinovo.numen.api.task.ReflexAccount;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 聊天页中间那一块对话。怎么画、怎么滚、哪里能点是零件 {@link Transcript} 的事;本类只做翻译:把这个会话的记录读成一块块要画的东西
 * (哪句话是谁说的、哪些调用成了败了还在跑、连着的思考与调用并成哪一段过程、同一份计划原地更新、许可卡排在时间线的哪里、
 * 在飞的回复露出了多少、排着还没送到的话、她的身体自己做的事),把零件报出来的事接回去。
 *
 * <p><b>来源恒定:物理对话史。</b>面板是消息记录的视图,画的必须是真的发生过的那些消息——压缩重写的是模型的上下文,
 * 不该连主人看得见的历史一起吃掉;请求里临时挂载、从未入过记录的东西也不会画出来。显示模式
 * ({@link com.dwinovo.numen.api.client.chat.ChatDisplayMode})只改每条怎么读,不换来源。
 */
public final class ChatView implements CenterView {

    /** 主人在连发合并里的那个标识。 */
    private static final String OWNER = "owner";
    /** 同伴与人(她的另一位主人)的说话人标识各带一个前缀,从标识上就分得出点中的是同伴的话还是人的话。 */
    private static final String COMPANION = "c:";
    /** 打字机:每秒露出多少字,最多落后多少字就直接跟上。 */
    private static final float REVEAL_CPS = 80f;
    private static final int REVEAL_MAX_LAG = 120;
    /** 招呼页上的建议:点一条 = 主人把这句话发出去。 */
    private static final String[] SUGGESTIONS = {
            "numen.chat.welcome.follow", "numen.chat.welcome.can_do", "numen.chat.welcome.wood"};

    private final Font font;
    private final Supplier<Conversation> conv;
    /** 这一块的交互上下文:对话流登记的可点处与各处的过渡。 */
    private final Frame frame = new Frame(ClientPrefs::motion);
    private final Transcript part;
    /** 她此刻挂着的提问(卡上的键号走它);没有 = null。 */
    private Asking asking;
    private long lastFrameMs;

    /** 对话流的可见区(这一帧画的),缩略图裁在这里。 */
    private int viewX, viewY, viewW, viewH;
    /** 点开放大的那张图;null = 没在放大。 */
    private String enlarged;
    /** 向座位要来、还没进大脑缓存的图字节;访问序 LRU。 */
    private final Map<String, Picture> pictureBytes = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Picture> e) {
            return size() > 256;
        }
    };
    /** 正问座位要的、座位说没有的图:每张只问一次。 */
    private final Set<String> pictureAsking = new HashSet<>();
    private final Set<String> pictureGone = new HashSet<>();

    /** 打字机:她在飞的回复露出多少、这一帧显示成什么(正文,与要不要接一个闪烁的光标)。 */
    private final Map<UUID, Live> live = new LinkedHashMap<>();

    private static final class Live {
        float revealed;
        /** 已经露出来的正文;光标不在里面(它是排在正文后面的一小段字,不参与 Markdown 解析)。 */
        String shown = "";
        boolean caret;
    }

    /** 气泡正文的 Markdown 解析缓存:同一段字只解析一次。访问序 LRU。 */
    private final Map<String, Doc> parsed = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Doc> e) {
            return size() > 512;
        }
    };
    /** 一次调用向工具表问来的:读作哪一句、是不是要等主人作答。 */
    private record CallRead(String line, boolean waitsForOwner) {}

    /** 同一次调用只问一次工具表。访问序 LRU。 */
    private final Map<String, CallRead> callReads = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CallRead> e) {
            return size() > 1024;
        }
    };

    /** 一段文字里写着的本能的账,同一段字只读一次。访问序 LRU。 */
    private final Map<String, List<ReflexAccount.Told>> accounts = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<ReflexAccount.Told>> e) {
            return size() > 512;
        }
    };

    /** 记录里"进来的话"那一块上,聊天名字那个链接的写法:这个前缀加那段聊天在她看来的身份。 */
    private static final String ROOM_LINK = "numen-chat:";

    /**
     * @param openRoom 点了一块"进来的话"上的聊天名字:去那段聊天(给的是它在她看来的身份)
     */
    public ChatView(Font font, Supplier<Conversation> conv, Consumer<String> say, Runnable openSettings, Consumer<String> openRoom) {
        this.font = font;
        this.conv = conv;
        this.part = new Transcript(new Transcript.Listener() {
            @Override
            public void say(String suggestion) {
                say.accept(suggestion);
            }

            @Override
            public void openSettings() {
                openSettings.run();
            }

            /** 点链接走原版聊天那一套:看"聊天链接"选项、按需先弹确认框,确认完回到这个面板。 */
            @Override
            public void openLink(String url) {
                if (url.startsWith(ROOM_LINK)) {
                    openRoom.accept(url.substring(ROOM_LINK.length()));
                    return;
                }
                // 链接先过原版对不可信网址的那道校验(只认 http/https),过不了的和原版一样记一条错误、不打开
                java.net.URI uri;
                try {
                    uri = net.minecraft.util.Util.parseAndValidateUntrustedUri(url);
                } catch (java.net.URISyntaxException e) {
                    com.dwinovo.numen.api.Constants.LOG.error("Can't open url for {}", url, e);
                    return;
                }
                ChatView.openLink(uri);
            }

            @Override
            public void reachedTop() {
                ClientCompanions.loadOlder(conv.get().id());
            }
        }, ChatCards.EVENTS, () -> asking == null ? null : ChatCards.question(asking), HostThemeColors::current);
        Minecraft mc = Minecraft.getInstance();
        part.cards().inputRoot().setClipboard(() -> mc.keyboardHandler.getClipboard(), s -> mc.keyboardHandler.setClipboard(s));
        part.cards().inputRoot().setInputFactory(McTextInput.factory());
    }

    /** 面板对着的那一只。 */
    private UUID solo() {
        return Conversations.instance().soloOf(conv.get());
    }

    /** 换了会话(或面板不再对着任何会话):上一个会话的一切都忘掉。 */
    public void reset() {
        part.reset();
        frame.forget();
        live.clear();
        lastFrameMs = 0;
        asking = null;
        enlarged = null;
        pictureBytes.clear();
        pictureAsking.clear();
        pictureGone.clear();
    }

    // ---- 宿主转发面 ----

    /** 滑块贴正文区的哪条右缘。 */
    public void scrollbarRight(int x) {
        part.scrollbarRight(x);
    }

    /** 贴回最底(主人刚发了一句)。 */
    public void pinToBottom() {
        part.pinToBottom();
    }

    /** 卡片输入框在接字:宿主把键盘交给 {@link #cardKey}、{@link #cardChar}。 */
    public boolean cardTyping() {
        return part.cards().typing();
    }

    /** 卡片输入框开始接字、不再接字时告诉宿主:它的输入行跟着让出、拿回键盘。 */
    public void onCardTyping(java.util.function.Consumer<Boolean> watch) {
        part.cards().onTyping(watch);
    }

    /** 宿主的输入行被点了:卡片输入框收起来。 */
    public void cardBlur() {
        part.cards().blur();
    }

    public boolean cardKey(int keyCode, int modifiers, boolean composerEmpty) {
        return part.cards().keyPressed(keyCode, modifiers, composerEmpty);
    }

    public boolean cardChar(char ch) {
        return part.cards().charTyped(ch);
    }

    public boolean mouseClicked(double mx, double my) {
        if (enlarged != null) {
            enlarged = null;
            return true;
        }
        Transcript.PictureSlot slot = part.pictureAt(mx, my);
        if (slot != null) {
            enlarged = slot.id();
            return true;
        }
        return part.click(frame, mx, my);
    }

    /** 放大看的那张图收起;没在放大返回 false(Esc 用)。 */
    public boolean closeOverlay() {
        if (enlarged == null) return false;
        enlarged = null;
        return true;
    }

    public boolean mouseDragged(double mx, double my) {
        return part.dragged(mx, my);
    }

    public boolean mouseReleased() {
        return part.released();
    }

    public boolean mouseScrolled(double sy) {
        part.scroll(sy);
        return true;
    }

    /** 右键点中的那句:哪只同伴说的(人说的——本机的玩家、她的另一位主人——是 null)、说的人的名字、原文(引用条不算在内)。 */
    public record Picked(UUID who, String name, String text) {}

    /** 指针下那个气泡;不在气泡上是 null。 */
    public Picked bubbleAt(double mx, double my) {
        Transcript.Bubble b = part.bubbleAt(mx, my);
        if (b == null) return null;
        String key = b.speaker().key();
        return new Picked(key.startsWith(COMPANION) ? UUID.fromString(key.substring(COMPANION.length())) : null, b.saidBy(), b.raw());
    }

    /** 主人在这个会话里上一句说的话(引的那句不算);没说过是 null。 */
    public String lastOwnText() {
        List<Entry> source = transcript();
        for (int i = source.size() - 1; i >= 0; i--) {
            if (source.get(i).msg() instanceof ConvoState.Msg.User u) {
                String c = u.content();
                if (Rows.isMark(c)) continue;
                String shown = Quote.parse(ownerText(c)).body();
                if (!shown.isBlank()) return shown;
            }
        }
        return null;
    }

    /**
     * @param topInset 对话顶上留的空:名字胶囊浮在对话上面,最早的话从它下面开始排
     */
    public void render(GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, int topInset) {
        long now = System.currentTimeMillis();
        float dt = lastFrameMs == 0 ? 0.016f : Math.min(0.1f, (now - lastFrameMs) / 1000f);
        lastFrameMs = now;
        Conversation c = conv.get();
        asking = Conversations.asking(c);
        frame.begin(new McDrawSurface(g, font), PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT),
                mouseX, mouseY, now);
        updateLive(dt, now);
        // 看过 = 视图停在底部时的最后一条;翻上去后来的话还没看过,"回到最新"钮据此浮出,左栏状态点也据此消
        var latest = ConversationPreview.last(c);
        if (part.pinned() && latest != null) Conversations.instance().markSeen(c, latest.ts());
        part.render(frame, model(c, now), x, y, w, h, topInset);
        viewX = x;
        viewY = y;
        viewW = w;
        viewH = h;
        drawPictures(g);
        drawEnlarged(g);
    }

    /** 气泡里预留的缩略图格子:按编号取图、贴纹理;还没取到、解不开的留着气泡里画的空框。 */
    private void drawPictures(GuiGraphicsExtractor g) {
        List<Transcript.PictureSlot> slots = part.pictureSlots();
        if (slots.isEmpty()) return;
        Scissors.enable(g, viewX, viewY, viewX + viewW, viewY + viewH);
        for (Transcript.PictureSlot slot : slots) {
            Picture picture = picture(slot.id());
            PictureTextures.Loaded texture = picture == null ? null : PictureTextures.thumbnail(slot.id(), picture);
            if (texture != null) {
                g.blit(RenderPipelines.GUI_TEXTURED, texture.texture(), slot.x(), slot.y(), 0f, 0f, slot.size(), slot.size(), slot.size(), slot.size());
            }
        }
        g.disableScissor();
    }

    /** 放大看:把对话流压暗,图按比例尽量大地摆在正中;点一下或 Esc 收起。 */
    private void drawEnlarged(GuiGraphicsExtractor g) {
        if (enlarged == null) return;
        g.fill(viewX, viewY, viewX + viewW, viewY + viewH, 0xA0000000);
        Picture picture = picture(enlarged);
        PictureTextures.Loaded texture = picture == null ? null : PictureTextures.full(enlarged, picture);
        if (texture == null) return;
        float scale = Math.min((viewW - 24f) / texture.width(), (viewH - 24f) / texture.height());
        int w = Math.max(1, Math.round(texture.width() * scale));
        int h = Math.max(1, Math.round(texture.height() * scale));
        g.blit(RenderPipelines.GUI_TEXTURED, texture.texture(), viewX + (viewW - w) / 2, viewY + (viewH - h) / 2, 0f, 0f, w, h,
                texture.width(), texture.height(), texture.width(), texture.height());
    }

    /** 一张图的字节:大脑手里有就用那份;没有就向座位要一次,要到的也交给大脑。还没到是 null。 */
    private Picture picture(String id) {
        UUID her = solo();
        LoopHost brain = ClientSeats.brain(her);
        if (brain != null) {
            Picture kept = brain.pictures().get(id);
            if (kept != null) return kept;
        }
        Picture cached = pictureBytes.get(id);
        if (cached != null || pictureAsking.contains(id) || pictureGone.contains(id)) return cached;
        SeatClient seat = ClientSeats.client();
        if (seat == null) return null;
        pictureAsking.add(id);
        seat.picture(her, id).whenComplete((picture, failed) -> Minecraft.getInstance().execute(() -> {
            pictureAsking.remove(id);
            if (picture == null) {
                pictureGone.add(id);
                return;
            }
            pictureBytes.put(id, picture);
            if (brain != null) brain.pictures().put(id, picture);
        }));
        return null;
    }

    // ---- 翻译 ----

    /** 一次翻译的手头:输出、她攒着的这一段过程与它的主人。 */
    private static final class Feed {
        final List<Transcript.Block> out = new ArrayList<>();
        /** 她连着的思考、工具调用和等模型的间隙,中间没开口说话:收口时合成一块过程。 */
        final List<ProcessLine.Step> process = new ArrayList<>();
        UUID processWho;
        /** 这段过程接在第几条记录后面(它按那一条到的时刻飞入,标识也按它认);最前面是 -1。 */
        int processAfter = -1;
        /** 那一条记录的时刻:这段过程从它算起(她从那时起就在等模型);没有时刻是 0。 */
        long processSince;
        /** 接在同一条记录后面的过程各是第几段(同一轮里被她的话、卡隔开的)。 */
        final Map<String, Integer> processSeq = new HashMap<>();
        /** 每只她最近那条清单消息在 {@code out} 里的位置与那份计划:同一份计划改了状态就换掉那一块。 */
        final Map<UUID, Integer> planAt = new HashMap<>();
        final Map<UUID, List<TodoTool.Item>> plan = new HashMap<>();
        final Map<UUID, Transcript.Speaker> speakers = new HashMap<>();
        /** 她在等主人的时段(挂着或答过的许可、要主人作答的调用):过程用了多久不算它们。 */
        final List<ProcessLine.Wait> waits = new ArrayList<>();
    }

    /**
     * @param after 这一步若是一段新过程的头一步,这段过程接在第几条记录后面
     * @param since 那一条记录的时刻
     */
    private static void addStep(Feed f, UUID who, int after, long since, ProcessLine.Step p) {
        if (f.process.isEmpty()) {
            f.processWho = who;
            f.processAfter = after;
            f.processSince = since;
        }
        f.process.add(p);
    }

    private Transcript.Model model(Conversation c, long now) {
        Feed f = new Feed();
        List<Transcript.Block> out = f.out;
        List<Entry> source = transcript();
        Set<String> done = new HashSet<>();
        Set<String> failed = new HashSet<>();
        Map<String, String> results = new HashMap<>();
        Map<String, Long> resultAt = new HashMap<>();
        for (Entry e : source) {
            if (e.msg() instanceof ConvoState.Msg.Tool t) {
                done.add(t.toolCallId());
                results.put(t.toolCallId(), t.content());
                resultAt.put(t.toolCallId(), e.ts());
                // 成败判据的单一真源(展示层不猜字符串)。
                if (com.dwinovo.numen.api.agent.llm.ToolOutcome.failed(t.content())) failed.add(t.toolCallId());
            }
        }
        // 没有结果、派发器也不再攥着的调用永远等不到结果了(被打断、死了、游戏关掉时还在跑):
        // 按失败画,不能一直转圈。"还在跑"只问派发器,不从历史长什么样去猜。
        for (Entry e : source) {
            if (e.msg() instanceof ConvoState.Msg.Assistant a) {
                for (LlmToolCall tc : a.turn().toolCalls()) {
                    if (!done.contains(tc.id()) && !outstanding(e.companion(), tc.id())) {
                        done.add(tc.id());
                        failed.add(tc.id());
                    }
                }
            }
        }
        int msgIndex = -1;
        // 前一条记录的时刻:一步思考从它算起,到她这一轮的时刻为止
        long lastTs = 0;
        // 她的征询按到的时刻排进时间线。只在和她的私聊里:征询问的是她的身体
        List<ConsentCards.Card> asks = ConsentCards.history(solo());
        for (ConsentCards.Card ask : asks) f.waits.add(new ProcessLine.Wait(ask.arrivedAt(), ask.settledAt()));
        int asked = 0;
        // 她的身体自己做完的事的账,按是哪一次独占认:已经随一条消息交给模型的,和还排着没交的
        Map<String, ReflexAccount.Told> told = new HashMap<>();
        for (Entry entry : source) {
            if (entry.msg() instanceof ConvoState.Msg.User u) {
                for (ReflexAccount.Told t : accountsIn(u.content())) told.put(heldKey(entry.companion(), t.since()), t);
            }
        }
        ClientCompanions.get(solo()).ifPresent(view -> {
            for (var preview : view.status().queuedPreview()) {
                if (EventTypes.REFLEX.equals(preview.type())) {
                    for (ReflexAccount.Told t : accountsIn(preview.text())) told.put(heldKey(solo(), t.since()), t);
                }
            }
        });
        Set<String> heldDrawn = new HashSet<>();
        for (Entry entry : source) {
            msgIndex++;
            ConvoState.Msg msg = entry.msg();
            if (msg instanceof ConvoState.Msg.User u && Rows.BODY_HELD_MARK.equals(u.content())) {
                // 她的身体自己做的一件事:它在对话流里的位置就是记录头一回知道它的这一行,在跑的在这里收成结果,同一次只画一行。
                // 它和她这一轮的活是并行的两条线,不动"前一条记录的时刻"
                flushProcess(f, now);
                long since = BodyHold.markedSince(Rows.attached(entry.rows().getFirst(), Rows.BODY_HELD));
                if (heldDrawn.add(heldKey(entry.companion(), since))) {
                    Transcript.Process line = heldLine(f, entry.companion(), since, told);
                    if (line != null) out.add(line);
                }
                continue;
            }
            long prevTs = lastTs;
            if (entry.ts() > 0) lastTs = entry.ts();
            while (asked < asks.size() && entry.ts() > 0 && asks.get(asked).arrivedAt() <= entry.ts()) {
                flushProcess(f, now);
                ConsentCards.Card ask = asks.get(asked++);
                card(f, new ChatCards.Perm(ask), ask.companion(), ask.arrivedAt());
            }
            switch (msg) {
                case ConvoState.Msg.User u -> {
                    flushProcess(f, now);
                    if (Rows.PERSONA_DIVIDER.equals(u.content())) {
                        out.add(new Transcript.Notice(I18n.get("numen.chat.persona_changed")));
                        continue;
                    }
                    if (Rows.COMPACT_DIVIDER.equals(u.content())) {
                        out.add(new Transcript.Notice(I18n.get("numen.chat.compacted")));
                        continue;
                    }
                    // 联系人的话随这一条进了她的记录(叫醒她的那几句):各画成一块"进来的话"
                    for (ChatBlock.Heard heard : ChatBlock.heard(u.content())) out.add(heardBubble(heard, msgIndex));
                    String shown = ownerText(u.content());   // 只取主人的话,不带注入的内容
                    List<String> pics = u.pictures().stream().map(PictureRef::id).toList();
                    if (shown.isEmpty() && pics.isEmpty()) continue;
                    if (QueryMarkup.scheduled(u.content())) {
                        // 主人定的定时到点说的,不是他此刻开的口
                        out.add(new Transcript.Notice(I18n.get(ModLanguageData.Keys.CHAT_SCHEDULED)));
                    }
                    Quote q = Quote.parse(shown);   // 引用回复:第一行画成气泡顶上的引用条
                    Transcript.Quote quote = q.quoted() ? new Transcript.Quote(q.who(), q.snippet()) : null;
                    Doc doc = shown.isEmpty() ? new Doc(List.of()) : rich(q.body());
                    out.add(ownBubble(doc, Transcript.Ink.ON_ACCENT, Transcript.Fill.OWN, msgIndex, q.body(), quote, pics));
                }
                case ConvoState.Msg.Assistant a -> {
                    UUID who = entry.companion();
                    // 换了一只:前一只攒着的过程先收口,两只的活不折进同一行
                    if (!who.equals(f.processWho)) flushProcess(f, now);
                    AssistantTurn turn = a.turn();
                    // 这一轮起头的过程接在上一条记录后面(她等模型时那一行已经摆在那里了,是同一块);
                    // 这一轮自己先出了东西(她的话、卡)之后才起头的,接在这一条后面
                    int outBefore = out.size();
                    // 思考在说话之前;它和前后的工具调用同属"她在干活",并进同一段过程
                    String reasoned = turn.reasoning();
                    if (reasoned != null && !reasoned.isBlank()) {
                        addStep(f, who, msgIndex - 1, prevTs, ProcessLine.Step.thought(reasoned, prevTs, entry.ts()));
                    }
                    String spoken = ChatDisplayModes.current().assistantText(turn.content());
                    if (!spoken.isBlank()) {
                        flushProcess(f, now);   // 开口说话把过程收口
                        out.add(herBubble(f, who, rich(spoken), msgIndex, spoken));
                    }
                    for (LlmToolCall tc : turn.toolCalls()) {
                        boolean fresh = out.size() > outBefore;
                        ProcessLine.Step step = ProcessLine.Step.call(tc, entry.ts(), resultAt.getOrDefault(tc.id(), 0L),
                                !done.contains(tc.id()), failed.contains(tc.id()), results.get(tc.id()));
                        addStep(f, who, fresh ? msgIndex : msgIndex - 1, fresh ? entry.ts() : prevTs, step);
                        if (read(tc).waitsForOwner()) f.waits.add(ProcessLine.Wait.during(step));
                        // 这次调用写下的计划是她的一条清单消息,画在这次调用之后
                        List<TodoTool.Item> plan = PlanChecklist.of(tc, results.get(tc.id()));
                        if (plan != null) checklist(f, who, msgIndex, plan, now);
                        // 主人答了她的提问:对话流里留一张收成一行的卡,说他答了什么
                        var answered = com.dwinovo.numen.api.agent.tool.Questions.answersIn(results.get(tc.id()));
                        if (!answered.isEmpty()) {
                            flushProcess(f, now);
                            String said = answered.stream().map(x -> x.answer()).collect(java.util.stream.Collectors.joining(", "));
                            card(f, new ChatCards.Done(tc.id(), said), who, 0L);
                        }
                    }
                }
                case ConvoState.Msg.Tool ignored -> { /* 结果只定调用成没成,自己不是一块 */ }
                case ConvoState.Msg.Halt h -> {
                    flushProcess(f, now);
                    // 有结构化原因就按当前语言说;老日志只有当时存下的那句
                    String why = h.code() == null ? h.reason()
                            : CauseWords.text(new com.dwinovo.numen.api.agent.loop.Cause(h.code(), h.args()));
                    out.add(new Transcript.Failure(I18n.get("numen.chat.halted", why)));
                }
            }
        }
        // 最后一段过程先不收口:她正在想的那段接在它后面,并成同一行。
        // 排着的话
        Map<String, List<String>> queued = new LinkedHashMap<>();
        boolean compacting = false;
        UUID her = solo();
        CompanionView lp = ClientCompanions.get(her).orElse(null);
        if (lp != null) {
            if (!her.equals(f.processWho)) flushProcess(f, now);
            // 在飞的思考流接在她这段过程末尾;回合落库后由落库的那段接管,永不双份。
            // 模型还一个字没回(话刚发出去、一次调用刚做完):她在等,这段过程照样活着,从上一条记录的时刻算起
            String liveReasoning = lp.liveReasoning();
            Live l = live.get(her);
            boolean speaking = l != null && (!l.shown.isEmpty() || l.caret);
            if (!liveReasoning.isBlank()) {
                addStep(f, her, source.size() - 1, lastTs, ProcessLine.Step.liveThought(liveReasoning, lastTs));
            } else if (!speaking && lp.status().phase() == com.dwinovo.numen.api.agent.loop.Phase.MODEL) {
                addStep(f, her, source.size() - 1, lastTs, ProcessLine.Step.awaiting(lastTs));
            }
            // 在飞的回复,一个字一个字露出来
            if (speaking) {
                flushProcess(f, now);
                // 光标是接在解析完的正文后面的一小段字:没写完的 Markdown 记号照字面显示,写完才变样式
                Doc typing = l.caret ? rich(l.shown).withTail("_") : rich(l.shown);
                out.add(herBubble(f, her, typing, -1, l.shown));
            }
            // 排着的话
            var status = lp.status();
            for (var preview : status.queuedPreview()) {
                if (EventTypes.REFLEX.equals(preview.type())) continue;   // 本能的账不是排着的话:它那一行已经在对话流里
                // 整理、清空排着时,条目的字是语言键(整理后面可跟主人附的关注点):键按主人的语言翻;主人的话取 <query> 里的原话
                boolean control = com.dwinovo.numen.api.agent.inbox.EventTypes.COMPACT.equals(preview.type())
                        || com.dwinovo.numen.api.agent.inbox.EventTypes.CLEAR.equals(preview.type());
                String shown = control ? controlShown(preview.text()) : ownerText(preview.text());
                List<String> pics = preview.pictures().stream().map(PictureRef::id).toList();
                if (shown.isEmpty() && pics.isEmpty()) continue;
                queued.merge(shown, pics, (a, b) -> {
                    List<String> all = new ArrayList<>(a);
                    all.addAll(b);
                    return all;
                });
            }
            compacting |= status.phase() == com.dwinovo.numen.api.agent.loop.Phase.COMPACT;
        }
        flushProcess(f, now);
        // 挂着的那条(和记录里最后一条之后才到的)排在她这段过程后面
        while (asked < asks.size()) {
            ConsentCards.Card ask = asks.get(asked++);
            card(f, new ChatCards.Perm(ask), ask.companion(), ask.arrivedAt());
        }
        // 她此刻挂着的提问:排在她这段过程后面
        if (asking != null) card(f, new ChatCards.Ask(asking), solo(), 0L);
        // 还在等一个合规的接入点的话:立刻看得见,排着的话不会像被吞了
        queued.forEach((waiting, pics) -> {
            String body = Quote.parse(waiting).body();
            Doc doc = waiting.isEmpty() ? new Doc(List.of()) : Doc.plain("⌛ " + body);
            out.add(ownBubble(doc, Transcript.Ink.FAINT, Transcript.Fill.QUEUED, -1,
                    body.isEmpty() ? null : body, null, pics));
        });
        if (compacting) out.add(new Transcript.Notice(I18n.get("numen.chat.compacting")));

        return new Transcript.Model(out, false, false, source.size(), source.isEmpty() ? null : source.get(0).id(),
                welcome(c), ConversationPreview.unseen(c, Conversations.instance().lastSeen(c)),
                I18n.get(ModLanguageData.Keys.SIDE_SETTINGS),
                new Transcript.ClearedPictures(pictureGone::contains, I18n.get(ModLanguageData.Keys.CHAT_PICTURE_CLEARED)));
    }

    // ---- 说话的人 ----

    /** 她:不标名字(对面是谁名字胶囊已经写了)。 */
    private Transcript.Speaker speaker(Feed f, UUID her) {
        return f.speakers.computeIfAbsent(her, k -> new Transcript.Speaker(COMPANION + her,
                null, CompanionFace.face(her, KnownSkins.of(her))));
    }

    private static final Transcript.Speaker ME = new Transcript.Speaker(OWNER, null, null);

    /**
     * 一块"进来的话":她这一轮不是主人起的头,是一段聊天里的这句话叫醒的。和主人的话同在进来的那一侧(右边),只描边:
     * 第一行是哪段聊天(点它过去)、谁说的,它前面还有别人的话就多一行说有几句,然后是那句话。
     */
    private static Transcript.Bubble heardBubble(ChatBlock.Heard heard, int entry) {
        List<Doc.Block> blocks = new ArrayList<>();
        boolean direct = heard.name().isBlank() || heard.name().equals(heard.author());
        List<Doc.Run> head = new ArrayList<>();
        head.add(new Doc.Run(direct ? heard.author() : heard.name(), Doc.BOLD, ROOM_LINK + heard.id()));
        if (!direct) head.add(Doc.Run.of("  " + heard.author()));
        blocks.add(Doc.Para.of(head));
        if (heard.earlier() > 0) {
            blocks.add(Doc.Para.of(List.of(new Doc.Run(I18n.get(ModLanguageData.Keys.CONTACTS_EARLIER, heard.earlier()), Doc.ITALIC, null))));
        }
        blocks.addAll(Doc.plain(heard.text()).blocks());
        return new Transcript.Bubble(true, new Transcript.Speaker("in:" + heard.id(), null, null), new Doc(blocks), Transcript.Ink.TEXT,
                Transcript.Fill.OUTLINE, entry, heard.text(), null, heard.author(), List.of());
    }

    /** 她正在跑的这一轮是谁、哪里的话叫醒的,接在过程行后面;是主人自己起的头(或不知道)是空串。 */
    private String turnSource() {
        TurnOrigin origin = ClientCompanions.get(solo()).map(view -> view.state().origin()).orElse(null);
        if (origin == null) return "";
        return switch (origin.kind()) {
            case OWNER -> "";
            case WORLD -> " · " + I18n.get(ModLanguageData.Keys.CONTACTS_SOURCE_WORLD);
            case MESSAGE -> " · " + (origin.author() == null || origin.author().isBlank() || origin.author().equals(origin.chat())
                    ? origin.chat() : I18n.get(ModLanguageData.Keys.CONTACTS_SOURCE_MESSAGE, origin.author(), origin.chat()));
        };
    }

    private static Transcript.Bubble ownBubble(Doc body, Transcript.Ink ink, Transcript.Fill fill, int entry, String raw,
                                              Transcript.Quote quote, List<String> pictures) {
        return new Transcript.Bubble(true, ME, body, ink, fill, entry, raw, quote, Minecraft.getInstance().getUser().getName(),
                List.of(), pictures);
    }

    private Transcript.Bubble herBubble(Feed f, UUID her, Doc body, int entry, String raw) {
        return new Transcript.Bubble(false, speaker(f, her), body, Transcript.Ink.TEXT, Transcript.Fill.HERS, entry, raw, null,
                NumenRoster.instance().name(her), List.of());
    }

    // ---- 卡、清单、过程 ----

    /** 她的一张卡接进她的连发。 */
    private void card(Feed f, ChatCards.Source src, UUID who, long bornAt) {
        f.out.add(new Transcript.Card(speaker(f, who), ChatCards.model(src), bornAt));
    }

    /**
     * 她写下一份计划:和她最近那条清单是同一份(内容一样、只是状态变了)就在那一条上原地更新,
     * 不往下挪;内容变了才是她新说的一条——先把攒着的过程收口,再接在后面。
     */
    private void checklist(Feed f, UUID who, int entry, List<TodoTool.Item> items, long now) {
        Integer at = f.planAt.get(who);
        if (at != null && PlanChecklist.sameItems(f.plan.get(who), items)) {
            f.out.set(at, checklist(f, who, ((Transcript.Checklist) f.out.get(at)).entry(), items));
            f.plan.put(who, items);
            return;
        }
        flushProcess(f, now);
        f.out.add(checklist(f, who, entry, items));
        f.planAt.put(who, f.out.size() - 1);
        f.plan.put(who, items);
    }

    private Transcript.Checklist checklist(Feed f, UUID who, int entry, List<TodoTool.Item> items) {
        List<Transcript.CheckItem> rows = new ArrayList<>(items.size());
        for (TodoTool.Item it : items) {
            rows.add(new Transcript.CheckItem(it.content(), switch (it.status()) {
                case PENDING -> Transcript.Check.PENDING;
                case IN_PROGRESS -> Transcript.Check.IN_PROGRESS;
                case COMPLETED -> Transcript.Check.DONE;
                case CANCELLED -> Transcript.Check.CANCELLED;
            }));
        }
        return new Transcript.Checklist(speaker(f, who), who + "#" + entry, I18n.get("numen.chat.plan", PlanChecklist.done(items),
                items.size()), rows, entry);
    }

    /** 她的身体自己做的一件事在对话里那一行的标识:在做的与做完的账按开始的那一刻认作同一行。 */
    private static String heldKey(UUID her, long since) {
        return "held#" + her + "#" + since;
    }

    /**
     * 从 {@code since} 那一刻起的那一次独占此刻该画成什么:有账了是收了的一行,还独占着是在跑的一行;
     * 都不是(账没能到)就不画,是 {@code null}。
     */
    private Transcript.Process heldLine(Feed f, UUID her, long since, Map<String, ReflexAccount.Told> told) {
        ReflexAccount.Told account = told.get(heldKey(her, since));
        if (account != null) return heldLine(f, her, account);
        BodyHold held = ClientNumenState.hold(her);
        return held != null && held.since() == since ? heldLine(f, her, held) : null;
    }

    /** 本能此刻独占着她的身体:一行在跑的,说它在做什么、做了多久(按游戏里的时间走)。 */
    private Transcript.Process heldLine(Feed f, UUID her, BodyHold held) {
        return new Transcript.Process(speaker(f, her), heldKey(her, held.since()),
                new Transcript.Head(ActivityWords.text(held.activity()), true, clock(ClientNumenState.heldMs(held)), false), List.of(), -1);
    }

    /** 本能放开身体时交的账:一行收了的,说结果与用了多久;她死在这一场里是失败色。 */
    private Transcript.Process heldLine(Feed f, UUID her, ReflexAccount.Told told) {
        return new Transcript.Process(speaker(f, her), heldKey(her, told.since()),
                new Transcript.Head(ActivityWords.text(told.shown()), false, clock(told.seconds() * 1000), told.died(), told.icon()),
                List.of(), -1);
    }

    /** 一段文字(交给模型的一条消息、排着的一个条目)里写着的本能的账。 */
    private List<ReflexAccount.Told> accountsIn(String text) {
        return accounts.computeIfAbsent(text, ReflexAccount::in);
    }

    /**
     * 收口她这一段过程(连着的思考、工具调用和等模型的间隙,中间没开口):合成一块。过程是旁白不是话,一轮干活在对话里只占安静的
     * 一行,点开才是每一步。等模型的那一步没有内容,不进步骤线——它只让这一行活着。
     */
    private void flushProcess(Feed f, long now) {
        if (f.process.isEmpty()) return;
        List<ProcessLine.Step> steps = f.process;
        List<Transcript.Step> rows = new ArrayList<>(steps.size());
        for (ProcessLine.Step s : steps) {
            if (s.awaiting()) continue;
            rows.add(s.isCall()
                    ? new Transcript.Step(s.call().id(), true, toolLine(s.call()), secsOf(s, now, f.waits), s.running(), s.failed(),
                            s.receipt() == null ? null : ChatDisplayModes.current().toolText(s.receipt()))
                    : new Transcript.Step(null, false, s.thought().stripTrailing(), secsOf(s, now, f.waits), s.running(), false, null));
        }
        // 标识按"她、接在第几条记录后面"认:从等模型到第一步落库是同一块,开合与过渡都不断
        String key = "proc#" + f.processWho + "#" + f.processAfter;
        int nth = f.processSeq.merge(key, 1, Integer::sum);
        f.out.add(new Transcript.Process(speaker(f, f.processWho), nth == 1 ? key : key + "#" + nth,
                head(f.processSince, steps, now, f.waits), rows, f.processAfter));
        f.process.clear();
        f.processWho = null;
        f.processAfter = -1;
        f.processSince = 0;
    }

    /**
     * 收起那一行写什么。在想或在等模型:"思考中"、已用的时间;在跑一次调用:这次调用读作的那一句、已用的时间;
     * 收了:"已思考"加整段用了多久——她做了哪几步点开看,这一行不替哪一步说话;最后一步失败是失败色。
     * 时间从这段过程开始({@code since}:她开始等模型的那一刻)算起,她等主人的时段不算;走着的写成 分:秒,定下来的写成一句时长。
     */
    private Transcript.Head head(long since, List<ProcessLine.Step> steps, long now, List<ProcessLine.Wait> waits) {
        ProcessLine.Step current = ProcessLine.current(steps);
        long total = ProcessLine.totalMillis(since, steps, now, waits);
        if (current == null) {
            String lab = since > 0 ? I18n.get(ModLanguageData.Keys.CHAT_PROCESS_THOUGHT_FOR, lasted(total))
                    : I18n.get(ModLanguageData.Keys.CHAT_PROCESS_THOUGHT);
            return new Transcript.Head(lab, false, "", ProcessLine.lastFailed(steps));
        }
        return new Transcript.Head((current.isCall() ? toolLine(current.call()) : I18n.get("numen.chat.reasoning_now")) + turnSource(),
                true, since > 0 ? clock(total) : "", false);
    }

    /** 分:秒。 */
    private static String clock(long ms) {
        long secs = Math.max(0L, ms / 1000L);
        return secs / 60 + ":" + (secs % 60 < 10 ? "0" : "") + secs % 60;
    }

    /** 一段时长读作一句:不到一分钟是几秒,过了是几分几秒;不到一秒的按一秒说("已思考 0 秒"不像话)。 */
    private static String lasted(long ms) {
        long secs = Math.max(1, ProcessLine.seconds(ms));
        return secs < 60 ? I18n.get(ModLanguageData.Keys.CHAT_PROCESS_SECS, secs)
                : I18n.get(ModLanguageData.Keys.CHAT_PROCESS_MINS, secs / 60, secs % 60);
    }

    /** 一步右边写的秒数;记录里没有时刻的不写。 */
    private static String secsOf(ProcessLine.Step s, long now, List<ProcessLine.Wait> waits) {
        return s.start() > 0 ? I18n.get(ModLanguageData.Keys.CHAT_PROCESS_SECS, ProcessLine.seconds(s.millis(now, waits))) : "";
    }

    /**
     * 一次调用的一行:工具的名字,后面跟这个工具说这次调用读作什么,和"她此刻在干什么"同一条读法({@link ToolLine});名字没有译文的
     * (接进来的外部工具、旧日志里的调用)写工具名。那一句是写给模型的,给人看的样子由当前的口径定
     * ({@link com.dwinovo.numen.api.client.chat.ChatDisplayMode#toolText})——每次现算,联系人晚一步到也跟得上。
     */
    private String toolLine(LlmToolCall tc) {
        return ChatDisplayModes.current().toolText(read(tc).line());
    }

    /** 这次调用向工具表问来的那几样;没登记的工具(旧日志里的调用)不等主人。 */
    private CallRead read(LlmToolCall tc) {
        return callReads.computeIfAbsent(tc.id(), k -> {
            NumenTool tool = ToolRegistry.resolve(Minecraft.getInstance().getUser().getProfileId(), tc.name());
            return new CallRead(ToolLine.of(ToolWords.label(tc.name()), NumenTool.summaryOf(tool, tc.arguments())),
                    tool != null && tool.waitsForOwner());
        });
    }

    // ---- 招呼页 ----

    private Transcript.Welcome welcome(Conversation c) {
        UUID her = solo();
        List<String> suggestions = new ArrayList<>(SUGGESTIONS.length);
        for (String key : SUGGESTIONS) suggestions.add(I18n.get(key));
        return new Transcript.Welcome(c.id(), CompanionFace.face(her, KnownSkins.of(her)),
                ConversationStatuses.of(c, true) == ConversationStatus.WORKING, c.displayName(NumenRoster.instance()::name),
                aboutLine(her), suggestions);
    }

    /** 招呼页名字下面那一行:"人设 · 型号"(绑了哪样写哪样)。 */
    private static String aboutLine(UUID her) {
        var view = ClientCompanions.get(her).orElse(null);
        if (view == null) return "";
        String persona = view.personaName();
        var bound = view.binding(com.dwinovo.numen.api.mind.Slot.PROVIDER);
        var provider = bound == null ? null
                : com.dwinovo.numen.api.client.agent.ClientLibraries.provider(bound);
        String model = provider == null ? null : provider.model();
        if (persona != null && model != null) return persona + " · " + model;
        return persona != null ? persona : model != null ? model : "";
    }

    // ---- 字 ----

    /**
     * 气泡正文:Markdown({@link Markdown},粗体、斜体、删除线、代码、链接、列表……)解析成富文本。
     */
    private Doc rich(String text) {
        return parsed.computeIfAbsent(text, Markdown::parse);
    }

    /** 打字机往前走一帧:取在飞的回复,露出的字数朝全文趋近,记下"露出的正文"与光标这一刻亮不亮。 */
    private void updateLive(float dt, long now) {
        UUID her = solo();
        live.keySet().retainAll(List.of(her));
        CompanionView lp = ClientCompanions.get(her).orElse(null);
        String full = lp == null ? "" : ChatDisplayModes.current().assistantText(lp.livePartial());
        if (full.isEmpty()) {
            live.remove(her);
            return;
        }
        Live l = live.computeIfAbsent(her, k -> new Live());
        if (l.revealed > full.length()) l.revealed = full.length();
        if (full.length() - l.revealed > REVEAL_MAX_LAG) l.revealed = full.length() - REVEAL_MAX_LAG;
        l.revealed = Math.min(full.length(), l.revealed + dt * REVEAL_CPS);
        l.shown = cut(full, (int) l.revealed);
        l.caret = ((now / 500) & 1) == 0;
    }

    /** 截到第 {@code n} 个字,不劈开一个代理对。 */
    private static String cut(String s, int n) {
        if (n >= s.length()) return s;
        if (n > 0 && Character.isHighSurrogate(s.charAt(n - 1))) n--;
        return s.substring(0, n);
    }

    private static String ownerText(String s) {
        return ChatDisplayModes.current().userText(s);
    }

    /** 排着的整理或清空:条目的语言键翻成主人的语言,整理附的关注点接在后面。 */
    private static String controlShown(String text) {
        String label = I18n.get(com.dwinovo.numen.api.agent.inbox.EventTypes.controlLabel(text));
        String arg = com.dwinovo.numen.api.agent.inbox.EventTypes.controlArg(text);
        return arg.isEmpty() ? label : label + ": " + arg;
    }

    /**
     * 这个面板画的会话:成员各自的日志按会话印归并成一条时间线。单成员时就是她一本日志——
     * 同一条路,没有"单聊另一条路"。
     */
    private List<Entry> transcript() {
        return ClientCompanions.transcript(conv.get().id());
    }

    /**
     * 点链接走原版聊天那一套({@code Screen.clickUrlAction} 的规则,它是 protected 的):看"聊天链接"选项、按需先弹确认框,
     * 确认完回到这个面板。
     */
    static void openLink(java.net.URI uri) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.options.chatLinks().get()) {
            return;
        }
        if (mc.options.chatLinksPrompt().get()) {
            net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(mc.gui.screen(), uri, false);
        } else {
            net.minecraft.util.Util.getPlatform().openUri(uri);
        }
    }

    /** 这次调用还在她那条循环的派发器手里没有——"还在跑"只问派发器,不从历史长什么样去猜。 */
    private static boolean outstanding(UUID companion, String callId) {
        return ClientCompanions.get(companion).map(l -> l.isToolCallOutstanding(callId)).orElse(false);
    }
}
