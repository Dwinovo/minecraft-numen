package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.memory.NoteBook;
import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.records.MemoryBook;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 她的记忆在数据库里的样子({@link MemoryBook}):一条一行,正文是不透明的文本。座位上只有索引随 {@code seat/open} 一次交给大脑,
 * 正文要才取。每个操作接数据库给的句柄,不开事务;同伴在表里是她的 UUID 的文本。
 */
final class HerMemory {

    private HerMemory() {}

    /** 她的索引:每条除正文外的字段,不读任何正文。 */
    static List<NoteBook.Header> index(Reads reads, UUID companion) {
        return MemoryBook.index(reads, companion.toString()).stream()
                .map(h -> new NoteBook.Header(h.name(), h.description(), h.type(), h.day())).toList();
    }

    static void put(Tx tx, UUID companion, NoteBook.Note note, long now) {
        MemoryBook.put(tx, companion.toString(),
                new MemoryBook.Memory(note.name(), note.description(), note.type(), note.day(), note.content()), now);
    }

    static void forget(Tx tx, UUID companion, String name) {
        MemoryBook.remove(tx, companion.toString(), name);
    }

    static void clear(Tx tx, UUID companion) {
        MemoryBook.forget(tx, companion.toString());
    }

    static Optional<NoteBook.Note> get(Reads reads, UUID companion, String name) {
        return MemoryBook.get(reads, companion.toString(), name).map(HerMemory::note);
    }

    /** 全部札记,带正文:导出用。 */
    static List<NoteBook.Note> all(Reads reads, UUID companion) {
        return MemoryBook.all(reads, companion.toString()).stream().map(HerMemory::note).toList();
    }

    /**
     * 旧文件里的札记交上来:她在服务端还没有任何记忆才收,有了就一条也不收(那些是她后来写的,旧的不该盖上去)。
     *
     * @return 收下几条
     */
    static int handover(Tx tx, UUID companion, List<NoteBook.Note> notes, long now) {
        if (MemoryBook.count(tx, companion.toString()) > 0) {
            return 0;
        }
        notes.forEach(note -> put(tx, companion, note, now));
        return notes.size();
    }

    private static NoteBook.Note note(MemoryBook.Memory memory) {
        return new NoteBook.Note(memory.name(), memory.description(), memory.type(), memory.day(), memory.content());
    }

    // ---- 线上的样子 ----

    static JsonObject toJson(NoteBook.Note note) {
        JsonObject o = headerJson(note.header());
        o.addProperty("content", note.content());
        return o;
    }

    static NoteBook.Note noteOf(JsonObject o) {
        return new NoteBook.Note(o.get("name").getAsString(), o.get("description").getAsString(), o.get("type").getAsString(),
                o.get("day").getAsInt(), o.get("content").getAsString());
    }

    static JsonObject headerJson(NoteBook.Header header) {
        JsonObject o = new JsonObject();
        o.addProperty("name", header.name());
        o.addProperty("description", header.description());
        o.addProperty("type", header.type());
        o.addProperty("day", header.day());
        return o;
    }

    static NoteBook.Header headerOf(JsonObject o) {
        return new NoteBook.Header(o.get("name").getAsString(), o.get("description").getAsString(), o.get("type").getAsString(),
                o.get("day").getAsInt());
    }
}
