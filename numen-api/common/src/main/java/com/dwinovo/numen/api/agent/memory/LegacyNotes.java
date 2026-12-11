package com.dwinovo.numen.api.agent.memory;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.library.FrontMatter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * 札记还在主人电脑上的时候的样子:她的家里 {@code memory/} 目录,一条一个带 front matter 的 {@code .md} 文件。现在札记在服务端,
 * 本类只为把那些旧文件交给服务端一次:读出来({@link #read}),服务端答复之后把目录改名({@link #handedOver}),旧文件不删。
 */
public final class LegacyNotes {

    /** 旧目录在她的家里叫什么。 */
    public static final String DIRECTORY = "memory";
    /** 交给服务端之后旧目录改成这个名字:它不再叫 {@code memory},以后清空了记忆也不会被旧文件翻回来。 */
    private static final String HANDED_OVER = "memory.handed-over";

    private LegacyNotes() {}

    /** 目录里的全部札记;没有这个目录是空表。缺 {@code description} 的读不出索引行,跳过并说清楚是哪个文件。 */
    public static List<NoteBook.Note> read(Path dir) {
        List<NoteBook.Note> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (Stream<Path> list = Files.list(dir)) {
            for (Path file : list.sorted().toList()) {
                if (file.getFileName().toString().endsWith(".md")) {   // 别的文件是别人放进来的,不碰
                    NoteBook.Note note = parse(file);
                    if (note != null) {
                        out.add(note);
                    }
                }
            }
        } catch (IOException e) {
            Constants.LOG.warn("[numen-memory] cannot read the old notes directory {}: {}", dir, e.toString());
        }
        return out;
    }

    /** 服务端答复了:旧目录改名,不删。改不成记一行,下次坐上座位还会再问。 */
    public static void handedOver(Path dir) {
        try {
            Files.move(dir, dir.resolveSibling(HANDED_OVER), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Constants.LOG.warn("[numen-memory] the server answered for the notes in {}, but the directory could not be renamed: {}",
                    dir, e.toString());
        }
    }

    private static NoteBook.Note parse(Path file) {
        String stem = file.getFileName().toString();
        stem = stem.substring(0, stem.length() - ".md".length());
        try {
            FrontMatter.Parsed parsed = FrontMatter.parse(Files.readString(file, StandardCharsets.UTF_8));
            String description = parsed.frontmatter().get("description");
            if (description == null || description.isBlank()) {
                Constants.LOG.warn("[numen-memory] {} has no description, left out", file);
                return null;
            }
            int day = 0;
            try {
                day = Integer.parseInt(parsed.frontmatter().getOrDefault("day", "0").trim());
            } catch (NumberFormatException notANumber) {
                // 手改过的文件:天数读不出就当第 0 天
            }
            return new NoteBook.Note(stem, description.strip(), parsed.frontmatter().getOrDefault("type", NoteBook.DEFAULT_TYPE),
                    day, parsed.content().strip());
        } catch (IOException e) {
            Constants.LOG.warn("[numen-memory] cannot read {}: {}", file, e.toString());
            return null;
        }
    }
}
