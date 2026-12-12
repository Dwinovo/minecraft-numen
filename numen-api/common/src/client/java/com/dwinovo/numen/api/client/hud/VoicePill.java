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
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * 按住说话的那一条在 HUD 上:{@link QuickVoice} 说这一次说话走到哪了,这里照着画 {@link TalkPill}。没有在说的时候不画:
 * 出现有过渡({@link Reveal}),收起没有。
 */
final class VoicePill {

    private static final Frame FRAME = new Frame(ClientPrefs::motion);
    /** 正在画的是哪一次按下,与画它的零件、它出现的那一下(一次按下各一个)。 */
    private static Object take;
    private static TalkPill pill;
    private static Reveal reveal;

    private VoicePill() {}

    static void render(GuiGraphicsExtractor g) {
        SafeUi.run("voice-pill", () -> renderInner(g));
    }

    private static void renderInner(GuiGraphicsExtractor g) {
        long now = System.currentTimeMillis();
        QuickVoice.View view = QuickVoice.view(now);
        if (view == null) {
            take = null;
            return;
        }
        if (view.take() != take) {
            take = view.take();
            pill = new TalkPill();
            reveal = new Reveal();
        }
        NumenSpace space = NumenSpace.now();
        space.enter(g);
        try {
            FRAME.begin(new McDrawSurface(g, Minecraft.getInstance().font),
                    PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT), now);
            WorldPlace at = WorldPlace.in(space);
            reveal.push(FRAME, at.cx(), at.bottom());
            pill.render(FRAME, new TalkPill.Model(view.target().id(),
                    ContactLook.avatar(view.target(), ConversationStatuses.of(view.target(), false)), view.stage(), view.level(),
                    view.heard(), view.elapsedMs()), at.cx(), at.bottom());
            reveal.pop(FRAME);
        } finally {
            space.exit(g);
        }
    }
}
