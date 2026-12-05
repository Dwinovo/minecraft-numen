package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.client.screen.UiTheme;
import net.minecraft.client.gui.GuiGraphics;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertSame;

class SharedBubbleRenderingTest {
    @Test
    void namedGuestBubbleHasNoCompanionAvatarInEitherTheme() {
        String previous = UiTheme.current().id();
        try {
            for (UiTheme theme : UiTheme.ALL) {
                UiTheme.set(theme.id());
                assertEquals(theme.accent(), ChatView.bubbleNameColor(true, null));
            }
        } finally {
            UiTheme.set(previous);
        }
    }

    @Test
    void companionReplyRetainsItsIdentityColor() {
        UUID companion = UUID.fromString("8c4ee476-33fa-494d-90c5-788cd535ff13");
        assertEquals(UiTheme.current().peerName(companion.hashCode()),
                ChatView.bubbleNameColor(false, companion));
        // A missing companion identity remains a defect, rather than being hidden.
        assertThrows(NullPointerException.class, () -> ChatView.bubbleNameColor(false, null));
    }

    @Test
    void failedSharedCardRenderReleasesOnlyItsOwnClipAndPropagatesFailure() throws Exception {
        ChatView view = new ChatView(null, () -> null);
        Class<?> card = Class.forName(ChatView.class.getName() + "$SharedButtons");
        var constructor = card.getDeclaredConstructor(UUID.class, String.class, int.class, int.class);
        constructor.setAccessible(true);
        Object block = constructor.newInstance(UUID.randomUUID(), "request", 100, 4);
        var render = ChatView.class.getDeclaredMethod("renderBlocks", GuiGraphics.class,
                int.class, int.class, int.class, int.class, List.class, float.class);
        render.setAccessible(true);
        TrackingGraphics graphics = new TrackingGraphics();
        InvocationTargetException error = assertThrows(InvocationTargetException.class,
                () -> render.invoke(view, graphics, 0, 0, 160, 120, List.of(block), .016f));
        assertSame(graphics.failure, error.getCause());
        assertEquals(1, graphics.enabled);
        assertEquals(3, graphics.depth, "The parent clip must survive; the chat clip must be released");
        assertEquals(1, graphics.resets);
    }

    private static final class TrackingGraphics extends GuiGraphics {
        final RuntimeException failure = new IllegalStateException("injected drawing failure");
        int depth = 3, enabled, resets;

        TrackingGraphics() { super(null, null); }
        @Override public void enableScissor(int x, int y, int right, int bottom) { depth++; enabled++; }
        @Override public void disableScissor() { depth--; }
        @Override public void setColor(float r, float g, float b, float a) {
            assertEquals(1f, r); assertEquals(1f, g); assertEquals(1f, b); assertEquals(1f, a);
            resets++;
        }
        @Override public void fill(int x, int y, int right, int bottom, int color) { throw failure; }
    }
}
