package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.client.command.Completion;
import com.dwinovo.numen.api.client.consent.ConsentCards;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.FadeLayers;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.widget.TextField;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.client.screen.Nb;
import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 聊天输入行——NumenUI 版的瓤,照原型:一条单行的圆角输入框,左边输入框,右边一格图标。
 * 那一格按状态换:有字是发送,空着是麦克风,她在忙时空着是叫停,录音中是停止录音——
 * 同一个位置只放一件事,换的时候旧的缩小淡出、新的放大淡入。输入框走 TextField(回车发送),
 * 不画框线,底色与描边是这一整条圆角框的;聚焦时描边换成强调色。
 *
 * <p>斜杠命令整个归这条输入行:补全弹层、面板类命令(/skills)在原位开面板、发送时
 * 的拦截("是 / 开头?在本地跑完,不往下走",见 {@code ChatCommands})。宿主只收到
 * 两样东西:真正要说给她的话({@link Host#onSend})和命令的回话
 * ({@link Host#onCommandReply})。G 面板和 Y 快捷对话用的是同一条输入行,差别只在
 * 宿主和带哪几颗键({@link Key}):快捷对话不带麦克风——快捷语音有自己的按住说话键,
 * 不搞两条语音路。
 */
public final class ChatInputBar {

    /** 这条输入行右边那一格会轮到哪几种;G 面板全要,快捷对话不要麦克风(它有自己的按住说话键)。 */
    public enum Key { MIC, SEND, STOP }

    /** 右边那一格此刻是什么。 */
    private enum Act { SEND, MIC, RECORDING, STOP }


    /** 宿主回调面:说话/麦克风/叫停,以及"这几颗键此刻可不可按"。 */
    public interface Host {
        /** 主人真要说给她的话(斜杠命令不会走到这儿,已在输入行本地跑完)。 */
        void onSend(String text);

        /** 只有带 {@link Key#MIC} 的输入行会调。 */
        default void onMicToggle() {}

        void onAbort();

        boolean canAbort();

        /** 输入框占位文案(随麦克风状态变)。 */
        String hint();

        /**
         * 这条输入行对着的那位的大脑;null = 会话没有单一的主。斜杠命令能不能在这里用只看它:
         * null 时补全只给一行灰着的 {@link com.dwinovo.numen.api.client.command.ChatCommands#soloOnly()},
         * 回车回的也是这一句,斜杠输入不会当话发出去。
         */
        com.dwinovo.numen.api.client.agent.CompanionView loop();

        /** 这条输入行对着的会话;`@` 补的是它里面的人。null = 没选。 */
        com.dwinovo.numen.api.agent.conversation.Conversation conversation();

        /** 斜杠命令跑完回给主人的话;null = 这条命令不吭声(或已在原位开了面板)。画在哪、留多久是宿主的事。 */
        void onCommandReply(String reply);

        /**
         * 斜杠命令要把主人带去她资料页的某一节({@code /memory}):宿主翻过去并滚到那一节,返回 {@code true};
         * 没有资料页的宿主返回 {@code false},命令回一句"得在聊天面板里用"。
         */
        default boolean openPage(com.dwinovo.numen.api.client.command.PageCommand.Page page) { return false; }

        /** 她等的那条征询收起了(主人答了、超时、任务结束)。在 {@link #tick} 里调。 */
        default void onConsentSettled() {}

        /** 这个会话里主人上一句说的话(输入框空着时按 ↑ 取回来改);没有是 null。 */
        default String lastSent() { return null; }

    }

    /** 右边那一格里的按钮边长,与它右边到框边的空,照原型。 */
    private static final int ACT_SIDE = 16;
    private static final int ACT_PAD_R = 2;
    /** 右边那一格的宽:按钮贴着格子左边,右边留 {@link #ACT_PAD_R}。 */
    private static final int ACT_W = ACT_SIDE + ACT_PAD_R;
    /** 那一格换状态的过渡时长。 */
    /** 输入框圆角、文字左缩进,照原型。 */
    private static final float FIELD_R = 4f;
    private static final int FIELD_PAD_L = 9;
    /** 输入框里 {@code /命令} 那一截的颜色。定死不跟主题走——它标的是"这是命令不是话"
     *  这件事,换主题不该让它变得像普通文字。 */
    private static final int CMD_COLOR = 0xFFA6AEE9;

    private final UiRoot ui = new UiRoot();
    private final Host host;
    /** 这条输入行带哪几颗键。 */
    private final Set<Key> wanted;

    private TextField field;
    private String draft = "";
    private boolean recording;
    /**
     * 引用回复:在回谁的哪一句;null = 没在回。输入行上面长出一条引用栏(Telegram 的回复栏),
     * 发出去时拼进正文(见 {@link com.dwinovo.numen.api.agent.conversation.Quote})。
     * {@code barShown} 是那条栏露出多高,按趋近走;收起的途中还要画,所以图标、抬头和那句另记一份。
     */
    private String quoteWho, quoteText;
    private String shownTitle = "", shownText = "";
    private String shownIcon = com.dwinovo.numen.api.client.ui.mc.Sprites.REPLY;
    private final Tween barT = new Tween(0f);
    /** 引用栏此刻露出多高。 */
    private float barShown() {
        return BAR_H * barT.at(System.currentTimeMillis());
    }
    private static final int BAR_H = 22;
    /** 上一帧的时刻:栏的长出、输入框的长高都按它算这一帧走多少。 */
    /** 命令补全弹层每行的选中进度。 */
    private final java.util.Map<String, Tween> popupMarks = new java.util.HashMap<>();
    /** 命令弹层进退场(原型的 #quick):不透明度走 T2,下面 6px、缩到 .94 的位移与缩放走 T3 的弹簧,缩放原点在底边正中。 */
    private final Tween popupA = new Tween(0f);
    private final Tween popupK = new Tween(0f);
    /** 退场时接着画的那一屏:收起后候选已清空,淡出这几帧还得有东西可画。 */
    private List<Completion> popupRows = List.of();
    private int popupSelected;
    /** 上一刻这条输入行对着的那位挂着的征询:收起时告诉宿主。 */
    private ConsentCards.Card asked;
    /** 右边那一格:这一帧是什么、上一样是什么、什么时候换的(换的那 150ms 两样都画)。 */
    private Act act;
    private final FadeLayers actLayers = new FadeLayers(0.4f, 0f);
    /** 聚焦描边的进度。输入框一建好就拿着焦点(见 {@link #build}),所以从聚焦的样子起,不在开屏时淡进来。 */
    private final Tween focusT = new Tween(1f);
    /** 换状态时新旧两枚的交替(0..1)与指针悬停在那一格上的进度。 */
    private final Tween actHover = new Tween(0f);
    private int actX, actY, actH;

    /** 输入框自己的几何(弹层贴它上边长,面板占它的位):整条圆角框的左缘、顶边、宽、高。 */
    private int fieldX, fieldY, fieldW, fieldH;
    /** 开着的选择面板;非 null 时它<b>取代</b>输入框,键盘整个归它。 */
    /** 贴着输入框弹出来的那一层。装什么由命令决定(名单、读数卡…),见 Popup。 */
    private com.dwinovo.numen.api.client.ui.widget.Popup panel;
    /** 当前补全候选。空 = 不弹层。 */
    private List<Completion> candidates = List.of();
    private int selected;
    /** 主人按了 Esc 收起弹层;一改文字就复位——收的是"这次",不是这个功能。 */
    private boolean dismissed;

    public ChatInputBar(Host host, Set<Key> keys) {
        this.host = host;
        this.wanted = Set.copyOf(keys);
        Minecraft mc = Minecraft.getInstance();
        ui.setClipboard(() -> mc.keyboardHandler.getClipboard(),
                s -> mc.keyboardHandler.setClipboard(s));
        // 文本编辑交给真 EditBox(只收事件、不自绘),画面仍归 NumenUI。
        // 这是输入法辅助模组能认出这个框的前提——见 McTextInput。
        ui.setInputFactory(com.dwinovo.numen.api.client.ui.mc.McTextInput.factory());
    }

    /** 输入框内容(切换同伴时宿主取走暂存,回来再 setText 放回)。 */
    public String text() {
        return field != null ? field.value() : draft;
    }

    public void setText(String text) {
        draft = text == null ? "" : text;
        if (field != null) field.setValue(draft);
        refreshCandidates();
    }

    /**
     * 这一行此刻占多高:{@link #build} 给的那一行,加上面长出来的引用栏。底边不动、往上长;
     * 宿主按它排上面的东西。
     */
    public int height() {
        return fieldH + Math.round(barShown());
    }

    /** 这条输入行对着的那位挂着的征询;没有是 null。 */
    private ConsentCards.Card waiting() {
        var loop = host.loop();
        return loop == null ? null : ConsentCards.pending(loop.entityUuid());
    }

    /** 回这一句:输入行上面出引用栏,光标回到输入框。 */
    public void quote(String who, String text) {
        quoteWho = who;
        quoteText = text;
        shownTitle = Component.translatable("numen.chat.reply_to", who).getString();
        shownText = text.replace('\n', ' ');
        shownIcon = com.dwinovo.numen.api.client.ui.mc.Sprites.REPLY;
        if (field != null) ui.requestFocus(field);
    }

    /** 重建输入行时把引用带过去(已经露全的就直接露全,不再长一遍)。 */
    public record QuoteState(String who, String text) {}

    public QuoteState quoteState() {
        return quoteWho == null ? null : new QuoteState(quoteWho, quoteText);
    }

    public void restoreQuote(QuoteState q) {
        if (q == null) return;
        quote(q.who(), q.text());
        barT.snap(1f);
    }

    private void cancelQuote() {
        quoteWho = null;
        quoteText = null;
    }

    /** 录音中:右边那一格是停止录音。 */
    public void setRecording(boolean recording) {
        this.recording = recording;
    }

    /**
     * @param lead 左边让给宿主画的那一截(快捷对话的名字牌);输入框从它右边开始
     */
    public void build(int x, int y, int w, int h, int lead) {
        if (field != null) draft = field.value();   // 重建不丢已输入的文字
        ui.clear();
        x += lead;
        w -= lead;

        // 编辑交给一个真 EditBox(只收事件、不自绘),画面仍归 NumenUI。
        // 这是输入法辅助模组能认出这个框的前提——见 McTextInput。
        field = ui.add(new TextField(draft, v -> {
            draft = v;
            refreshCandidates();
        }).placeholder(host.hint())
                .bare(true)
                .highlight(this::highlights));
        place(x, y, w, h);

        ui.requestFocus(field);   // 开屏即可打字
        refreshCandidates();
        refreshEnablement();
    }

    /**
     * 把输入框摆在 {@code (x, y)}、宽 {@code w}、高 {@code h}:对话那一块随侧栏、资料面板伸缩时每帧调,不重建。
     * 文字区在框里左缩进 {@link #FIELD_PAD_L}、右边让出那一格。
     */
    public void place(int x, int y, int w, int h) {
        fieldX = x;
        fieldY = y;
        fieldW = w;
        fieldH = h;
        actX = x + w - ACT_W;
        actY = y;
        actH = h;
        field.setBounds(x + FIELD_PAD_L, y, w - FIELD_PAD_L - ACT_W, h);
    }

    /** 宿主每刻调:她等的那条征询收起了就告诉宿主。 */
    public void tick() {
        ConsentCards.Card card = waiting();
        if (asked != null && card == null) host.onConsentSettled();
        asked = card;
    }

    /** 每帧同步可按性与占位文案:面板在场时输入框让位,叫停的可用性是活的。 */
    public void refreshEnablement() {
        if (field == null) return;
        boolean paged = panel != null;
        // 面板在场时输入框让位(它就摆在输入框那格),旁边几颗键跟着停手——
        // 叫停除外:那是主人的急刹车,任何时候都得能按。
        field.setVisible(!paged);
        field.setEnabled(!paged);
        field.placeholder(host.hint());
    }

    /** 收起输入框上方那条引用栏。 */
    private void closeBar() {
        cancelQuote();
    }

    private boolean barOpen() {
        return quoteWho != null;
    }

    // ---- 选择面板(取代输入框的那一层) ----

    /**
     * 打开一个面板。它摆在输入框那一格、底边对齐,<b>往上</b>长得更高——一次要看好几行,
     * 而下面没有地方。
     */
    public void openPopup(com.dwinovo.numen.api.client.ui.widget.Popup popup) {
        if (popup == null || field == null) return;
        panel = popup;
        int ph = Math.max(fieldH, panel.preferredHeight());
        panel.setBounds(fieldX, fieldY + fieldH - ph, fieldW, ph);
        candidates = List.of();   // 补全弹层让位:一次只有一个东西吃键盘
        refreshEnablement();
    }

    public boolean pageOpen() {
        return panel != null;
    }

    /** 关面板回到输入框。文字清空——刚才那串 {@code /skills} 已经用过了。 */
    private void closePage() {
        panel = null;
        setText("");
        refreshEnablement();
    }

    // ---- 宿主转发面 ----

    public void render(GuiGraphics g, int mouseX, int mouseY, long nowMs, NumenTheme.Colors c) {
        refreshEnablement();
        long now = System.currentTimeMillis();
        IDrawSurface s = new McDrawSurface(g, Minecraft.getInstance().font);
        renderBar(g, mouseX, mouseY, c, now);
        // 输入框和右边那一格同一个圆角框;聚焦时描边换成强调色(70%),粗一倍
        PanelPalette pal = PanelPalette.of(com.dwinovo.numen.api.client.screen.UiTheme.current().isDark(),
                PanelPalette.DEFAULT_ACCENT);
        float hp = 1f / com.dwinovo.numen.api.client.ui.mc.VectorTextures.unit();
        boolean focus = field.isFocused();
        // 原型的 .cfield:聚焦的描边(强调色 70%、两倍粗)与平时的发丝线之间走 320 毫秒
        focusT.to(focus ? 1f : 0f, ClientPrefs.motion(Ease.T2), System.currentTimeMillis());
        float fo = focusT.at(System.currentTimeMillis());
        s.roundRect(fieldX, fieldY, fieldW, fieldH, FIELD_R, pal.s1(),
                NumenStyle.mixColor(pal.hair(), PanelPalette.fade(pal.accent(), 0.7f), fo), hp * (1f + fo));
        ui.render(s, c, mouseX, mouseY, nowMs);
        renderAct(g, s, mouseX, mouseY, pal);
        // 面板与弹层都最后画:它俩要压在对话流上面。同时只会有一个。
        if (panel != null) {
            panel.render(s, c, mouseX, mouseY, nowMs);
        } else {
            renderPopup(g, s);
        }
    }

    private void renderPopup(GuiGraphics g, com.dwinovo.numen.api.client.ui.IDrawSurface s) {
        long t = System.currentTimeMillis();
        boolean open = popupOpen();
        popupA.to(open ? 1f : 0f, ClientPrefs.motion(Ease.T2), t);
        popupK.to(open ? 1f : 0f, ClientPrefs.motion(Ease.T3), t, Tween.Curve.SPRING);
        if (open) {
            popupRows = candidates;
            popupSelected = selected;
        }
        float a = popupA.at(t);
        // 淡到 0.1 以下不画:四边形此前已被着色器丢掉,字不能多留几帧(alpha 0..3 的字色原版当不透明画)
        if (a < 0.1f || popupRows.isEmpty()) return;
        float k = popupK.at(t);
        int bottom = fieldY - 2 - Math.round(barShown());
        float cx = fieldX + fieldW / 2f, scale = 0.94f + 0.06f * k;
        g.pose().pushPose();
        g.pose().translate(0, 6 * (1f - k), 0);
        g.pose().translate(cx, bottom, 0);
        g.pose().scale(scale, scale, 1f);
        g.pose().translate(-cx, -bottom, 0);
        float before = com.dwinovo.numen.api.client.ui.mc.UiAlpha.push(a);
        CommandPopup.render(s, popupRows, popupSelected, fieldX, bottom, fieldW, popupMarks, t);
        com.dwinovo.numen.api.client.ui.mc.UiAlpha.pop(before);
        g.pose().popPose();
    }

    /** 悬停的那一格的提示文案(宿主自行绘制 tooltip:定位与样式是宿主的事)。 */
    public String tooltipAt(double mx, double my) {
        if (act == null || !overAct(mx, my) || !actEnabled(act)) return null;
        return t(switch (act) {
            case SEND -> "numen.chat.send";
            case MIC, RECORDING -> "numen.chat.tip.mic";
            case STOP -> "numen.chat.tip.stop";
        });
    }

    public boolean mouseClicked(double mx, double my, int button) {
        if (barOpen() && overBarClose(mx, my)) {
            closeBar();
            return true;
        }
        if (act != null && overAct(mx, my)) {
            if (actEnabled(act)) {
                switch (act) {
                    case SEND -> send();
                    case MIC, RECORDING -> host.onMicToggle();
                    case STOP -> host.onAbort();
                }
            }
            return true;
        }
        return ui.mouseClicked(mx, my, button);
    }

    public boolean keyPressed(int keyCode, int modifiers) {
        // 面板在场:键盘整个归它,一个都不往下漏。Esc 是回输入框,不是关整个界面。
        if (panel != null) {
            if (keyCode == KeyCodes.ESCAPE) {
                closePage();
                return true;
            }
            panel.keyPressed(keyCode, modifiers);
            return true;
        }
        // 弹层在场时先归它:↑↓ 选、Tab 补/循环、Esc 收、回车先补再谈发送。
        if (popupOpen()) {
            switch (keyCode) {
                case KeyCodes.ESCAPE -> {
                    dismissed = true;
                    return true;
                }
                case KeyCodes.UP -> {
                    move(-1);
                    return true;
                }
                case KeyCodes.DOWN -> {
                    move(1);
                    return true;
                }
                case KeyCodes.TAB -> {
                    // 还没补上就补上;已经是它了就换下一个——同一颗键,两步都顺手。
                    if (!fillSelected()) {
                        move(1);
                        fillSelected();
                    }
                    return true;
                }
                case KeyCodes.ENTER -> {
                    if (KeyCodes.shift(modifiers)) break;   // Shift+回车是换行,归输入框
                    // 命令:回车 = 就要选中这条,现在执行;想接着打参数请按 Tab。
                    // @ 名字:回车只把名字填上——弹层关了(光标不在 @ 词上)回车才发,话还没说完。
                    boolean filled = fillSelected();
                    if (filled && !commandMode(field.value())) return true;
                    send();
                    return true;
                }
                default -> { }
            }
        }
        if (keyCode == KeyCodes.UP && field != null && field.isFocused() && field.value().isEmpty()) {
            // 空着按 ↑:把上一句拿回来改了再发(Telegram 按 ↑ 改上一条)
            String last = host.lastSent();
            if (last != null) {
                setText(last);
                return true;
            }
        }
        if (keyCode == KeyCodes.ESCAPE && barOpen()) {   // Esc 先收引用栏(或提示栏),再一次才关界面
            closeBar();
            return true;
        }
        if (keyCode == KeyCodes.ENTER && !KeyCodes.shift(modifiers) && field != null && field.isFocused()) {
            send();
            return true;
        }
        if (field != null && field.isFocused() && mentionKey(keyCode, modifiers)) {
            return true;
        }
        return ui.keyPressed(keyCode, modifiers);
    }

    /**
     * {@code @名字}是一个整体(Discord、微信里 @ 出来的都是一整块):退格/删除一下整个去掉,
     * 左右键一步跨过。段就是换色的那些段——同一份判断,亮的那块就是整块。
     */
    private boolean mentionKey(int keyCode, int modifiers) {
        if (KeyCodes.ctrl(modifiers)) return false;
        String text = field.value();
        if (commandMode(text)) return false;
        int cur = field.cursor();
        for (TextField.Span sp : highlights(text)) {
            switch (keyCode) {
                case KeyCodes.BACKSPACE -> {
                    if (cur != sp.end()) continue;
                    field.setValue(text.substring(0, sp.start()) + text.substring(sp.end()));
                    field.setCursor(sp.start());
                    return true;
                }
                case KeyCodes.DELETE -> {
                    if (cur != sp.start()) continue;
                    field.setValue(text.substring(0, sp.start()) + text.substring(sp.end()));
                    field.setCursor(sp.start());
                    return true;
                }
                case KeyCodes.LEFT -> {
                    if (cur != sp.end()) continue;
                    field.setCursor(sp.start());
                    return true;
                }
                case KeyCodes.RIGHT -> {
                    if (cur != sp.start()) continue;
                    field.setCursor(sp.end());
                    return true;
                }
                default -> {
                    return false;
                }
            }
        }
        return false;
    }

    // ---- 补全 ----

    /** 弹层此刻该不该在。 */
    private boolean popupOpen() {
        return !dismissed && !candidates.isEmpty() && field != null && field.isFocused();
    }

    /**
     * 文字变了就重算候选,并把 Esc 的收起复位。两种来源、同一条管线:以 {@code /} 开头是命令
     * (问她的大脑),否则看光标左边是不是 {@code @} 开头的词(问会话的成员表)。
     */
    private void refreshCandidates() {
        dismissed = false;
        String text = field != null ? field.value() : draft;
        if (text == null) text = "";
        if (commandMode(text)) {
            var loop = host.loop();
            candidates = loop == null ? List.of(soloOnly(text))
                    : com.dwinovo.numen.api.client.command.ChatCommands.complete(loop, text);
        } else {
            var conv = host.conversation();
            candidates = conv == null ? List.of()
                    : com.dwinovo.numen.api.client.command.MentionCompletions.complete(text,
                            field != null ? field.cursor() : text.length(),
                            com.dwinovo.numen.api.client.agent.Conversations.instance().named(conv));
        }
        selected = firstEnabled();
    }

    /** 会话没有单一的主时补全弹层里唯一的一行:打的是哪条命令,灰着,理由和回车时回的是同一句。 */
    private static Completion soloOnly(String text) {
        String label = com.dwinovo.numen.api.client.command.ChatCommands.PREFIX
                + com.dwinovo.numen.api.client.command.ChatCommands.parse(text).name();
        return new Completion(text, label, com.dwinovo.numen.api.client.command.ChatCommands.soloOnly(), false, false);
    }

    /** 这串输入是命令还是话——候选从哪来、框里哪段换色,都由它定。 */
    private static boolean commandMode(String text) {
        return com.dwinovo.numen.api.client.command.ChatCommands.isCommand(text);
    }

    /**
     * 输入框里换色的段:命令的首词换命令色(定死的),话里 {@code @} 到的名字换强调色——
     * 用的是路由那一份匹配({@link com.dwinovo.numen.api.agent.conversation.Mentions#spans}),
     * 亮的正好是发出去会醒的,和记录里画亮的一样。
     */
    private List<TextField.Span> highlights(String text) {
        if (commandMode(text)) {
            int end = 1;
            while (end < text.length() && !Character.isWhitespace(text.charAt(end))) end++;
            return List.of(new TextField.Span(0, end, CMD_COLOR));
        }
        var conv = host.conversation();
        if (conv == null) return List.of();
        int color = com.dwinovo.numen.api.client.screen.UiTheme.current().cta();
        List<TextField.Span> out = new ArrayList<>();
        for (var sp : com.dwinovo.numen.api.agent.conversation.Mentions.spans(text,
                com.dwinovo.numen.api.client.agent.Conversations.instance().named(conv))) {
            out.add(new TextField.Span(sp.start(), sp.end(), color));
        }
        return out;
    }

    private int firstEnabled() {
        for (int i = 0; i < candidates.size(); i++) {
            if (candidates.get(i).enabled()) return i;
        }
        return 0;
    }

    /** 选下一个可用的,到头绕回去;一个可用的都没有就不动。 */
    private void move(int dir) {
        int n = candidates.size();
        if (n == 0) return;
        for (int step = 1; step <= n; step++) {
            int i = Math.floorMod(selected + dir * step, n);
            if (candidates.get(i).enabled()) {
                selected = i;
                return;
            }
        }
    }

    /** 把选中项填进输入框。已经就是它了(或选不中)返回 false,让调用方决定下一步。 */
    private boolean fillSelected() {
        if (selected < 0 || selected >= candidates.size()) return false;
        Completion pick = candidates.get(selected);
        if (!pick.enabled() || pick.insert().equals(field.value())) return false;
        field.setValue(pick.insert());
        field.cursorToEnd();
        draft = pick.insert();
        refreshCandidates();
        return true;
    }

    public boolean charTyped(char ch) {
        // 面板在场时输入框是隐着的,打进去的字看不见也用不上——直接吞掉。
        if (panel != null) return true;
        return ui.charTyped(ch);
    }

    /** 焦点给不给这条输入行:左栏搜索框在接字的时候,它得交出来。 */
    public void setFocused(boolean on) {
        if (field != null) ui.requestFocus(on ? field : null);
    }

    public boolean isFieldFocused() {
        return field != null && field.isFocused();
    }

    // ---- 内部 ----

    private void send() {
        if (field == null || panel != null) return;
        String text = field.value() == null ? "" : field.value().trim();
        if (text.isEmpty()) return;
        // 斜杠命令是主人对客户端说的话:在本地跑完就结束,不往下走。所以它不过宿主的
        // 发言闸门——查技能、看清单这些事没有理由要求先配好 API key。
        if (com.dwinovo.numen.api.client.command.ChatCommands.isCommand(text)) {
            var loop = host.loop();
            if (loop == null) {
                setText("");
                host.onCommandReply(com.dwinovo.numen.api.client.command.ChatCommands.soloOnly());
                return;
            }
            // 面板类命令:多余的参数不理会——它要的不是参数,是一个能上下选的界面。
            var page = com.dwinovo.numen.api.client.command.ChatCommands.popupFor(loop, text);
            if (page != null) {
                openPopup(page);
                host.onCommandReply(null);
                return;
            }
            var section = com.dwinovo.numen.api.client.command.ChatCommands.pageFor(loop, text);
            if (section != null && host.openPage(section)) {
                setText("");
                host.onCommandReply(null);
                return;
            }
            String reply = com.dwinovo.numen.api.client.command.ChatCommands.dispatch(loop, text);
            setText("");
            host.onCommandReply(reply);
            return;
        }
        if (quoteWho != null) {
            text = com.dwinovo.numen.api.agent.conversation.Quote.compose(quoteWho, quoteText, text);
            cancelQuote();
        }
        host.onSend(text);
    }

    /**
     * 输入行上面那条栏:从输入行上面长出来(和回到最新钮一样被裁着滑),一枚图标、一道竖线、抬头、那句,右端 × 收起。
     * 引用时是回复图标、"回复 谁"、被引的那句;"说一句再拒绝"时是拒绝图标、这个键的名字、她问的是什么。
     */
    private void renderBar(GuiGraphics g, int mouseX, int mouseY, NumenTheme.Colors c, long now) {
        boolean open = barOpen();
        barT.to(open ? 1f : 0f, ClientPrefs.motion(Ease.T3), now);
        float barShown = barShown();
        if (barShown < 0.5f) return;
        var font = Minecraft.getInstance().font;
        int right = actX + ACT_W;
        int y0 = fieldY - BAR_H;
        com.dwinovo.numen.api.client.ui.mc.Scissors.enable(g, fieldX, fieldY - Math.round(barShown()), right, fieldY);
        g.fill(fieldX, y0, right, fieldY, c.inputBg());
        int size = com.dwinovo.numen.api.client.ui.mc.Sprites.SIZE;
        com.dwinovo.numen.api.client.ui.mc.Sprites.draw(g, shownIcon, fieldX + 5, y0 + (BAR_H - size) / 2, size, c.accent());
        int lx = fieldX + 24;
        g.fill(lx, y0 + 3, lx + 2, y0 + BAR_H - 3, c.accent());
        int room = actX - lx - 12;
        Nb.text(g, font, Nb.clip(font, shownTitle, room), lx + 6, y0 + 3, c.accent());
        Nb.text(g, font, Nb.clip(font, shownText, room), lx + 6, y0 + 12, c.textSecondary());
        boolean hot = open && overBarClose(mouseX, mouseY);
        Nb.text(g, font, "×", actX + (ACT_W - font.width("×")) / 2, y0 + (BAR_H - 8) / 2,
                hot ? c.textPrimary() : c.textMuted());
        g.disableScissor();
    }

    private boolean overBarClose(double mx, double my) {
        return mx >= actX && mx < actX + ACT_W && my >= fieldY - BAR_H && my < fieldY;
    }

    /**
     * 右边那一格此刻是什么:录音中是停止录音;有字是发送;空着时她在忙是叫停,不忙是麦克风。
     * 面板开着时输入框让位,只剩叫停(主人的急刹车任何时候都得能按);什么都做不了时是灰着的发送。
     */
    private Act currentAct() {
        boolean paged = panel != null;
        if (wanted.contains(Key.MIC) && recording) return Act.RECORDING;
        if (!paged && !field.value().isBlank()) return Act.SEND;
        if (wanted.contains(Key.STOP) && host.canAbort()) return Act.STOP;
        if (!paged && wanted.contains(Key.MIC)) return Act.MIC;
        return Act.SEND;
    }

    private boolean actEnabled(Act a) {
        return switch (a) {
            case SEND -> panel == null && !field.value().isBlank();
            case MIC -> panel == null;
            case RECORDING -> true;
            case STOP -> host.canAbort();
        };
    }

    private boolean overAct(double mx, double my) {
        return mx >= actX && mx < actX + ACT_W && my >= actY && my < actY + actH;
    }

    /** 那一格:换状态时旧的缩小淡出、新的放大淡入(发送键与麦克风互换)。 */
    private void renderAct(GuiGraphics g, IDrawSurface s, int mouseX, int mouseY, PanelPalette pal) {
        long now = System.currentTimeMillis();
        act = currentAct();
        actHover.to(overAct(mouseX, mouseY) ? 1f : 0f, ClientPrefs.motion(Ease.T1), now);
        // 原型的 .cbtn>*:发送、麦克风、停止轮流在场,进场淡入并带弹簧放大(缩小到 0.4 起),退场反着走
        for (FadeLayers.View v : actLayers.update(act.name(), now, ClientPrefs.reducedMotion())) {
            Act a = Act.valueOf(v.name());
            drawAct(s, a, v.opacity(), v.scale(), a == act ? actHover.at(now) : 0f, pal);
        }
    }

    /** 16 的按钮:有字时是强调色圆角底、白色向上的箭头;空着是淡色的麦克风,录音中麦克风变红,叫停是停止方块。 */
    private void drawAct(IDrawSurface s, Act a, float opacity, float scale, float hover, PanelPalette pal) {
        boolean on = actEnabled(a);
        boolean send = a == Act.SEND && on;
        String icon = switch (a) {
            case SEND -> "up";
            case MIC, RECORDING -> "mic";
            case STOP -> "stop";
        };
        int ink = send ? PanelPalette.ON_ACCENT
                : a == Act.RECORDING ? pal.err()
                : NumenStyle.mixColor(pal.text2(), pal.text(), on ? hover : 0f);
        float side = ACT_SIDE * scale;
        float bx = actX + (ACT_SIDE - side) / 2f, by = actY + (actH - side) / 2f;
        if (send) s.roundRect(bx, by, side, side, 3f, PanelPalette.fade(pal.accent(), opacity), 0, 0f);
        else if (hover > 0f && on) s.roundRect(bx, by, side, side, 3f, PanelPalette.fade(pal.s2(), opacity * hover), 0, 0f);
        float icon10 = 10f * scale;
        s.drawIcon(icon, bx + (side - icon10) / 2f, by + (side - icon10) / 2f, icon10,
                PanelPalette.fade(ink, opacity * (on ? 1f : 0.5f)));
    }

    private static String t(String key) {
        return Component.translatable(key).getString();
    }
}
