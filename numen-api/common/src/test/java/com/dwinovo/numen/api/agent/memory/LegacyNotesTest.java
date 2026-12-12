package com.dwinovo.numen.api.agent.memory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 旧札记文件只为交给服务端一次:读得出来的原样读出,手改坏的跳过,交完目录改名不删。 */
class LegacyNotesTest {

    @TempDir
    Path home;

    private Path dir() throws Exception {
        return Files.createDirectories(home.resolve(LegacyNotes.DIRECTORY));
    }

    @Test
    void theNotesAreReadAsTheyWereWrittenAndABrokenFileIsSkipped() throws Exception {
        Path dir = dir();
        Files.writeString(dir.resolve("good.md"), "---\nname: good\ndescription: 读得出来\ntype: lesson\nday: 3\n---\n\n正文\n",
                StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("broken.md"), "---\nname: broken\n---\n\n正文\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("readme.txt"), "别人放进来的", StandardCharsets.UTF_8);

        assertEquals(List.of(new NoteBook.Note("good", "读得出来", "lesson", 3, "正文")), LegacyNotes.read(dir));
    }

    @Test
    void noDirectoryMeansNoNotes() {
        assertTrue(LegacyNotes.read(home.resolve(LegacyNotes.DIRECTORY)).isEmpty());
    }

    @Test
    void handingOverRenamesTheDirectoryAndDeletesNothing() throws Exception {
        Path dir = dir();
        Files.writeString(dir.resolve("good.md"), "---\ndescription: x\n---\n\n正文\n", StandardCharsets.UTF_8);

        LegacyNotes.handedOver(dir);

        assertFalse(Files.exists(dir));
        assertTrue(Files.exists(home.resolve("memory.handed-over").resolve("good.md")), "the files are still there");
        assertTrue(LegacyNotes.read(dir).isEmpty(), "so a later wipe cannot be undone by them");
    }
}
