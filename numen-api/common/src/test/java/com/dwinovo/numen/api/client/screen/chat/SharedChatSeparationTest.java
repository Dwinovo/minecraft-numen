package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.agent.conversation.Transcript;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.client.agent.*;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.NumenTestLanguage;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Build the real feed, rather than testing a duplicate of the view's filtering policy. */
class SharedChatSeparationTest {
    private final UUID ai = UUID.randomUUID();
    private Conversation conversation;
    private Object previousConversations;
    private RemoteTranscripts transcripts;

    @BeforeEach void setup(@TempDir Path dir) throws Exception {
        NumenTestLanguage.install();
        var singleton = Conversations.class.getDeclaredField("instance"); singleton.setAccessible(true);
        previousConversations = singleton.get(null);
        var ctor = Conversations.class.getDeclaredConstructor(Path.class, Path.class); ctor.setAccessible(true);
        singleton.set(null, ctor.newInstance(dir.resolve("prefs.json"), dir.resolve("legacy.json")));
        NumenRoster.instance().replaceAll("test", List.of(new NumenRoster.Entry(ai, "DeepSeek")));
        conversation = new Conversation(ai.toString(), null, List.of(ai), 0);
        var field = RemoteCompanions.class.getDeclaredField("TRANSCRIPTS"); field.setAccessible(true);
        transcripts = (RemoteTranscripts) field.get(null);
        transcripts.page(conversation.id(), List.of(new Transcript.Entry(1000, ai,
                new ConvoState.Msg.User("Owner private message"), Map.of(ai, "owner-line"))), "", false);
        var view = JsonParser.parseString("""
                {"available":true,"owner":true,"waiting":0,"hasMore":true,"olderPage":false,"olderCursor":"older",
                "status":{"hold":"","phase":"IDLE","chatting":false,"thinking":false,"body":false,"goal":"","task":"","args":[]},
                "rows":[{"id":"alice","name":"Alice","question":"Alice question","reply":"Alice reply","created":1,
                "state":"AWAITING_OWNER","action":"collect wood","ahead":0,"detail":""},
                {"id":"bob","name":"Bob","question":"Bob question","reply":"Bob reply","created":2,
                "state":"ANSWERED","action":"","ahead":0,"detail":""}]}
                """).getAsJsonObject();
        SharedViews.replace(ai, view);
    }

    @AfterEach void cleanup() throws Exception {
        SharedViews.clear(); SharedRoster.clear(); NumenRoster.instance().clear(); transcripts.clear();
        var singleton = Conversations.class.getDeclaredField("instance"); singleton.setAccessible(true);
        singleton.set(null, previousConversations);
    }

    private List<?> feed(boolean shared, int width) throws Exception {
        ChatView view = new ChatView(new TestFont(), () -> conversation, shared);
        var build = ChatView.class.getDeclaredMethod("build", int.class); build.setAccessible(true);
        return (List<?>) build.invoke(view, width);
    }

    @Test void ownerChatContainsOnlyOwnerTranscript() throws Exception {
        String blocks = feed(false, 180).toString();
        assertTrue(blocks.contains("Owner private message"));
        assertFalse(blocks.contains("Alice question")); assertFalse(blocks.contains("Bob reply"));
    }

    @Test void sharedPageNamesEveryRecipientAndRetainsApprovalAndHistoryControls() throws Exception {
        for (int width : List.of(160, 320)) {
            List<?> blocks = feed(true, width);
            String text = blocks.toString();
            assertFalse(text.contains("Owner private message"));
            assertTrue(text.contains("label=Alice")); assertTrue(text.contains("label=Bob"));
            assertTrue(text.contains("DeepSeek → Alice")); assertTrue(text.contains("DeepSeek → Bob"));
            assertTrue(text.contains("request=alice") && text.contains("kind=1"));
            assertTrue(text.contains("request=older") && text.contains("kind=3"));
            assertEquals(4, blocks.stream().filter(b -> b.getClass().getSimpleName().equals("Bubble")).count());
        }
    }

    @Test void guestStillSeesSharedChatWithoutOwnerApprovalButtons() throws Exception {
        SharedViews.get(ai).addProperty("owner", false);
        String text = feed(false, 180).toString();
        assertTrue(text.contains("Alice question")); assertFalse(text.contains("kind=1"));
        assertTrue(text.contains("kind=4"));
    }

    @Test void sharedPageRendersAndScrollsWithoutMarkingPrivateMessagesRead() {
        ChatView view = new ChatView(new TestFont(), () -> conversation, true);
        var graphics = new TrackingGraphics();
        long before = Conversations.instance().lastSeen(conversation);
        view.render(graphics, 0, 0, 320, 1600, -1, -1);
        assertEquals(2, graphics.depth, "parent scissor must survive");
        assertTrue(graphics.drawn.contains("DeepSeek → Alice"));
        assertTrue(graphics.drawn.contains("DeepSeek → Bob"));
        assertFalse(graphics.drawn.contains("Owner private message"));
        assertEquals(before, Conversations.instance().lastSeen(conversation));
        view.mouseScrolled(1000);
        view.render(graphics, 0, 0, 180, 160, -1, -1);
        assertEquals(2, graphics.depth);
    }

    private static class TrackingGraphics extends GuiGraphics {
        int depth = 2;
        final List<String> drawn = new ArrayList<>();
        TrackingGraphics() { super(null, null); }
        @Override public void enableScissor(int x, int y, int right, int bottom) { depth++; }
        @Override public void disableScissor() { depth--; }
        @Override public void setColor(float r, float g, float b, float a) { }
        @Override public void fill(int x, int y, int right, int bottom, int color) { }
        @Override public int drawString(Font font, String text, int x, int y, int color, boolean shadow) {
            drawn.add(text); return x;
        }
        @Override public int drawString(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
            StringBuilder value = new StringBuilder();
            text.accept((index, style, cp) -> { value.appendCodePoint(cp); return true; });
            drawn.add(value.toString()); return x;
        }
    }

    private static class TestFont extends Font {
        TestFont() { super(id -> null, false); }
        @Override public int width(String text) { return text.length() * 6; }
        @Override public int width(FormattedCharSequence text) {
            int[] n = {0}; text.accept((i, style, cp) -> { n[0] += 6; return true; }); return n[0];
        }
        @Override public List<FormattedCharSequence> split(FormattedText text, int width) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            String s = text.getString(); int count = Math.max(1, width / 6);
            for (int i = 0; i < s.length(); i += count)
                lines.add(FormattedCharSequence.forward(s.substring(i, Math.min(s.length(), i + count)), Style.EMPTY));
            return lines;
        }
    }
}
