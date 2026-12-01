package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.contact.Contacts;
import com.dwinovo.numen.api.contact.Refusals;
import com.dwinovo.numen.api.contact.Roster;
import com.dwinovo.numen.api.records.PeopleBook;
import com.dwinovo.numen.api.social.Action;
import com.dwinovo.numen.api.social.Party;
import com.dwinovo.numen.api.social.Refusal;
import com.dwinovo.numen.api.social.Requests;
import com.dwinovo.numen.api.social.Responder;
import com.dwinovo.numen.mcp.rpc.RpcError;
import com.dwinovo.numen.mcp.rpc.RpcException;
import com.dwinovo.numen.mcp.rpc.RpcPeer;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * 一位玩家的客户端对聊天、群与申请的那一组请求({@link SeatMethods#CHATS_LIST} 一族),挂在他的连接上。不要座位:做事的永远是这条连接自己的玩家,
 * 参数里没有"谁在做"。每个请求都是 {@link Contacts} 的一个入口——能不能做由 {@code social} 判,拒绝回给客户端的是原因代码({@link SeatErrors#REFUSED})。
 * 名册在主线程上取:先取一份认得出同伴主人的(事务用),答复里要写名字时再按用到的各方取一份有名字的。
 *
 * <p>线程:处理线程,可以阻塞。
 */
final class People {

    private final Seats seats;
    private final String me;

    People(Seats seats, UUID player) {
        this.seats = seats;
        this.me = player.toString();
    }

    void register(RpcPeer peer) {
        peer.onRequest(SeatMethods.CHATS_LIST, in -> chats());
        peer.onRequest(SeatMethods.CHATS_PAGE, this::page);
        peer.onRequest(SeatMethods.CHATS_SEND, this::send);
        peer.onRequest(SeatMethods.CHATS_READ, this::read);
        peer.onRequest(SeatMethods.CHATS_REMOVE, in -> done(Contacts.removeContact(database(), owners(), seats.notices(),
                Params.string(in.params(), "chat"), me)));
        peer.onRequest(SeatMethods.REQUESTS_LIST, in -> requests());
        peer.onRequest(SeatMethods.REQUESTS_CONTACT, in -> opened(new Action.MakeContacts(
                Party.companion(Params.uuid(in.params(), "companion").toString()), party(in.params(), "other"))));
        peer.onRequest(SeatMethods.REQUESTS_ACCEPT, this::accept);
        peer.onRequest(SeatMethods.REQUESTS_DECLINE, in -> done(Contacts.decline(database(), owners(), seats.notices(),
                Params.string(in.params(), "id"), me)));
        peer.onRequest(SeatMethods.REQUESTS_CANCEL, in -> done(Contacts.cancel(database(), owners(), seats.notices(),
                Params.string(in.params(), "id"), me)));
        peer.onRequest(SeatMethods.GROUPS_CREATE, in -> {
            JsonObject answer = new JsonObject();
            answer.addProperty("chat", await(Contacts.createGroup(database(), owners(), seats.notices(), me,
                    Params.text(in.params(), "name"))));
            return answer;
        });
        peer.onRequest(SeatMethods.GROUPS_INVITE, in -> opened(new Action.InviteToGroup(Params.string(in.params(), "chat"),
                Params.uuid(in.params(), "person").toString())));
        peer.onRequest(SeatMethods.GROUPS_BRING, in -> opened(new Action.BringCompanion(Params.string(in.params(), "chat"),
                Params.uuid(in.params(), "companion").toString())));
        peer.onRequest(SeatMethods.GROUPS_LEAVE, in -> done(Contacts.leave(database(), owners(), seats.notices(),
                Params.string(in.params(), "chat"), me)));
        peer.onRequest(SeatMethods.GROUPS_REMOVE, in -> done(Contacts.remove(database(), owners(), seats.notices(),
                Params.string(in.params(), "chat"), me, party(in.params(), "target"))));
        peer.onRequest(SeatMethods.GROUPS_TRANSFER, in -> done(Contacts.transfer(database(), owners(), seats.notices(),
                Params.string(in.params(), "chat"), me, Params.uuid(in.params(), "to").toString())));
        peer.onRequest(SeatMethods.GROUPS_SETTINGS, this::settings);
        peer.onRequest(SeatMethods.GROUPS_DISSOLVE, in -> done(Contacts.dissolve(database(), owners(), seats.notices(),
                Params.string(in.params(), "chat"), me)));
        peer.onRequest(SeatMethods.PEOPLE_FIND, this::find);
    }

    // ---- 聊天 ----

    private JsonElement chats() throws Exception {
        List<Contacts.Listed> listed = await(Contacts.chatsOf(database(), owners(), me));
        Roster roster = named(listed.stream().flatMap(one -> PeopleJson.parties(one).stream()).toList());
        JsonArray chats = new JsonArray();
        listed.forEach(one -> chats.add(PeopleJson.chat(roster, one)));
        JsonObject answer = new JsonObject();
        answer.add("chats", chats);
        return answer;
    }

    private JsonElement page(RpcPeer.Incoming in) throws Exception {
        Contacts.Page page = await(Contacts.page(database(), owners(), me, Params.string(in.params(), "chat"),
                in.params().has("before") ? Params.requiredInteger(in.params(), "before") : null,
                (int) Math.min(Integer.MAX_VALUE, Params.requiredInteger(in.params(), "limit"))));
        Roster roster = named(page.messages().stream().flatMap(message -> PeopleJson.parties(message).stream()).toList());
        JsonArray messages = new JsonArray();
        page.messages().forEach(message -> messages.add(PeopleJson.message(roster, message)));
        JsonObject answer = new JsonObject();
        answer.add("messages", messages);
        answer.addProperty("more", page.more());
        return answer;
    }

    private JsonElement send(RpcPeer.Incoming in) throws Exception {
        JsonObject params = in.params();
        List<Party> mentions = new ArrayList<>();
        if (params.has("mentions") && !params.get("mentions").isJsonNull()) {
            if (!(params.get("mentions") instanceof JsonArray array)) {
                throw invalid("mentions", "an array of parties");
            }
            for (JsonElement one : array) {
                mentions.add(party(one, "mentions"));
            }
        }
        // 被叫醒的同伴读到的聊天块里要写这段聊天里每个人的名字:名字从账里读,再取名册
        String chat = Params.string(params, "chat");
        java.util.Map<UUID, String> names = await(database().read(reads -> Contacts.namesOf(reads, Contacts.peopleIn(reads, chat))));
        Seats.Stamp stamp = seats.stamp(seats.onMain(() -> seats.world().roster(names)));
        JsonObject answer = new JsonObject();
        answer.addProperty("seq", await(Contacts.say(database(), seats.notices(), seats.mail(stamp), me,
                chat, Params.string(params, "text"), Params.bool(params, "everyone", false), mentions)));
        return answer;
    }

    private JsonElement read(RpcPeer.Incoming in) throws Exception {
        JsonObject answer = new JsonObject();
        answer.addProperty("read", await(Contacts.readUpTo(database(), seats.notices(), me,
                Params.string(in.params(), "chat"), Params.requiredInteger(in.params(), "seq"))));
        return answer;
    }

    // ---- 申请 ----

    private JsonElement requests() throws Exception {
        Contacts.Pending pending = await(Contacts.requestsOf(database(), owners(), me));
        List<Party> mentioned = new ArrayList<>(PeopleJson.requestParties(pending.awaiting()));
        mentioned.addAll(PeopleJson.requestParties(pending.started()));
        Roster roster = named(mentioned);
        JsonObject answer = new JsonObject();
        answer.add("awaiting", PeopleJson.requests(roster, pending.awaiting(), pending.groups()));
        answer.add("started", PeopleJson.requests(roster, pending.started(), pending.groups()));
        return answer;
    }

    /** 发起一件事:还在等就答复那条申请,当场成了就什么也不带。 */
    private JsonElement opened(Action action) throws Exception {
        return pending(await(Contacts.request(database(), owners(), seats.notices(), me, action)));
    }

    private JsonElement accept(RpcPeer.Incoming in) throws Exception {
        return pending(await(Contacts.accept(database(), owners(), seats.notices(), Params.string(in.params(), "id"), me)));
    }

    private JsonElement pending(Optional<Requests.Request> request) throws Exception {
        JsonObject answer = new JsonObject();
        if (request.isPresent()) {
            answer.add("request", PeopleJson.request(named(PeopleJson.parties(request.get())), request.get(), java.util.Map.of()));
        }
        return answer;
    }

    // ---- 群 ----

    private JsonElement settings(RpcPeer.Incoming in) throws Exception {
        JsonObject params = in.params();
        String name = Params.optionalString(params, "name");
        Responder responder = params.has("responder") && !params.get("responder").isJsonNull() ? responder(Params.object(params, "responder")) : null;
        Boolean approval = params.has("approval") && !params.get("approval").isJsonNull() ? Params.bool(params, "approval", false) : null;
        if (name == null && responder == null && approval == null) {
            throw new RpcException(RpcError.INVALID_PARAMS, "params needs at least one of name, responder, approval");
        }
        return done(Contacts.settings(database(), owners(), seats.notices(), Params.string(params, "chat"), me, name, responder, approval));
    }

    private static Responder responder(JsonObject o) throws RpcException {
        return switch (Params.string(o, "mode")) {
            case "everyone" -> Responder.everyone();
            case "mentions" -> Responder.mentions();
            case "lead" -> Responder.lead(Params.uuid(o, "lead").toString());
            default -> throw invalid("responder.mode", "everyone, mentions or lead");
        };
    }

    // ---- 人 ----

    /**
     * 按名字找:叫这个名字的人(一次读"见过的人"那本账,不分大小写,人的名字没有别的出处),和名册上叫这个名字的同伴。
     * 加联系人、拉人进群时客户端拿名字来认是哪一方。
     */
    private JsonElement find(RpcPeer.Incoming in) throws Exception {
        String name = Params.string(in.params(), "name");
        List<PeopleBook.Person> found = await(database().read(reads -> PeopleBook.find(reads, name)));
        List<Party> matched = new ArrayList<>(found.stream().map(person -> Party.person(person.person())).toList());
        Roster known = owners();
        known.owners().keySet().stream().sorted().map(companion -> Party.companion(companion.toString()))
                .filter(companion -> known.name(companion).equalsIgnoreCase(name)).forEach(matched::add);
        Roster roster = named(matched);
        JsonArray people = new JsonArray();
        matched.forEach(party -> people.add(PeopleJson.party(roster, party)));
        JsonObject answer = new JsonObject();
        answer.add("people", people);
        return answer;
    }

    // ---- 共用 ----

    /** 认得出同伴主人的名册快照,事务用。 */
    private Roster owners() throws Exception {
        return seats.onMain(() -> seats.world().roster(java.util.Map.of()));
    }

    /** 这些方的名字都在的名册快照,写答复用。 */
    private Roster named(List<Party> parties) throws Exception {
        List<UUID> ids = PeopleJson.ids(owners(), parties);
        java.util.Map<UUID, String> names = await(database().read(reads -> Contacts.namesOf(reads, ids)));
        return seats.onMain(() -> seats.world().roster(names));
    }

    private com.dwinovo.numen.api.db.Database database() {
        return seats.world().database();
    }

    private static JsonObject done(CompletableFuture<Void> done) throws Exception {
        await(done);
        return new JsonObject();
    }

    /** 等结果;被 {@code social} 拒绝的换成带原因代码的 JSON-RPC 错误,别的失败照实失败。 */
    private static <T> T await(CompletableFuture<T> done) throws Exception {
        try {
            return done.get();
        } catch (ExecutionException failed) {
            Optional<Refusal> refusal = Refusals.in(failed);
            if (refusal.isPresent()) {
                throw SeatErrors.refused(refusal.get().reason());
            }
            throw failed;
        }
    }

    // ---- 参数 ----

    /** 一方:{@code {kind, id}},kind 是 person 或 companion,id 是 UUID。 */
    private static Party party(JsonObject params, String name) throws RpcException {
        return party(params.get(name), name);
    }

    private static Party party(JsonElement value, String name) throws RpcException {
        if (!(value instanceof JsonObject o)) {
            throw invalid(name, "a party {kind, id}");
        }
        String id = Params.uuid(o, "id").toString();
        return switch (Params.string(o, "kind")) {
            case "person" -> Party.person(id);
            case "companion" -> Party.companion(id);
            default -> throw invalid(name + ".kind", "person or companion");
        };
    }

    private static RpcException invalid(String name, String expected) {
        return new RpcException(RpcError.INVALID_PARAMS, "params." + name + " must be " + expected);
    }
}
