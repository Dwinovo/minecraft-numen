package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.goal.GoalPrompts;
import com.dwinovo.numen.api.agent.goal.GoalState;
import com.dwinovo.numen.api.agent.goal.GoalSteward;
import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.inbox.ExternalWait;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.KeptPicture;
import com.dwinovo.numen.api.agent.llm.LlmEndpoint;
import com.dwinovo.numen.api.agent.llm.PictureGate;
import com.dwinovo.numen.api.agent.llm.PictureRef;
import com.dwinovo.numen.api.agent.llm.PictureRefs;
import com.dwinovo.numen.api.agent.llm.RowJournal;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.agent.loop.AgentLoop;
import com.dwinovo.numen.api.agent.loop.Cause;
import com.dwinovo.numen.api.agent.loop.HaltReason;
import com.dwinovo.numen.api.agent.loop.Hold;
import com.dwinovo.numen.api.agent.loop.HostPort;
import com.dwinovo.numen.api.agent.loop.LoopEvent;
import com.dwinovo.numen.api.agent.loop.LoopStatus;
import com.dwinovo.numen.api.agent.loop.ModelOutcome;
import com.dwinovo.numen.api.agent.loop.ModelPort;
import com.dwinovo.numen.api.agent.loop.ModelRequest;
import com.dwinovo.numen.api.agent.loop.Phase;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.agent.memory.Compactor;
import com.dwinovo.numen.api.agent.memory.LegacyNotes;
import com.dwinovo.numen.api.agent.llm.QueryMarkup;
import com.dwinovo.numen.api.agent.memory.MemoryRelevance;
import com.dwinovo.numen.api.agent.memory.NoteBook;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.agent.provider.Usage;
import com.dwinovo.numen.api.agent.request.AgentRequestContext;
import com.dwinovo.numen.api.agent.request.MemoryPreamble;
import com.dwinovo.numen.api.agent.request.SystemPromptComposer;
import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.agent.tool.CompanionToolPort;
import com.dwinovo.numen.api.agent.tool.NumenTool;
import com.dwinovo.numen.api.agent.trace.TraceRecorder;
import com.dwinovo.numen.api.agent.trace.TraceRecorders;
import com.dwinovo.numen.api.agent.tool.QuestionDesk;
import com.dwinovo.numen.api.agent.tool.ToolAnchor;
import com.dwinovo.numen.api.agent.tool.ToolBook;
import com.dwinovo.numen.api.mind.Bindings;
import com.dwinovo.numen.api.mind.CompanionState;
import com.dwinovo.numen.api.mind.MemoryExport;
import com.dwinovo.numen.api.mind.Mind;
import com.dwinovo.numen.api.mind.Slot;
import com.dwinovo.numen.api.mind.TokenLedger;
import com.dwinovo.numen.api.mind.TurnOrigin;
import com.dwinovo.numen.api.agent.loop.RunEnd;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.Library;
import com.dwinovo.numen.api.library.LibraryKind;
import com.dwinovo.numen.api.seat.Catalog;
import com.dwinovo.numen.api.seat.ConversationOpened;
import com.dwinovo.numen.api.seat.Opened;
import com.dwinovo.numen.api.seat.SeatClient;
import com.dwinovo.numen.api.seat.SeatEvent;
import com.dwinovo.numen.api.seat.SeatState;
import com.dwinovo.numen.api.sdk.ClientContext;
import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.store.JsonDoc;
import com.dwinovo.numen.api.task.BodyHold;
import com.dwinovo.numen.api.task.ReflexAccount;
import com.dwinovo.numen.api.task.Schedule;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 一只同伴的大脑,在她的创建者的客户端上:循环内核 {@link AgentLoop} 的宿主。什么时候调模型、什么时候派工具、停止/死亡/登出/接管各做什么,
 * 全是内核的;内核只发 {@link LoopEvent},整理({@link Compactor})、长期目标({@link GoalSteward})、token 台账({@link TokenLedger})、
 * 札记索引重贴({@link MemoryPreamble})各自订阅。这里接的是需要座位的那些:
 * <ul>
 *   <li>世界上的事与别人的话从座位的事件({@link #onSeatEvent})进收件箱;身体的死、重生、被请出、下线、回来也是事件,
 *       按种类停牌与解开的表只在 {@link #onSeatEvent} 里;</li>
 *   <li>程序、叫停、切断交给座位({@link SeatPrograms});一轮开头 {@code state/get} 取她此刻的样子,每份程序结局带着新的
 *       ({@link BodyMirror});</li>
 *   <li>模型用她绑的档案({@link Mind}),系统提示用座位上取来的目录({@link Catalog})、人设与她自己的模块、技能拼;</li>
 *   <li>她的对话记录在服务端(经座位读、往后写,见 {@link #attach}),收件箱、台账、绑定、札记落在主人电脑上她的家里;她的日程在服务端,这里只有面板用的一份镜像({@link Home})。</li>
 * </ul>
 *
 * <p>她的脑子和记忆只在这里:服务端没有副本。座位还没坐上、或坐已经断了的时候内脑待命({@link Hold#AWAY}),输入照收进收件箱。
 *
 * <p>线程:全部在 {@link Parts#main} 上(产品里是客户端主线程)。座位的回调经它切回来。
 */
public final class LoopHost implements ClientContext {

    /**
     * 宿主给的东西。取值的都是现问现答,循环不存副本。
     *
     * @param creator    她的创建者(就是这台电脑上的玩家):主人在面板上说的话记在他名下
     * @param home       她的家:收件箱、台账、绑定、札记落在这里
     * @param main       大脑的线程的执行器:座位与模型的回调经它回来
     * @param seat       这条到服务器的座位连接
     * @param mind       怎么跟模型说话
     * @param tools      她看得到的工具
     * @param driving    驾驶席是不是在外接大脑手里
     * @param initiative 主动性档位 1~10
     * @param persona    她绑的人设的正文(按条目 id 取);没有这个人设返回 {@code null}
     * @param libraries  主人这台电脑上的各库:她挂着的技能从技能库里取
     * @param playerName 一位玩家给人看的名字;不知道是空串
     * @param version    写进对话记录每一行的 Numen 的版本
     */
    public record Parts(UUID companion, UUID creator, Home home, Executor main, SeatClient seat, Mind mind,
                        ToolBook tools, BooleanSupplier driving, IntSupplier initiative,
                        Function<EntryId, String> persona,
                        Function<LibraryKind, Library> libraries, Function<UUID, String> playerName,
                        String version) {}

    private static final String STATS = "stats.json";
    /** 图过收图的门在这上面做:超线的图要解码再编码,几百毫秒,不占叫的那个线程。 */
    private static final Executor PICTURE_THREADS = com.dwinovo.numen.api.NumenIo.executor();

    private final Parts parts;
    private final UUID companion;
    private final Rows.Writer writer;
    private final ConvoState convo;
    private final EventQueue queue;
    private final MemoryPreamble memory;
    private final BodyMirror body = new BodyMirror();
    private final NoteBook notes;
    private final SkillRegistry skills;
    private final SeatPrograms programs;
    private final CompanionToolPort tools;
    private final PictureCache pictures = new PictureCache();
    /** 她向主人提的问题挂在这里;面板读它。 */
    private final QuestionDesk questions = new QuestionDesk();
    /** 渠道此刻在来访她吗:由收渠道来访的那一头({@code LoopHands})按它的来访表回答,没有渠道就是 false。 */
    private volatile BooleanSupplier visiting = () -> false;
    private final TokenLedger tokens;
    /** 这个进程不记轨迹({@link TraceRecorders#recording})时是 {@code null}。 */
    private final TraceRecorder trace;
    private final Compactor compactor;
    private final GoalSteward goals;
    private final AgentLoop loop;
    private final JsonDoc bindingDoc;
    private final Clock clock = new Clock();
    /** 不再听座位上的事件:大脑放掉之后,同一条连接上再坐上去的新大脑才是唯一听着的。 */
    private final List<Runnable> unsubscribe = new java.util.ArrayList<>();

    /** 她有几段聊天有没读的话,服务端随每条事件与坐上座位时说的最新一个数;注入时不为 0 就说一句。 */
    private volatile int unreadContacts;
    /** 在队列里等着、会叫醒她的条目(按队列编号)各自算这一轮的哪一种来历;条目离开队列时,第一条在这里的决定她这一轮的来历。 */
    private final java.util.Map<Long, TurnOrigin> wakes = new java.util.concurrent.ConcurrentHashMap<>();
    /** 她这一轮是被什么叫醒的:消化叫醒她的条目时换。 */
    private volatile TurnOrigin turnOrigin;

    /** 主人给她定的日程的镜像,只由服务端的答复换掉({@code seat/open}、存、删、交旧文件):面板读它。 */
    private volatile List<Schedule> schedules = List.of();
    /** 她的绑定,落盘在 {@code binding.json}:档案、人设、声线各是哪一条,技能挂着哪几条。 */
    private Bindings bindings = Bindings.NONE;
    /** 座位上的状况:坐上之前没有目录、没有代数。 */
    private volatile Catalog catalog = Catalog.EMPTY;
    private volatile long generation;
    private volatile boolean seated;
    /** 她此刻在写的会话(对话记录的那一份);座位上开了对话记录之后才有。 */
    private UUID conversation;
    /** 主人这台电脑此刻看到的、独占着她身体的那条本能;没有是 {@code null}。 */
    private BodyHold held;
    /** 已经记进这一份会话的独占(按开始的游戏刻):一次独占在对话流里只占一行,位置是这份记录头一回知道它的地方。 */
    private final java.util.Set<Long> heldMarked = new java.util.HashSet<>();
    /** 上一刻驾驶席在不在外接大脑手里,只用来找翻转的那一下。 */
    private boolean wasDriving;
    /** 外接大脑正在跑的那个调用要收的进展;没有在跑的是 {@code null}。 */

    /** 这一头的钟:最近一次座位上说的游戏刻与时刻,之后每刻前进一刻。 */
    private static final class Clock {
        private long gameTime;
        private long dayTime;

        void set(long game, long day) {
            if (game >= gameTime) {
                gameTime = game;
                dayTime = day;
            }
        }

        void tick() {
            gameTime++;
            dayTime++;
        }
    }

    public LoopHost(Parts parts) {
        this.parts = parts;
        this.companion = parts.companion();
        Home home = parts.home();
        this.writer = new Rows.Writer(parts.version());
        this.convo = new ConvoState(new RowJournal(writer, new RowJournal.Sink() {
            @Override
            public void rows(List<JsonObject> rows, List<Long> consumed) {
                consumedNow(consumed);
                parts.seat().appendRows(companion, Objects.requireNonNull(conversation,
                        "her conversation record is not open: nothing is written before the seat is taken"), rows, consumed);
            }

            @Override
            public void newConversation(List<Long> consumed) {
                consumedNow(consumed);
                conversation = UUID.randomUUID();
                parts.seat().newConversation(companion, conversation, consumed);
                heldMarked.clear();
                markKnownHolds();
            }

            @Override
            public void consumed(List<Long> seqs) {
                consumedNow(seqs);
                parts.seat().consume(companion, seqs);
            }
        }));
        this.notes = new NoteBook(new NoteBook.Shelf() {
            @Override
            public void put(NoteBook.Note note) {
                parts.seat().putMemory(companion, note);
            }

            @Override
            public void forget(String name) {
                parts.seat().forgetMemory(companion, name);
            }

            @Override
            public void clear() {
                parts.seat().clearMemory(companion);
            }

            @Override
            public CompletableFuture<NoteBook.Note> get(String name) {
                return parts.seat().getMemory(companion, name);
            }
        }, () -> (int) (clock.dayTime / 24000L));
        this.memory = new MemoryPreamble(notes);
        this.queue = new EventQueue();
        this.bindingDoc = new JsonDoc(home.file(Bindings.FILE), Bindings.FORMAT, home.io());
        this.skills = SkillRegistry.of(parts.libraries().apply(Mount.SKILLS.kind()), () -> mounted(Mount.SKILLS));
        this.programs = new SeatPrograms(parts.seat(), companion, parts.main(), () -> generation,
                this::stateArrived);
        ToolAnchor anchor = new ToolAnchor() {
            @Override
            public UUID entityUuid() {
                return companion;
            }

            @Override
            public NoteBook notes() {
                return notes;
            }

            @Override
            public SkillRegistry skills() {
                return skills;
            }

            @Override
            public java.util.concurrent.CompletableFuture<String> searchApi(String query, int maxResults) {
                return parts.seat().apiSearch(companion, query, maxResults);
            }

            @Override
            public CompletableFuture<com.dwinovo.numen.api.contact.Reply> listContacts() {
                return unreadFrom(parts.seat().listContacts(companion));
            }

            @Override
            public CompletableFuture<com.dwinovo.numen.api.contact.Reply> readMessages(String contact, Long before, int limit) {
                return unreadFrom(parts.seat().readMessages(companion, contact, before, limit));
            }

            @Override
            public CompletableFuture<com.dwinovo.numen.api.contact.Reply> sendMessage(String to, String message, boolean everyone) {
                return unreadFrom(parts.seat().sendMessage(companion, to, message, everyone));
            }

            @Override
            public CompletableFuture<KeptPicture> keepPicture(Picture picture) {
                return LoopHost.this.keepPicture(picture);
            }

            @Override
            public CompletableFuture<com.dwinovo.numen.api.scene.SceneReply> scene(com.dwinovo.numen.api.scene.SceneRequest request) {
                return parts.seat().scene(companion, request);
            }

            @Override
            public QuestionDesk questions() {
                return questions;
            }

            @Override
            public boolean channelVisit() {
                return visiting.getAsBoolean();
            }
        };
        this.tools = new CompanionToolPort(companion, () -> anchor, programs, parts.tools(), this::programEnded);
        this.tokens = new TokenLedger(companion, new JsonDoc(home.file(STATS), JsonDoc.Format.of(1), home.io()));
        this.compactor = new Compactor(companion.toString(), convo, () -> parts.mind().endpoint(bound(Slot.PROVIDER)));
        this.loop = new AgentLoop(companion.toString(), new Model(), tools, convo, queue, compactor, new Host());
        this.goals = new GoalSteward(companion.toString(), loop, convo, queue, body::xml, body::bodyOnFiniteTask);
        loop.subscribe(tokens::on);
        loop.subscribe(this::reportRun);
        loop.subscribe(compactor::on);
        loop.subscribe(goals::on);
        loop.subscribe(memory::on);
        this.trace = TraceRecorders.recording() ? new TraceRecorder(home.dir(), home.io(), companion) : null;
        if (trace != null) {
            loop.subscribe(trace::on);
        }
        this.wasDriving = parts.driving().getAsBoolean();
        restore();
        unsubscribe.add(parts.seat().onEvent(event -> {
            if (event.companion().equals(companion)) {
                parts.main().execute(() -> onSeatEvent(event));
            }
        }));
        unsubscribe.add(parts.seat().onProgramEnded((who, result) -> {
            if (who.equals(companion)) {
                parts.main().execute(() -> programs.ended(result));
            }
        }));
        unsubscribe.add(parts.seat().onDropped((who, seqs) -> {
            if (who.equals(companion)) {
                parts.main().execute(() -> {
                    queue.evicted(seqs);
                    wakes.keySet().removeAll(seqs);
                });
            }
        }));
        unsubscribe.add(parts.seat().onUnread((who, count) -> {
            if (who.equals(companion)) {
                parts.main().execute(() -> unreadContacts = count);
            }
        }));
        parts.seat().serveContext(companion, this);
    }

    /**
     * 把落盘的东西读回内存:绑定、台账。对话记录在服务端,坐上座位之后才读({@link #attach})。多选的那几种没定过的(新召唤的她,和有这一项
     * 之前就在的她),定为此刻库里的全部并落盘——两种都走这一句,不另写迁移。
     */
    private void restore() {
        JsonObject binding = readDoc(bindingDoc);
        if (binding != null) {
            bindings = Bindings.read(binding);
        }
        for (Mount mount : Mount.values()) {
            if (bindings.mounted(mount) == null) {
                List<EntryId> all = parts.libraries().apply(mount.kind()).entries().stream().map(Library.Entry::id).toList();
                bindings = bindings.mounting(mount, all);
                persistBinding();
                Constants.LOG.info("[numen-mind#{}] {} not chosen yet: mounted all {} in the library", companion,
                        mount.wire(), all.size());
            }
        }
        tokens.load();
    }

    /** 创建者在对话里的身份,写给模型读的样子:{@code player@短码},知道名字的带上名字。主人自己说的话都记在它名下。 */
    private String owner() {
        return EntityLabel.shown(parts.creator(), parts.playerName().apply(parts.creator()));
    }

    private static JsonObject readDoc(JsonDoc doc) {
        try {
            return doc.read().orElse(null);
        } catch (RuntimeException e) {
            Constants.LOG.warn("[numen-mind] cannot read {}: {}", doc.file().getFileName(), e.toString());
            return null;
        }
    }

    private void persistBinding() {
        if (bindings.isEmpty()) {
            bindingDoc.delete();
        } else {
            bindingDoc.write(bindings.toJson());
        }
    }

    // ---- 座位 ----

    /**
     * 把要重放的上下文里工具结果与主人消息引用的图从服务端取回来,放进手边的图;取齐了(或各自失败了)才完成,{@link #attach} 在它之后调。
     * 服务端说没有或取失败的那一张记一行警告、不放进来,发给模型时那里是一句占位的字。
     */
    public CompletableFuture<Void> restorePictures(Opened opened) {
        ConversationOpened record = opened.conversation();
        List<CompletableFuture<Void>> fetches = PictureRefs.in(Rows.replay(record.opening().rows(), record.opening().last()).context())
                .stream()
                .map(ref -> parts.seat().picture(companion, ref.id()).handle((picture, failed) -> {
                    if (failed != null || picture == null) {
                        Constants.LOG.warn("[numen-mind#{}] picture {} of the conversation is not available: {}", companion,
                                ref.id(), failed != null ? failed.toString() : "the server does not have it");
                    } else {
                        pictures.put(ref.id(), picture);
                    }
                    return (Void) null;
                }))
                .toList();
        return CompletableFuture.allOf(fetches.toArray(CompletableFuture[]::new));
    }

    /**
     * 座位坐上了:她此刻的全部状态到手——身体的代数、服务端的目录、对话记录要重放的行与队列里的全部条目,内脑从待命回到工作。
     * 对话记录从最后一个整理边界起重放成上下文,此后写的行接在它后面;还在的目标一并读回来;队列换成服务端的这一份
     * (这是重连的全部:大脑手里有、服务端已经没有的条目是随写进记录的行交回去了的,服务端还有、大脑手里没有的是没能交成的)。
     */
    public void attach(Opened opened, Catalog fetched) {
        generation = opened.generation();
        catalog = fetched;
        ConversationOpened record = opened.conversation();
        conversation = record.conversation();
        Rows.Replay replay = Rows.replay(record.opening().rows(), record.opening().last());
        writer.adopt(replay);
        convo.replaceAll(replay.context());
        Rows.Goal goal = Rows.goal(record.opening().goal());
        goals.restore(goal == null ? null : GoalState.restored(goal));
        opened.queue().forEach(event -> clock.set(event.gameTime(), event.dayTime()));
        queue.reset(opened.queue().stream().map(SeatEvent::entry).toList());
        wakes.clear();
        opened.queue().forEach(this::rememberWaking);
        unreadContacts = opened.unreadContacts();
        notes.load(opened.memory());
        if (opened.memory().isEmpty()) {
            handOverOldNotes();
        }
        schedules = opened.schedules();
        if (opened.schedules().isEmpty()) {
            handOverOldSchedules();
        }
        if (!replay.context().isEmpty()) {
            Constants.LOG.info("[numen-mind#{}] restored {} msg(s) of the conversation {}", companion, replay.context().size(),
                    conversation);
        }
        seated = true;
        Constants.LOG.info("[numen-mind#{}] seated at generation {} with {} queued", companion, generation, queue.size());
        heldMarked.clear();
        for (JsonObject row : record.opening().rows()) {
            JsonObject mark = Rows.attached(row, Rows.BODY_HELD);
            if (mark != null) {
                heldMarked.add(BodyHold.markedSince(mark));
            }
        }
        markKnownHolds();
    }

    /**
     * 这一份会话此刻该知道的独占都记上:还排着没交的账,和此刻独占着她身体的那一件。接上一份记录(坐上座位)、
     * 换了一份新的(清空)时各做一次,此后的由 {@link #held} 与收到的条目接着记。
     */
    private void markKnownHolds() {
        queue.entries().forEach(this::markAccounts);
        held(held);
    }

    /**
     * 主人这台电脑看到她的身体被一条本能独占着({@code null} = 没有):头一回见到的这一次记进她的记录,对话流里它的一行从这里起。
     * 模型读的身体的样子不走这里(那是座位上 {@code state/get} 的事),这里只管记录里这一行什么时候落下。
     */
    public void held(BodyHold hold) {
        held = hold;
        if (hold != null) {
            markHeld(hold.reflex(), hold.since());
        }
    }

    /** 收到的条目里有本能交的账、而它那一次独占记录还不知道(开始时大脑不在、或短到主人这边没来得及看见):记在这里。 */
    private void markAccounts(EventQueue.Entry entry) {
        if (EventTypes.REFLEX.equals(entry.type())) {
            ReflexAccount.in(entry.text()).forEach(told -> markHeld(told.reflex(), told.since()));
        }
    }

    private void markHeld(String reflex, long since) {
        if (seated && heldMarked.add(since)) {
            convo.attach(Rows.BODY_HELD, BodyHold.mark(reflex, since));
        }
    }

    /**
     * 服务端还没有她的记忆、而她的家里有旧的札记文件(记忆还在主人电脑上的时候写的):交给服务端一次。服务端答复了(收下了,或它已经有了
     * 她后来写的、一条不收)就把旧目录改名,以后清空了记忆也不会被旧文件翻回来。旧文件不删。
     */
    private void handOverOldNotes() {
        java.nio.file.Path dir = parts.home().file(LegacyNotes.DIRECTORY);
        List<NoteBook.Note> old = LegacyNotes.read(dir);
        if (old.isEmpty()) {
            return;
        }
        parts.seat().handoverMemories(companion, old).whenComplete((taken, failed) -> parts.main().execute(() -> {
            if (failed != null) {
                Constants.LOG.warn("[numen-mind#{}] could not hand her old notes to the server: {}", companion, failed.toString());
                return;
            }
            LegacyNotes.handedOver(dir);
            if (taken > 0) {
                notes.adopt(old.stream().map(NoteBook.Note::header).toList());
            }
            Constants.LOG.info("[numen-mind#{}] handed {} old note(s) to the server", companion, taken);
        }));
    }

    /**
     * 服务端还没有主人给她定的日程、而她的家里有旧的日程文件(日程还在主人电脑上的时候写的):交给服务端一次。服务端答复了
     * (收下了,或它已经有了后来定的、一条不收)就把旧文件改名,以后删光了日程也不会被旧文件翻回来。旧文件不删。
     */
    private void handOverOldSchedules() {
        java.nio.file.Path file = parts.home().file(LegacySchedules.FILE);
        List<Schedule> old = LegacySchedules.read(file);
        if (old.isEmpty()) {
            return;
        }
        parts.seat().handoverSchedules(companion, old).whenComplete((handed, failed) -> parts.main().execute(() -> {
            if (failed != null) {
                Constants.LOG.warn("[numen-mind#{}] could not hand her old schedules to the server: {}", companion, failed.toString());
                return;
            }
            LegacySchedules.handedOver(file);
            schedules = handed.schedules();
            Constants.LOG.info("[numen-mind#{}] handed {} old schedule(s) to the server", companion, handed.taken());
        }));
    }

    /** 目录变了,新的到手。 */
    public void catalogChanged(Catalog fetched) {
        catalog = fetched;
    }

    /** 客户端函数在这里取她的大脑里的东西:札记、技能、目录。 */
    @Override
    public <T> T of(Class<T> type) {
        Object found = type == NoteBook.class ? notes
                : type == SkillRegistry.class ? skills
                : type == Catalog.class ? catalog : null;
        if (found == null) {
            throw new IllegalArgumentException("her brain has no " + type.getSimpleName());
        }
        return type.cast(found);
    }

    /** 座位上没人了(连接断了、她被遣散了):内脑待命,在飞的回合作废,输入照收。 */
    public void detach() {
        seated = false;
        loop.halt(HaltReason.DISCONNECT);
        tools.connectionLost();
    }

    /**
     * 座位上来了一件事。事件只带时间,不带她的样子。<b>身体的变化也是事件</b>,按种类决定停牌与解开——这张表是大脑这一头决定的
     * 唯一一处:死了、被请出了服务器、主人让她下线要先停牌再入队(反过来这条急件会在停牌之前把她叫醒,开一轮模型调用再被作废);
     * 重生与回来要先入队再解开,死着、不在世界里期间攒下的事件和输入一起走。
     */
    private void onSeatEvent(SeatEvent event) {
        clock.set(event.gameTime(), event.dayTime());
        generation = Math.max(generation, event.generation());
        EventQueue.Entry entry = event.entry();
        rememberWaking(event);
        markAccounts(entry);
        switch (event.type()) {
            case EventTypes.DEATH -> {
                loop.halt(HaltReason.DEATH, entry.text());
                loop.arrived(List.of(entry));
            }
            case EventTypes.REMOVED -> {
                loop.halt(HaltReason.REMOVED, entry.text());
                loop.arrived(List.of(entry));
            }
            case EventTypes.OFFLINE -> {
                loop.halt(HaltReason.OFFLINE);
                loop.arrived(List.of(entry));
            }
            case EventTypes.RESPAWNED, EventTypes.RETURNED -> {
                loop.arrived(List.of(entry));
                loop.respawned();
            }
            case EventTypes.TASK_FINISHED -> {
                body.taskFinished();
                loop.arrived(List.of(entry));
            }
            default -> loop.arrived(List.of(entry));
        }
    }

    /** 联系人工具的答复带着答复那一刻的未读聊天数:换掉手里的,读过的聊天不再说有未读。 */
    private CompletableFuture<com.dwinovo.numen.api.contact.Reply> unreadFrom(CompletableFuture<com.dwinovo.numen.api.contact.Reply> asked) {
        return asked.thenApply(reply -> {
            parts.main().execute(() -> unreadContacts = reply.unread());
            return reply;
        });
    }

    /** 这条事件若会叫醒她,记下它要是成了她这一轮的来历是哪一种(界面画"是谁、什么事叫醒了她")。 */
    private void rememberWaking(SeatEvent event) {
        EventTypes.Type type = EventTypes.get(event.type());
        if (!type.delivery().wakes()) {
            return;
        }
        wakes.put(event.seq(), type.ownerWords() ? TurnOrigin.owner()
                : event.message() != null ? TurnOrigin.message(event.message().chatName(), event.message().author())
                : TurnOrigin.world());
    }

    /** 这几条条目离开队列了:里面按给的顺序第一条会叫醒她的决定她这一轮的来历,服务端用同一条规则记着它那一份;都叫不醒她,来历不变。 */
    private void consumedNow(List<Long> seqs) {
        TurnOrigin first = null;
        for (long seq : seqs) {
            TurnOrigin origin = wakes.remove(seq);
            if (first == null) {
                first = origin;
            }
        }
        if (first != null) {
            turnOrigin = first;
        }
    }

    /** 一份新的样子到手(一轮开头的 {@code state/get},或一份程序结局带来的)。 */
    private void stateArrived(SeatState state) {
        body.take(state);
        clock.set(state.gameTime(), state.dayTime());
    }

    // ---- 读 ----

    public UUID companion() {
        return companion;
    }

    /** 内核此刻的只读快照:忙不忙、为什么不动、排着什么。 */
    public LoopStatus status() {
        return loop.status();
    }

    /** 内核此刻在干哪一档。 */
    public Phase phase() {
        return loop.phase();
    }

    /** 她此刻在干的那件事。 */
    public LoopStatus.Doing activity() {
        return loop.activity();
    }

    /** 在她的写车道上读点东西:排在前面已交的写都落下去之后才读,所以刚写下的一定读得到。 */
    public <T> CompletableFuture<T> read(Supplier<T> job) {
        return CompletableFuture.supplyAsync(job, parts.home().io().executor());
    }

    /** 她此刻的样子,界面读的全部状态。 */
    public CompanionState state() {
        LoopStatus status = loop.status();
        GoalState goal = goals.goal();
        return new CompanionState(status.phase(), status.hold(), status.holdReason(), status.backgroundWork(),
                status.activity(), status.compactProgress(), status.queuedPreview(), compactProblem(), clearProblem(),
                goal == null ? null : goal.toJson(), tokens.total(), tokens.sum(), tokens.latest(),
                tokens.waste().missedTokens(), tokens.waste().missCount(), contextPercent(), modelWindow(),
                bindings.slots(), bindings.mounted(), null, tools.outstanding(),
                convo.snapshot().size(), turnOrigin);
    }

    /** 她的收件箱(只读用:条目与编号)。 */
    public EventQueue inbox() {
        return queue;
    }

    /** 她的札记。 */
    public NoteBook notes() {
        return notes;
    }

    /** 她的技能。 */
    public SkillRegistry skills() {
        return skills;
    }

    /** 服务端目录的此刻的样子。 */
    public Catalog catalog() {
        return catalog;
    }

    /** 这一轮请求的系统提示:人设、操作核心、技能表、API 索引……内置大脑读的就是它,外接大脑经 MCP 的 guide 工具取同一份。 */
    public String systemPrompt() {
        return SystemPromptComposer.compose(personaText(), catalog, skills.formatList());
    }

    /** 下一次请求里 {@code <runtime_state>} 此刻的样子:最近一次服务端说的。 */
    public String runtimeState() {
        return body.xml();
    }

    /** 她向主人提的问题:面板读它、主人在上面作答。 */
    public QuestionDesk questions() {
        return questions;
    }

    /** 渠道来访的来访表在谁手里:她被渠道来访着的时候,问主人的工具当场回绝。 */
    public void visiting(BooleanSupplier visiting) {
        this.visiting = visiting;
    }

    /** 订阅循环事件:界面、记账之外的人在这里接。 */
    public void subscribe(Consumer<? super LoopEvent> listener) {
        loop.subscribe(listener);
    }

    public TokenLedger tokens() {
        return tokens;
    }

    /** 上下文水位百分比。 */
    public int contextPercent() {
        return compactor.contextPercent();
    }

    /** 这次工具调用的结果还会不会来;历史里没结果、这里又答 false 的调用是被切断的。 */
    public boolean isToolCallOutstanding(String callId) {
        return tools.holds(callId);
    }

    /** 她这一项绑着哪一条;没绑是 {@code null}。 */
    public EntryId bound(Slot slot) {
        return bindings.bound(slot);
    }

    /** 与自动整理同一口径的上下文窗口,取自她绑定的档案解析出的端点;没绑是 0。 */
    public int modelWindow() {
        return parts.mind().endpoint(bound(Slot.PROVIDER)).contextWindow();
    }

    /** 最近一轮的用量,给面板的命中率;累计在 {@link #tokens}。 */
    public Usage lastUsage() {
        return tokens.latest();
    }

    /** 她此刻绑的模型收不收图;没绑、目录里查不到都按不收(control 0036 决定 6)。 */
    public boolean modelSeesImages() {
        return parts.mind().endpoint(bound(Slot.PROVIDER)).model().images();
    }

    // ---- 输入 ----

    /**
     * 图留下的唯一入口:过收图的门 → 编号 → 上传进她此刻的会话 → 放进手边的图。工具结果与主人发的图都走这里。
     */
    private CompletableFuture<KeptPicture> keepPicture(Picture picture) {
        return CompletableFuture.supplyAsync(() -> PictureGate.admit(picture), PICTURE_THREADS).thenCompose(admission -> {
            if (admission instanceof PictureGate.Admission.Refused refused) {
                return CompletableFuture.failedFuture(new IllegalArgumentException(refused.why()));
            }
            PictureGate.Admission.Admitted admitted = (PictureGate.Admission.Admitted) admission;
            Picture kept = admitted.picture();
            String id = UUID.randomUUID().toString();
            return parts.seat().putPicture(companion, id, kept).thenApply(stored -> {
                pictures.put(id, kept);
                return new KeptPicture(new PictureRef(id, kept.mediaType()), admitted.note());
            });
        });
    }

    /**
     * 主人的话带图:每张先过门、存进她此刻的会话,一张一张来(上行的预算由发送队列排,见 {@link com.dwinovo.numen.api.network.UplinkLane}),
     * 都存好了才把这句话排进队列。文字可以为空(只发图);返回图的编号,顺序与给的一致。
     */
    public CompletableFuture<List<String>> submitPrompt(String text, List<Picture> pictures) {
        String words = text == null ? "" : text;
        if (words.isBlank() && pictures.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("the message has neither words nor pictures"));
        }
        if (pictures.isEmpty()) {
            submitPrompt(words);
            return CompletableFuture.completedFuture(List.of());
        }
        List<PictureRef> refs = new ArrayList<>(pictures.size());
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (Picture picture : pictures) {
            chain = chain.thenCompose(ignored -> keepPicture(picture)).thenAccept(kept -> refs.add(kept.ref()));
        }
        return chain.thenCompose(ignored -> {
            CompletableFuture<List<String>> queued = new CompletableFuture<>();
            parts.main().execute(() -> {
                try {
                    deliver(EventQueue.said(words, clock.dayTime, owner(), null, System.currentTimeMillis(),
                            List.copyOf(refs)));
                    queued.complete(refs.stream().map(PictureRef::id).toList());
                } catch (RuntimeException failed) {
                    queued.completeExceptionally(failed);
                }
            });
            return queued;
        });
    }

    /**
     * 主人说话。死着、座位上没人也照收:话安安静静躺在收件箱里,她回来时随其余攒着的一起处理。
     *
     * @return 这句话有没有被压着(内脑没能当场把请求发出去);只是观察,不是预测
     */
    public boolean submitPrompt(String text) {
        return deliver(EventQueue.said(text, clock.dayTime, owner(), null, System.currentTimeMillis()));
    }

    /**
     * 主人打了一条斜杠命令。{@code echo} 进 {@code <query>}(聊天流画的就是它),{@code expanded}(技能正文等)
     * 跟在标记外面:模型看得到,聊天流不画。
     */
    public boolean submitCommand(String echo, String expanded) {
        return deliver(EventQueue.said(echo, clock.dayTime, owner(), expanded, System.currentTimeMillis()));
    }

    /** 渠道(桥接、弹幕)带来的一件世界上发生的事,和服务端自己的事件同一个构造口。 */
    public boolean submitEvent(String type, String text) {
        return deliver(NumenEvents.entry(clock.dayTime, type, null, text, System.currentTimeMillis(), false));
    }

    private boolean deliver(EventQueue.Entry entry) {
        loop.produce(List.of(entry));
        return loop.phase() != Phase.MODEL;
    }

    /** 主人按停止。 */
    public void abort() {
        loop.halt(HaltReason.OWNER_STOP);
    }

    /** 这只同伴离场或遣散:在飞的回合作废,不再往她的会话里写任何东西。 */
    public void dispose() {
        unsubscribe.forEach(Runnable::run);
        loop.halt(HaltReason.DISPOSE);
    }

    /** 这一轮做完了:没有在飞的回合,也没有马上要开的,见 {@link AgentLoop#settled}。 */
    public boolean settled() {
        return loop.settled();
    }

    /** 每个客户端刻一次:驾驶席翻转、内核推进。 */
    public void tick() {
        clock.tick();
        // 驾驶席翻成外接的那一下作废在飞的回合:接管之后内脑的回复不该再派工具、整理不该再换历史。
        // 交还不用做什么——停牌是现算的,内核下一次推进自己看得见。
        boolean driving = parts.driving().getAsBoolean();
        if (driving && !wasDriving) {
            loop.halt(HaltReason.EXTERNAL);
        }
        wasDriving = driving;
        loop.tick();
    }

    // ---- 主人的日程 ----

    /** 主人给她定的几条日程:服务端最近一次答复说的那份。 */
    public List<Schedule> schedules() {
        return schedules;
    }

    /**
     * 新增({@code id} 为 {@code null})或修改一条日程:交给服务端校验与存放,答复回到大脑的线程时镜像随之换掉。
     * 办不成的原因在答复里({@link SeatClient.SchedulePut#refused})。
     */
    public CompletableFuture<SeatClient.SchedulePut> putSchedule(String id, String words, long every) {
        return parts.seat().putSchedule(companion, id, words, every).thenApplyAsync(put -> {
            if (put.stored() != null) {
                List<Schedule> next = new java.util.ArrayList<>(schedules);
                next.removeIf(s -> s.id().equals(put.stored().id()));
                next.add(put.stored());
                next.sort(java.util.Comparator.comparingLong(Schedule::due).thenComparing(Schedule::id));
                schedules = List.copyOf(next);
            }
            return put;
        }, parts.main());
    }

    /** 删一条日程:答复回到大脑的线程时镜像随之换掉;答复说有没有这一条。 */
    public CompletableFuture<Boolean> deleteSchedule(String id) {
        return parts.seat().deleteSchedule(companion, id).thenApplyAsync(existed -> {
            schedules = schedules.stream().filter(s -> !s.id().equals(id)).toList();
            return existed;
        }, parts.main());
    }

    // ---- 外接大脑 ----
    // 外脑驾驶的那段和内脑自己的一样进她的会话历史与日志(取走的事件是 user、替她说的话是 assistant、跑的程序是
    // assistant 的调用加 tool 的结果),面板读日志,交还之后内脑也知道这期间做了什么。

    /**
     * 外接大脑收件:取走此刻队里所有给模型看的文本(捎带的也交)。渲染与内脑注入同一份 {@link EventQueue#render}。
     * 控制条目(整理/清空)是对内脑说的:跳过它们、留在队里等交还。
     *
     * @return 取走的事件拼段;没有返回 null
     */
    public String takeEventsForExternal() {
        EventQueue.Rendered taken = queue.takeRenderedText();
        convo.consuming(taken.seqs(), () -> {
            if (taken.text() != null) {
                convo.addUser(taken.text());
            }
        });
        return taken.text();
    }

    /** 长等待停靠:有会叫醒她的条目就整批交出,规则见 {@link ExternalWait}。取走与写进她的会话是一步({@link #takeEventsForExternal})。 */
    public ExternalWait.Parked parkForExternal() {
        return ExternalWait.park(queue, this::takeEventsForExternal);
    }

    /** 外接大脑跑一个工具调用:交给她自己的工具口,与内脑同一个派发器({@link AgentLoop#runAside})。 */
    public boolean runExternal(LlmToolCall call, Consumer<String> done) {
        if (!loop.asideFree()) {
            return false;
        }
        convo.addAssistant(new AssistantTurn("", List.of(call), null));
        return loop.runAside(call, result -> {
            convo.addToolResult(call.id(), result);
            done.accept(result);
        });
    }

    /**
     * 外接大脑要的她此刻的 {@code <runtime_state>}:向座位现取一份(身体的样子是服务端的,这里的镜像只在内脑开轮时更新),
     * 放进镜像再交出。读不到(座位没了)交 {@code null},外脑照样拿到别的。
     */
    public CompletableFuture<String> readState() {
        CompletableFuture<String> read = new CompletableFuture<>();
        parts.seat().state(companion).whenComplete((sitting, failed) -> parts.main().execute(() -> {
            if (failed != null) {
                Constants.LOG.warn("[numen-mind#{}] could not read her state for the external brain: {}", companion,
                        failed.toString());
                read.complete(null);
                return;
            }
            generation = sitting.generation();
            stateArrived(sitting.state());
            read.complete(runtimeState());
        }));
        return read;
    }

    /** 外接大脑替她说话:和内脑的一条回复同一个出口,见 {@link AgentLoop#said}。 */
    public void externalSay(String text) {
        loop.said(new AssistantTurn(text, List.of(), null));
    }

    /** 没有调用在等回执的程序结束了(放在后台的、转到后台的、被切断的):她必须知道它做了什么,所以作为一条事件进收件箱。 */
    private void programEnded(String program, String description, Program.Outcome outcome) {
        loop.produce(List.of(NumenEvents.programEnded(clock.dayTime, program, description, outcome,
                System.currentTimeMillis())));
    }

    // ---- 长期目标 ----

    public GoalState goal() {
        return goals.goal();
    }

    /** 定一个目标。整份目标只在这里交给她一次;走 {@link #submitCommand} 是为了聊天里有主人打的那行字。 */
    public void setGoal(GoalState next, String echo) {
        if (goals.set(next)) {
            long now = System.currentTimeMillis();
            loop.produce(List.of(EventQueue.said(echo, clock.dayTime, owner(), null, now),
                    new EventQueue.Entry(EventTypes.GOAL_DIRECTIVE, GoalPrompts.directive(next.objective()), now, false)));
        }
    }

    public void clearGoal(String why) {
        goals.clear(why);
    }

    // ---- 整理与清空 ----

    /** 现在不能整理记忆的理由(语言键,界面翻译);{@code null} = 能。 */
    public String compactProblem() {
        Hold hold = loop.hold();
        if (hold == Hold.DEAD) return Keys.LOOP_GONE;
        // 整理是对内脑说的:驾驶席在外接模型手里时内脑不开工,排上了也只会一直躺着。
        if (hold == Hold.EXTERNAL) return Keys.LOOP_EXTERNAL_COMPACT;
        if (loop.phase() == Phase.COMPACT) return Keys.LOOP_COMPACTING;
        if (queue.count(EventTypes.COMPACT) > 0) return Keys.LOOP_COMPACT_QUEUED;
        return null;
    }

    /** {@code /clear} 现在按不按得下,形状同 {@link #compactProblem},不查端点:清空不发请求。 */
    public String clearProblem() {
        Hold hold = loop.hold();
        if (hold == Hold.DEAD) return Keys.LOOP_GONE;
        if (hold == Hold.EXTERNAL) return Keys.LOOP_EXTERNAL_CLEAR;
        if (queue.count(EventTypes.CLEAR) > 0) return Keys.LOOP_CLEAR_QUEUED;
        return null;
    }

    /**
     * 主人要求整理记忆:进队列排着,闲下来自己走。
     *
     * @param focus 摘要要特别留意的;没有是 {@code null} 或空串
     * @return 拒绝的理由(语言键);{@code null} = 已排上
     */
    public String requestCompact(String focus) {
        String problem = compactProblem();
        if (problem != null) {
            Constants.LOG.info("[numen-mind#{}] manual compact refused: {}", companion, problem);
            return problem;
        }
        loop.produce(List.of(new EventQueue.Entry(EventTypes.COMPACT, EventTypes.controlText(Keys.LOOP_COMPACT, focus),
                System.currentTimeMillis(), false)));
        return null;
    }

    /** 主人要求清空上下文,走法同 {@link #requestCompact}。 */
    public String requestClearContext() {
        String problem = clearProblem();
        if (problem != null) {
            Constants.LOG.info("[numen-mind#{}] manual clear refused: {}", companion, problem);
            return problem;
        }
        loop.produce(List.of(new EventQueue.Entry(EventTypes.CLEAR, Keys.LOOP_CLEAR, System.currentTimeMillis(), false)));
        return null;
    }

    // ---- 她的记忆:导出与清空 ----

    /** 她的对话记录(向服务端要,一行一条 JSON)与札记打成的 zip。札记在她的写车道上读,所以排在前面已交的写之后。 */
    public CompletableFuture<byte[]> exportMemory() {
        return parts.seat().readConversation(companion).thenCombine(parts.seat().allMemories(companion), (conversationText, all) -> {
            try {
                return MemoryExport.zip(conversationText, all);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    /**
     * 主人清空她的记忆:札记、长期目标都删掉,对话从一个新的会话重新开始(旧的一份留在服务器上),然后如实告诉她——这条进她的上下文,
     * 她下一次开口之前就读到。她正在想事情的时候不清,等她停下来。
     *
     * @return 拒绝的理由(语言键);{@code null} = 清了
     */
    public String wipeMemory() {
        String problem = clearProblem();
        if (problem == null && loop.phase() != null) {
            problem = Keys.LOOP_WIPE_BUSY;
        }
        if (problem != null) {
            Constants.LOG.info("[numen-mind#{}] memory wipe refused: {}", companion, problem);
            return problem;
        }
        goals.clear(null);
        notes.clear();
        requestClearContext();   // 上下文走清空的控制条目:清空就是换一个新的会话
        tell(WIPED_NOTICE);
        Constants.LOG.info("[numen-mind#{}] memory wiped by the owner", companion);
        return null;
    }

    /** 往她的收件箱放一条不叫醒她的知会(服务器消息);她下一次开口前读到。 */
    private void tell(String text) {
        loop.produce(List.of(NumenEvents.entry(clock.dayTime, EventTypes.SERVER_MESSAGE, null, text,
                System.currentTimeMillis(), false)));
    }

    /** 主人在札记里新增或改了一条:如实告诉她,免得她按旧的印象再写一遍。 */
    public void ownerWroteNote(NoteBook.Note note, boolean replaced) {
        tell("Your owner " + (replaced ? "changed your note " : "added a note of yours, ") + note.name() + ": "
                + note.description() + ". It is their decision; go by your notes as they are now.");
        Constants.LOG.info("[numen-mind#{}] the owner {} the note {}", companion, replaced ? "changed" : "added", note.name());
    }

    /** 主人删了她一条札记:告诉她,她不该再把它写回去。 */
    public void ownerForgotNote(NoteBook.Header note) {
        tell("Your owner deleted your note " + note.name() + " (" + note.description()
                + "). It is their decision; do not write it back.");
        Constants.LOG.info("[numen-mind#{}] the owner deleted the note {}", companion, note.name());
    }

    /** 清空之后她读到的第一件事。 */
    private static final String WIPED_NOTICE =
            "Your owner wiped your memory: the conversation record, your notes and your long-term goal are all gone. "
                    + "You do not remember what you talked about or did before. It is their decision; ask them if you need to.";

    // ---- 绑定 ----

    /**
     * 换她的一项绑定({@code null} = 不绑),落盘在她的家里。
     * <ul>
     *   <li>模型档案:下一次请求生效;因端点不可用停着的会再试一次;</li>
     *   <li>人设:下一轮系统提示现取正文,不打断在飞的请求,再往聊天流插一条分隔记号;</li>
     *   <li>声线:界面读状态,客户端据此朗读。</li>
     * </ul>
     */
    public void bind(Slot slot, EntryId id) {
        boolean changed = !Objects.equals(bound(slot), id);
        bindings = bindings.with(slot, id);
        persistBinding();
        Constants.LOG.info("[numen-mind#{}] {} entry set to {}", companion, slot.wire(), id == null ? "(none)" : id);
        switch (slot) {
            case PROVIDER -> loop.bindingChanged();   // 再绑同一份也要再试:可能是补上了 key
            case PERSONA -> {
                if (changed && seated) {
                    convo.attach(Rows.PERSONA_CHANGED, new JsonObject());
                }
            }
            case VOICE -> { }
        }
    }

    /** 这一种她挂着哪几条(库里找不到的也在名单上)。 */
    public List<EntryId> mounted(Mount mount) {
        return bindings.mounted(mount);
    }

    /**
     * 换她这一种挂着的名单({@code ids} 是换完的整张),落盘在她的家里;下一轮系统提示就是新的。她坐着座位时如实告诉她多了哪几个、
     * 少了哪几个(一条不叫醒她的知会,和主人改她的札记同一条路),对话中途她也知道,记录里看得出是什么时候变的。
     */
    public void mount(Mount mount, List<EntryId> ids) {
        List<EntryId> was = mounted(mount);
        List<EntryId> added = ids.stream().filter(id -> !was.contains(id)).distinct().toList();
        List<EntryId> removed = was.stream().filter(id -> !ids.contains(id)).toList();
        if (added.isEmpty() && removed.isEmpty()) {
            return;
        }
        bindings = bindings.mounting(mount, ids.stream().distinct().toList());
        persistBinding();
        Constants.LOG.info("[numen-mind#{}] {} mounted +{} -{}", companion, mount.wire(), added, removed);
        if (seated) {
            tell(mount.told(names(mount, added), names(mount, removed)));
        }
    }

    /** 给她看的名字:库里那一条的名字(技能就是 {@code name:});库里找不到的写 id。 */
    private List<String> names(Mount mount, List<EntryId> ids) {
        Library library = parts.libraries().apply(mount.kind());
        return ids.stream().map(id -> {
            Library.Entry entry = library.findAny(id);
            return entry == null ? id.toString() : entry.name();
        }).toList();
    }

    private String personaText() {
        EntryId persona = bound(Slot.PERSONA);
        return persona == null ? null : parts.persona().apply(persona);
    }

    // ---- 报告 ----

    /** 一次 run 的开收报给服务端,它把它告诉插件({@code RUN_STARTED}、{@code RUN_ENDED})。 */
    private void reportRun(LoopEvent event) {
        if (event instanceof LoopEvent.RunStarted started) {
            parts.seat().runStarted(companion, started.runId());
        } else if (event instanceof LoopEvent.RunEnded ended) {
            var selected = ended.end();
            if (selected instanceof RunEnd.Done) {
                parts.seat().runEnded(companion, ended.runId(), "DONE", "");
            } else if (selected instanceof RunEnd.Failed failed) {
                parts.seat().runEnded(companion, ended.runId(), "FAILED", failed.cause().code());
            } else if (selected instanceof RunEnd.Halted halted) {
                parts.seat().runEnded(companion, ended.runId(), "HALTED", halted.reason().code());
            }
        }
    }

    // ---- 轨迹 ----

    /** 这一轮记进轨迹的其余字段:出处、档位、阶段、目标、队里有几条、发出去的那份运行期状态原文(身体的样子就在它里面)。 */
    private JsonObject turnBody(LlmEndpoint endpoint, String xml) {
        JsonObject o = new JsonObject();
        o.addProperty("model", endpoint.model().id());
        o.addProperty("thinking", endpoint.options().thinking().id());
        LoopStatus status = loop.status();
        o.addProperty("phase", status.phase() == null ? "IDLE" : status.phase().name());
        GoalState goal = goals.goal();
        o.addProperty("goal", goal == null ? "" : goal.objective());
        o.addProperty("inbox", queue.size());
        o.addProperty("runtime", xml);
        return o;
    }

    /** 她手边的图:工具结果里的图的字节放在这里,发请求前按编号取。 */
    public PictureCache pictures() {
        return pictures;
    }

    /** 这一只的轨迹记录;这个进程不记轨迹时是 {@code null}。评测与读轨迹的用例按它找文件。 */
    public TraceRecorder trace() {
        return trace;
    }

    // ---- 内核的端口 ----

    /** 模型那一侧:一轮开头取她此刻的样子、组装请求、问 {@link Mind}、把回调切回主线程。 */
    private final class Model implements ModelPort {

        @Override
        public Cause unavailable() {
            return parts.mind().unavailable(bound(Slot.PROVIDER));
        }

        /** 一轮开头 {@code state/get} 一次:这一轮第一次请求带的样子是此刻的。座位没了就是主人离开了。 */
        @Override
        public void prepare(long runId, CancelToken cancel, Runnable ready) {
            parts.seat().state(companion).whenComplete((sitting, failed) -> parts.main().execute(() -> {
                if (cancel.isCancelled()) {
                    return;
                }
                if (failed != null) {
                    Constants.LOG.warn("[numen-mind#{}] could not read her state, so this run does not start: {}",
                            companion, failed.toString());
                    loop.halt(HaltReason.DISCONNECT);
                    return;
                }
                generation = sitting.generation();
                stateArrived(sitting.state());
                ready.run();
            }));
        }

        @Override
        public ModelRequest turnRequest(long runId, int n) {
            LlmEndpoint endpoint = parts.mind().endpoint(bound(Slot.PROVIDER));
            // xml 只算一次:记下来的必须就是发出去的那一份
            String xml = body.xml();
            // 型号不收图就不发结果带图的工具:发了她也用不上它的结果
            List<NumenTool> offered = parts.tools().all().stream()
                    .filter(tool -> endpoint.model().images() || !tool.returnsPictures()).toList();
            ModelRequest request = AgentRequestContext.turn(convo.snapshot(), xml, personaText(), catalog,
                    skills.formatList(), offered, pictures);
            if (trace != null) {
                trace.turn(runId, n, turnBody(endpoint, xml));
            }
            return request;
        }

        @Override
        public void call(ModelRequest request, CancelToken cancel, Consumer<Delta> onDelta,
                         Consumer<ModelOutcome> onDone) {
            parts.mind().ask(bound(Slot.PROVIDER), companion, request, cancel,
                    delta -> parts.main().execute(() -> {
                        if (!cancel.isCancelled()) {
                            onDelta.accept(delta);
                        }
                    }),
                    outcome -> parts.main().execute(() -> {
                        if (!cancel.isCancelled()) {
                            onDone.accept(outcome);
                        }
                    }));
        }
    }

    /** 同伴这一侧的现场事实。 */
    private final class Host implements HostPort {

        @Override
        public void send(List<EventQueue.Entry> entries) {
            parts.seat().pushQueue(companion, entries).whenComplete((seqs, failed) -> {
                if (failed != null) {
                    Constants.LOG.warn("[numen-mind#{}] the server could not queue {} input(s): {}", companion, entries.size(),
                            failed.toString());
                }
            });
        }

        @Override
        public long now() {
            return System.currentTimeMillis();
        }

        @Override
        public long dayTime() {
            return clock.dayTime;
        }

        @Override
        public int initiativeLevel() {
            return parts.initiative().getAsInt();
        }

        @Override
        public boolean externallyDriven() {
            return parts.driving().getAsBoolean();
        }

        @Override
        public boolean ownerPresent() {
            return seated;
        }

        /** {@code <memory>} 索引,贴不贴见 {@link MemoryPreamble}。 */
        @Override
        public String injectionPreamble() {
            int unread = unreadContacts;
            String note = unread == 0 ? ""
                    : unread + (unread == 1 ? " contact has" : " contacts have") + " unread messages; ListContacts shows which.";
            return Stream.of(memory.next(), note).filter(part -> !part.isEmpty()).collect(Collectors.joining("\n"));
        }

        @Override
        public String injectionPreamble(List<EventQueue.Entry> batch) {
            if (batch.isEmpty()) return "";
            String preamble = injectionPreamble();
            // 刚贴过索引，不重复。仅在新指令中提示相关条目名，正文仍由她显式读取。
            if (preamble.startsWith("<memory")) return preamble;
            String query = "";
            for (var entry : batch) {
                if (EventTypes.get(entry.type()).ownerWords()) {
                    for (String words : QueryMarkup.queries(entry.text())) query = words;
                }
            }
            if (query.isBlank() && batch.stream().anyMatch(e -> EventTypes.GOAL_DIRECTIVE.equals(e.type()))) {
                GoalState current = goals.goal();
                if (current != null) query = current.objective();
            }
            if (query.isBlank()) return preamble;
            var matches = MemoryRelevance.rank(query, notes.index(), NoteBook.Header::name, NoteBook.Header::description);
            if (matches.isEmpty()) return preamble;
            String names = matches.stream().map(NoteBook.Header::name)
                    .filter(name -> name.matches("[a-z0-9-]{1,64}")).collect(Collectors.joining(", "));
            if (names.isEmpty()) return preamble;
            return (preamble.isEmpty() ? "" : preamble + "\n")
                    + "Possibly related note names (verify before acting, use Memory to recall): " + names;
        }

        @Override
        public boolean backgroundWork() {
            return body.bodyTaskRunning() || tools.programsRunning() > 0;
        }

        @Override
        public LoopStatus.Doing activity() {
            if (questions.pending() != null) {
                return new LoopStatus.Doing(Keys.ACTIVITY_AWAITING_ANSWER, List.of());
            }
            return body.doing(tools.currentToolName(), tools.currentSummary());
        }
    }
}
