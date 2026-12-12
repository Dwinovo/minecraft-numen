package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Rows;
import com.dwinovo.numen.api.db.Tx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 聊天里的消息表:话与事件在同一个编号序列里,{@code seq} 从 1 起、连续、由这里在追加时分配(消息从不单条删除,
 * 所以最后一个编号就是现有的最大值,不另记计数)。
 *
 * <p>一行是话还是事件,只看 {@code code} 空不空:话没有代码,事件有。话里被点名的各方、事件涉及的各方放在同一张"各方"表里
 * (一条消息只会是其中一种,含义随之)。追加与删除只供本包的别的类用;读页面是公开的。
 */
public final class Messages {

    private static final String COLUMNS = "seq, ts, code, author_kind, author_id, body, everyone, relay";

    private Messages() {
    }

    /** 追加一条话,返回存下的样子。调用方已经查过成员与接力数。 */
    static Message.Said appendSaid(Tx tx, String chat, Party author, String text, Addressing addressing, int relay, long now) {
        long seq = lastSeq(tx, chat) + 1;
        tx.update("INSERT INTO social_messages (chat, seq, ts, code, author_kind, author_id, body, everyone, relay)"
                + " VALUES (?, ?, ?, NULL, ?, ?, ?, ?, ?)",
                chat, seq, now, Codec.kind(author), author.id(), text, addressing.everyone(), relay);
        insertParties(tx, chat, seq, addressing.mentions());
        return new Message.Said(chat, seq, now, author, text, addressing, relay);
    }

    /** 追加一条事件,返回存下的样子。 */
    static Message.Event appendEvent(Tx tx, String chat, Message.Code code, List<Party> parties, long now) {
        long seq = lastSeq(tx, chat) + 1;
        tx.update("INSERT INTO social_messages (chat, seq, ts, code, author_kind, author_id, body, everyone, relay)"
                + " VALUES (?, ?, ?, ?, NULL, NULL, NULL, NULL, NULL)", chat, seq, now, code.name());
        insertParties(tx, chat, seq, parties);
        return new Message.Event(chat, seq, now, code, parties);
    }

    /** 最后一条的编号;还没有消息是 0。 */
    static long lastSeq(Reads reads, String chat) {
        return reads.queryOne("SELECT COALESCE(MAX(seq), 0) AS last FROM social_messages WHERE chat = ?",
                r -> r.getLong("last"), chat).orElseThrow();
    }

    /** 这个编号的消息,仅当它是一句话(事件叫不醒谁,不能当"被哪条叫醒"的来历)。 */
    static Optional<Message.Said> said(Reads reads, String chat, long seq) {
        return from(reads, chat, seq, 1).stream()
                .filter(message -> message.seq() == seq)
                .filter(Message.Said.class::isInstance)
                .map(Message.Said.class::cast)
                .findFirst();
    }

    /** 从 {@code fromSeq}(含)起往后至多 {@code limit} 条,升序。 */
    public static List<Message> from(Reads reads, String chat, long fromSeq, int limit) {
        requireLimit(limit);
        return assemble(reads, chat, reads.query("SELECT " + COLUMNS
                + " FROM social_messages WHERE chat = ? AND seq >= ? ORDER BY seq LIMIT ?",
                Messages::raw, chat, fromSeq, limit));
    }

    /** {@code beforeSeq}(不含)之前紧挨着的至多 {@code limit} 条,返回时升序:往回翻页用。 */
    public static List<Message> before(Reads reads, String chat, long beforeSeq, int limit) {
        requireLimit(limit);
        List<Raw> page = new ArrayList<>(reads.query("SELECT " + COLUMNS
                + " FROM social_messages WHERE chat = ? AND seq < ? ORDER BY seq DESC LIMIT ?",
                Messages::raw, chat, beforeSeq, limit));
        Collections.reverse(page);
        return assemble(reads, chat, page);
    }

    /** 这段聊天的全部消息。 */
    static void deleteAll(Tx tx, String chat) {
        tx.update("DELETE FROM social_message_parties WHERE chat = ?", chat);
        tx.update("DELETE FROM social_messages WHERE chat = ?", chat);
    }

    private static void insertParties(Tx tx, String chat, long seq, List<Party> parties) {
        int ord = 0;
        for (Party party : parties) {
            tx.update("INSERT INTO social_message_parties (chat, seq, ord, party_kind, party_id) VALUES (?, ?, ?, ?, ?)",
                    chat, seq, ord++, Codec.kind(party), party.id());
        }
    }

    /** 一行消息,各方还没配上。 */
    private record Raw(long seq, long ts, String code, Party author, String text, boolean everyone, int relay) {
    }

    private static Raw raw(Rows r) {
        boolean said = r.isNull("code");
        return new Raw(r.getLong("seq"), r.getLong("ts"), r.getString("code"), Codec.optionalParty(r, "author"),
                r.getString("body"), said && r.getBoolean("everyone"), said ? r.getInt("relay") : 0);
    }

    /** 给一页(升序)消息配上各方:一次取回这一页的编号范围里所有的。 */
    private static List<Message> assemble(Reads reads, String chat, List<Raw> page) {
        if (page.isEmpty()) {
            return List.of();
        }
        Map<Long, List<Party>> parties = new HashMap<>();
        for (Map.Entry<Long, Party> row : reads.query("SELECT seq, party_kind, party_id FROM social_message_parties"
                + " WHERE chat = ? AND seq >= ? AND seq <= ? ORDER BY seq, ord",
                r -> Map.entry(r.getLong("seq"), Codec.party(r, "party")),
                chat, page.get(0).seq(), page.get(page.size() - 1).seq())) {
            parties.computeIfAbsent(row.getKey(), seq -> new ArrayList<>()).add(row.getValue());
        }
        List<Message> out = new ArrayList<>();
        for (Raw raw : page) {
            List<Party> of = parties.getOrDefault(raw.seq(), List.of());
            out.add(raw.code() == null
                    ? new Message.Said(chat, raw.seq(), raw.ts(), raw.author(), raw.text(),
                            new Addressing(raw.everyone(), of), raw.relay())
                    : new Message.Event(chat, raw.seq(), raw.ts(), Message.Code.valueOf(raw.code()), of));
        }
        return out;
    }

    /** 负数在 SQLite 里意味着"不限",各引擎的说法不一样,所以一律拒绝。 */
    private static void requireLimit(int limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("limit must not be negative: " + limit);
        }
    }
}
