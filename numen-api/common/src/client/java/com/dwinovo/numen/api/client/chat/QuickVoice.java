package com.dwinovo.numen.api.client.chat;

import net.minecraft.client.resources.language.I18n;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.NumenGateway;
import com.dwinovo.numen.api.client.agent.Conversations;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.hud.TalkHint;
import com.dwinovo.numen.api.client.stt.MicrophoneManager;
import com.dwinovo.numen.api.client.stt.VoiceInputController;
import com.dwinovo.numen.api.client.platform.ClientServices;
import com.dwinovo.numen.api.client.ui.part.TalkPill;

/**
 * 快捷语音:对讲机式按住说话,松开把最终转写直接发给当前交互对象
 * ({@link SelectedCompanion#resolveTarget()}),走与文字完全相同的
 * {@link NumenGateway#emit} 管线。目标在按下那一刻锁定——说到一半转头不换收件人。
 *
 * <p>这一次说话走到哪了(在听、在认、发出去了)由 {@link #view} 说,HUD 上那一条胶囊照着画;没成的(没选人、没听清、
 * 没送到、识别出错)收起胶囊,原因在准星下面闪一行({@link TalkHint#flash})。
 */
public final class QuickVoice {

    /** 发出去以后胶囊还留多久(照原型:打了勾停一会儿再收)。 */
    private static final long SENT_HOLD_MS = 900;
    private static final long NOTICE_MS = 3000;

    /** 一次按住说话,从按下到收场。 */
    private static final class Take {
        final Conversation target;
        final long startedAt = System.currentTimeMillis();
        TalkPill.Stage stage = TalkPill.Stage.LISTENING;
        String heard = "";
        /** 松开的时刻;0 = 还按着。 */
        long releasedAt;
        /** 发出去的时刻;0 = 还没有。 */
        long sentAt;

        Take(Conversation target) {
            this.target = target;
        }
    }

    /**
     * 这一次说话此刻的样子。
     *
     * @param take      是哪一次:同一次按下每帧是同一个对象
     * @param level     此刻的音量 0..1
     * @param heard     听出来的字;还没有是空串
     * @param elapsedMs 说了多久(松开以后不再走)
     */
    public record View(Object take, Conversation target, TalkPill.Stage stage, float level, String heard, long elapsedMs) {}

    /** 正在进行或刚发出去的那一次;没有、或没成而收场了是 null。 */
    private static Take take;

    private QuickVoice() {}

    /** 按键按下(NumenKeys 轮询的按下沿)。 */
    public static void press() {
        if (take != null && take.stage == TalkPill.Stage.LISTENING) {
            return;
        }
        Conversation t = SelectedCompanion.resolveTarget();
        if (t == null) {
            flash(I18n.get(Keys.QUICKVOICE_PICK_FIRST));
            return;
        }
        Take mine = new Take(t);
        boolean ok = VoiceInputController.start(ClientServices.STT,
                partial -> mine.heard = partial == null ? "" : partial,
                text -> deliver(mine, text),
                status -> fail(mine, status));
        if (ok) take = mine;
    }

    /** 按键松开:停采集,进入转写等待态,最终转写异步回 {@link #deliver}。 */
    public static void release() {
        if (take != null && take.stage == TalkPill.Stage.LISTENING) {
            take.stage = TalkPill.Stage.WORKING;
            take.releasedAt = System.currentTimeMillis();
            VoiceInputController.stop();
        }
    }

    private static void deliver(Take mine, String text) {
        String said = text == null ? "" : text.trim();
        if (said.isEmpty()) {
            fail(mine, I18n.get(Keys.QUICKVOICE_UNHEARD));
            return;
        }
        if (!Conversations.instance().say(mine.target, said)) {
            fail(mine, I18n.get(Keys.CHAT_NOT_RECEIVED, name(mine.target)));
            return;
        }
        ChatLines.owner(name(mine.target), said, true);
        mine.heard = said;
        mine.stage = TalkPill.Stage.SENT;
        mine.sentAt = System.currentTimeMillis();
        if (mine.releasedAt == 0) mine.releasedAt = mine.sentAt;
    }

    /** 这一次没成:胶囊收起,原因闪一行。 */
    private static void fail(Take mine, String why) {
        if (take == mine) take = null;
        flash(why);
    }

    /** 这一次说话此刻的样子,给画它的那一层;没有在说、或发出去已经过了 {@link #SENT_HOLD_MS} 是 null。 */
    public static View view(long nowMs) {
        Take t = take;
        if (t == null || t.sentAt != 0 && nowMs >= t.sentAt + SENT_HOLD_MS) return null;
        boolean listening = t.stage == TalkPill.Stage.LISTENING;
        return new View(t, t.target, t.stage, listening ? MicrophoneManager.level() : 0f, t.heard,
                (t.releasedAt != 0 ? t.releasedAt : nowMs) - t.startedAt);
    }

    private static String name(Conversation c) {
        return c.displayName(NumenRoster.instance()::name);
    }

    private static void flash(String text) {
        TalkHint.flash(text, NOTICE_MS);
    }

    public static void clear() {
        take = null;
    }
}
