package com.dwinovo.numen.api.client.screen;

import com.dwinovo.numen.api.network.payload.SharedControlPayload;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.resources.language.NumenTestLanguage;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class TaskBoardViewTest {
    @BeforeAll static void language() { NumenTestLanguage.install(); }
    @Test void guestsCannotSeeOwnerApprovalControlsEvenForAPendingProposal() {
        var row = JsonParser.parseString("{\"state\":\"AWAITING_OWNER\"}").getAsJsonObject();
        var owner = JsonParser.parseString("{\"owner\":true,\"rows\":[{\"state\":\"AWAITING_OWNER\"}]}").getAsJsonObject();
        var guest = owner.deepCopy(); guest.addProperty("owner", false);
        assertEquals(1, TaskBoardView.pendingCount(owner));
        assertEquals(0, TaskBoardView.pendingCount(guest));
        assertEquals(java.util.List.of(SharedControlPayload.APPROVE, SharedControlPayload.DENY), TaskBoardView.controls(owner, row));
        assertEquals(java.util.List.of(SharedControlPayload.CANCEL), TaskBoardView.controls(guest, row));
        row.addProperty("state", "EXECUTING");
        assertTrue(TaskBoardView.controls(owner, row).isEmpty());
    }
    @Test void aRenderingFailureReleasesTheTaskBoardClip() {
        var graphics = new TrackingGraphics();
        assertThrows(RuntimeException.class, () -> new TaskBoardView(null).render(graphics, null, 0, 0, 200, 150));
        assertEquals(2, graphics.depth);
    }
    private static class TrackingGraphics extends GuiGraphics {
        int depth = 2;
        final java.util.List<String> drawn = new java.util.ArrayList<>();
        TrackingGraphics() { super(null, null); }
        @Override public void enableScissor(int x, int y, int right, int bottom) { depth++; }
        @Override public void disableScissor() { depth--; }
        @Override public void fill(int x, int y, int right, int bottom, int color) { }
        @Override public int drawString(Font font, String text, int x, int y, int color, boolean shadow) { return font.width(text); }
        @Override public int drawString(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
            var value = new StringBuilder();
            text.accept((index, style, cp) -> { value.appendCodePoint(cp); return true; });
            drawn.add(value.toString()); return x;
        }
    }

    @ParameterizedTest @ValueSource(ints = {180, 320})
    void fullTaskAndApprovalCardsRenderAndScrollInNarrowAndWidePanels(int width) throws Exception {
        var view = JsonParser.parseString("""
                {"owner":true,"ownerWaiting":1,"status":{"phase":"TOOLS","body":true,"chatting":false,"thinking":false,"hold":"","goal":"Build a shelter, return home and keep the tools safe",
                "task":"","args":[],"plan":[{"content":"Gather wood and verify inventory","state":"COMPLETED"},{"content":"Build shelter and return home","state":"IN_PROGRESS"}]},
                "rows":[{"id":"request","state":"AWAITING_OWNER","name":"Visitor","question":"Please collect more wood for me", "action":"Collect wood", "detail":"","ahead":0}]}
                """).getAsJsonObject();
        TaskBoardView board = new TaskBoardView(new TestFont());
        var graphics = new TrackingGraphics();
        board.render(graphics, view, 0, 0, width, 160);
        assertEquals(2, graphics.depth);
        var buttons = TaskBoardView.class.getDeclaredField("buttons"); buttons.setAccessible(true);
        assertTrue(((java.util.List<?>)buttons.get(board)).isEmpty(), "off-screen controls must not be clickable");
        board.scroll(-1000);
        board.render(graphics, view, 0, 0, width, 160);
        assertEquals(2, ((java.util.List<?>)buttons.get(board)).size(), "both owner decisions must be reachable after scrolling");
        assertEquals(2, graphics.depth);
    }

    @Test void sharedConsultationDoesNotLookIdleWhileTheBodyIsRunning() {
        var view = JsonParser.parseString("""
                {"owner":false,"status":{"phase":"IDLE","body":true,"chatting":true,"thinking":true,"hold":"","goal":"",
                "task":"","args":[],"plan":[]},"rows":[]}
                """).getAsJsonObject();
        var graphics = new TrackingGraphics();
        new TaskBoardView(new TestFont()).render(graphics, view, 0, 0, 1000, 600);
        assertTrue(graphics.drawn.contains(net.minecraft.client.resources.language.I18n.get("numen.tasks.phase.CHAT")));
        assertFalse(graphics.drawn.contains(net.minecraft.client.resources.language.I18n.get("numen.tasks.phase.IDLE")));
    }

    private static class TestFont extends Font {
        TestFont() { super(id -> null, false); }
        @Override public int width(String text) { return text.length() * 6; }
        @Override public java.util.List<FormattedCharSequence> split(FormattedText text, int width) {
            var lines = new java.util.ArrayList<FormattedCharSequence>();
            String s = text.getString(); int count = Math.max(1, width / 6);
            for (int i = 0; i < s.length(); i += count)
                lines.add(FormattedCharSequence.forward(s.substring(i, Math.min(s.length(), i + count)), Style.EMPTY));
            return lines;
        }
    }
}
