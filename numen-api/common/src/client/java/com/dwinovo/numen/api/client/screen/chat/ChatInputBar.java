package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.agent.loop.Hold;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.agent.llm.PictureGate;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.client.picture.ClipboardPicture;
import com.dwinovo.numen.api.client.picture.PictureTextures;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.command.Completion;
import com.dwinovo.numen.api.client.consent.ConsentCards;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.CommandMenu;
import com.dwinovo.numen.api.client.ui.part.Composer;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.widget.TextField;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.client.screen.Nb;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import org.lwjgl.system.MemoryStack;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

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

    /** 宿主回调面:说话/麦克风/叫停,以及"这几颗键此刻可不可按"。 */
    public interface Host {
        /** 主人真要说给她的话(斜杠命令不会走到这儿,已在输入行本地跑完)。 */
        /** @return 话送出去了;没送出去(她的大脑此刻没接上)输入行里的字与引用原样留着,宿主自己说明原因 */
        boolean onSend(String text);

        /** 只有带 {@link Key#MIC} 的输入行会调。 */
        default void onMicToggle() {}

        void onAbort();

        boolean canAbort();

        /** 输入框占位文案(随麦克风状态变)。 */
        String hint();

        /** 这条输入行对着的那位的大脑:斜杠命令作用在她身上;对着的不是谁的大脑(一段聊天)是 null。 */
        com.dwinovo.numen.api.client.agent.CompanionView loop();

        /** 发送键左边的一截提示(这句话发出去谁会回),随输入框里的字变;没有是 null。 */
        default String note(String text) { return null; }

        /** {@code /} 开头的输入在这里算不算命令(在本地跑完、不发出去)。 */
        default boolean commands() { return true; }

        /**
         * 这串输入此刻的补全候选,贴着输入框上方列出来;选一个就是把输入框换成它的 {@link Completion#insert}。
         * 默认是斜杠命令的补全。
         */
        default List<Completion> complete(String text) {
            return com.dwinovo.numen.api.client.command.ChatCommands.isCommand(text)
                    ? com.dwinovo.numen.api.client.command.ChatCommands.complete(loop(), text) : List.of();
        }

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

        /** 左边那一格附件按钮此刻是什么。 */
        enum Attach { HIDDEN, DISABLED, ENABLED }

        /** 这一条输入行能不能附图;快捷输入、房间聊天默认没有。 */
        default Attach attach() { return Attach.HIDDEN; }

        /**
         * 带图说出去:图先一张张存好,再排进她的队列。文字可以为空(只发图)。
         * 返回图的编号;失败时 future 以异常完成,输入行把字与图都留着。
         */
        default CompletableFuture<List<String>> onSendWithPictures(String text, List<Picture> pictures) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException("this composer does not send pictures"));
        }

        /** 附图失败(选的文件读不成、上传失败):说一句给主人。 */
        default void onAttachRejected(String reason) {}

    }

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
    /** 缩略图边长、间距、离框边多远、离底下那一行多远,与右上角那枚 × 的直径和它离图边多远。 */
    private static final int THUMB = 44, THUMB_GAP = 4, STRIP_PAD = 4, STRIP_BOTTOM = 1, REMOVE = 11, REMOVE_INSET = 2;
    /** 已经过门、等着跟这句话一起发出去的图。 */
    private final List<DraftPicture> attached = new ArrayList<>();
    /** 刚拿掉、还在淡出的图:不占附件条的地方,淡完就丢。 */
    private final List<DraftPicture> leaving = new ArrayList<>();
    /**
     * 一张等着发出去的图,和它在附件条里此刻的位置(相对附件条左上角)与不透明度:进场原位淡入,
     * 前面的拿掉时滑到新位置,自己拿掉时原位淡出。
     */
    private static final class DraftPicture {
        final String key;
        final Picture picture;
        final Tween x = new Tween(0f), y = new Tween(0f), alpha = new Tween(0f);
        boolean placed;

        DraftPicture(Picture picture) {
            this.key = UUID.randomUUID().toString();
            this.picture = picture;
        }
    }
    /** 附件条此刻露出多高:框跟着它往上长、往回收。 */
    private final Tween stripT = new Tween(0f);
    /** 重建输入行带回来的图:框直接是长好的高度,不再长一遍(等量过一次宽再定)。 */
    private boolean stripRestored;
    /** 图片上传或本地查询尚未完成时，不重复发送。 */
    private boolean sending;
    /** 剪贴板够不着只警告一次,不在每次粘贴时刷日志。 */
    private boolean clipboardWarned;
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
    /** 这条输入行的交互上下文:右边那一格登记的可点处与提示,框与那一格的过渡。 */
    private final Frame frame = new Frame(ClientPrefs::motion);
    /** 这一条怎么摆(框是谁的、字与右边那一格离两边多远),与照它画的框和右边那一格。 */
    private final Composer.Look look;
    private final Composer composer;
    /** 输入框上方的命令补全菜单。 */
    private final CommandMenu menu = new CommandMenu();
    /** 上一刻这条输入行对着的那位挂着的征询:收起时告诉宿主。 */
    private ConsentCards.Card asked;
    /** 右边那一格的左缘:引用栏的 × 与它对齐。 */
    private int actX;
    /** 发送键左边那截提示这一帧的字;没有是 null。 */
    private String note;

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

    /**
     * @param look 这一条怎么摆:聊天页是 {@link Composer#FIELD};嵌在别的零件里(快捷输入的胶囊)时用那个零件给的
     */
    public ChatInputBar(Host host, Set<Key> keys, Composer.Look look) {
        this.host = host;
        this.wanted = Set.copyOf(keys);
        this.look = look;
        this.composer = new Composer(look);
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
        return fieldH + Math.round(stripShown(System.currentTimeMillis())) + Math.round(barShown());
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

    // ---- 附件 ----

    /** 等着一起发出去的图;重建输入行时宿主取走暂存。 */
    public List<Picture> attachments() {
        return attached.stream().map(d -> d.picture).toList();
    }

    public void restoreAttachments(List<Picture> pictures) {
        attached.clear();
        leaving.clear();
        for (Picture picture : pictures) {
            DraftPicture draft = new DraftPicture(picture);
            draft.alpha.snap(1f);
            attached.add(draft);
        }
        stripRestored = !attached.isEmpty();
    }

    private Host.Attach attachState() {
        return look.leftActW() == 0 ? Host.Attach.HIDDEN : host.attach();
    }

    private boolean attachEnabled() {
        return attachState() == Host.Attach.ENABLED && !sending;
    }

    private int stripColumns() {
        int usable = fieldW - STRIP_PAD * 2 + THUMB_GAP;
        return Math.max(1, usable / (THUMB + THUMB_GAP));
    }

    private int stripRows() {
        int columns = stripColumns();
        return attached.isEmpty() ? 0 : (attached.size() + columns - 1) / columns;
    }

    /** 附件条摆齐了占多高(框在字那一行上面多包住的那一截);没有附件是 0。 */
    private int stripH() {
        int rows = stripRows();
        return rows == 0 ? 0 : STRIP_PAD + rows * THUMB + (rows - 1) * THUMB_GAP + STRIP_BOTTOM;
    }

    /** 附件条此刻露出多高:多一张图、少一张图、宽变了换行,框都顺着长过去。 */
    private float stripShown(long now) {
        if (stripRestored && fieldW > 0) {
            stripT.snap(stripH());
            stripRestored = false;
        }
        stripT.to(stripH(), ClientPrefs.motion(Ease.T3), now);
        return stripT.at(now);
    }

    /** 第 {@code i} 张图摆齐了在附件条里的左上角(相对附件条的左上角)。 */
    private int slotX(int i) {
        return STRIP_PAD + (i % stripColumns()) * (THUMB + THUMB_GAP);
    }

    private int slotY(int i) {
        return STRIP_PAD + (i / stripColumns()) * (THUMB + THUMB_GAP);
    }

    /** 每张图朝它该在的位置走:头一回出现就站在那儿淡入,之后位置变了滑过去。 */
    private void layoutStrip(long now) {
        int slide = ClientPrefs.motion(Ease.T3);
        for (int i = 0; i < attached.size(); i++) {
            DraftPicture d = attached.get(i);
            if (!d.placed) {
                d.x.snap(slotX(i));
                d.y.snap(slotY(i));
                d.placed = true;
            } else {
                d.x.to(slotX(i), slide, now);
                d.y.to(slotY(i), slide, now);
            }
            d.alpha.to(1f, ClientPrefs.motion(Ease.T2), now);
        }
        leaving.removeIf(d -> d.alpha.at(now) <= 0.01f);
    }

    /** 拿掉第 {@code i} 张:它原位淡出,后面的滑上来,框跟着收。 */
    private void removeAttached(int i, long now) {
        DraftPicture d = attached.remove(i);
        d.alpha.to(0f, ClientPrefs.motion(Ease.T1), now);
        leaving.add(d);
    }

    private boolean overAttach(double mx, double my) {
        if (attachState() == Host.Attach.HIDDEN) return false;
        int ax = look.leftActX(fieldX);
        return mx >= ax && mx < ax + look.leftActW() && my >= fieldY && my < fieldY + fieldH;
    }

    /** 指着的是哪一张图右上角的 ×;没指着是 -1。按摆齐了的位置算(滑动只有一小会儿)。 */
    private int attachedAt(double mx, double my) {
        int top = fieldY - stripH();
        for (int i = 0; i < attached.size(); i++) {
            if (overRemove(fieldX + slotX(i), top + slotY(i), mx, my)) return i;
        }
        return -1;
    }

    /** 左上角在 {@code (x, y)} 的那张图,它的 × 是不是被指着。 */
    private static boolean overRemove(float x, float y, double mx, double my) {
        float rx = x + THUMB - REMOVE_INSET - REMOVE, ry = y + REMOVE_INSET;
        return mx >= rx && mx < rx + REMOVE && my >= ry && my < ry + REMOVE;
    }

    /** 开系统的多选文件框(后台线程),选好的文件一张张过门。 */
    private void pickFiles() {
        new Thread(() -> {
            String chosen;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                var filters = stack.mallocPointer(4);
                filters.put(stack.UTF8("*.png")).put(stack.UTF8("*.jpg")).put(stack.UTF8("*.jpeg"))
                        .put(stack.UTF8("*.gif")).flip();
                chosen = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog(
                        I18n.get(Keys.CHAT_ATTACH_PICKER), "", filters, "Images", true);
            } catch (Throwable unavailable) {
                Constants.LOG.warn("[numen-chat] native file dialog unavailable", unavailable);
                return;
            }
            if (chosen == null || chosen.isBlank()) return;
            for (String path : chosen.split("\\|")) {
                if (path.isBlank()) continue;
                try {
                    Path file = Path.of(path);
                    if (Files.size(file) > PictureGate.MAX_INPUT_BYTES) {
                        reject(I18n.get(Keys.CHAT_ATTACH_TOO_BIG));
                        continue;
                    }
                    admit(Files.readAllBytes(file), mediaOf(path));
                } catch (Exception unreadable) {
                    reject(unreadable.getMessage() == null ? path : unreadable.getMessage());
                }
            }
        }, "numen-picture-picker").start();
    }

    /** 按扩展名说媒体类型;不认识的按 PNG 交给门,门读不出来会拒。 */
    private static String mediaOf(String path) {
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".gif")) return "image/gif";
        return "image/png";
    }

    /**
     * 粘贴:剪贴板里有图就附加,这次按键就此消费;没有图返回 false,让原来的文字粘贴照旧。
     * 图问这台机器的剪贴板要({@link ClipboardPicture}),拿到的字节在后台过收图的门,和选的文件一样。
     */
    private boolean pasteImage() {
        Picture picture;
        try {
            picture = ClipboardPicture.HERE.read();
        } catch (Throwable unavailable) {
            warnClipboard(unavailable);
            return false;
        }
        if (picture == null) return false;
        if (!attachEnabled()) {
            reject(I18n.get(Keys.CHAT_ATTACH_NO_VISION));
            return true;
        }
        admit(picture.data(), picture.mediaType());
        return true;
    }

    private void warnClipboard(Throwable unavailable) {
        if (clipboardWarned) return;
        clipboardWarned = true;
        Constants.LOG.warn("[numen-chat] the system clipboard is not reachable; pasting an image is unavailable",
                unavailable);
    }

    /** 一张图过收图的门,过了就放进附件条;过不了说一句。 */
    private void admit(byte[] bytes, String media) {
        CompletableFuture.supplyAsync(() -> PictureGate.admit(new Picture(media, bytes)))
                .thenAccept(admission -> Minecraft.getInstance().execute(() -> {
                    if (admission instanceof PictureGate.Admission.Refused refused) {
                        reject(refused.why());
                    } else if (admission instanceof PictureGate.Admission.Admitted admitted) {
                        attached.add(new DraftPicture(admitted.picture()));
                    }
                })).exceptionally(failed -> {
                    reject(failed.getMessage());
                    return null;
                });
    }

    private void reject(String reason) {
        Minecraft.getInstance().execute(() -> host.onAttachRejected(reason == null ? "" : reason));
    }

    /** 录音中:右边那一格是停止录音。 */
    public void setRecording(boolean recording) {
        this.recording = recording;
    }

    /** 在 {@code (x, y)}、宽 {@code w}、高 {@code h} 这一条里建输入行:弹层与面板贴着这一整条长。 */
    public void build(int x, int y, int w, int h) {
        if (field != null) draft = field.value();   // 重建不丢已输入的文字
        ui.clear();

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
     * 文字区在框里的位置由 {@link Composer.Look} 说:左边缩进、右边让出那一格。
     */
    public void place(int x, int y, int w, int h) {
        fieldX = x;
        fieldY = y;
        fieldW = w;
        fieldH = h;
        actX = look.actX(x, w);
        note = host.note(field.value() == null ? "" : field.value());
        int noteW = note == null ? 0 : Composer.noteW(Minecraft.getInstance().font.width(note), w);
        field.setBounds(look.textX(x), y, look.textW(w) - noteW, h);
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
        McDrawSurface s = new McDrawSurface(g, Minecraft.getInstance().font);
        float strip = stripShown(now);
        renderBar(g, mouseX, mouseY, c, now, strip);
        frame.begin(s, PanelPalette.of(com.dwinovo.numen.api.client.screen.UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT),
                mouseX, mouseY, now);
        Composer.Act act = currentAct();
        composer.render(frame, new Composer.Model(field.isFocused(), act, enabledActs(), tipOf(act), note), fieldX, fieldY, fieldW, fieldH,
                strip, () -> ui.render(s, c, mouseX, mouseY, nowMs), () -> run(act));
        renderAttachments(s, mouseX, mouseY, now, strip);
        renderAttachButton(g, mouseX, mouseY, c);
        // 面板与弹层都最后画:它俩要压在对话流上面。同时只会有一个。
        if (panel != null) {
            panel.render(s, c, mouseX, mouseY, nowMs);
        } else {
            menu.render(frame, menuRows(), selected, popupOpen(), fieldX,
                    fieldY - 2 - Math.round(strip) - Math.round(barShown()), fieldW);
        }
    }

    /** 候选翻译成菜单的行:标签、说明、按不按得动、会不会动她。 */
    private List<CommandMenu.Row> menuRows() {
        List<CommandMenu.Row> rows = new java.util.ArrayList<>(candidates.size());
        for (Completion c : candidates) rows.add(new CommandMenu.Row(c.label(), c.note(), c.enabled(), c.touchesContext()));
        return rows;
    }

    /** 悬停的那一格的提示文案(宿主自行绘制 tooltip:定位与样式是宿主的事)。 */
    public String tooltipAt(double mx, double my) {
        if (overAttach(mx, my)) {
            return switch (attachState()) {
                case ENABLED -> I18n.get(Keys.CHAT_ATTACH_TIP);
                case DISABLED -> I18n.get(Keys.CHAT_ATTACH_NO_VISION);
                case HIDDEN -> null;
            };
        }
        return frame.tipAt(mx, my);
    }

    public boolean mouseClicked(double mx, double my, int button) {
        if (overAttach(mx, my)) {
            if (attachEnabled()) pickFiles();
            return true;
        }
        int removing = attachedAt(mx, my);
        if (button == 0 && removing >= 0) {
            removeAttached(removing, System.currentTimeMillis());
            return true;
        }
        if (barOpen() && overBarClose(mx, my)) {
            closeBar();
            return true;
        }
        if (button == 0 && frame.click(mx, my)) return true;   // 右边那一格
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
        // 剪贴板里有图:这次粘贴是附图,不是贴字。查格式在输入线程上,读图在后台。
        // 模型看不了图时也由这里接住,告诉主人,不让它静默落空。
        if (keyCode == KeyCodes.KEY_V && (KeyCodes.ctrl(modifiers) || KeyCodes.superKey(modifiers))
                && attachState() != Host.Attach.HIDDEN && !sending && pasteImage()) {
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
                    fillSelected();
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
        return ui.keyPressed(keyCode, modifiers);
    }

    // ---- 补全 ----

    /** 弹层此刻该不该在。 */
    private boolean popupOpen() {
        return !dismissed && !candidates.isEmpty() && field != null && field.isFocused();
    }

    /** 文字变了就重算候选(候选从哪来是宿主的事,见 {@link Host#complete}),并把 Esc 的收起复位。 */
    private void refreshCandidates() {
        dismissed = false;
        String text = field != null ? field.value() : draft;
        if (text == null) text = "";
        candidates = host.complete(text);
        selected = firstEnabled();
    }

    /** 这串输入是命令还是话——发送时走哪条路、框里哪段换色,都由它定。 */
    private boolean commandMode(String text) {
        return host.commands() && com.dwinovo.numen.api.client.command.ChatCommands.isCommand(text);
    }

    /** 输入框里换色的段:命令的首词换命令色(定死的)。 */
    private List<TextField.Span> highlights(String text) {
        if (!commandMode(text)) return List.of();
        int end = 1;
        while (end < text.length() && !Character.isWhitespace(text.charAt(end))) end++;
        return List.of(new TextField.Span(0, end, CMD_COLOR));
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
        if (field == null || panel != null || sending) return;
        String text = field.value() == null ? "" : field.value().trim();
        if (text.isEmpty() && attached.isEmpty()) return;
        // 斜杠命令是主人对客户端说的话:在本地跑完就结束,不往下走。所以它不过宿主的
        // 发言闸门——查技能、看清单这些事没有理由要求先配好 API key。
        if (commandMode(text)) {
            var loop = host.loop();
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
        }
        if (!attached.isEmpty()) {
            sendWithPictures(text);
            return;
        }
        if (quoteWho == null && host.commands() && askLocally(text)) return;
        // 送出去了:输入行清空、引用收起;没送出去的原样留着,宿主自己说明原因
        if (host.onSend(text)) {
            setText("");
            if (quoteWho != null) cancelQuote();
        }
    }

    /** 只有一位回答者认出整句才拦截。带引用、图片或群聊的发言不走这里。 */
    private boolean askLocally(String text) {
        var view = host.loop();
        if (view == null || !view.hasBrain() || view.status().hold() == Hold.EXTERNAL) return false;
        var client = Minecraft.getInstance();
        var server = client == null ? null : client.getSingleplayerServer();
        if (server == null || server.isPublished() || client.player == null || !client.isSingleplayer()) return false;
        List<Questions.LocalQuery> matches = new ArrayList<>();
        Questions.LOCAL_QUERY.askAround(match -> match.apply(text), (name, query) -> matches.add(query));
        if (matches.size() != 1) return false;

        UUID owner = client.player.getUUID();
        UUID id = view.entityUuid();
        var screen = client.screen;
        var query = matches.get(0);
        sending = true;
        server.submit(() -> {
            var player = server.getPlayerList().getPlayer(owner);
            var her = NumenPlayer.findByUuid(server, id);
            if (server.isPublished() || player == null || !server.isSingleplayerOwner(player.getGameProfile())
                    || her == null || !her.isAlive() || !her.isOwnedByPlayer(owner) || her.level() != player.level()) {
                return null;
            }
            return query.answer(player, her);
        }).whenComplete((answer, error) -> client.execute(() -> {
            sending = false;
            if (client.getSingleplayerServer() != server || server.isPublished() || client.screen != screen
                    || host.loop() != view || field == null || !text.equals(field.value().trim())) return;
            if (error != null) Constants.LOG.warn("[numen-chat] local query failed", error);
            if (answer == null) {
                host.onCommandReply(I18n.get(Keys.LOCAL_QUERY_UNAVAILABLE));
                return;
            }
            setText("");
            host.onCommandReply(answer.getString());
        }));
        return true;
    }

    /** 带图的那一次发送:图一张张存好才清草稿;失败把字与图都留着。 */
    private void sendWithPictures(String text) {
        sending = true;
        List<Picture> pictures = attachments();
        host.onSendWithPictures(text, pictures).whenComplete((ids, failed) -> Minecraft.getInstance().execute(() -> {
            sending = false;
            if (failed == null) {
                setText("");
                attached.clear();
                if (quoteWho != null) cancelQuote();
            } else {
                host.onAttachRejected(causeOf(failed));
            }
        }));
    }

    private static String causeOf(Throwable failed) {
        Throwable cause = failed instanceof CompletionException && failed.getCause() != null ? failed.getCause() : failed;
        return cause.getMessage() == null ? cause.toString() : cause.getMessage();
    }

    /**
     * 附件条:摆在输入框里、字那一行上面(框跟着往上长),一排缩略图按宽度换行,每张右上角一枚圆的 ×。
     * 框还没长全时裁在框里,图跟着框的上沿一起下来。
     */
    private void renderAttachments(McDrawSurface s, int mouseX, int mouseY, long now, float strip) {
        layoutStrip(now);
        if (strip < 0.5f || (attached.isEmpty() && leaving.isEmpty())) return;
        GuiGraphics g = s.graphics();
        float top = fieldY - strip;
        com.dwinovo.numen.api.client.ui.mc.Scissors.enable(g, fieldX + 1, Math.round(top) + 1, fieldX + fieldW - 1, fieldY);
        for (DraftPicture d : leaving) drawThumb(s, d, top, false, now);
        for (DraftPicture d : attached) {
            float x = fieldX + d.x.at(now), y = top + d.y.at(now);
            drawThumb(s, d, top, overRemove(x, y, mouseX, mouseY), now);
        }
        g.disableScissor();
    }

    /** 一张缩略图:还没解出来是一格空框;右上角一枚半透明的圆底 ×,指着时更实。 */
    private void drawThumb(McDrawSurface s, DraftPicture d, float top, boolean hot, long now) {
        GuiGraphics g = s.graphics();
        PanelPalette pal = frame.pal();
        float alpha = d.alpha.at(now);
        if (alpha <= 0.01f) return;
        int x = Math.round(fieldX + d.x.at(now)), y = Math.round(top + d.y.at(now));
        var texture = PictureTextures.thumbnail(d.key, d.picture);
        if (texture != null) {
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            g.setColor(1f, 1f, 1f, alpha);
            g.blit(texture.texture(), x, y, 0, 0, THUMB, THUMB, THUMB, THUMB);
            g.setColor(1f, 1f, 1f, 1f);
        } else {
            s.roundRect(x, y, THUMB, THUMB, 3f, PanelPalette.fade(pal.s2(), alpha), PanelPalette.fade(pal.hair(), alpha), s.hairline());
        }
        float rx = x + THUMB - REMOVE_INSET - REMOVE, ry = y + REMOVE_INSET;
        s.roundRect(rx, ry, REMOVE, REMOVE, REMOVE / 2f, PanelPalette.fade(0xFF000000, alpha * (hot ? 0.75f : 0.5f)), 0, 0f);
        float icon = 7f;
        s.drawIcon("x", rx + (REMOVE - icon) / 2f, ry + (REMOVE - icon) / 2f, icon,
                PanelPalette.fade(0xFFFFFFFF, alpha * (hot ? 1f : 0.85f)));
    }

    /** 输入行左边那一格:能看图时一枚附件图标,灰着时说明原因。 */
    private void renderAttachButton(GuiGraphics g, int mouseX, int mouseY, NumenTheme.Colors c) {
        Host.Attach state = attachState();
        if (state == Host.Attach.HIDDEN) return;
        int x = look.leftActX(fieldX);
        int w = look.leftActW();
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= fieldY && mouseY < fieldY + fieldH;
        int color = state == Host.Attach.ENABLED ? (hover ? c.accent() : c.textSecondary()) : c.textMuted();
        int size = com.dwinovo.numen.api.client.ui.mc.Sprites.SIZE;
        com.dwinovo.numen.api.client.ui.mc.Sprites.draw(g, com.dwinovo.numen.api.client.ui.mc.Sprites.IMAGE,
                x + (w - size) / 2, fieldY + (fieldH - size) / 2, size, color);
    }

    /**
     * 输入行上面那条栏:从输入行上面长出来(和回到最新钮一样被裁着滑),一枚图标、一道竖线、抬头、那句,右端 × 收起。
     * 引用时是回复图标、"回复 谁"、被引的那句;"说一句再拒绝"时是拒绝图标、这个键的名字、她问的是什么。
     */
    private void renderBar(GuiGraphics g, int mouseX, int mouseY, NumenTheme.Colors c, long now, float stripShown) {
        boolean open = barOpen();
        barT.to(open ? 1f : 0f, ClientPrefs.motion(Ease.T3), now);
        float barShown = barShown();
        if (barShown < 0.5f) return;
        var font = Minecraft.getInstance().font;
        int right = actX + look.actW();
        int strip = Math.round(stripShown);
        int y0 = fieldY - strip - BAR_H;
        com.dwinovo.numen.api.client.ui.mc.Scissors.enable(g, fieldX, fieldY - strip - Math.round(barShown()), right, fieldY);
        g.fill(fieldX, y0, right, fieldY - strip, c.inputBg());
        int size = com.dwinovo.numen.api.client.ui.mc.Sprites.SIZE;
        com.dwinovo.numen.api.client.ui.mc.Sprites.draw(g, shownIcon, fieldX + 5, y0 + (BAR_H - size) / 2, size, c.accent());
        int lx = fieldX + 24;
        g.fill(lx, y0 + 3, lx + 2, y0 + BAR_H - 3, c.accent());
        int room = actX - lx - 12;
        int ty = NumenStyle.textTop(y0, BAR_H, 2, 9);
        Nb.text(g, font, Nb.clip(font, shownTitle, room), lx + 6, ty, c.accent());
        Nb.text(g, font, Nb.clip(font, shownText, room), lx + 6, ty + 9, c.textSecondary());
        boolean hot = open && overBarClose(mouseX, mouseY);
        Nb.text(g, font, "×", actX + (look.actW() - font.width("×")) / 2, NumenStyle.textTop(y0, BAR_H),
                hot ? c.textPrimary() : c.textMuted());
        g.disableScissor();
    }

    private boolean overBarClose(double mx, double my) {
        int bottom = fieldY - Math.round(stripShown(System.currentTimeMillis()));
        return mx >= actX && mx < actX + look.actW() && my >= bottom - BAR_H && my < bottom;
    }

    /**
     * 右边那一格此刻是什么:录音中是停止录音;有字是发送;空着时她在忙是叫停,不忙是麦克风。
     * 面板开着时输入框让位,只剩叫停(主人的急刹车任何时候都得能按);什么都做不了时是灰着的发送。
     */
    private Composer.Act currentAct() {
        boolean paged = panel != null;
        if (wanted.contains(Key.MIC) && recording) return Composer.Act.RECORDING;
        if (!paged && (!field.value().isBlank() || !attached.isEmpty())) return Composer.Act.SEND;
        if (wanted.contains(Key.STOP) && host.canAbort()) return Composer.Act.STOP;
        if (!paged && wanted.contains(Key.MIC)) return Composer.Act.MIC;
        return Composer.Act.SEND;
    }

    private boolean actEnabled(Composer.Act a) {
        return switch (a) {
            case SEND -> panel == null && !sending && (!field.value().isBlank() || !attached.isEmpty());
            case MIC -> panel == null;
            case RECORDING -> true;
            case STOP -> host.canAbort();
        };
    }

    private Set<Composer.Act> enabledActs() {
        Set<Composer.Act> on = java.util.EnumSet.noneOf(Composer.Act.class);
        for (Composer.Act a : Composer.Act.values()) {
            if (actEnabled(a)) on.add(a);
        }
        return on;
    }

    private static String tipOf(Composer.Act act) {
        return t(switch (act) {
            case SEND -> "numen.chat.send";
            case MIC, RECORDING -> "numen.chat.tip.mic";
            case STOP -> "numen.chat.tip.stop";
        });
    }

    private void run(Composer.Act act) {
        switch (act) {
            case SEND -> send();
            case MIC, RECORDING -> host.onMicToggle();
            case STOP -> host.onAbort();
        }
    }

    private static String t(String key) {
        return Component.translatable(key).getString();
    }
}
