package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Rows;
import com.dwinovo.numen.api.db.Tx;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 聊天与成员:一段聊天有哪些成员、每个成员读到哪、往里发话、谁看得到它、两方的聊天(联系人)怎么建与删。
 * 群特有的(群主、设置、进出)在 {@link Groups}。
 *
 * <p>读到哪只记在成员那一行上({@code read_seq}),未读数从它算,不另存。未读只数别人说的话:自己的话与成员变动事件不算。
 */
public final class Chats {

    /** 聊天一行加它的最后编号(从消息表算出来)。 */
    private static final String CHAT_COLUMNS = "c.id, c.shape, c.name, c.owner_id, c.responder, c.lead_id, c.approval, "
            + "(SELECT COALESCE(MAX(x.seq), 0) FROM social_messages x WHERE x.chat = c.id) AS last_seq";

    /** 成员行 {@code m} 的未读数:{@code m.read_seq} 之后别人说的话。未读数的算法只有这一处。 */
    private static final String UNREAD = "(SELECT COUNT(*) FROM social_messages x WHERE x.chat = m.chat AND x.seq > m.read_seq"
            + " AND x.code IS NULL AND (x.author_kind <> m.member_kind OR x.author_id <> m.member_id))";

    private static final String MEMBER_COLUMNS = "chat, member_kind, member_id, joined_at, joined_seq, read_seq";

    private Chats() {
    }

    /** 发出一条话的结果:存下的话,与该叫醒的同伴。 */
    public record Posted(Message.Said message, List<Party> wake) {
    }

    // ---------------------------------------------------------------- 读

    public static Optional<Chat> find(Reads reads, String id) {
        return reads.queryOne("SELECT " + CHAT_COLUMNS + " FROM social_chats c WHERE c.id = ?", Chats::chat, id);
    }

    /** @throws Refusal 没有这段聊天,{@link Reason#UNKNOWN_CHAT} */
    public static Chat require(Reads reads, String id) {
        return find(reads, id).orElseThrow(() -> new Refusal(Reason.UNKNOWN_CHAT, "no chat '" + id + "'"));
    }

    /** 全体成员,先进的在前。 */
    public static List<Member> members(Reads reads, String chat) {
        return reads.query("SELECT " + MEMBER_COLUMNS + " FROM social_members WHERE chat = ?"
                + " ORDER BY joined_seq, member_kind, member_id", Chats::memberOf, chat);
    }

    public static boolean isMember(Reads reads, String chat, Party party) {
        return member(reads, chat, party).isPresent();
    }

    /** 这两方之间的两方聊天(不分谁先谁后)。 */
    public static Optional<String> direct(Reads reads, Party a, Party b) {
        return reads.queryOne("SELECT c.id FROM social_chats c"
                + " JOIN social_members p ON p.chat = c.id AND p.member_kind = ? AND p.member_id = ?"
                + " JOIN social_members q ON q.chat = c.id AND q.member_kind = ? AND q.member_id = ?"
                + " WHERE c.shape = ?", r -> r.getString("id"),
                a.kind().name(), a.id(), b.kind().name(), b.id(), Chat.Shape.DIRECT.name());
    }

    /** 一个人看不看得到这段聊天:他是成员,或他是某个成员同伴的主人。 */
    public static boolean canSee(Reads reads, Directory directory, String person, String chat) {
        return viewers(members(reads, chat).stream().map(Member::party).toList(), directory).contains(person);
    }

    /**
     * 这些成员的聊天谁看得到:成员里的人,和成员里每只同伴的主人(一个人的编号)。"谁看得到一段聊天"的规则只有这一处,
     * {@link #canSee} 与所有往人那边推的消息都用它。
     */
    public static Set<String> viewers(Collection<Party> members, Directory directory) {
        Set<String> seen = new LinkedHashSet<>();
        for (Party member : members) {
            seen.add(member.isCompanion() ? directory.ownerOf(member.id()) : member.id());
        }
        return seen;
    }

    /** 这一方的未读数。 */
    public static long unread(Reads reads, String chat, Party party) {
        return reads.queryOne("SELECT " + UNREAD + " AS unread FROM social_members m"
                + " WHERE m.chat = ? AND m.member_kind = ? AND m.member_id = ?", r -> r.getLong("unread"),
                chat, party.kind().name(), party.id())
                .orElseThrow(() -> notAMember(chat, party));
    }

