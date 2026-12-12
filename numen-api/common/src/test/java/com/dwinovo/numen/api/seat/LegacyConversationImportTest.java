package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.database.LegacySavedData;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.records.StreamBook;
import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 旧的对话记录文件进库:只导旧名册里每只同伴的当前会话,坏行跳过,旧文件不动,没有旧名册什么也不做。 */
@Tag("mc")
class LegacyConversationImportTest {

    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID HERS = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID HER_OLD = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID OTHERS = UUID.fromString("00000000-0000-0000-0000-0000000000d3");
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    private static ConvoState.Msg said(String text) {
        return new ConvoState.Msg.User("<query>" + text + "</query>");
    }

    /** 旧存档里 {@code data/numen_companions.dat} 的样子:每只同伴的名册条目带当时的 conversation。 */
    private static void writeRoster(Path dataFolder, UUID... pairs) throws Exception {
        CompoundTag companions = new CompoundTag();
        for (int i = 0; i < pairs.length; i += 2) {
            CompoundTag entry = new CompoundTag();
            entry.putString("name", "她" + i);
            entry.putString("owner", OWNER.toString());
            entry.putString("dimension", "minecraft:overworld");
            entry.put("pos", new IntArrayTag(new int[] {1, 2, 3}));
            entry.putString("conversation", pairs[i + 1].toString());
            companions.put(pairs[i].toString(), entry);
        }
        CompoundTag data = new CompoundTag();
        data.put("companions", companions);
        CompoundTag root = new CompoundTag();
        root.put("data", data);
        Path file = new LegacySavedData(dataFolder).file("numen_companions");
        Files.createDirectories(file.getParent());
        NbtIo.writeCompressed(root, file);
    }

    private static List<JsonObject> rowsOf(ConvoState.Msg... messages) {
        Rows.Writer writer = new Rows.Writer("t");
        List<JsonObject> rows = new ArrayList<>();
        for (ConvoState.Msg msg : messages) {
            rows.addAll(writer.write(msg));
        }
        return rows;
    }

    private static void writeFile(Path numen, UUID session, List<String> lines) throws Exception {
        Files.createDirectories(numen.resolve("conversations"));
        Files.write(numen.resolve("conversations").resolve(session + ".jsonl"), lines, StandardCharsets.UTF_8);
    }

    private static List<String> lines(List<JsonObject> rows) {
        return rows.stream().map(JsonObject::toString).toList();
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void eachCompanionsCurrentSessionComesInWithItsMarksAndTheOthersStayOnDisk(Engine engine, @TempDir Path dir) throws Exception {
        Path data = dir.resolve("data");
        Path numen = dir.resolve("numen");
        writeRoster(data, HER, HERS, OTHER, OTHERS);
        Rows.Writer writer = new Rows.Writer("t");
        List<JsonObject> hers = new ArrayList<>(rowsOf(said("一"), said("二")));
        JsonObject goal = new JsonObject();
        goal.addProperty("condition", "挖铁");
        goal.addProperty("met", false);
        goal.addProperty("sentinel", true);
        hers.add(writer.attach(Rows.GOAL_STATUS, goal));
        List<String> file = new ArrayList<>(lines(hers));
        file.add(1, "这不是 JSON");
        file.add("[1,2]");
        writeFile(numen, HERS, file);
        writeFile(numen, HER_OLD, lines(rowsOf(said("清空之前的"))));
        writeFile(numen, OTHERS, lines(rowsOf(said("另一只的"))));

        try (TestDb db = new TestDb(engine, Files.createDirectories(dir.resolve("db")),
                StreamBook.schema(new LegacyConversations(new LegacySavedData(data), numen)))) {
            assertEquals(HERS.toString(), db.read(r -> StreamBook.current(r, HER.toString())).orElseThrow());
            List<StreamBook.Row> imported = db.read(r -> HerRecord.drain(r, HERS.toString(), 1));
            assertEquals(hers.stream().map(JsonObject::toString).toList(), imported.stream().map(StreamBook.Row::body).toList(),
                    "the lines that read as JSON objects came in verbatim and in order; the two bad ones were skipped");
            assertEquals(Rows.MARK_GOAL_SET, imported.getLast().mark());
            assertEquals(1, db.read(r -> r.query("SELECT id FROM stream_sessions WHERE companion = ?",
                    row -> row.getString("id"), HER.toString())).size(), "the session from before her last clear is not hers to claim");
            assertEquals(1, db.read(r -> HerRecord.drain(r, OTHERS.toString(), 1)).size());

            db.reopen();
            assertEquals(3, db.read(r -> HerRecord.drain(r, HERS.toString(), 1)).size(), "reopening does not import again");
            assertTrue(Files.exists(numen.resolve("conversations").resolve(HER_OLD + ".jsonl")), "no old file is deleted");
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aWorldWithoutTheOldRosterImportsNothing(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, Files.createDirectories(dir.resolve("db")),
                StreamBook.schema(new LegacyConversations(new LegacySavedData(dir.resolve("data")), dir.resolve("numen"))))) {
            assertTrue(db.read(r -> StreamBook.current(r, HER.toString())).isEmpty());
        }
    }
}
