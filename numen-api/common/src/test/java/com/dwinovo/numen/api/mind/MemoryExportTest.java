package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.memory.NoteBook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 导出的 zip:她当前的对话记录和每条札记(带 front matter 的 {@code .md},正文是服务端给的全文);别的东西不在里面。 */
class MemoryExportTest {

    private static Map<String, String> unzip(byte[] zip) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                out.put(e.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    @Test
    void theConversationAndEveryNoteAreInTheZip() throws IOException {
        Map<String, String> files = unzip(MemoryExport.zip("{\"type\":\"user\"}\n", List.of(
                new NoteBook.Note("iron", "铁在东边", "world", 3, "铁在东边,山脚下。"),
                new NoteBook.Note("home", "家在山脚", "owner", 5, "家在山脚"))));

        assertEquals(List.of("conversation.jsonl", "memory/iron.md", "memory/home.md"), List.copyOf(files.keySet()));
        assertEquals("{\"type\":\"user\"}\n", files.get("conversation.jsonl"));
        String iron = files.get("memory/iron.md");
        assertTrue(iron.contains("name: iron") && iron.contains("description: 铁在东边") && iron.contains("type: world")
                && iron.contains("day: 3") && iron.contains("铁在东边,山脚下。"), iron);
    }

    @Test
    void aCompanionWhoNeverSaidAnythingExportsAnEmptyZip() throws IOException {
        assertTrue(unzip(MemoryExport.zip("", List.of())).isEmpty());
    }
}
