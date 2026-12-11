package com.dwinovo.numen.api.agent.tool;

import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.Library;
import com.dwinovo.numen.api.library.LibraryHub;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 装技能的工具,从模型的入口调:技能正文原样是这次调用的结果;点了一个没有的技能,结果说没有这一份并列出能用的那些——主人在设置里
 * 关掉的不列,和系统提示里的技能表一样。
 */
class SkillToolTest {

    private static final UUID HER = UUID.randomUUID();

    @TempDir
    static Path home;

    private static SkillRegistry skills;

    @BeforeAll
    static void install() throws IOException {
        // 技能是主人库里的目录:skills/<命名空间>/<技能>/SKILL.md
        Path skill = Files.createDirectories(home.resolve("server").resolve("skills").resolve("gt").resolve("lumber"));
        Files.writeString(skill.resolve(SkillRegistry.SKILL_FILENAME), """
                ---
                name: lumber
                description: Fell a tree and take every log.
                ---

                # Felling trees

                Start from the lowest log.
                """);
        Path off = Files.createDirectories(home.resolve("server").resolve("skills").resolve("gt").resolve("masonry"));
        Files.writeString(off.resolve(SkillRegistry.SKILL_FILENAME), """
                ---
                name: masonry
                description: Lay stone walls.
                ---

                # Walls
                """);
        LibraryHub hub = LibraryHub.local(new com.dwinovo.numen.api.home.Home(home.resolve("server"),
                com.dwinovo.numen.api.NumenIo.inline("test")), com.dwinovo.numen.api.library.Switches.inMemory(),
                java.util.List.of(), java.util.Set.of());
        Library library = hub.library(SkillRegistry.KIND);
        skills = SkillRegistry.of(library, () -> java.util.List.of(new EntryId("gt", "lumber")));   // 她身上只挂着 lumber
    }

    private static String call(String args) {
        java.util.concurrent.CompletableFuture<String> result = new java.util.concurrent.CompletableFuture<>();
        new SkillTool().invoke(new com.dwinovo.numen.api.agent.tool.ToolCall("t1", SkillTool.NAME, args,
                new com.dwinovo.numen.api.agent.tool.ToolAnchor() {
                    @Override
                    public UUID entityUuid() {
                        return HER;
                    }

                    @Override
                    public com.dwinovo.numen.api.agent.memory.NoteBook notes() {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public SkillRegistry skills() {
                        return skills;
                    }

                    @Override
                    public java.util.concurrent.CompletableFuture<String> searchApi(String query, int maxResults) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.contact.Reply> listContacts() {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.contact.Reply> readMessages(String contact, Long before, int limit) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.contact.Reply> sendMessage(String to, String message, boolean everyone) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.scene.SceneReply> scene(
                            com.dwinovo.numen.api.scene.SceneRequest request) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.agent.llm.KeptPicture> keepPicture(
                            com.dwinovo.numen.api.agent.provider.Picture picture) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public QuestionDesk questions() {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public boolean channelVisit() {
                        return false;
                    }
                }, result::complete));
        return result.join();
    }

    @Test
    void theSkillsTextIsTheResult() {
        assertEquals("""
                <skill_content name="lumber">
                # Felling trees

                Start from the lowest log.
                </skill_content>""", call("{\"skill\": \"lumber\"}"));
    }

    @Test
    void anUnknownSkillSaysSoAndNamesTheSkillsSheCanUse() {
        String result = call("{\"skill\": \"no_such_skill\"}");
        assertTrue(result.contains("\"success\":false"), result);
        assertTrue(result.contains("unknown skill: no_such_skill; the skills are: lumber\""), result);
        assertTrue(skills.formatList().contains("- lumber: ") && !skills.formatList().contains("masonry"),
                skills.formatList());
    }
}
