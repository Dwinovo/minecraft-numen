package com.dwinovo.numen.api.client.chat;

import com.dwinovo.numen.api.NumenGateway;
import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.agent.ConversationStatuses;
import com.dwinovo.numen.api.client.agent.Conversations;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.consent.ConsentCards;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.hud.Leaving;
import com.dwinovo.numen.api.client.hud.TalkHint;
import com.dwinovo.numen.api.client.hud.WorldPlace;
import com.dwinovo.numen.api.client.screen.HoverTip;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.screen.chat.ChatCards;
import com.dwinovo.numen.api.client.screen.chat.ChatInputBar;
import com.dwinovo.numen.api.client.screen.chat.ContactLook;
import com.dwinovo.numen.api.client.screen.settings.HostThemeColors;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.McTextInput;
import com.dwinovo.numen.api.client.ui.mc.NumenSpace;
import com.dwinovo.numen.api.client.ui.part.AskCards;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.QuickPill;
import com.dwinovo.numen.api.client.ui.part.Reveal;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.EntityHitResult;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * 快捷对话:按对话键(默认 Y,入口在 {@code NumenKeys})对「当前交互
 * 对象」弹出这一条极简输入行——就一行,回车说出去立刻关屏,回复会浮
 * 在它头顶的气泡里。收件人是一个会话,由 {@code SelectedCompanion} 解析:准星指着
 * 谁就是跟她一个人说,否则是转盘选中的那个;开着的时候按 Tab 换下一位(换了就是选了她)。
 * 屏只是输入法,不是对话窗口;历史与长文在 G 面板。准星提示见 {@code TalkHint}。
 *
 * <p>输入行与 G 面板是<b>同一条</b>({@link ChatInputBar}):斜杠补全弹层、
 * {@code /skills} 这类面板、回车先补后发,两处一模一样,不另写一套。不带麦克风键
 * ——快捷语音有自己的按住说话键。命令跑完的回话走准星提示层闪一下,屏照关。
 *
 * <p>与 {@code @名字} 路由是同一条管线({@link NumenGateway#emit}),
 * 对应两种社交距离:@ 是远程喊话,这里是走到跟前说话。
 *
 * <p>样子是零件 {@link QuickPill}:一条胶囊,左端是说给谁的头像,按 Numen 自己的缩放画,摆在快捷栏上面({@link WorldPlace})。
 * 屏一关主人就拿回视角与按键;收起的那一下(话发出去是胶囊收拢、带着那句话淡掉)交给 HUD 演完({@link Leaving})。
 *
 * <p>有征询挂着时按对话键先答征询(对象是最早在等的那位,见 {@code NumenKeys}):她问的那张卡(和 G 面板对话里的是同一张,
 * 见 {@link AskCards})摆在胶囊上面,点按钮、写拒绝的理由都和 G 面板一样;答完还有别的同伴在等就换到她,
 * 都答完且输入框是空的就关屏——和说完一句一样。
 */
public class CompanionChatScreen extends Screen {

    /** 征询卡外面那块面板色的底:卡离它四边多远、它离胶囊多远、它的圆角。 */
    private static final int CARD_PAD_X = 4, CARD_PAD_Y = 2, CARD_GAP = 4;
    private static final float CARD_R = 5f;

    private Conversation conv;
    /** 胶囊从这一刻起才冒出来(从轮盘选人过来时,轮盘先淡掉)。 */
    private final long revealAt;
    private NumenSpace space;
    private ChatInputBar inputBar;
    private final Frame frame = new Frame(ClientPrefs::motion);
    private final QuickPill pill = new QuickPill();
    private final Reveal reveal = new Reveal();
    private final AskCards cards = new AskCards(ChatCards.EVENTS, () -> null, HostThemeColors::current);
    /** 摆在胶囊上面的那张许可:挂着时是它,答完以后收成一行结果留着,换人或关屏才撤。 */
    private ConsentCards.Card shownCard;
    /** 这句话发出去了:收起时演的是胶囊收拢那一下。 */
    private boolean sent;

    public CompanionChatScreen(Conversation conv) {
        this(conv, 0);
    }

    /**
     * @param delayMs 胶囊晚多久才冒出来;字从开屏那一刻就接着
     */
    public CompanionChatScreen(Conversation conv, long delayMs) {
        super(Component.translatable(Keys.CHAT_SCREEN_TITLE));
        this.conv = conv;
        this.revealAt = System.currentTimeMillis() + delayMs;
    }

    /**
     * 准星此刻指着的「自己的」同伴,不在指着返回 null。花名册只含本人的
     * 同伴,身份校验是白送的;别人的同伴不响应(它的大脑不在你机器上)。
     */
    public static AbstractClientPlayer crosshairCompanion() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator()) return null;
        if (!(mc.hitResult instanceof EntityHitResult hit)) return null;
        if (!(hit.getEntity() instanceof AbstractClientPlayer body)) return null;
        for (NumenRoster.Entry entry : NumenRoster.instance().entries()) {
            if (entry.uuid().equals(body.getUUID())) {
                return body;
            }
        }
        return null;
    }

    private UUID her() {
        return Conversations.instance().soloOf(conv);
    }

    private String name() {
        return conv.displayName(NumenRoster.instance()::name);
    }

    /** 换一位说:输入里的字留着,头像换过去。 */
    private void retarget(Conversation next) {
        conv = next;
        shownCard = null;
        cards.reset();
    }

    /** Tab:换到名册上的下一位,她成为当前交互对象。只有一位时不动。 */
    private void cycle() {
        List<Conversation> all = Conversations.instance().all();
        if (all.size() < 2) return;
        int at = 0;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id().equals(conv.id())) at = i;
        }
        Conversation next = all.get((at + 1) % all.size());
        SelectedCompanion.set(next);
        retarget(next);
    }

    @Override
    protected void init() {
        // 输入框的真控件挂到本屏上:只注册事件、不进 renderables,画面归 NumenUI。
        // 屏幕作用域——关屏时在 removed() 卸掉。
        McTextInput.mountVia(this::addWidget, this::setFocused);
        // 胶囊按 Numen 自己的缩放摆:屏幕的宽高换成它的虚拟尺寸,指针也换过去
        space = NumenSpace.now();
        this.width = space.frame().virtualW();
        this.height = space.frame().virtualH();
        String kept = inputBar != null ? inputBar.text() : "";
        inputBar = new ChatInputBar(new BarHost(), EnumSet.of(ChatInputBar.Key.SEND, ChatInputBar.Key.STOP), QuickPill.LOOK);
        inputBar.build(pillX(), pillY(), QuickPill.W, QuickPill.H);
        if (!kept.isEmpty()) inputBar.setText(kept);
        // 卡里的输入框(拒绝的理由)接字的这段时间,输入行让出键盘,写完再拿回来
        cards.inputRoot().setClipboard(() -> this.minecraft.keyboardHandler.getClipboard(),
                text -> this.minecraft.keyboardHandler.setClipboard(text));
        cards.inputRoot().setInputFactory(McTextInput.factory());
        cards.onTyping(typing -> inputBar.setFocused(!typing));
    }

    private int pillX() {
        return Math.round(WorldPlace.in(space).cx() - QuickPill.W / 2f);
    }

    private int pillY() {
        return WorldPlace.in(space).bottom() - QuickPill.H;
    }

    /** 输入行的宿主:说话走 Gateway 然后关屏;命令的回话闪在准星提示层,屏也关。 */
    private final class BarHost implements ChatInputBar.Host {
        @Override public boolean onSend(String text) {
            boolean reached = Conversations.instance().say(conv, text);
            if (reached) {
                ChatLines.owner(name(), text, false);
                pill.send(text);
                sent = true;
            } else {
                TalkHint.flash(I18n.get(Keys.CHAT_NOT_RECEIVED, name()), 3000);
            }
            onClose();
            return reached;
        }

        @Override public void onAbort() { Conversations.instance().abort(conv); }

        @Override public boolean canAbort() { return Conversations.instance().canAbort(conv); }

        @Override public String hint() {
            return I18n.get("numen.chat.hint", name());
        }

        @Override public CompanionView loop() { return ClientCompanions.getOrCreate(her()); }

        @Override public void onConsentSettled() {
            var next = ConsentCards.first();
            if (next != null) {
                retarget(Conversations.instance().of(next.companion()));
            } else if (inputBar.text().isEmpty()) {
                onClose();
            }
        }

        @Override public void onCommandReply(String reply) {
            if (reply == null || reply.isBlank()) {
                return;   // 不吭声的命令,或面板已在输入行原位打开——屏留着
            }
            // 行数越多给的时间越长——一屏技能清单三秒看不完
            long life = 4000L + reply.split("\n").length * 600L;
            TalkHint.flash(reply, life);
            onClose();
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTicks) {
        // 刻意留空:super.render 默认会画菜单模糊+压暗遮罩,面对面说话
        // 不该把世界糊掉——她就站在你面前
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTicks) {
        int vx = (int) Math.floor(space.virtual(mouseX)), vy = (int) Math.floor(space.virtual(mouseY));
        long now = System.currentTimeMillis();
        draw(g, vx, vy, now, true);
        String tip = inputBar.tooltipAt(vx, vy);
        if (tip != null) {
            space.enter(g);
            HoverTip.draw(g, new McDrawSurface(g, this.font), HostThemeColors.current(), this.font, List.of(Component.literal(tip)),
                    vx, vy, this.width, this.height);
            space.exit(g);
        }
    }

    /**
     * 画这一帧:征询卡、胶囊、输入。屏开着时({@code open})带着指针、照 {@link #revealAt} 冒出来;屏关了以后是 HUD 接着画的收起:
     * 不带指针,话发出去的等胶囊收拢完再淡掉,别的直接淡掉。
     */
    private void draw(GuiGraphics g, int vx, int vy, long now, boolean open) {
        space.enter(g);
        try {
            IDrawSurface s = new McDrawSurface(g, this.font);
            PanelPalette pal = PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT);
            if (open) frame.begin(s, pal, vx, vy, now); else frame.begin(s, pal, now);
            reveal.to(frame, open ? now >= revealAt : sent && !pill.spent(frame));
            WorldPlace at = WorldPlace.in(space);
            int x = pillX(), y = pillY();
            reveal.push(frame, at.cx(), at.bottom());
            drawCard(x, y);
            pill.render(frame, new QuickPill.Model(conv.id(), ContactLook.avatar(conv, ConversationStatuses.of(conv, false))), x, y,
                    () -> inputBar.render(g, vx, vy, now, HostThemeColors.current()));
            reveal.pop(frame);
        } finally {
            space.exit(g);
        }
    }

    /** 她挂着的许可摆在胶囊上面:一块面板色的底,里面是那张卡。 */
    private void drawCard(int x, int pillTop) {
        cards.beginFrame();
        ConsentCards.Card pending = ConsentCards.pending(her());
        if (pending != null) shownCard = pending;
        if (shownCard == null) return;
        AskCards.Model card = ChatCards.permission(shownCard);
        int w = QuickPill.W - CARD_PAD_X * 2;
        int h = cards.height(frame, card, w) + CARD_PAD_Y * 2;
        int top = pillTop - CARD_GAP - h;
        frame.surface().roundRect(x, top, QuickPill.W, h, CARD_R, frame.pal().panel(), PageKit.outline(frame.pal()), frame.hairline());
        cards.draw(frame, card, x + CARD_PAD_X, top + CARD_PAD_Y, w);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        keyCode = KeyCodes.canonical(keyCode);   // 小键盘回车并成回车
        // 卡里在写理由时键归它;然后是输入行:弹层的上下/Tab/回车、面板的整个键盘、回车发送。
        // 都不要的才落到屏幕:Tab 换人,Esc 关屏
        if (cards.keyPressed(keyCode, modifiers, inputBar.text().isEmpty())) return true;
        if (inputBar.keyPressed(keyCode, modifiers)) return true;
        if (keyCode == KeyCodes.TAB) {
            cycle();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char ch, int modifiers) {
        if (cards.charTyped(ch) || inputBar.charTyped(ch)) return true;
        return super.charTyped(ch, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double vx = space.virtual(mouseX), vy = space.virtual(mouseY);
        if (cards.clickField(vx, vy) || button == 0 && frame.click(vx, vy)) return true;
        boolean handled = inputBar.mouseClicked(vx, vy, button) || super.mouseClicked(vx, vy, button);
        // 这一屏只是一行输入:点到哪儿输入框都不失焦(卡里在写理由时除外)。失了焦字打不进、回车也没反应
        if (!cards.typing()) inputBar.setFocused(true);
        return handled;
    }

    @Override
    public void tick() {
        inputBar.tick();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 屏幕关了:收起的那一下交给 HUD 演完。 */
    @Override
    public void removed() {
        McTextInput.mountVia(null, null);
        Leaving.add((g, now) -> {
            draw(g, Integer.MIN_VALUE, Integer.MIN_VALUE, now, false);
            return !reveal.gone(now);
        });
        super.removed();
    }
}
