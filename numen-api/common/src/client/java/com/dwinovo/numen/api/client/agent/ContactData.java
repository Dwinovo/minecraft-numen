package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.social.Party;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 服务端推来、答来的聊天、消息与申请在客户端的样子({@link ClientContacts} 持有):都是不可变的快照,只有代码与数据,显示的文字是面板按语言键写的。
 * 线上的写法见 {@code SeatMethods} 里 {@code CHATS_LIST} 一族与 {@code PeopleJson};这里只有读它们的这一处。
 */
public final class ContactData {

    private ContactData() {
    }

    /**
     * 一方连着服务端知道的名字(不知道是空串)。
     *
     * @param owner     她的主人;这一方是人、或服务端不认识这只同伴时是 null
     * @param ownerName 主人的名字;不知道是空串
     */
    public record Who(Party party, String name, UUID owner, String ownerName) {

        public UUID id() {
            return UUID.fromString(party.id());
        }

        static Who of(JsonObject o) {
            String id = o.get("id").getAsString();
            Party party = switch (o.get("kind").getAsString()) {
                case "person" -> Party.person(id);
                case "companion" -> Party.companion(id);
                default -> throw new IllegalArgumentException("unknown party kind " + o.get("kind"));
            };
            JsonObject owner = o.has("owner") ? o.getAsJsonObject("owner") : null;
            return new Who(party, o.has("name") ? o.get("name").getAsString() : "",
                    owner == null ? null : UUID.fromString(owner.get("id").getAsString()),
                    owner == null || !owner.has("name") ? "" : owner.get("name").getAsString());
        }

        static List<Who> list(JsonArray array) {
            List<Who> out = new ArrayList<>();
            array.forEach(one -> out.add(of(one.getAsJsonObject())));
            return out;
        }
    }

    /** 群里不点名时谁回:{@code mode} 是 {@code lead}、{@code everyone}、{@code mentions},{@code lead} 只在 lead 时有。 */
    public record Responder(String mode, String lead) {
    }

    /**
     * 聊天列表里的一项。
     *
     * @param group   群(否则是两方的联系人)
     * @param name    群名;联系人是空串
     * @param owner   群主;联系人是 null
     * @param unread  他自己的未读数;他不是成员是 0
     * @param member  他是不是成员(不是就是他的同伴在里面)
     * @param through 他的是成员的同伴
     * @param reads   每个成员此刻读到第几条
     */
    public record Chat(String id, boolean group, String name, Who owner, Responder responder, boolean approval, List<Who> members,
                       long lastSeq, long unread, boolean member, List<UUID> through, Map<Party, Long> reads) {

        public Chat {
            members = List.copyOf(members);
            through = List.copyOf(through);
            reads = Map.copyOf(reads);
        }

        static Chat of(JsonObject o) {
            boolean group = o.get("shape").getAsString().equals("group");
            JsonObject responder = o.has("responder") ? o.getAsJsonObject("responder") : null;
            List<UUID> through = new ArrayList<>();
            o.getAsJsonArray("through").forEach(one -> through.add(UUID.fromString(one.getAsString())));
            Map<Party, Long> reads = new HashMap<>();
            o.getAsJsonArray("members").forEach(one -> reads.put(Who.of(one.getAsJsonObject()).party(), one.getAsJsonObject().get("read").getAsLong()));
            return new Chat(o.get("id").getAsString(), group, o.has("name") ? o.get("name").getAsString() : "",
                    o.has("owner") ? Who.of(o.getAsJsonObject("owner")) : null,
                    responder == null ? null : new Responder(responder.get("mode").getAsString(),
                            responder.has("lead") ? responder.get("lead").getAsString() : null),
                    o.get("approval").getAsBoolean(), Who.list(o.getAsJsonArray("members")), o.get("last_seq").getAsLong(),
                    o.get("unread").getAsLong(), o.get("member").getAsBoolean(), through, reads);
        }
    }

    /** 聊天里按编号排的一条:话,或成员变动的事件。 */
    public sealed interface Line {

        long seq();

        long ts();

        static Line of(JsonObject o) {
            long seq = o.get("seq").getAsLong();
            long ts = o.get("ts").getAsLong();
            if (o.has("said")) {
                JsonObject said = o.getAsJsonObject("said");
                return new Said(seq, ts, Who.of(said.getAsJsonObject("author")), said.get("text").getAsString(),
                        said.get("everyone").getAsBoolean(), Who.list(said.getAsJsonArray("mentions")));
            }
            JsonObject event = o.getAsJsonObject("event");
            return new Event(seq, ts, event.get("code").getAsString(), Who.list(event.getAsJsonArray("parties")));
        }
    }

    public record Said(long seq, long ts, Who author, String text, boolean everyone, List<Who> mentions) implements Line {

        public Said {
            mentions = List.copyOf(mentions);
        }
    }

    /** {@code code} 是 {@code joined}、{@code left}、{@code removed}、{@code owner_changed}。 */
    public record Event(long seq, long ts, String code, List<Who> parties) implements Line {

        public Event {
            parties = List.copyOf(parties);
        }
    }

    /** 一页答复:消息升序,{@code more} 是更早的还有。 */
    public record Page(List<Line> lines, boolean more) {

        static Page of(JsonObject o) {
            List<Line> lines = new ArrayList<>();
            o.getAsJsonArray("messages").forEach(one -> lines.add(Line.of(one.getAsJsonObject())));
            return new Page(List.copyOf(lines), o.get("more").getAsBoolean());
        }
    }

    /** 申请里还差的一边:{@code type} 是 {@code person}、{@code companion}、{@code group};群没有名字。 */
    public record Side(String type, String id, String name) {
    }

    /**
     * 一条申请。
     *
     * @param code     {@code contacts}、{@code invite}、{@code bring}
     * @param chat     涉及的群;没有是 null
     * @param chatName 那个群的名字;没有群、或服务端没带是空串
     * @param object   第二方;没有是 null
     */
    public record Request(String id, String code, String chat, String chatName, Who subject, Who object, Who initiator,
                          List<Side> remaining, long createdAt) {

        public Request {
            remaining = List.copyOf(remaining);
        }

        static Request of(JsonObject o) {
            JsonObject action = o.getAsJsonObject("action");
            List<Side> remaining = new ArrayList<>();
            o.getAsJsonArray("remaining").forEach(one -> {
                JsonObject side = one.getAsJsonObject();
                remaining.add(new Side(side.get("type").getAsString(), side.get("id").getAsString(),
                        side.has("name") ? side.get("name").getAsString() : ""));
            });
            return new Request(o.get("id").getAsString(), action.get("code").getAsString(),
                    action.has("chat") ? action.get("chat").getAsString() : null,
                    action.has("chat_name") ? action.get("chat_name").getAsString() : "", Who.of(action.getAsJsonObject("subject")),
                    action.has("object") ? Who.of(action.getAsJsonObject("object")) : null,
                    Who.of(o.getAsJsonObject("initiator")), remaining, o.get("created_at").getAsLong());
        }

        static List<Request> list(JsonElement array) {
            List<Request> out = new ArrayList<>();
            array.getAsJsonArray().forEach(one -> out.add(of(one.getAsJsonObject())));
            return List.copyOf(out);
        }
    }
}