    /** 这一方参与的全部聊天,每项带成员、群设置、最后编号与这一方的未读数;按聊天编号排。 */
    public static List<Summary> summaries(Reads reads, Party party) {
        List<Map.Entry<Chat, Long>> chats = reads.query("SELECT " + CHAT_COLUMNS + ", " + UNREAD + " AS unread"
                + " FROM social_chats c JOIN social_members m ON m.chat = c.id"
                + " WHERE m.member_kind = ? AND m.member_id = ? ORDER BY c.id",
                r -> Map.entry(chat(r), r.getLong("unread")), party.kind().name(), party.id());
        Map<String, List<Member>> members = new LinkedHashMap<>();
        for (Row row : reads.query("SELECT " + MEMBER_COLUMNS + " FROM social_members WHERE chat IN"
                + " (SELECT chat FROM social_members WHERE member_kind = ? AND member_id = ?)"
                + " ORDER BY chat, joined_seq, member_kind, member_id",
                r -> new Row(r.getString("chat"), memberOf(r)), party.kind().name(), party.id())) {
            members.computeIfAbsent(row.chat(), id -> new ArrayList<>()).add(row.member());
        }
        return chats.stream()
                .map(entry -> new Summary(entry.getKey(), members.get(entry.getKey().id()), entry.getValue()))
                .toList();
    }

    // ---------------------------------------------------------------- 写

    /**
     * 往聊天里发一条话。发话的得是成员,被点名的也得是成员,叫醒她的那条话所在的聊天她也得在;接力数在这里按 {@code wokenBy} 查出来算({@link Relay}),
     * 到上限就不存。返回存下的话与该叫醒的同伴({@link Wake})。
     *
     * @param wokenBy 发话的同伴这一轮是被哪条话叫醒的;不是被话叫醒的传 null
     * @throws Refusal 聊天不存在、发话的或被点名的不是成员、{@code wokenBy} 不是一句话、接力数到顶
     */
    public static Posted post(Tx tx, String chat, Party author, String text, Addressing addressing, MessageRef wokenBy, long now) {
        Chat found = require(tx, chat);
        List<Party> members = members(tx, chat).stream().map(Member::party).toList();
        if (!members.contains(author)) {
            throw notAMember(chat, author);
        }
        for (Party mentioned : addressing.mentions()) {
            if (!members.contains(mentioned)) {
                throw notAMember(chat, mentioned);
            }
        }
        if (wokenBy != null && !isMember(tx, wokenBy.chat(), author)) {
            // 她只可能被她所在的聊天里的话叫醒
            throw notAMember(wokenBy.chat(), author);
        }
        Message.Said woke = wokenBy == null ? null : Messages.said(tx, wokenBy.chat(), wokenBy.seq()).orElseThrow(
                () -> new Refusal(Reason.UNKNOWN_MESSAGE, "no said message " + wokenBy.seq() + " in chat '" + wokenBy.chat() + "'"));
        int relay = Relay.count(author, woke);
        Message.Said stored = Messages.appendSaid(tx, chat, author, text, addressing, relay, now);
        return new Posted(stored, Wake.of(found, members, author, addressing));
    }

    /**
     * 把这一方的已读标到 {@code seq}。只往前:不比现有的大就不动;不能超过最后一条。返回现在读到哪。
     *
     * @throws Refusal 不是成员、超过最后一条
     */
    public static long markRead(Tx tx, String chat, Party party, long seq) {
        Member member = member(tx, chat, party).orElseThrow(() -> notAMember(chat, party));
        if (seq > Messages.lastSeq(tx, chat)) {
            throw new Refusal(Reason.BEYOND_LAST_MESSAGE, "chat '" + chat + "' has no message " + seq);
        }
        if (seq <= member.readSeq()) {
            return member.readSeq();
        }
        tx.update("UPDATE social_members SET read_seq = ? WHERE chat = ? AND member_kind = ? AND member_id = ?",
                seq, chat, party.kind().name(), party.id());
        return seq;
    }

    /**
     * 撤掉一个联系人:删掉两方的聊天连同里面的一切。两方里的人、或其中同伴的主人可以删(规则与 {@link #canSee} 同一条)。
     *
     * @throws Refusal 聊天不存在、是个群、这个人看不到它
     */
    public static void removeContact(Tx tx, Directory directory, String chat, String person) {
        if (require(tx, chat).shape() != Chat.Shape.DIRECT) {
            throw new Refusal(Reason.NOT_A_CONTACT, "chat '" + chat + "' is a group");
        }
        if (!canSee(tx, directory, person, chat)) {
            throw new Refusal(Reason.NOT_A_MEMBER, "person '" + person + "' is not a party of chat '" + chat + "' nor owns one");
        }
        delete(tx, chat);
    }

