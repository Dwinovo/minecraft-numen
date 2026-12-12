package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.client.agent.ContactData.Chat;
import com.dwinovo.numen.api.client.agent.ContactData.Line;
import com.dwinovo.numen.api.client.agent.ContactData.Request;
import com.dwinovo.numen.api.client.agent.ContactData.Who;
import com.dwinovo.numen.api.seat.SeatClient;
import com.dwinovo.numen.api.seat.SeatMethods;
import com.dwinovo.numen.api.social.Party;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 这位玩家的客户端上聊天、群与申请的样子:服务端推来的与答来的在这里镜像,面板读它画。聊天列表与申请的名单整份换(服务端说
 * {@code chats/changed}、{@code requests/changed} 就重新要一份,新消息、自己的已读动了也一样),每段聊天的消息按需翻页取回、之后推来的新消息接在后面,
 * 各方读到哪(列表里带着,之后由推送往前推)、哪些同伴在为哪段聊天忙都照服务端推的。**不做乐观更新**:每个请求发出去,状态只在服务端的答复与推送到了之后才变。
 * 做的事一律是服务端判:被拒绝的请求以带原因代码的失败收场({@link #refusal}),这里不预判。
 *
 * <p>一个连接一份({@link SeatClient} 断了,这一份就丢,见 {@code ClientSeats});线程:状态只在 {@code main}(客户端主线程)上动,读也在那里;
 * 请求的方法在 {@code main} 上调,返回的 future 在连接的线程上完成,状态那时已经换好。
 */
public final class ClientContacts {

    /** 一段聊天已取回的消息。 */
    private static final class Timeline {
        final TreeMap<Long, Line> lines = new TreeMap<>();
        boolean more = true;
        boolean loaded;
        CompletableFuture<Void> loading;
    }

    /**
     * 一份整份换的东西的取法:取的时候又要取,就在这一次落定之后再取一次(合并成一次),所以同一时刻只有一个请求在路上,答复不会错序。
     */
    private final class Refresh {
        private final Supplier<CompletableFuture<JsonObject>> fetch;
        private final Consumer<JsonObject> apply;
        private CompletableFuture<Void> current;
        private CompletableFuture<Void> next;

        Refresh(Supplier<CompletableFuture<JsonObject>> fetch, Consumer<JsonObject> apply) {
            this.fetch = fetch;
            this.apply = apply;
        }

        /** 要一份新的;返回的 future 在一份比这次调用晚发出的答复换进状态之后完成。 */
        CompletableFuture<Void> run() {
            if (current == null) {
                current = start();
                return current;
            }
            if (next == null) {
                next = new CompletableFuture<>();
            }
            return next;
        }

        private CompletableFuture<Void> start() {
            CompletableFuture<Void> round = new CompletableFuture<>();
            fetch.get().whenComplete((answer, failed) -> main.execute(() -> {
                CompletableFuture<Void> following = next;
                next = null;
                current = null;
                if (failed != null) {
                    round.completeExceptionally(failed);
                } else if (closed) {
                    round.complete(null);
                } else {
                    try {
                        apply.accept(answer);
                        round.complete(null);
                    } catch (RuntimeException unreadable) {
                        round.completeExceptionally(unreadable);
                    }
                    changed();
                }
                if (following != null) {
                    current = start();
                    current.whenComplete((done, again) -> {
                        if (again != null) {
                            following.completeExceptionally(again);
                        } else {
                            following.complete(null);
                        }
                    });
                }
            }));
            return round;
        }
    }

    private final UUID me;
    private final SeatClient client;
    private final Executor main;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Refresh chatsRefresh;
    private final Refresh requestsRefresh;

    private List<Chat> chats = List.of();
    private boolean chatsLoaded;
    private final Map<String, Timeline> timelines = new HashMap<>();
    private final Map<String, Map<Party, Long>> reads = new HashMap<>();
    private final Map<String, Set<UUID>> working = new HashMap<>();
    private List<Request> awaiting = List.of();
    private List<Request> started = List.of();
    private boolean requestsLoaded;
    private boolean closed;

    /**
     * @param me     这台客户端的玩家;自己的已读动了要重新列(未读数变了)
     * @param client 到服务器的连接
     * @param main   客户端主线程
     */
    public ClientContacts(UUID me, SeatClient client, Executor main) {
        this.me = me;
        this.client = client;
        this.main = main;
        this.chatsRefresh = new Refresh(() -> client.ask(SeatMethods.CHATS_LIST, new JsonObject()), this::chatsArrived);
        this.requestsRefresh = new Refresh(() -> client.ask(SeatMethods.REQUESTS_LIST, new JsonObject()), this::requestsArrived);
        client.listen(SeatMethods.CHATS_MESSAGE, params -> hear(params, this::messageArrived));
        client.listen(SeatMethods.CHATS_CHANGED, params -> hear(params, ignored -> chatsRefresh.run()));
        client.listen(SeatMethods.CHATS_READ, params -> hear(params, this::readArrived));
        client.listen(SeatMethods.REQUESTS_CHANGED, params -> hear(params, ignored -> requestsRefresh.run()));
        client.onWorking((companion, chat, on) -> main.execute(() -> workingArrived(companion, chat, on)));
    }

    /** 连接建好之后要来第一份:聊天列表与申请。 */
    public void start() {
        chatsRefresh.run();
        requestsRefresh.run();
    }

    /** 断线:这一份不再算数,晚到的答复与推送都不理。 */
    public void close() {
        closed = true;
        chats = List.of();
        chatsLoaded = false;
        timelines.clear();
        reads.clear();
        working.clear();
        awaiting = List.of();
        started = List.of();
        requestsLoaded = false;
        listeners.clear();
    }

    // ---- 读 ----

    public boolean chatsLoaded() {
        return chatsLoaded;
    }

    /** 他看得到的每一段聊天,按服务端给的顺序(聊天编号)。 */
    public List<Chat> chats() {
        return chats;
    }

    public Optional<Chat> chat(String id) {
        return chats.stream().filter(chat -> chat.id().equals(id)).findFirst();
    }

    /** 这段聊天已取回的消息,升序;没取过是空。 */
    public List<Line> lines(String chat) {
        Timeline timeline = timelines.get(chat);
        return timeline == null ? List.of() : List.copyOf(timeline.lines.values());
    }

    /** 这段聊天的最新一页取回来过了。 */
    public boolean pageLoaded(String chat) {
        Timeline timeline = timelines.get(chat);
        return timeline != null && timeline.loaded;
    }

    /** 比已取回的更早的还有;取都没取过时也是"有"。 */
    public boolean hasOlder(String chat) {
        Timeline timeline = timelines.get(chat);
        return timeline == null || timeline.more;
    }

    /** 一方在这段聊天里读到哪:聊天列表里带着,之后跟着服务端推的往前走。 */
    public OptionalLong readPosition(String chat, Party party) {
        Long seq = reads.getOrDefault(chat, Map.of()).get(party);
        return seq == null ? OptionalLong.empty() : OptionalLong.of(seq);
    }

    /** 此刻在为这段聊天里的消息忙着的同伴。 */
    public Set<UUID> working(String chat) {
        return Set.copyOf(working.getOrDefault(chat, Set.of()));
    }

    public boolean requestsLoaded() {
        return requestsLoaded;
    }

    /** 等他点头的申请。 */
    public List<Request> awaiting() {
        return awaiting;
    }

    /** 他发起、还没成的申请。 */
    public List<Request> started() {
        return started;
    }

    /** 听"有东西变了"(列表、消息、已读、忙的同伴、申请任何一样);在主线程上调,返回的是不再听的那一下。 */
    public Runnable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** 一次失败是不是被服务端拒绝了;是,就是拒绝的原因代码。 */
    public static Optional<String> refusal(Throwable failed) {
        return SeatClient.refusal(failed);
    }

    // ---- 请求 ----

    /** 重新要聊天列表。 */
    public CompletableFuture<Void> listChats() {
        return chatsRefresh.run();
    }

    /** 重新要申请的名单。 */
    public CompletableFuture<Void> listRequests() {
        return requestsRefresh.run();
    }

    /**
     * 取这段聊天的一页:还没取过取最新一页,取过了取比手里最早的那条更早的一页(服务端按看得到这段聊天的人放行)。
     * 已经在取就还是那一次。
     */
    public CompletableFuture<Void> loadPage(String chat, int limit) {
        Timeline timeline = timelines.computeIfAbsent(chat, id -> new Timeline());
        if (timeline.loading != null) {
            return timeline.loading;
        }
        JsonObject params = new JsonObject();
        params.addProperty("chat", chat);
        if (!timeline.lines.isEmpty()) {
            params.addProperty("before", timeline.lines.firstKey());
        }
        params.addProperty("limit", limit);
        CompletableFuture<Void> loading = new CompletableFuture<>();
        timeline.loading = loading;
        client.ask(SeatMethods.CHATS_PAGE, params).whenComplete((answer, failed) -> main.execute(() -> {
            timeline.loading = null;
            if (failed != null) {
                if (!closed) {
                    timelines.remove(chat, timeline);
                }
                loading.completeExceptionally(failed);
                return;
            }
            if (!closed) {
                ContactData.Page page = ContactData.Page.of(answer);
                page.lines().forEach(line -> timeline.lines.put(line.seq(), line));
                timeline.more = page.more();
                timeline.loaded = true;
                changed();
            }
            loading.complete(null);
        }));
        return loading;
    }

    /** 他在这段聊天里说一句;{@code mentions} 是点名的各方(客户端自己定,服务端不解析正文)。答复这条消息的编号。 */
    public CompletableFuture<Long> send(String chat, String text, boolean everyone, List<Party> mentions) {
        JsonObject params = new JsonObject();
        params.addProperty("chat", chat);
        params.addProperty("text", text);
        params.addProperty("everyone", everyone);
        JsonArray array = new JsonArray();
        mentions.forEach(party -> array.add(party(party)));
        params.add("mentions", array);
        return client.ask(SeatMethods.CHATS_SEND, params).thenApply(answer -> answer.get("seq").getAsLong());
    }

    /** 他把自己的已读标到 {@code seq}(只往前)。答复现在读到哪。 */
    public CompletableFuture<Long> markRead(String chat, long seq) {
        JsonObject params = new JsonObject();
        params.addProperty("chat", chat);
        params.addProperty("seq", seq);
        return client.ask(SeatMethods.CHATS_READ, params).thenApply(answer -> answer.get("read").getAsLong());
    }

    /** 撤掉一个联系人(两方的聊天)。 */
    public CompletableFuture<Void> removeContact(String chat) {
        return done(SeatMethods.CHATS_REMOVE, chatParams(chat));
    }

    /** 替他的一只同伴加联系人;答复还在等的申请,当场成了是空。 */
    public CompletableFuture<Optional<Request>> contact(UUID companion, Party other) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.add("other", party(other));
        return pending(SeatMethods.REQUESTS_CONTACT, params);
    }

    public CompletableFuture<Optional<Request>> accept(String request) {
        return pending(SeatMethods.REQUESTS_ACCEPT, idParams(request));
    }

    public CompletableFuture<Void> decline(String request) {
        return done(SeatMethods.REQUESTS_DECLINE, idParams(request));
    }

    public CompletableFuture<Void> cancel(String request) {
        return done(SeatMethods.REQUESTS_CANCEL, idParams(request));
    }

    /** 建群;答复群的编号。 */
    public CompletableFuture<String> createGroup(String name) {
        JsonObject params = new JsonObject();
        params.addProperty("name", name);
        return client.ask(SeatMethods.GROUPS_CREATE, params).thenApply(answer -> answer.get("chat").getAsString());
    }

    /** 拉一个人进群;答复还在等的申请,当场成了是空。 */
    public CompletableFuture<Optional<Request>> invite(String chat, UUID person) {
        JsonObject params = chatParams(chat);
        params.addProperty("person", person.toString());
        return pending(SeatMethods.GROUPS_INVITE, params);
    }

    /** 带他的同伴进群;答复同 {@link #invite}。 */
    public CompletableFuture<Optional<Request>> bring(String chat, UUID companion) {
        JsonObject params = chatParams(chat);
        params.addProperty("companion", companion.toString());
        return pending(SeatMethods.GROUPS_BRING, params);
    }

    public CompletableFuture<Void> leave(String chat) {
        return done(SeatMethods.GROUPS_LEAVE, chatParams(chat));
    }

    public CompletableFuture<Void> removeFromGroup(String chat, Party target) {
        JsonObject params = chatParams(chat);
        params.add("target", party(target));
        return done(SeatMethods.GROUPS_REMOVE, params);
    }

    public CompletableFuture<Void> transfer(String chat, UUID to) {
        JsonObject params = chatParams(chat);
        params.addProperty("to", to.toString());
        return done(SeatMethods.GROUPS_TRANSFER, params);
    }

    /**
     * 改群的设置,给了哪几项改哪几项({@code null} 是不改)。
     *
     * @param responder {@code mode} 是 {@code everyone}、{@code mentions}、{@code lead};{@code lead} 只在 lead 时给
     */
    public CompletableFuture<Void> settings(String chat, String name, ContactData.Responder responder, Boolean approval) {
        JsonObject params = chatParams(chat);
        if (name != null) {
            params.addProperty("name", name);
        }
        if (responder != null) {
            JsonObject one = new JsonObject();
            one.addProperty("mode", responder.mode());
            if (responder.lead() != null) {
                one.addProperty("lead", responder.lead());
            }
            params.add("responder", one);
        }
        if (approval != null) {
            params.addProperty("approval", approval);
        }
        return done(SeatMethods.GROUPS_SETTINGS, params);
    }

    public CompletableFuture<Void> dissolve(String chat) {
        return done(SeatMethods.GROUPS_DISSOLVE, chatParams(chat));
    }

    /** 服务器按这个名字认识的人(在线的与记着的)。 */
    public CompletableFuture<List<Who>> find(String name) {
        JsonObject params = new JsonObject();
        params.addProperty("name", name);
        return client.ask(SeatMethods.PEOPLE_FIND, params).thenApply(answer -> Who.list(answer.getAsJsonArray("people")));
    }

    // ---- 服务端推来的与答来的,换进状态(主线程) ----

    private void chatsArrived(JsonObject answer) {
        List<Chat> listed = new ArrayList<>();
        answer.getAsJsonArray("chats").forEach(one -> listed.add(Chat.of(one.getAsJsonObject())));
        chats = List.copyOf(listed);
        chatsLoaded = true;
        // 读到哪只往前:列表答复比一条更新的推送晚到时,不能把已经知道的退回去
        chats.forEach(chat -> chat.reads().forEach((party, read) ->
                reads.computeIfAbsent(chat.id(), id -> new HashMap<>()).merge(party, read, Math::max)));
        Set<String> alive = new HashSet<>();
        chats.forEach(chat -> alive.add(chat.id()));
        timelines.keySet().retainAll(alive);
        reads.keySet().retainAll(alive);
        working.keySet().retainAll(alive);
    }

    private void requestsArrived(JsonObject answer) {
        awaiting = Request.list(answer.get("awaiting"));
        started = Request.list(answer.get("started"));
        requestsLoaded = true;
    }

    private void messageArrived(JsonObject params) {
        Timeline timeline = timelines.get(params.get("chat").getAsString());
        if (timeline != null) {
            Line line = Line.of(params.getAsJsonObject("message"));
            timeline.lines.put(line.seq(), line);
        }
        // 未读数与最后一条的编号是聊天列表上的:整份重要
        chatsRefresh.run();
        changed();
    }

    private void readArrived(JsonObject params) {
        Who who = Who.of(params.getAsJsonObject("party"));
        reads.computeIfAbsent(params.get("chat").getAsString(), id -> new HashMap<>())
                .merge(who.party(), params.get("seq").getAsLong(), Math::max);
        if (who.party().equals(Party.person(me.toString()))) {
            chatsRefresh.run();
        }
        changed();
    }

    private void workingArrived(UUID companion, String chat, boolean on) {
        if (closed) {
            return;
        }
        if (on) {
            working.computeIfAbsent(chat, id -> new HashSet<>()).add(companion);
        } else if (working.containsKey(chat)) {
            working.get(chat).remove(companion);
        }
        changed();
    }

    /** 服务端推来一条通知:到主线程上读、换进状态;读不懂的记一行丢掉。 */
    private void hear(JsonObject params, Consumer<JsonObject> arrived) {
        main.execute(() -> {
            if (closed) {
                return;
            }
            try {
                arrived.accept(params);
            } catch (RuntimeException unreadable) {
                Constants.LOG.warn("[numen-contacts] dropped an unreadable notice: {}", unreadable.toString());
            }
        });
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }

    // ---- 线上的写法 ----

    private CompletableFuture<Void> done(String method, JsonObject params) {
        return client.ask(method, params).thenApply(answer -> null);
    }

    private CompletableFuture<Optional<Request>> pending(String method, JsonObject params) {
        return client.ask(method, params).thenApply(answer -> answer.has("request")
                ? Optional.of(Request.of(answer.getAsJsonObject("request"))) : Optional.empty());
    }

    private static JsonObject chatParams(String chat) {
        JsonObject params = new JsonObject();
        params.addProperty("chat", chat);
        return params;
    }

    private static JsonObject idParams(String id) {
        JsonObject params = new JsonObject();
        params.addProperty("id", id);
        return params;
    }

    private static JsonObject party(Party party) {
        JsonObject o = new JsonObject();
        o.addProperty("kind", party.isCompanion() ? "companion" : "person");
        o.addProperty("id", party.id());
        return o;
    }
}
