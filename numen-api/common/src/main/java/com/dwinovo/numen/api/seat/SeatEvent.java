package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.social.MessageRef;
import com.dwinovo.numen.api.talk.Spoken;
import com.google.gson.JsonObject;

import java.util.UUID;

/**
 * 座位上发出的一件事:世界上发生的、别人对她说的,或一段在主人断线时被切断的程序留下的结局。每条在她的队列(服务端的数据库里)有一个
 * 递增的编号,留到大脑把它消化进记录;带着发生那一刻的代数与时间(真实时间在条目里,游戏刻与游戏里的时刻在这里)。事件不带她的样子:样子一轮开头
 * {@code state/get} 取一次,程序结局随带。
 *
 * @param companion  哪只同伴的座位
 * @param seq        编号,同一只同伴的队列里从 1 起递增、不复用;还没存进队列的是 0
 * @param generation 事件发生时她的身体的代数
 * @param entry      事件条目(种类、正文、真实时间、急不急、编号),存进队列的与上线的是同一个编码
 * @param outcome    被切断的程序的结局;别的事件是 null
 * @param spoken     别人对她说的话:是谁、在哪儿说的,她回话与替谁做事都按它;别的事件是 null
 * @param message    联系人发来的消息叫醒了她({@link EventTypes#MESSAGE}):指着哪段聊天的哪一条;别的事件是 null。队列里存的条目正文是空的,
 *                   消息的原文不抄进队列;条目交给大脑的那一刻服务端把它展开成她没读过的几句({@link #unfold})
 * @param gameTime   发生那一刻主世界的游戏刻
 * @param dayTime    发生那一刻主世界的时刻
 */
public record SeatEvent(UUID companion, long seq, long generation, EventQueue.Entry entry, Program.Outcome outcome,
                        Spoken spoken, long gameTime, long dayTime, Pointer message) {

    /**
     * 指向一条消息:哪段聊天、第几条。展开之后({@link #unfold})再带上给界面看的两样——那段聊天叫什么、那条话是谁说的(名字,不知道是空串);
     * 存在队列里的只有前两样。
     */
    public record Pointer(String chat, long seq, String chatName, String author) {

        public Pointer(MessageRef ref) {
            this(ref.chat(), ref.seq(), null, null);
        }

        public MessageRef ref() {
            return new MessageRef(chat, seq);
        }

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("chat", chat);
            o.addProperty("seq", seq);
            if (chatName != null) {
                o.addProperty("chat_name", chatName);
                o.addProperty("author", author);
            }
            return o;
        }

        static Pointer fromJson(JsonObject o) {
            return new Pointer(o.get("chat").getAsString(), o.get("seq").getAsLong(),
                    o.has("chat_name") ? o.get("chat_name").getAsString() : null,
                    o.has("author") ? o.get("author").getAsString() : null);
        }
    }

    /** 一条服务端发出的事件条目;编号待存进队列时盖上。 */
    static SeatEvent of(UUID companion, long generation, EventQueue.Entry entry, long gameTime, long dayTime) {
        return new SeatEvent(companion, 0, generation, entry, null, null, gameTime, dayTime, null);
    }

    /** 同上,事件是别人对她说的话。 */
    static SeatEvent ofSpoken(UUID companion, long generation, EventQueue.Entry entry, Spoken spoken, long gameTime,
                              long dayTime) {
        return new SeatEvent(companion, 0, generation, entry, null, spoken, gameTime, dayTime, null);
    }

    /** 同上,事件是一段程序的结局:正文是回执里的文字。 */
    static SeatEvent ofOutcome(UUID companion, long generation, EventQueue.Entry entry, Program.Outcome outcome,
                               long gameTime, long dayTime) {
        return new SeatEvent(companion, 0, generation, entry, outcome, null, gameTime, dayTime, null);
    }

    /** 同上,事件是联系人的一条消息叫醒了她:正文是空的,只有指针。 */
    static SeatEvent ofMessage(UUID companion, long generation, EventQueue.Entry entry, MessageRef message, long gameTime,
                               long dayTime) {
        return new SeatEvent(companion, 0, generation, entry, null, null, gameTime, dayTime, new Pointer(message));
    }

    /** 盖上序号:事件在队列里的编号,里面的条目也带着它。 */
    SeatEvent withSeq(long seq) {
        return new SeatEvent(companion, seq, generation, entry.withSeq(seq), outcome, spoken, gameTime, dayTime, message);
    }

    /** 同一条,条目的急不急按队列的规则生效({@link EventQueue#effective})。存进队列的是生效后的。 */
    SeatEvent effective() {
        return new SeatEvent(companion, seq, generation, EventQueue.effective(entry), outcome, spoken, gameTime, dayTime, message);
    }

    /** 指针展开之后的同一条:条目的字是那一块聊天记录,指针带上聊天的名字与说话人的名字。 */
    SeatEvent unfold(String text, String chatName, String author) {
        return new SeatEvent(companion, seq, generation, new EventQueue.Entry(entry.type(), text, entry.ts(), entry.urgent(),
                entry.result(), entry.seq(), entry.speaker()), outcome, spoken, gameTime, dayTime,
                new Pointer(message.chat(), message.seq(), chatName, author));
    }

    /** 存进队列的那一列正文:事件的 JSON 去掉队列自己记的两样(哪只同伴、第几条)。 */
    JsonObject toBody() {
        JsonObject o = toJson();
        o.remove("companion");
        o.remove("seq");
        return o;
    }

    /** {@link #toBody} 的逆,带上队列里的键。 */
    static SeatEvent fromBody(UUID companion, long seq, JsonObject body) {
        JsonObject o = body.deepCopy();
        o.addProperty("companion", companion.toString());
        o.addProperty("seq", seq);
        return fromJson(o);
    }

    /** 事件种类。 */
    public String type() {
        return entry.type();
    }

    /** 事件正文。 */
    public String text() {
        return entry.text();
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("companion", companion.toString());
        o.addProperty("seq", seq);
        o.addProperty("generation", generation);
        o.add("entry", entry.toJson());
        if (outcome != null) {
            o.add("outcome", ProgramResult.outcomeJson(outcome));
        }
        if (spoken != null) {
            o.add("spoken", spoken.toJson());
        }
        if (message != null) {
            o.add("message", message.toJson());
        }
        o.addProperty("game_time", gameTime);
        o.addProperty("day_time", dayTime);
        return o;
    }

    public static SeatEvent fromJson(JsonObject o) {
        long seq = o.get("seq").getAsLong();
        return new SeatEvent(UUID.fromString(o.get("companion").getAsString()), seq,
                o.get("generation").getAsLong(), EventQueue.Entry.fromJson(o.getAsJsonObject("entry")).withSeq(seq),
                o.has("outcome") ? ProgramResult.outcomeOf(o.getAsJsonObject("outcome")) : null,
                o.has("spoken") ? Spoken.fromJson(o.getAsJsonObject("spoken")) : null,
                o.get("game_time").getAsLong(), o.get("day_time").getAsLong(),
                o.has("message") ? Pointer.fromJson(o.getAsJsonObject("message")) : null);
    }
}
