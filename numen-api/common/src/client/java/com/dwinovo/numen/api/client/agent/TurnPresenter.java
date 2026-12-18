package com.dwinovo.numen.api.client.agent;

import net.minecraft.client.resources.language.I18n;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.loop.LoopStatus;
import com.dwinovo.numen.api.agent.loop.Phase;
import com.dwinovo.numen.api.mind.ChatName;
import com.dwinovo.numen.api.mind.Feed;
import com.dwinovo.numen.api.client.chat.ChatDisplayModes;
import com.dwinovo.numen.api.client.chat.ChatLines;
import com.dwinovo.numen.api.client.hud.NumenHudToasts;
import com.dwinovo.numen.api.client.hud.SpeechBubbles;
import com.dwinovo.numen.api.client.ui.NumenToasts;
import com.dwinovo.numen.api.client.voice.SpokenVoice;
import com.dwinovo.numen.api.client.voice.VoicePipeline;
import net.minecraft.client.Minecraft;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 一只同伴的<b>表现层</b>:聊天框打字机、头顶气泡、聊天栏的话与提示、错误 toast、说话状态上报、
 * 流式语音(TTS)的接线与在飞文本缓冲。
 *
 * <p>吃她的大脑(在主人的客户端上)交来的 {@link Feed}({@link #on}):大脑只管什么时候调模型、派工具、停下来,不碰界面;这里只管
 * "她看/听起来在干什么",不碰会话与队列。删掉这一层,对话照常进行,只是又聋又哑。
 */
final class TurnPresenter {

    /**
     * 一次调模型的语音接线:正文增量的去处 + 收尾动作打包。语音未配置时是
     * {@link #SILENT_VOICE}(两样都是空操作)。
     */
    private record VoiceTurn(Consumer<String> sink, Runnable finish) {}

    private static final VoiceTurn SILENT_VOICE = new VoiceTurn(delta -> {}, () -> {});

    private final UUID entityUuid;
    /** 内核此刻的快照:打字机看"是不是在等模型",说话位看"是不是在输出"。 */
    private final Supplier<LoopStatus> status;
    /** 人设名(可空);偏好显示人设名时用。 */
    private final Supplier<String> personaName;
    /** 聊天框里发言用哪个名字:人设名或同伴注册名。 */
    private final Supplier<ChatName> chatName;

    /**
     * 本同伴的流式语音管线,懒创建:首次在声线库里 resolve 到这个 UUID 的
     * 绑定时才 new。未绑定 = 永远 null = 零开销。
     */
    private VoicePipeline voice;
    /** 这一次调模型的语音接线;{@link #beginTurn} 换上,{@link #endTurn} 收尾。 */
    private VoiceTurn voiceTurn = SILENT_VOICE;

    /** 在飞回复的已到 content 增量(流式打字机的数据源)。增量随内核的事件到达,只来自当前这次调用;
     *  回复落库/失败/切断时清空——committed 消息接管显示,永不双份。 */
    private final StringBuilder livePartial = new StringBuilder();
    /** 在飞回合的思考流(推理模型的 reasoning 增量)。与 {@link #livePartial} 同一套
     *  生命周期,落库后由 AssistantTurn 里那份 reasoning 接管显示,永不双份。 */
    private final StringBuilder liveReasoning = new StringBuilder();
    /** 上次刷进聊天框流式行的文本(变了才重刷,不逐 tick 折腾聊天框)。 */
    private String lastStreamedPartial = "";
    /** 上次发给服务端的说话状态(翻转才发包,不逐 tick 刷)。 */
    private boolean lastSpeakingSent;

    /** 说话状态翻转了往哪报:"大脑在想"服务端自己知道,这里只报朗读在不在放。 */
    private final Consumer<Boolean> speakingSink;

    TurnPresenter(UUID entityUuid, Supplier<LoopStatus> status, Supplier<String> personaName,
                  Supplier<ChatName> chatName, Consumer<Boolean> speakingSink) {
        this.entityUuid = entityUuid;
        this.status = status;
        this.personaName = personaName;
        this.chatName = chatName;
        this.speakingSink = speakingSink;
    }

    /** 大脑交来的事件在这里变成主人看得见、听得见的东西。 */
    void on(Feed event) {
        if (event instanceof Feed.TurnStart turn) {
            beginTurn(turn.ownerSpoke());
        } else if (event instanceof Feed.Delta delta) {
            delta(delta.content(), delta.reasoning());
        } else if (event instanceof Feed.Replied replied) {
            showReply(replied.content(), replied.hasToolCalls());
        } else if (event instanceof Feed.TurnCut) {
            endTurn();
        } else if (event instanceof Feed.Failed failed) {
            showFailure(CauseWords.text(failed.cause()));
        } else if (event instanceof Feed.Blocked blocked) {
            showBlocked(CauseWords.text(blocked.cause()));
        } else if (event instanceof Feed.Halted) {
            interruptVoice();
            SpeechBubbles.clear(entityUuid);
        }
    }

    /** Live partial of the in-flight assistant reply ("" when idle) — GUI typewriter source. */
    String livePartial() {
        return livePartial.toString();
    }

    /** 在飞回合的思考流("" = 没有或已落库)——G 面板思考块的流式数据源。 */
    String liveReasoning() {
        return liveReasoning.toString();
    }

    /** 每 client tick:语音管线推进、说话状态上报、聊天框打字机。 */
    void tick() {
        if (voice != null) voice.tick();
        syncSpeakingState();
        streamToChat();
    }

    /**
     * 她的大脑放掉了,这一套表现不再有事件进来:在飞的这次收尾,还在播的语音停下,对服务端报不在说话(断线时连接已拆,不报)。
     */
    void close() {
        endTurn();
        interruptVoice();
        if (lastSpeakingSent && Minecraft.getInstance().getConnection() != null) {
            lastSpeakingSent = false;
            speakingSink.accept(false);
        }
    }

    /** 说话人显示名:偏好为人设名且人设存在时用人设名,否则用花名册上的注册名。 */
    String speakerName() {
        if (chatName.get() == ChatName.PERSONA) {
            String persona = personaName.get();
            if (persona != null && !persona.isBlank()) {
                return persona;
            }
        }
        return String.valueOf(NumenRoster.instance().name(entityUuid));
    }

    // ---- 一次调模型 ----

    /**
     * 要调一次模型了:清掉上一次的半截文字,开一轮语音(若该同伴绑定了声线)。每次都
     * 重新读——声线库/绑定的编辑下一次生效;开新轮会打断上一轮还在播的残句。
     *
     * @param ownerBargeIn 主人的话还没被回应(硬停上一轮);否则句界衔接
     */
    private void beginTurn(boolean ownerBargeIn) {
        clearPartial();
        SpokenVoice cfg = SpokenVoice.of(entityUuid);
        if (cfg == null) {
            if (voice != null) voice.interrupt();   // 总开关关闭/解绑:静音存量队列
            voiceTurn = SILENT_VOICE;
            return;
        }
        if (voice == null) {
            voice = new VoicePipeline(entityUuid);
        }
        final var vp = voice;
        final int vgen = vp.beginTurn(cfg, ownerBargeIn);
        voiceTurn = new VoiceTurn(vp.deltaSink(vgen), () -> vp.endTurn(vgen));
    }

    /** 流式回复长出来一段:正文进打字机和语音,思考进思考流——主人能看见她在想什么,不只是省略号。 */
    private void delta(String content, String reasoning) {
        if (!content.isEmpty()) {
            livePartial.append(content);
            voiceTurn.sink().accept(content);
        }
        liveReasoning.append(reasoning);
    }

    /** 这次调模型结束了(回复落库、失败或被切断):语音收尾,半截文字作废,聊天框摘掉在飞行。 */
    private void endTurn() {
        voiceTurn.finish().run();
        voiceTurn = SILENT_VOICE;
        clearPartial();
        finishStreamLine();
    }

    /** 模型的一条回复落地:头顶气泡是回复的主显示(附近玩家都看得见),聊天框回显一份当日志。 */
    private void showReply(String content, boolean hasToolCalls) {
        // 没开过一轮就来的回复是外接大脑替她说的:没有增量可以边出边读,整段读出来(排到播放队尾,连续的话自然连播)
        boolean unprompted = voiceTurn == SILENT_VOICE;
        endTurn();   // committed 消息接管显示,半截打字与在飞行摘掉
        if (unprompted) {
            readAloud(content);
        }
        String shown = ChatDisplayModes.current().assistantText(content);
        if (!hasToolCalls) {
            Constants.LOG.info("[numen-entity#{}] assistant (final): {} chars", entityUuid, content.length());
        }
        // 最终回复和开工前的顺嘴一句(tool_calls 旁附的 content)同一个画法:是话就上气泡 + 字幕行,
        // 超长折叠,悬停看全文,完整记录在 G 面板。开工前没话说就不动气泡——上一句正文泡留着走完
        // 生命周期,身体动起来本身就是反馈;最终回复滤完为空(全是动作记号)时收起思考泡。
        if (!shown.isBlank()) {
            spoke(shown);
        } else if (!hasToolCalls) {
            SpeechBubbles.clear(entityUuid);
        }
    }

    /**
     * 她说出口了——<b>唯一的一处</b>。头顶气泡是主显示,聊天框回显一份当日志。
     */
    private void spoke(String said) {
        String shown = compact(said);
        SpeechBubbles.say(entityUuid, shown);
        ChatLines.companion(speakerName(), shown);
    }

    /**
     * 她向主人提了问题:主人不一定盯着这个会话,所以在聊天框留一行,文字是她的问句。不另造提醒。
     */
    void asked(com.dwinovo.numen.api.agent.tool.Asking asking) {
        String question = asking.questions().stream().map(q -> q.question()).collect(java.util.stream.Collectors.joining(" "));
        ChatLines.companion(speakerName(), question);
    }

    /**
     * 头顶气泡、聊天框这些寸土寸金的地方:段落间的空行折成单换行(空行只是模型的排版习惯)。
     * 对话面板不折——它要靠空行认出 Markdown 的块。
     */
    private static String compact(String text) {
        return text.replaceAll("\\n\\s*\\n+", "\n");
    }

    /** 整段读出来:按当前绑定现取声线;未绑声线 = 静默(气泡与聊天行照旧)。 */
    private void readAloud(String text) {
        SpokenVoice cfg = SpokenVoice.of(entityUuid);
        if (cfg == null) {
            return;
        }
        if (voice == null) {
            voice = new VoicePipeline(entityUuid);
        }
        voice.sayAppend(cfg, text);
    }

    /** 调用失败而且不再重试:必须让主人看见——沉进日志就是"已读不回"。 */
    private void showFailure(String words) {
        SpeechBubbles.clear(entityUuid);
        ChatLines.notice(speakerName(), I18n.get(Keys.TURN_FAILED, truncate(words, 90)));
        // HUD toast:玩家多半没开面板(Y/V 快捷对话),这是唯一接得住他的通道。
        NumenHudToasts.push(NumenToasts.Severity.ERROR, speakerName() + ": " + truncate(words, 90));
    }

    /** 端点不可用:配置问题不能静默——快捷键用户不开面板,聊天栏警示行是唯一出口。 */
    private void showBlocked(String problem) {
        ChatLines.notice(speakerName(), truncate(problem, 160));
        SpeechBubbles.clear(entityUuid);
    }

    /** 语音闭嘴:停播 + 清队列(打断/死亡)。 */
    private void interruptVoice() {
        if (voice != null) voice.interrupt();
    }

    /** 半截打字作废:正文与思考流一起清。 */
    private void clearPartial() {
        livePartial.setLength(0);
        liveReasoning.setLength(0);
    }

    /** 聊天框的打字机:在飞回复逐 tick 长出来——不开面板也能实时看她说话。 */
    private void streamToChat() {
        if (status.get().phase() != Phase.MODEL || livePartial.length() == 0) {
            return;
        }
        String filtered = compact(ChatDisplayModes.current().assistantText(livePartial.toString()));
        if (filtered.isBlank() || filtered.equals(lastStreamedPartial)) {
            return;
        }
        lastStreamedPartial = filtered;
        ChatLines.streaming(entityUuid, speakerName(), filtered);
    }

    /** 流式行收尾:摘掉在飞行(定格行由回复落地时补)。 */
    private void finishStreamLine() {
        if (!lastStreamedPartial.isEmpty()) {
            lastStreamedPartial = "";
            ChatLines.streamingDone(entityUuid);
        }
    }

    /** 大脑在输出(思考/生成/跑工具/语音在播)→ 告诉身体,好在说话期间注视主人。整理记忆不算说话。 */
    private void syncSpeakingState() {
        // 退出游戏的最后几个 client tick 里连接已拆——此时发包会在
        // PacketDistributor.sendToServer 里 NPE 崩掉客户端。断线期不发,
        // 状态留在 lastSpeakingSent 里,重连后首次翻转自然补上。
        if (Minecraft.getInstance().getConnection() == null) {
            return;
        }
        boolean voicePlaying = voice != null && voice.isSpeaking();
        boolean speaking = voicePlaying;
        if (speaking != lastSpeakingSent) {
            lastSpeakingSent = speaking;
            speakingSink.accept(speaking);
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}
