package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.memory.NoteBook;
import com.dwinovo.numen.api.records.StreamBook;
import com.dwinovo.numen.api.scene.SceneReply;
import com.dwinovo.numen.api.scene.SceneRequest;
import com.dwinovo.numen.api.task.Schedule;
import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.sdk.ApiSearch;
import com.dwinovo.numen.mcp.rpc.RpcError;
import com.dwinovo.numen.api.program.ClientTransport;
import com.dwinovo.numen.mcp.rpc.RpcException;
import com.dwinovo.numen.mcp.rpc.RpcMessage;
import com.dwinovo.numen.mcp.rpc.RpcPeer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 服务端这头的一条座位连接:一位玩家的客户端对应一个 {@link RpcPeer},座位上的方法({@link SeatMethods})都挂在它上面。
 * 一条连接上可以坐着这位玩家创建的几只同伴的座位,每条消息的 {@code companion} 说是哪一只;没有先 {@code seat/open} 的,
 * 或不是他创建的,一律拒。连接断了({@link #close})就是座位上没人,在等的反向请求以失败收场。
 *
 * <p>线程:{@link #receive} 任何线程(产品里是网络线程);请求的处理在 {@link Seats} 给的执行体上,可以阻塞。
 */
final class SeatConnection {

    final UUID player;
    private final Seats seats;
    private final RpcPeer peer;
    private final RpcPeer.Outbound out;
    /** 这条连接上坐着的座位,按同伴。 */
    private final Map<UUID, Seat> opened = new ConcurrentHashMap<>();
    private volatile boolean closed;

    /**
     * @param wire 把一条消息送到客户端:产品里是网络,单测与没有真客户端的进程里是进程内的管道
     */
    SeatConnection(Seats seats, UUID player, RpcPeer.Outbound wire) {
        this.seats = seats;
        this.player = player;
        this.out = message -> {
            if (closed) {
                throw new IOException("its owner's client disconnected");
            }
            wire.send(message);
        };
        this.peer = new RpcPeer(seats.handlers());
        peer.onRequest(SeatMethods.SEAT_OPEN, this::open);
        peer.onRequest(SeatMethods.CATALOG_GET, in -> seat(in).catalog());
        peer.onRequest(SeatMethods.PROGRAM_RUN, this::run);
        peer.onRequest(SeatMethods.PROGRAM_CUT, in -> {
            seat(in).cut(Params.string(in.params(), "program"), Params.bool(in.params(), "stop_body", false));
            return new JsonObject();
        });
        peer.onRequest(SeatMethods.BODY_STOP, in -> seat(in).stopBody().toJson());
        peer.onRequest(SeatMethods.STATE_GET, this::state);
        peer.onRequest(SeatMethods.API_SEARCH, this::searchApi);
        peer.onNotification(SeatMethods.CONVERSATION_APPEND, this::append);
        peer.onNotification(SeatMethods.CONVERSATION_NEW, this::startConversation);
        peer.onRequest(SeatMethods.CONVERSATION_READ, this::readConversation);
        peer.onRequest(SeatMethods.CONVERSATION_PAGE, this::page);
        peer.onRequest(SeatMethods.CONVERSATION_WATCH, this::watch);
        peer.onNotification(SeatMethods.RUN_STARTED, this::runStarted);
        peer.onNotification(SeatMethods.RUN_ENDED, this::runEnded);
        peer.onNotification(SeatMethods.QUEUE_CONSUME, this::consume);
        peer.onNotification(SeatMethods.MEMORY_PUT, params -> memory(params, "put a memory", (seat, p) ->
                seat.putMemory(this, HerMemory.noteOf(p.getAsJsonObject("memory")))));
        peer.onNotification(SeatMethods.MEMORY_FORGET, params -> memory(params, "forgot a memory of", (seat, p) ->
                seat.forgetMemory(this, p.get("name").getAsString())));
        peer.onNotification(SeatMethods.MEMORY_CLEAR, params -> memory(params, "cleared the memories of", (seat, p) ->
                seat.clearMemory(this)));
        peer.onRequest(SeatMethods.MEMORY_GET, this::getMemory);
        peer.onRequest(SeatMethods.MEMORY_ALL, this::allMemories);
        peer.onRequest(SeatMethods.MEMORY_HANDOVER, this::handoverMemories);
        peer.onRequest(SeatMethods.QUEUE_PUSH, this::pushQueue);
        peer.onRequest(SeatMethods.CONTACTS_LIST, in -> reply(seat(in).listContacts(this)));
        peer.onRequest(SeatMethods.CONTACTS_READ, in -> reply(seat(in).readMessages(this, Params.string(in.params(), "contact"),
                in.params().has("before") ? Params.requiredInteger(in.params(), "before") : null,
                (int) Params.requiredInteger(in.params(), "limit"))));
        peer.onRequest(SeatMethods.CONTACTS_SEND, in -> reply(seat(in).sendMessage(this, Params.string(in.params(), "to"),
                Params.string(in.params(), "message"), Params.bool(in.params(), "everyone", false))));
        peer.onRequest(SeatMethods.PICTURE_PUT, this::putPicture);
        peer.onRequest(SeatMethods.PICTURE_GET, this::getPicture);
        peer.onRequest(SeatMethods.SCENE_GET, this::getScene);
        peer.onRequest(SeatMethods.SCHEDULE_PUT, this::putSchedule);
        peer.onRequest(SeatMethods.SCHEDULE_DELETE, this::deleteSchedule);
        peer.onRequest(SeatMethods.SCHEDULE_HANDOVER, this::handoverSchedules);
        new People(seats, player).register(peer);
    }

    /** 客户端发来一条消息。 */
    void receive(RpcMessage message) {
        peer.receive(message, out);
    }

    /** 连接断了:座位上没人,在等的反向请求失败。 */
    void close() {
        closed = true;
        peer.failPending(new IOException("its owner's client disconnected"));
        opened.values().forEach(seat -> seat.detach(this));
        opened.clear();
    }

    /** 服务器停了:在等的反向请求失败;它坐着的座位随整张座位表一起收掉,不一个个离座(世界已经停了,没有谁要告诉)。 */
    void drop() {
        closed = true;
        peer.failPending(new IOException("the server stopped"));
        opened.clear();
    }

    /** 这条连接不再坐这只同伴的座位(被别的连接顶替)。 */
    void release(UUID companion) {
        opened.remove(companion);
    }

    // ---- 发给客户端 ----

    void send(SeatEvent event, int unreadContacts) {
        JsonObject params = event.toJson();
        params.addProperty("unread_contacts", unreadContacts);
        notify(SeatMethods.EVENTS_NEW, params);
    }

    /**
     * 一段经这条连接起、受理了的程序结束了。
     *
     * @return 送出去了;连接已经断了是 false,结局由调用方存进她的队列
     */
    boolean programEnded(UUID companion, ProgramResult result) {
        JsonObject params = result.toJson();
        params.addProperty("companion", companion.toString());
        try {
            peer.notify(SeatMethods.PROGRAM_ENDED, params, out);
            return true;
        } catch (IOException gone) {
            return false;
        }
    }

    /** 她这一轮为这段聊天里的消息在忙了(或不忙了)。 */
    void working(UUID companion, String chat, boolean on) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.addProperty("chat", chat);
        params.addProperty("working", on);
        notify(SeatMethods.CHATS_WORKING, params);
    }

    /** 订阅了的对话记录里新落盘的行。 */
    void rows(UUID companion, UUID conversation, List<JsonObject> rows) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.addProperty("conversation", conversation.toString());
        params.add("rows", ConversationOpened.array(rows));
        notify(SeatMethods.CONVERSATION_ROWS, params);
    }

    /** 告诉客户端它不再坐这只同伴的座位了。 */
    void lost(UUID companion, String reason) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.addProperty("reason", reason);
        notify(SeatMethods.SEAT_LOST, params);
    }

    /** 队列满了挤掉了这几条。 */
    void dropped(UUID companion, List<Long> seqs) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        seqs.forEach(array::add);
        params.add("seqs", array);
        notify(SeatMethods.EVENTS_DROPPED, params);
    }

    void catalogChanged(UUID companion, String version) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.addProperty("catalog", version);
        notify(SeatMethods.CATALOG_CHANGED, params);
    }

    void notify(String method, JsonObject params) {
        try {
            peer.notify(method, params, out);
        } catch (IOException gone) {
            // 连接已经断了(或消息装不下):客户端重连时 seat/open 带着序号补课,通知本身不重发
            Constants.LOG.debug("[numen-seat] {} to {} not delivered: {}", method, player, gone.toString());
        }
    }

    /** 向这条连接的客户端发一次反向请求;答复在返回的 {@link RpcPeer.Outgoing} 上。 */
    RpcPeer.Outgoing callClient(ClientTransport.Request request) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", request.companion().toString());
        params.addProperty("function", request.function());
        params.add("args", request.arguments());
        return peer.request(SeatMethods.CLIENT_CALL, params, out);
    }

    /** 不再等这次反向请求的答复:告诉客户端撤回,晚到的答复不理。 */
    void cancelCall(RpcPeer.Outgoing call, String why) {
        peer.cancel(call, why, out);
    }

    // ---- 座位上的方法 ----

    private Seat seat(RpcPeer.Incoming in) throws RpcException {
        UUID companion = Params.uuid(in.params(), "companion");
        Seat seat = opened.get(companion);
        if (seat == null) {
            throw SeatErrors.noSeat(companion);
        }
        return seat;
    }

    private JsonElement open(RpcPeer.Incoming in) throws Exception {
        UUID companion = Params.uuid(in.params(), "companion");
        Seat seat = seats.seatFor(this, companion);
        opened.put(companion, seat);
        Opened answer = seat.attach(this).get();
        if (closed) {
            seat.detach(this);   // 就在这时连接断了:座位不留给一条已经没有了的连接
            throw new IOException("its owner's client disconnected");
        }
        return answer.toJson();
    }

    /** 客户端追加了几行:通知在收到它的线程上按顺序处理,行按这个顺序落盘。 */
    private void append(JsonObject params) {
        UUID companion = seatedCompanion(params, "wrote rows of");
        if (companion == null) {
            return;
        }
        try {
            opened.get(companion).append(this, Params.uuid(params, "conversation"),
                    ConversationOpened.objects(params.getAsJsonArray("rows")), consumed(params));
        } catch (RpcException | RuntimeException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped an unreadable append from {}: {}", player, unreadable.toString());
        }
    }

    private void startConversation(JsonObject params) {
        UUID companion = seatedCompanion(params, "started a conversation of");
        if (companion == null) {
            return;
        }
        try {
            opened.get(companion).startConversation(this, Params.uuid(params, "conversation"), consumed(params));
        } catch (RpcException | RuntimeException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped an unreadable conversation start from {}: {}", player, unreadable.toString());
        }
    }

    /** 客户端说这几条队列条目没有伴随任何行就离开了队列。 */
    private void consume(JsonObject params) {
        UUID companion = seatedCompanion(params, "consumed queue entries of");
        if (companion == null) {
            return;
        }
        try {
            opened.get(companion).consume(this, consumed(params));
        } catch (RuntimeException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped an unreadable queue consumption from {}: {}", player, unreadable.toString());
        }
    }

    /** 客户端改了她的记忆:通知在收到它的线程上按顺序处理。 */
    private void memory(JsonObject params, String what, java.util.function.BiConsumer<Seat, JsonObject> change) {
        UUID companion = seatedCompanion(params, what);
        if (companion == null) {
            return;
        }
        try {
            change.accept(opened.get(companion), params);
        } catch (RuntimeException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped an unreadable memory change from {}: {}", player, unreadable.toString());
        }
    }

    private JsonElement getMemory(RpcPeer.Incoming in) throws Exception {
        NoteBook.Note note = seat(in).getMemory(Params.string(in.params(), "name")).get();
        JsonObject answer = new JsonObject();
        if (note != null) {
            answer.add("memory", HerMemory.toJson(note));
        }
        return answer;
    }

    private JsonElement allMemories(RpcPeer.Incoming in) throws Exception {
        com.google.gson.JsonArray all = new com.google.gson.JsonArray();
        seat(in).allMemories().get().forEach(note -> all.add(HerMemory.toJson(note)));
        JsonObject answer = new JsonObject();
        answer.add("memories", all);
        return answer;
    }

    private JsonElement handoverMemories(RpcPeer.Incoming in) throws Exception {
        List<NoteBook.Note> notes = new ArrayList<>();
        in.params().getAsJsonArray("memories").forEach(m -> notes.add(HerMemory.noteOf(m.getAsJsonObject())));
        JsonObject answer = new JsonObject();
        answer.addProperty("taken", seat(in).handoverMemories(this, notes).get());
        return answer;
    }

    /** 存一张图:太大答错误并说多大;编号已有、她没有当前会话是写库失败,和别的写失败一样答错误。 */
    private JsonElement putPicture(RpcPeer.Incoming in) throws Exception {
        Seat seat = seat(in);
        byte[] data;
        try {
            data = java.util.Base64.getDecoder().decode(Params.text(in.params(), "data"));
        } catch (IllegalArgumentException notBase64) {
            throw new RpcException(RpcError.INVALID_PARAMS, "params.data must be base64");
        }
        seat.putPicture(this, Params.string(in.params(), "id"), Params.string(in.params(), "media"), data).get();
        return new JsonObject();
    }

    /** 取一张图,她的主人能取,不要求坐着座位;不是她的就和没有一样,答空对象。 */
    private JsonElement getPicture(RpcPeer.Incoming in) throws Exception {
        UUID companion = Params.uuid(in.params(), "companion");
        String id = Params.string(in.params(), "id");
        requireOwner(companion);
        Optional<StreamBook.Picture> picture = seats.world().database()
                .read(reads -> HerRecord.picture(reads, companion, id)).get();
        JsonObject answer = new JsonObject();
        picture.ifPresent(found -> {
            answer.addProperty("media", found.media());
            answer.addProperty("data", java.util.Base64.getEncoder().encodeToString(found.data()));
        });
        return answer;
    }

    /** 要一份场景:参数不合规与拍不了都是一句写给她读的拒绝,不是错误;身体与世界的事在服务端主线程上办。 */
    private JsonElement getScene(RpcPeer.Incoming in) throws Exception {
        Seat seat = seat(in);
        JsonObject params = in.params();
        SceneRequest request;
        try {
            request = SceneRequest.parse(Params.optionalString(params, "target"), Params.optionalString(params, "view"),
                    params.has("range") && !params.get("range").isJsonNull()
                            ? (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, Params.requiredInteger(params, "range"))) : null);
        } catch (IllegalArgumentException invalid) {
            return new SceneReply.Refused(invalid.getMessage()).toJson();
        }
        return seats.onMain(() -> seats.world().scene(seat.companion, request)).toJson();
    }

    private JsonElement putSchedule(RpcPeer.Incoming in) throws Exception {
        JsonObject answer = new JsonObject();
        try {
            Schedule stored = seat(in).putSchedule(this, Params.optionalString(in.params(), "id"),
                    Params.optionalString(in.params(), "words"), Params.requiredInteger(in.params(), "every"));
            answer.add("schedule", HerSchedules.toJson(stored));
        } catch (IllegalArgumentException refused) {
            answer.addProperty("refused", refused.getMessage());
        }
        return answer;
    }

    private JsonElement deleteSchedule(RpcPeer.Incoming in) throws Exception {
        JsonObject answer = new JsonObject();
        answer.addProperty("existed", seat(in).deleteSchedule(this, Params.string(in.params(), "id")));
        return answer;
    }

    private JsonElement handoverSchedules(RpcPeer.Incoming in) throws Exception {
        Seat seat = seat(in);
        JsonObject answer = new JsonObject();
        answer.addProperty("taken", seat.handoverSchedules(this, HerSchedules.listFrom(in.params().getAsJsonArray("schedules"))));
        answer.add("schedules", HerSchedules.toJson(seat.schedules()));
        return answer;
    }

    /** 请求或通知里 {@code consumed} 写的队列编号;没写是空。 */
    private static List<Long> consumed(JsonObject params) {
        List<Long> seqs = new ArrayList<>();
        if (params.get("consumed") instanceof com.google.gson.JsonArray array) {
            array.forEach(seq -> seqs.add(seq.getAsLong()));
        }
        return seqs;
    }

    /** 客户端交来几条要存进队列的话:类型要是登记过的,正文不能是空。答复存下的编号。 */
    private JsonElement pushQueue(RpcPeer.Incoming in) throws Exception {
        Seat seat = seat(in);
        List<EventQueue.Entry> entries = new ArrayList<>();
        for (com.google.gson.JsonElement element : in.params().getAsJsonArray("entries")) {
            JsonObject json = element.getAsJsonObject();
            EventQueue.Entry entry = EventQueue.Entry.fromJson(json);
            if (!EventTypes.isRegistered(entry.type())) {
                throw new RpcException(RpcError.INVALID_PARAMS, "event kind is not registered: " + entry.type());
            }
            if (entry.text().isBlank()) {
                throw new RpcException(RpcError.INVALID_PARAMS, "an entry needs text");
            }
            entries.add(entry);
        }
        com.google.gson.JsonArray seqs = new com.google.gson.JsonArray();
        seat.push(this, entries).get().forEach(seqs::add);
        JsonObject answer = new JsonObject();
        answer.add("seqs", seqs);
        return answer;
    }

    /** 联系人工具的答复:服务端写好的英文,是结果还是拒绝由 {@code refused} 说。 */
    private static JsonElement reply(java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.contact.Reply> done) throws Exception {
        com.dwinovo.numen.api.contact.Reply reply = done.get();
        JsonObject answer = new JsonObject();
        answer.addProperty(reply.refused() ? "refused" : "text", reply.text());
        answer.addProperty("unread_contacts", reply.unread());
        return answer;
    }

    private JsonElement readConversation(RpcPeer.Incoming in) throws Exception {
        JsonObject o = new JsonObject();
        o.addProperty("text", seat(in).readConversation().get());
        return o;
    }

    /** 她的主人订阅她的对话记录,不要求坐着座位。 */
    private JsonElement watch(RpcPeer.Incoming in) throws Exception {
        UUID companion = Params.uuid(in.params(), "companion");
        requireOwner(companion);
        seats.watch(companion, this);
        return new JsonObject();
    }

    /**
     * 翻一页她的对话记录,不要求坐着座位:她的主人能翻。
     */
    private JsonElement page(RpcPeer.Incoming in) throws Exception {
        UUID companion = Params.uuid(in.params(), "companion");
        String cursor = Params.optionalString(in.params(), "cursor");
        int limit = (int) Math.max(1, Math.min(History.PAGE, Params.integer(in.params(), "limit", History.PAGE)));
        requireOwner(companion);
        return seats.world().database().read(reads -> History.page(reads, companion, cursor, limit)).get().toJson();
    }

    private void requireOwner(UUID companion) throws Exception {
        if (!seats.onMain(() -> seats.world().owns(companion, player))) {
            throw new RpcException(RpcError.INVALID_PARAMS, "you are not the owner of " + companion);
        }
    }

    private JsonElement run(RpcPeer.Incoming in) throws Exception {
        Seat seat = seat(in);
        Optional<ProgramResult> refused = seat.run(this, Params.string(in.params(), "program"),
                Params.requiredInteger(in.params(), "generation"), Params.string(in.params(), "code"),
                Params.string(in.params(), "description"));
        JsonObject o = refused.map(ProgramResult::toJson).orElseGet(JsonObject::new);
        o.addProperty("accepted", refused.isEmpty());
        return o;
    }

    private JsonElement searchApi(RpcPeer.Incoming in) throws Exception {
        Seat seat = seat(in);
        String query = Params.string(in.params(), "query");
        int max = (int) Params.integer(in.params(), "max_results", 0);
        JsonObject o = new JsonObject();
        try {
            o.addProperty("text", ApiSearch.search(query, max, seat.companion));
        } catch (IllegalArgumentException refused) {
            throw new RpcException(RpcError.INVALID_PARAMS, refused.getMessage());
        }
        return o;
    }

    private JsonElement state(RpcPeer.Incoming in) throws Exception {
        Seat seat = seat(in);
        JsonObject o = new JsonObject();
        seats.onMain(() -> {
            o.addProperty("generation", seats.generation(seat.companion));
            seats.world().state(seat.companion).toJson().asMap().forEach(o::add);
            return null;
        });
        return o;
    }

    /** 客户端报:一次 run 开始了。服务端主线程上,按报来的先后,告诉插件({@code RUN_STARTED})。 */
    private void runStarted(JsonObject params) {
        UUID companion = seatedCompanion(params);
        if (companion != null) {
            long run = params.get("run").getAsLong();
            seats.world().main().execute(() -> com.dwinovo.numen.api.entity.CompanionEvents.fire(
                    com.dwinovo.numen.api.CompanionEvent.RUN_STARTED,
                    new com.dwinovo.numen.api.CompanionEvent.RunStarted(companion, run)));
        }
    }

    /** 客户端报:一次 run 收了。同 {@link #runStarted}。 */
    private void runEnded(JsonObject params) {
        UUID companion = seatedCompanion(params);
        if (companion != null) {
            long run = params.get("run").getAsLong();
            com.dwinovo.numen.api.CompanionEvent.Outcome outcome;
            try {
                outcome = com.dwinovo.numen.api.CompanionEvent.Outcome.valueOf(params.get("outcome").getAsString());
            } catch (IllegalArgumentException unknown) {
                Constants.LOG.warn("[numen-seat] {} reported an unknown run outcome {}", player, params.get("outcome"));
                return;
            }
            String reason = params.has("reason") ? params.get("reason").getAsString() : "";
            opened.get(companion).turnEnded();
            seats.world().main().execute(() -> com.dwinovo.numen.api.entity.CompanionEvents.fire(
                    com.dwinovo.numen.api.CompanionEvent.RUN_ENDED,
                    new com.dwinovo.numen.api.CompanionEvent.RunEnded(companion, run, outcome, reason)));
        }
    }

    /** 通知里的那只同伴,如果这条连接坐着她的座位;不是就记一行、不理。 */
    private UUID seatedCompanion(JsonObject params) {
        return seatedCompanion(params, "reported a run of");
    }

    private UUID seatedCompanion(JsonObject params, String what) {
        try {
            UUID companion = UUID.fromString(params.get("companion").getAsString());
            if (opened.containsKey(companion)) {
                return companion;
            }
            Constants.LOG.debug("[numen-seat] {} {} {}, whose seat it does not sit at", player, what, companion);
        } catch (RuntimeException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped an unreadable run report from {}: {}", player, unreadable.toString());
        }
        return null;
    }
}
