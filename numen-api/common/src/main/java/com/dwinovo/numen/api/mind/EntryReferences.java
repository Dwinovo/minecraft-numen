package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.library.LibraryKind;
import com.dwinovo.numen.api.store.Atomic;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** 只改绑定和偏好里指向该条目的字段,保留版本号、未知字段与未连接同伴的其余绑定。 */
final class EntryReferences {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private record Change(Path file, String before, String after) {}
    private final List<Change> changes = new ArrayList<>();
    private int applied;

    /** 旧布局要尽量抢救能读的条目。主动改名则可以在写入前拒绝整次操作。 */
    enum Operation { MIGRATION, RENAME }
    private final Operation operation;

    private EntryReferences(Operation operation) {
        this.operation = operation;
    }

    static EntryReferences plan(Path client, LibraryKind kind, String from, String to, Operation operation) throws IOException {
        var plan = new EntryReferences(operation);
        Path companions = client.resolve(ClientMachine.COMPANIONS);
        if (Files.isDirectory(companions, LinkOption.NOFOLLOW_LINKS)) {
            try (var homes = Files.list(companions)) {
                for (Path home : homes.sorted().toList()) {
                    if (Files.isDirectory(home, LinkOption.NOFOLLOW_LINKS))
                        plan.edit(home.resolve(Bindings.FILE), binding -> repoint(binding, kind, from, to));
                }
            }
        }
        plan.edit(client.resolve(ClientPrefs.FILE), root -> {
            if (root.get("disabled") instanceof JsonObject off && off.get(kind.dir()) instanceof JsonArray ids) {
                if (operation == Operation.MIGRATION) replace(ids, from, to);
                else ClientPrefs.moveSwitch(ids, from, to);
            }
        });
        return plan;
    }

    private static void repoint(JsonObject binding, LibraryKind kind, String from, String to) {
        for (Slot slot : Slot.values()) {
            if (!slot.kind().equals(kind)) {
                continue;
            }
            JsonElement value = binding.get(slot.wire());
            if (value instanceof JsonObject bound) {
                replace(bound, "id", from, to);
            } else {
                replace(binding, slot.wire(), from, to);
            }
        }
        for (Mount mount : Mount.values()) {
            if (mount.kind().equals(kind) && binding.get(mount.wire()) instanceof JsonArray ids) {
                replace(ids, from, to);
            }
        }
    }

    private void edit(Path path, Consumer<JsonObject> change) throws IOException {
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("invalid reference file " + path);
        String before = Files.readString(path);
        try {
            JsonObject document = JsonParser.parseString(before).getAsJsonObject();
            JsonObject original = document.deepCopy();
            change.accept(document);
            if (!original.equals(document)) changes.add(new Change(path, before, GSON.toJson(document)));
        } catch (com.google.gson.JsonParseException | IllegalStateException | UnsupportedOperationException malformed) {
            if (operation == Operation.RENAME) throw new IOException("cannot read " + path, malformed);
            Constants.LOG.warn("[numen-library] {} cannot be read, left as it is: {}", path, malformed.toString());
        }
    }

    void apply() throws IOException {
        for (Change change : changes) {
            if (!change.before.equals(Files.readString(change.file)))
                throw new IOException("reference changed: " + change.file);
            Atomic.write(change.file, change.after);
            applied++;
        }
    }

    void rollback() throws IOException {
        while (applied > 0) {
            Change change = changes.get(--applied);
            if (!change.after.equals(Files.readString(change.file)))
                throw new IOException("reference changed: " + change.file);
            Atomic.write(change.file, change.before);
        }
    }

    private static void replace(JsonObject o, String key, String from, String to) {
        if (o.get(key) instanceof JsonPrimitive p && p.getAsString().equals(from)) {
            o.addProperty(key, to);
        }
    }

    private static void replace(JsonArray array, String from, String to) {
        for (int i = 0; i < array.size(); i++) {
            if (array.get(i) instanceof JsonPrimitive p && p.getAsString().equals(from)) {
                array.set(i, new JsonPrimitive(to));
            }
        }
    }
}
