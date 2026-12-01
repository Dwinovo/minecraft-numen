package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.contact.Contacts;
import com.dwinovo.numen.api.contact.Notice;
import com.dwinovo.numen.api.contact.Roster;
import com.dwinovo.numen.api.social.Chat;
import com.dwinovo.numen.api.social.Consent;
import com.dwinovo.numen.api.social.Member;
import com.dwinovo.numen.api.social.Message;
import com.dwinovo.numen.api.social.Party;
import com.dwinovo.numen.api.social.Requests;
import com.dwinovo.numen.api.social.Responder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 人的那一组请求与通知({@link SeatMethods#CHATS_LIST} 一族)在线上的样子:只有代码与数据,没有一句给人看的话。一方是 {@code {kind, id, name}}
 * (kind 为 {@code person} 或 {@code companion},名字不知道是空串);同伴另带 {@code owner: {id, name}},是她的主人。代码一律小写。每种东西先问它牵涉哪几方({@code parties}),
 * 取到名字的名册再交给写它的那个方法:名字是名册在主线程上的数据,事务里不碰。
 */
final class PeopleJson {

    /** 一条要发出去的通知。 */
    record Wire(String method, JsonObject params) {
    }

    private PeopleJson() {
    }

    // ---- 一方 ----

    static JsonObject party(Roster roster, Party party) {
        JsonObject o = new JsonObject();
        o.addProperty("kind", kind(party));
        o.addProperty("id", party.id());
        o.addProperty("name", roster.name(party));
        if (party.isCompanion()) {
            UUID owner = roster.owners().get(UUID.fromString(party.id()));
            if (owner != null) {
                JsonObject by = new JsonObject();
                by.addProperty("id", owner.toString());
                by.addProperty("name", roster.name(Party.person(owner.toString())));
                o.add("owner", by);
            }
        }
        return o;
    }

    private static String kind(Party party) {
        return party.isCompanion() ? "companion" : "person";
    }

    private static JsonArray parties(Roster roster, Collection<Party> parties) {
        JsonArray array = new JsonArray();
        parties.forEach(party -> array.add(party(roster, party)));
        return array;
    }

    /** 名册要知道这些方的名字,连同其中每只同伴的主人的({@code owners} 认得出谁是谁的同伴;写一方时主人的名字跟着写出去)。 */
    static List<UUID> ids(Roster owners, Collection<Party> parties) {
        List<UUID> out = new ArrayList<>();
        for (Party party : parties) {
            UUID id = UUID.fromString(party.id());
            out.add(id);
            UUID owner = party.isCompanion() ? owners.owners().get(id) : null;
            if (owner != null) {
                out.add(owner);
            }
        }
        return out.stream().distinct().toList();
    }

    // ---- 聊天 ----

    static List<Party> parties(Contacts.Listed listed) {
        List<Party> out = new ArrayList<>(listed.members().stream().map(Member::party).toList());
        if (listed.chat().owner() != null) {
            out.add(Party.person(listed.chat().owner()));
        }
        return out;
    }

    static JsonObject chat(Roster roster, Contacts.Listed listed) {
        Chat chat = listed.chat();
        JsonObject o = new JsonObject();
        o.addProperty("id", chat.id());
        o.addProperty("shape", chat.shape().name().toLowerCase(Locale.ROOT));
        if (chat.shape() == Chat.Shape.GROUP) {
            o.addProperty("name", chat.name());
            o.add("owner", party(roster, Party.person(chat.owner())));
            o.add("responder", responder(chat.responder()));
        }
        o.addProperty("approval", chat.approval());
        JsonArray members = new JsonArray();
        for (Member member : listed.members()) {
            JsonObject one = party(roster, member.party());
            one.addProperty("read", member.readSeq());
            members.add(one);
        }
        o.add("members", members);
        o.addProperty("last_seq", chat.lastSeq());
        o.addProperty("unread", listed.unread());
        o.addProperty("member", listed.member());
        JsonArray through = new JsonArray();
        listed.through().forEach(through::add);
        o.add("through", through);
        return o;
    }

    private static JsonObject responder(Responder responder) {
        JsonObject o = new JsonObject();
        o.addProperty("mode", responder.mode().name().toLowerCase(Locale.ROOT));
        if (responder.lead() != null) {
            o.addProperty("lead", responder.lead());
        }
        return o;
    }

    // ---- 消息 ----

    static List<Party> parties(Message message) {
        return switch (message) {
            case Message.Said said -> {
                List<Party> out = new ArrayList<>(List.of(said.author()));
                out.addAll(said.addressing().mentions());
                yield out;
            }
            case Message.Event event -> event.parties();
        };
    }

    static JsonObject message(Roster roster, Message message) {
        JsonObject o = new JsonObject();
        o.addProperty("seq", message.seq());
        o.addProperty("ts", message.ts());
        switch (message) {
            case Message.Said said -> {
                JsonObject body = new JsonObject();
                body.add("author", party(roster, said.author()));
                body.addProperty("text", said.text());
                body.addProperty("everyone", said.addressing().everyone());
                body.add("mentions", parties(roster, said.addressing().mentions()));
                o.add("said", body);
            }
            case Message.Event event -> {
                JsonObject body = new JsonObject();
                body.addProperty("code", event.code().name().toLowerCase(Locale.ROOT));
                body.add("parties", parties(roster, event.parties()));
                o.add("event", body);
            }
        }
        return o;
    }

    // ---- 申请 ----

    static List<Party> parties(Requests.Request request) {
        List<Party> out = new ArrayList<>(List.of(Party.person(request.initiator()), request.action().subject()));
        if (request.action().object() != null) {
            out.add(request.action().object());
        }
        request.remaining().stream().filter(side -> side.type() != Consent.Side.Type.GROUP).forEach(side -> out.add(partyOf(side)));
        return out;
    }

    private static Party partyOf(Consent.Side side) {
        return side.type() == Consent.Side.Type.COMPANION ? Party.companion(side.id()) : Party.person(side.id());
    }

    /**
     * @param groups 群编号 → 群名;涉及的群在里面就把名字写上({@code chat_name})
     */
    static JsonObject request(Roster roster, Requests.Request request, java.util.Map<String, String> groups) {
        JsonObject o = new JsonObject();
        o.addProperty("id", request.id());
        JsonObject action = new JsonObject();
        action.addProperty("code", request.action().code().toLowerCase(Locale.ROOT));
        if (request.action().chat() != null) {
            action.addProperty("chat", request.action().chat());
            if (groups.containsKey(request.action().chat())) {
                action.addProperty("chat_name", groups.get(request.action().chat()));
            }
        }
        action.add("subject", party(roster, request.action().subject()));
        if (request.action().object() != null) {
            action.add("object", party(roster, request.action().object()));
        }
        o.add("action", action);
        o.add("initiator", party(roster, Party.person(request.initiator())));
        JsonArray remaining = new JsonArray();
        for (Consent.Side side : request.remaining()) {
            JsonObject one = new JsonObject();
            one.addProperty("type", side.type().name().toLowerCase(Locale.ROOT));
            one.addProperty("id", side.id());
            if (side.type() != Consent.Side.Type.GROUP) {
                one.addProperty("name", roster.name(partyOf(side)));
            }
            remaining.add(one);
        }
        o.add("remaining", remaining);
        o.addProperty("created_at", request.createdAt());
        return o;
    }

    // ---- 通知 ----

    /** 名册要知道这条通知里提到的各方的名字。 */
    static List<UUID> ids(Roster owners, Notice notice) {
        List<Party> mentioned = new ArrayList<>(notice.concerned());
        switch (notice) {
            case Notice.Posted posted -> mentioned.addAll(parties(posted.message()));
            case Notice.ReadMoved moved -> mentioned.add(moved.party());
            case Notice.ChatChanged ignored -> { }
            case Notice.RequestsChanged ignored -> { }
        }
        return ids(owners, mentioned);
    }

    static Wire wire(Roster roster, Notice notice) {
        JsonObject o = new JsonObject();
        return switch (notice) {
            case Notice.Posted posted -> {
                o.addProperty("chat", posted.chat());
                o.add("message", message(roster, posted.message()));
                yield new Wire(SeatMethods.CHATS_MESSAGE, o);
            }
            case Notice.ChatChanged changed -> {
                o.addProperty("chat", changed.chat());
                yield new Wire(SeatMethods.CHATS_CHANGED, o);
            }
            case Notice.ReadMoved moved -> {
                o.addProperty("chat", moved.chat());
                o.add("party", party(roster, moved.party()));
                o.addProperty("seq", moved.seq());
                yield new Wire(SeatMethods.CHATS_READ, o);
            }
            case Notice.RequestsChanged ignored -> new Wire(SeatMethods.REQUESTS_CHANGED, o);
        };
    }

    static JsonArray requests(Roster roster, List<Requests.Request> requests, java.util.Map<String, String> groups) {
        JsonArray array = new JsonArray();
        requests.forEach(request -> array.add(request(roster, request, groups)));
        return array;
    }

    static List<Party> requestParties(List<Requests.Request> requests) {
        return requests.stream().flatMap(request -> parties(request).stream()).collect(Collectors.toList());
    }
}
