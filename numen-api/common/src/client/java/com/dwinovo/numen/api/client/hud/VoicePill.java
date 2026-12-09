package com.dwinovo.numen.api.client.hud;

import com.dwinovo.numen.api.client.agent.ConversationStatuses;
import com.dwinovo.numen.api.client.chat.QuickVoice;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.screen.chat.ContactLook;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.SafeUi;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.NumenSpace;
import com.dwinovo.numen.api.client.ui.part.Reveal;
import com.dwinovo.numen.api.client.ui.part.TalkPill;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * 按住说话的那一条在 HUD 上:{@link QuickVoice} 说这一次说话走到哪了,这里照着画 {@link TalkPill}。没有在说的时候它收起,
 * 收起的途中画的是最后看到的样子。
 */
final class VoicePill {

    private static final Frame FRAME = new Frame(ClientPrefs::motion);
    private static final Reveal REVEAL = new Reveal();
    /** 最后看到的那一次,与画它的零件(一次按下一个)。 */
    private static QuickVoice.View last;
    private static TalkPill pill;

    private VoicePill() {}

    static void render(GuiGraphics g) {
        SafeUi.run("voice-pill", () -> renderInner(g));
    }

    private static void renderInner(GuiGraphics g) {
        long now = System.currentTimeMillis();
        QuickVoice.View view = QuickVoice.view(now);
        if (view != null) {
            if (last == null || view.take() != last.take()) pill = new TalkPill();
            last = view;
        }
        if (last == null) return;
        NumenSpace space = NumenSpace.now();
        space.enter(g);
        try {
            FRAME.begin(new McDrawSurface(g, Minecraft.getInstance().font),
                    PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT), now);
            REVEAL.to(FRAME, view != null);
            if (REVEAL.gone(now)) {
                last = null;
                return;
            }
            WorldPlace at = WorldPlace.in(space);
            REVEAL.push(FRAME, at.cx(), at.bottom());
            pill.render(FRAME, new TalkPill.Model(last.target().id(),
                    ContactLook.avatar(last.target(), ConversationStatuses.of(last.target(), false)), last.stage(), last.level(),
                    last.heard(), last.elapsedMs()), at.cx(), at.bottom());
            REVEAL.pop(FRAME);
        } finally {
            space.exit(g);
        }
    }
}