    /** 建两方的聊天,两个成员都从 0 读起;能不能建见 {@link #requireNewDirect}。 */
    static void openDirect(Tx tx, String id, Party a, Party b, long now) {
        requireNewDirect(tx, a, b);
        insert(tx, id, Chat.Shape.DIRECT, null, null, null, false);
        insertMember(tx, id, a, now);
        insertMember(tx, id, b, now);
    }

    /** 两方能结成联系人:至少一方是同伴、两方不同、这一对还没有聊天。 */
    static void requireNewDirect(Reads reads, Party a, Party b) {
        if (!a.isCompanion() && !b.isCompanion()) {
            throw new Refusal(Reason.INVALID_PAIR, "two people cannot be contacts: " + a.id() + ", " + b.id());
        }
        if (a.equals(b)) {
            throw new Refusal(Reason.INVALID_PAIR, "a party cannot be its own contact: " + a.id());
        }
        if (direct(reads, a, b).isPresent()) {
            throw new Refusal(Reason.ALREADY_CONTACTS, a.id() + " and " + b.id() + " already have a chat");
        }
    }

    /** 建一段聊天的那一行;编号被占就拒绝。 */
    static void insert(Tx tx, String id, Chat.Shape shape, String name, String owner, Responder responder, boolean approval) {
        if (find(tx, id).isPresent()) {
            throw new Refusal(Reason.ID_TAKEN, "chat '" + id + "' already exists");
        }
        tx.update("INSERT INTO social_chats (id, shape, name, owner_id, responder, lead_id, approval) VALUES (?, ?, ?, ?, ?, ?, ?)",
                id, shape.name(), name, owner, responder == null ? null : responder.mode().name(),
                responder == null ? null : responder.lead(), approval);
    }

    /** 加一个成员:进来时聊天的最后编号就是她的"进来时"与"读到哪"。群里先记事件再调它,所以每个人的进来时互不相同。 */
    static void insertMember(Tx tx, String chat, Party party, long now) {
        long last = Messages.lastSeq(tx, chat);
        tx.update("INSERT INTO social_members (chat, member_kind, member_id, joined_at, joined_seq, read_seq)"
                + " VALUES (?, ?, ?, ?, ?, ?)", chat, party.kind().name(), party.id(), now, last, last);
    }

    static void deleteMember(Tx tx, String chat, Party party) {
        tx.update("DELETE FROM social_members WHERE chat = ? AND member_kind = ? AND member_id = ?",
                chat, party.kind().name(), party.id());
    }

    /** 删掉一段聊天与它的消息、成员。群还要另外清掉与它有关的申请,见 {@link Groups}。 */
    static void delete(Tx tx, String chat) {
        Messages.deleteAll(tx, chat);
        tx.update("DELETE FROM social_members WHERE chat = ?", chat);
        tx.update("DELETE FROM social_chats WHERE id = ?", chat);
    }

    /** 这一方在的所有聊天。 */
    static List<Chat> chatsOf(Reads reads, Party party) {
        return reads.query("SELECT " + CHAT_COLUMNS + " FROM social_chats c JOIN social_members m ON m.chat = c.id"
                + " WHERE m.member_kind = ? AND m.member_id = ? ORDER BY c.id",
                Chats::chat, party.kind().name(), party.id());
    }

    static Refusal notAMember(String chat, Party party) {
        return new Refusal(Reason.NOT_A_MEMBER, party.kind() + " '" + party.id() + "' is not in chat '" + chat + "'");
    }

    // ---------------------------------------------------------------- 行与映射

    /** 一个成员连着它所在的聊天编号(列表里把各聊天的成员分开用)。 */
    private record Row(String chat, Member member) {
    }

    private static Optional<Member> member(Reads reads, String chat, Party party) {
        return reads.queryOne("SELECT " + MEMBER_COLUMNS + " FROM social_members"
                + " WHERE chat = ? AND member_kind = ? AND member_id = ?", Chats::memberOf, chat, party.kind().name(), party.id());
    }

    private static Member memberOf(Rows r) {
        return new Member(Codec.party(r, "member"), r.getLong("joined_at"), r.getLong("joined_seq"), r.getLong("read_seq"));
    }

    private static Chat chat(Rows r) {
        Chat.Shape shape = Chat.Shape.valueOf(r.getString("shape"));
        Responder responder = null;
        if (shape == Chat.Shape.GROUP) {
            responder = new Responder(Responder.Mode.valueOf(r.getString("responder")), r.getString("lead_id"));
        }
        return new Chat(r.getString("id"), shape, r.getString("name"), r.getString("owner_id"), responder,
                r.getBoolean("approval"), r.getLong("last_seq"));
    }
}
