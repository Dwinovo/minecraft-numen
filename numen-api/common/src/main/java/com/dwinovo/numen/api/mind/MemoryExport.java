package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.memory.NoteBook;
import com.dwinovo.numen.api.library.FrontMatter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 她的记忆打成一个 zip 交给主人:当前的对话记录({@code conversation.jsonl},向服务端要来的原文)和札记({@code memory/} 下每条一个 {@code .md},
 * 带 front matter,向服务端要来的全部正文)。面板的"导出"用它,主人客户端把这些字节存成文件;服主看得到她的对话,主人也该能整份带走。
 */
public final class MemoryExport {

    /** 对话记录在 zip 里叫什么。 */
    static final String CONVERSATION = "conversation.jsonl";
    /** 札记目录在 zip 里叫什么。 */
    static final String MEMORY = "memory";

    private MemoryExport() {}

    /**
     * @param conversation 当前对话记录的原文;空串是没有
     * @param notes        她全部的札记,带正文
     * @return zip 的字节;对话记录和札记都没有时是一个空 zip
     */
    public static byte[] zip(String conversation, List<NoteBook.Note> notes) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            if (!conversation.isEmpty()) {
                add(zip, CONVERSATION, conversation);
            }
            for (NoteBook.Note note : notes) {
                add(zip, MEMORY + "/" + note.name() + ".md", render(note));
            }
        }
        return bytes.toByteArray();
    }

    private static String render(NoteBook.Note note) {
        Map<String, String> head = new LinkedHashMap<>();
        head.put("name", note.name());
        head.put("description", note.description());
        head.put("type", note.type());
        head.put("day", String.valueOf(note.day()));
        return FrontMatter.write(head, note.content() + "\n");
    }

    private static void add(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
