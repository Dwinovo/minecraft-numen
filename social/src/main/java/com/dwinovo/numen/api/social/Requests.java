package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Rows;
import com.dwinovo.numen.api.db.Tx;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 申请:一条申请 = 通过之后要发生的事({@link Action})+ 还差哪几边点头。所有动作走同一条路:
 * 动作给出涉及的各边 → {@link Consent} 照发起人的举动抵掉一边 → 剩下的存成"还差谁"→ 一个不剩就当场落地,申请不留。
 * 这里没有按动作写的分支。
 *
 * <p>"还差的"存的是边,不是人:决定者每次现算({@link Consent#decider}),群主转让之后,群这一边自然换到新群主名下。
 * 申请的编号由调用方给;动作要新建聊天时,聊天就用这个编号。
 */
public final class Requests {

    private static final String COLUMNS = "id, action_code, chat, subject_kind, subject_id, object_kind, object_id, initiator, created_at";

    private Requests() {
    }

    /** 一条在等的申请。 */
    public record Request(String id, Action action, String initiator, long createdAt, List<Consent.Side> remaining) {

        public Request {
            remaining = List.copyOf(remaining);
        }
    }

    // ---------------------------------------------------------------- 写

    /**
     * 发起一件事。发起人的举动算他替之行事的那一边的同意;别的边都要各自的决定者点头。
     * 一个不剩就当场落地(同一个事务里),返回空;否则存下来,返回这条申请。
     *
     * @throws Refusal 发起人不能发起、这件事已经成真、同一件事已经有一条在等、编号被占
     */
    public static Optional<Request> open(Tx tx, Directory directory, String id, String initiator, Action action, long now) {
        if (get(tx, id).isPresent() || Chats.find(tx, id).isPresent()) {
            throw new Refusal(Reason.ID_TAKEN, "'" + id + "' is already a request or a chat");
        }
        action.check(tx, directory, initiator);
        Action stored = action.canonical();
        if (load(tx, "").stream().anyMatch(pending -> pending.action().equals(stored))) {
            throw new Refusal(Reason.ALREADY_PENDING, "the same " + stored.code() + " request is already waiting");
        }
        List<Consent.Side> remaining = Consent.remaining(action.sides(tx), action.actingFor(), initiator,
                side -> Consent.decider(tx, directory, side));
        if (remaining.isEmpty()) {
            action.apply(tx, directory, id, now);
            return Optional.empty();
        }
        tx.update("INSERT INTO social_requests (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, stored.code(), stored.chat(), Codec.kind(stored.subject()), stored.subject().id(),
                Codec.kind(stored.object()), Codec.id(stored.object()), initiator, now);
        for (Consent.Side side : remaining) {
            tx.update("INSERT INTO social_request_sides (request, side_type, side_id) VALUES (?, ?, ?)",
                    id, side.type().name(), side.id());
        }
        return Optional.of(new Request(id, stored, initiator, now, remaining));
    }

    /**
     * 这个人点头:他决定的那几边都抵掉。一个不剩就落地并删掉申请,返回空;否则返回还在等的申请。
     *
     * @throws Refusal 没有这条申请、这条申请里没有轮到他的一边
     */
    public static Optional<Request> accept(Tx tx, Directory directory, String id, String person, long now) {
        Request request = require(tx, id);
        List<Consent.Side> mine = decidedBy(tx, directory, request, person);
        for (Consent.Side side : mine) {
            tx.update("DELETE FROM social_request_sides WHERE request = ? AND side_type = ? AND side_id = ?",
                    id, side.type().name(), side.id());
        }
        List<Consent.Side> remaining = request.remaining().stream().filter(side -> !mine.contains(side)).toList();
        if (!remaining.isEmpty()) {
            return Optional.of(new Request(id, request.action(), request.initiator(), request.createdAt(), remaining));
        }
        dropWhere(tx, "id = ?", id);
        request.action().apply(tx, directory, id, now);
        return Optional.empty();
    }

    /**
     * 拒绝:还差谁点头的人之一可以拒绝,申请就没了。
     *
     * @throws Refusal 没有这条申请、这条申请里没有轮到他的一边
     */
    public static void decline(Tx tx, Directory directory, String id, String person) {
        decidedBy(tx, directory, require(tx, id), person);
        dropWhere(tx, "id = ?", id);
    }

    /**
     * 撤回:发起人可以撤回自己的申请。
     *
     * @throws Refusal 没有这条申请、不是发起人
     */
    public static void cancel(Tx tx, String id, String person) {
        if (!require(tx, id).initiator().equals(person)) {
            throw new Refusal(Reason.NOT_INITIATOR, "'" + person + "' did not open request '" + id + "'");
        }
        dropWhere(tx, "id = ?", id);
    }

    /** 一个人发起的、与这个群有关的申请随他退群作废。 */
    static void dropInitiatedBy(Tx tx, String chat, String person) {
        dropWhere(tx, "chat = ? AND initiator = ?", chat, person);
    }

    /** 群没了,有关它的申请也没了。 */
    static void dropForChat(Tx tx, String chat) {
        dropWhere(tx, "chat = ?", chat);
    }

    /** 一方不存在了,涉及她的申请也没了。 */
    static void dropInvolving(Tx tx, Party party) {
        dropWhere(tx, "(subject_kind = ? AND subject_id = ?) OR (object_kind = ? AND object_id = ?)",
                Codec.kind(party), party.id(), Codec.kind(party), party.id());
    }

    // ---------------------------------------------------------------- 读

    public static Optional<Request> get(Reads reads, String id) {
        return load(reads, "WHERE id = ?", id).stream().findFirst();
    }

    /** 还在等这个人点头的申请:他至少决定着其中一边。 */
    public static List<Request> awaiting(Reads reads, Directory directory, String person) {
        return load(reads, "").stream()
                .filter(request -> request.remaining().stream()
                        .anyMatch(side -> Consent.decider(reads, directory, side).equals(person)))
                .toList();
    }

    /** 这个人发起、还没成的申请。 */
    public static List<Request> initiatedBy(Reads reads, String person) {
        return load(reads, "WHERE initiator = ?", person);
    }

    // ---------------------------------------------------------------- 内部

    private static Request require(Reads reads, String id) {
        return get(reads, id).orElseThrow(() -> new Refusal(Reason.UNKNOWN_REQUEST, "no request '" + id + "'"));
    }

    private static List<Consent.Side> decidedBy(Reads reads, Directory directory, Request request, String person) {
        List<Consent.Side> mine = request.remaining().stream()
                .filter(side -> Consent.decider(reads, directory, side).equals(person))
                .toList();
        if (mine.isEmpty()) {
            throw new Refusal(Reason.NOT_A_DECIDER, "'" + person + "' decides no side still waiting in request '" + request.id() + "'");
        }
        return mine;
    }

    private static void dropWhere(Tx tx, String condition, Object... params) {
        tx.update("DELETE FROM social_request_sides WHERE request IN (SELECT id FROM social_requests WHERE " + condition + ")", params);
        tx.update("DELETE FROM social_requests WHERE " + condition, params);
    }

    /** 读出符合条件({@code where} 可为空)的申请,先发起的在前,各自带上还差的各边。 */
    private static List<Request> load(Reads reads, String where, Object... params) {
        Map<String, List<Consent.Side>> sides = new HashMap<>();
        for (Map.Entry<String, Consent.Side> row : reads.query("SELECT request, side_type, side_id FROM social_request_sides"
                + " WHERE request IN (SELECT id FROM social_requests " + where + ") ORDER BY side_type, side_id",
                r -> Map.entry(r.getString("request"),
                        new Consent.Side(Consent.Side.Type.valueOf(r.getString("side_type")), r.getString("side_id"))),
                params)) {
            sides.computeIfAbsent(row.getKey(), id -> new ArrayList<>()).add(row.getValue());
        }
        return reads.query("SELECT " + COLUMNS + " FROM social_requests " + where + " ORDER BY created_at, id",
                r -> request(r, sides), params);
    }

    private static Request request(Rows r, Map<String, List<Consent.Side>> sides) {
        String id = r.getString("id");
        Action action = Action.of(r.getString("action_code"), r.getString("chat"),
                Codec.party(r, "subject"), Codec.optionalParty(r, "object"));
        return new Request(id, action, r.getString("initiator"), r.getLong("created_at"), sides.getOrDefault(id, List.of()));
    }
}
