package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.Tx;

import java.util.List;

/**
 * 本部件的表与迁移,以及跨几处才能做完的那一件事:一只同伴不存在了(忘掉她)。
 * 聊天、群、消息、申请各自的操作在 {@link Chats}、{@link Groups}、{@link Messages}、{@link Requests}。
 *
 * <p>表(各列的含义见各自的类):
 * <ul>
 *   <li>{@code social_chats}:一段聊天一行,群才有名字、群主、设置;
 *   <li>{@code social_members}:成员,连同进来时与读到哪;
 *   <li>{@code social_messages}、{@code social_message_parties}:消息(话或事件)与它们的各方;
 *   <li>{@code social_requests}、{@code social_request_consents}:申请与已点过头的各边(还差谁是现算的)。
 * </ul>
 * 编号都是文本,时刻是 long,没有自增列。
 */
public final class Social {

    /** 部件名,版本表按它记。 */
    public static final String COMPONENT = "social";

    public static final Schema SCHEMA = new Schema(COMPONENT, List.of(Step.sql(
            "CREATE TABLE IF NOT EXISTS social_chats ("
                    + "id VARCHAR(64) PRIMARY KEY, shape VARCHAR(16) NOT NULL, name VARCHAR(255), owner_id VARCHAR(64), "
                    + "responder VARCHAR(16), lead_id VARCHAR(64), approval INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS social_members ("
                    + "chat VARCHAR(64) NOT NULL, member_kind VARCHAR(16) NOT NULL, member_id VARCHAR(64) NOT NULL, "
                    + "joined_at BIGINT NOT NULL, joined_seq BIGINT NOT NULL, read_seq BIGINT NOT NULL, "
                    + "PRIMARY KEY (chat, member_kind, member_id))",
            "CREATE INDEX IF NOT EXISTS social_members_by_party ON social_members (member_kind, member_id)",
            "CREATE TABLE IF NOT EXISTS social_messages ("
                    + "chat VARCHAR(64) NOT NULL, seq BIGINT NOT NULL, ts BIGINT NOT NULL, code VARCHAR(32), "
                    + "author_kind VARCHAR(16), author_id VARCHAR(64), body TEXT, everyone INTEGER, relay INTEGER, "
                    + "PRIMARY KEY (chat, seq))",
            "CREATE TABLE IF NOT EXISTS social_message_parties ("
                    + "chat VARCHAR(64) NOT NULL, seq BIGINT NOT NULL, ord INTEGER NOT NULL, "
                    + "party_kind VARCHAR(16) NOT NULL, party_id VARCHAR(64) NOT NULL, PRIMARY KEY (chat, seq, ord))",
            "CREATE TABLE IF NOT EXISTS social_requests ("
                    + "id VARCHAR(64) PRIMARY KEY, action_code VARCHAR(16) NOT NULL, chat VARCHAR(64), "
                    + "subject_kind VARCHAR(16) NOT NULL, subject_id VARCHAR(64) NOT NULL, "
                    + "object_kind VARCHAR(16), object_id VARCHAR(64), initiator VARCHAR(64) NOT NULL, created_at BIGINT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS social_request_consents ("
                    + "request VARCHAR(64) NOT NULL, side_type VARCHAR(16) NOT NULL, side_id VARCHAR(64) NOT NULL, "
                    + "PRIMARY KEY (request, side_type, side_id))")));

    private Social() {
    }

    /**
     * 一只同伴不存在了:两方的聊天连同里面的一切删掉,在的群里记一条"走了"的事件并拿掉她(领头的走了设置回到默认),
     * 涉及她的申请作废。她说过的话留在消息里。
     */
    public static void forgetCompanion(Tx tx, String companion, long now) {
        Party party = Party.companion(companion);
        for (Chat chat : Chats.chatsOf(tx, party)) {
            if (chat.shape() == Chat.Shape.DIRECT) {
                Chats.delete(tx, chat.id());
            } else {
                Groups.dropCompanion(tx, chat.id(), party, now);
            }
        }
        Requests.dropInvolving(tx, party);
    }
}
