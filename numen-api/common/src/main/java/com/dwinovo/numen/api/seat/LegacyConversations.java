package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.database.LegacySavedData;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.records.StreamBook;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 数据库之前的对话记录({@code <存档>/numen/conversations/<会话 uuid>.jsonl},一行一条 JSON)导进 {@link StreamBook}:{@link StreamBook#schema} 的第二步,
 * 表第一次建好之后只跑一次。文件名只有会话 id,哪只同伴的会话只有旧名册({@code numen_companions}) 里每只同伴当时的 {@code conversation} 知道,
 * 所以只导各同伴的当前会话;清空上下文之前的旧会话文件属于谁已经不可考,留在磁盘上不动。旧文件都不删。
 *
 * <p>读不成 JSON 对象的行跳过,每个文件记一行说跳过了几行;其余的行原样(同一份 {@link HerRecord#newRow})进库。名册文件不存在(新世界)什么也不做。
 */
public final class LegacyConversations implements Step {

    /** 旧会话文件所在的目录在 Numen 目录里的名字。 */
    private static final String DIRECTORY = "conversations";

    private final Path dataFolder;
    private final Path conversations;

    /**
     * @param dataFolder 世界存档的 {@code data/}:旧名册在这里({@link LegacySavedData})
     * @param numenDir   世界存档里的 Numen 目录:旧会话文件在它的 {@code conversations/} 下
     */
    public LegacyConversations(Path dataFolder, Path numenDir) {
        this.dataFolder = dataFolder;
        this.conversations = numenDir.resolve(DIRECTORY);
    }

    @Override
    public void apply(Tx tx) {
        LegacySavedData.read(dataFolder, "numen_companions").ifPresent(saved -> {
            for (Map.Entry<UUID, CompanionRegistry.Entry> companion : CompanionRegistry.decode(saved).entrySet()) {
                UUID session = companion.getValue().conversation();
                if (session != null) {
                    importSession(tx, companion.getKey().toString(), session.toString());
                }
            }
        });
    }

    /** 这一只的当前会话:库里已经有她的会话就是跑过了,跳过。 */
    private void importSession(Tx tx, String companion, String session) {
        if (StreamBook.current(tx, companion).isPresent()) {
            return;
        }
        StreamBook.begin(tx, companion, session, System.currentTimeMillis());
        Path file = conversations.resolve(session + ".jsonl");
        if (!Files.isRegularFile(file)) {
            return;
        }
        List<StreamBook.NewRow> rows = new ArrayList<>();
        int skipped = 0;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    if (JsonParser.parseString(line) instanceof JsonObject row) {
                        rows.add(HerRecord.newRow(row));
                        continue;
                    }
                } catch (JsonParseException unreadable) {
                    // 和不是 JSON 对象的行一样跳过,下面一起记账
                }
                skipped++;
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the conversation " + file, e);
        }
        if (skipped > 0) {
            Constants.LOG.warn("[numen-convo] skipped {} unreadable line(s) importing {}", skipped, file.getFileName());
        }
        if (!rows.isEmpty()) {
            StreamBook.append(tx, session, rows);
        }
        Constants.LOG.info("[numen-convo] imported {} row(s) of {} for {}", rows.size(), session, companion);
    }
}
