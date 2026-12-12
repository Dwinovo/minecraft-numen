package com.dwinovo.numen.api.agent.memory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** 测试里的"服务端":札记放在内存里,每一次写都记在 {@link #log} 里。 */
public final class MemoryShelf implements NoteBook.Shelf {

    public final Map<String, NoteBook.Note> held = new LinkedHashMap<>();
    public final List<String> log = new ArrayList<>();

    @Override
    public void put(NoteBook.Note note) {
        held.put(note.name(), note);
        log.add("put " + note.name());
    }

    @Override
    public void forget(String name) {
        held.remove(name);
        log.add("forget " + name);
    }

    @Override
    public void clear() {
        held.clear();
        log.add("clear");
    }

    @Override
    public CompletableFuture<NoteBook.Note> get(String name) {
        return CompletableFuture.completedFuture(held.get(name));
    }
}
