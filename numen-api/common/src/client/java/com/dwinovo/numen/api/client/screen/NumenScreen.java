package com.dwinovo.numen.api.client.screen;


import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ChatFolders;
import com.dwinovo.numen.api.client.agent.ClientNumenLookup;
import com.dwinovo.numen.api.client.agent.Conversations;
import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.chat.SelectedCompanion;
import com.dwinovo.numen.api.client.data.ClientNumenState;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.entity.Keeper;
import com.dwinovo.numen.api.network.payload.RequestStatePayload;
import com.dwinovo.numen.api.persona.PersonaLibrary;
import com.dwinovo.numen.api.platform.Services;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import com.dwinovo.numen.api.client.skin.CompanionFace;
import com.dwinovo.numen.api.network.NumenNetwork;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The owner-facing companion panel: one tabbed screen per Numen (Chat / Items /
 * Settings), opened from the roster or hotkey. Resolves the companion lazily by
 * UUID so it works at any distance.
 *
 * <h2>Chat tab</h2>
 * A scrollable transcript that takes the full width, from the name band down to a dim status line
 * above the input (pi's footer + working indicator in one): spinner while she works, context percent
 * on the right. Her long-term goal is pinned under the header (click to unfold its details, × hides
 * it for this session); her plan (the {@code todo} tool) is a checklist message in the transcript. Tool calls
 * show a spinner while running and a green check once their result lands — the raw
 * tool-result JSON is NOT shown (it only flips the call to done), keeping the chat
 * readable.
 */
public final class NumenScreen extends Screen {

    /**
     * 面板此刻对着什么(Telegram 没有页签):CHAT 是对话;ITEMS 是点抬头名字从右边滑进来的资料页
     * (背包、体征);SETTINGS 是左栏顶上 ☰ 从左边滑进来的设置页。滑入滑出都有过渡,见 overlayT。
     */
    private enum Tab { CHAT, ITEMS, SETTINGS, MEMBERS }

    // ---- layout ----
    // 面板的大小与位置由 PanelFrame 按 Numen 自己的缩放算(见 init);下面只是各页内部的版面常量。
    /** 抬头两行:名字一行、状态一行(Telegram 的"在线 / 正在输入…"),页签在右侧居中。 */
    private static final int HEADER_H = 30;
    private static final int INPUT_H = 18;
    private static final int PAD = 8;
    /**
     * 上层压在下层之上的深度差。原版字体的删除线、下划线是深度往前 0.01 画的,同一深度后画的方块盖不住它,
     * 对话里划掉的计划项、@ 名字的下划线就会穿透模态卡、菜单、滑进来的页;每一层比下面一层再往前这么多,
     * 后画的才真盖得住。
     */
    private static final int Z_LAYER = 100;

    // ---- palette: static but REFRESHABLE — the theme picker calls repaint() and every
    // constant re-reads UiTheme.current() (single active theme, shared by all instances). ----
    private static int BORDER, ACCENT, TXT, TXT_MUTED, TXT_FAINT, ON_BAND, ON_BAND_FAINT,
            CTA, ON_CTA, FIELD, FAIL;
    static { repaint(); }

    /** Re-read every palette constant from the current theme (called after a theme switch). */
    static void repaint() {
        UiTheme t = UiTheme.current();
        BORDER = t.border();
        ACCENT = t.cta();
        TXT = t.text();
        TXT_MUTED = t.textDim();
        TXT_FAINT = t.faint();
        ON_BAND = t.onBand();
        ON_BAND_FAINT = t.onBandFaint();
        CTA = t.cta();
        ON_CTA = t.onCta();
        FIELD = t.field();
        FAIL = t.fail();
    }
    /** 图标格边长:与名字那一行的字齐高。 */
    private static final int ICON_N = com.dwinovo.numen.api.client.ui.mc.Sprites.SIZE;

    private PopupMenu headerMenu;
    /** 输入框上方那一行的高度:只在有一时的提示(整理记忆、没绑模型、命令回话、麦克风)时滑出来。 */
    private static final int STATUS_H = 14;
    /** 那一行露出多高(像素,按趋近走):平时 0,不占地方。 */
    private float dockShown;
    private long lastPinFrameMs;
    /**
     * 悬停提示延迟出:和网页一样,指针停住一会儿才出,扫过去不闪。同一条提示从第一次出现起计时,
     * 内容一变重新计——所以键是提示的文字本身。
     */
    private static final int TIP_DELAY_MS = 400;
    /** 从一条提示挪到旁边另一条,这么久之内免延迟(Radix 的 skipDelay):扫过一排图标时后面的立刻出。 */
    private static final int TIP_SKIP_MS = 300;
    private String tipKey;
    private long tipSince;
    private long tipLastShownMs;
    /** 名字那一行的顶边;状态行在它下面。 */
    private static final int NAME_Y = 6;
    private static final int STATUS_Y = 17;

    // ---- 抬头第二行:换字时交叉淡出,不硬切。键是"哪种状态",字可以每帧变(倒计时、动点) ----
    private static final int STATUS_FADE_MS = 180;
    private String statusKey, statusPrevKey, statusPrevText;
    private long statusSwitchMs;

    /** 抬头第二行此刻该说什么:键定淡入淡出,字是这一帧的。 */
    private record HeaderStatus(String key, String text) {}

    private HeaderStatus headerStatus(UUID her, long now) {
        if (conv == null) return null;
        if (her == null) {
            return new HeaderStatus("members", I18n.get(ModLanguageData.Keys.HEADER_MEMBERS,
                    Conversations.instance().membersAlive(conv).size()));
        }
        var outside = NumenRoster.instance().outside(her);
        if (outside.server()) {
            return new HeaderStatus("removed", I18n.get(ModLanguageData.Keys.HEADER_REMOVED, outside.reason()));
        }
        if (outside.isOutside()) {
            return new HeaderStatus("offline", I18n.get(ModLanguageData.Keys.HEADER_OFFLINE));
        }
        var st = ClientCompanions.get(her).map(CompanionView::status).orElse(null);
        if (st == null) return new HeaderStatus("online", I18n.get(ModLanguageData.Keys.HEADER_ONLINE));
        if (st.phase() == com.dwinovo.numen.api.agent.loop.Phase.COMPACT) {
            return new HeaderStatus("compacting", I18n.get(ModLanguageData.Keys.HEADER_COMPACTING) + dots(now));
        }
        if (st.phase() == com.dwinovo.numen.api.agent.loop.Phase.MODEL) {
            return new HeaderStatus("typing", I18n.get(ModLanguageData.Keys.HEADER_TYPING) + dots(now));
        }
        if (st.busy()) return new HeaderStatus("busy", I18n.get(ModLanguageData.Keys.HEADER_BUSY) + dots(now));
        return new HeaderStatus("online", I18n.get(ModLanguageData.Keys.HEADER_ONLINE));
    }

    /** "正在输入…"的点:一个、两个、三个轮着来——Telegram 那样,让"正在"活着。 */
    private static String dots(long now) {
        return ".".repeat(1 + (int) ((now / 350) % 3));
    }

    private void renderStatusText(GuiGraphics g, UUID her, int x, int limit) {
        long now = System.currentTimeMillis();
        HeaderStatus st = headerStatus(her, now);
        String key = st == null ? null : st.key();
        if (!java.util.Objects.equals(key, statusKey)) {
            statusPrevKey = statusKey;
            statusPrevText = statusPrevKey == null ? null : lastStatusText;
            statusKey = key;
            statusSwitchMs = now;
        }
        lastStatusText = st == null ? null : st.text();
        float p = Math.min(1f, (now - statusSwitchMs) / (float) STATUS_FADE_MS);
        float e = com.dwinovo.numen.api.client.ui.Anim.easeOutCubic(p);
        int y = top + STATUS_Y;
        int room = limit - x;
        // 换行式过渡:旧字往上滑出一整行、新字从下面滑入一整行,裁剪框只露这一行——任一时刻只看得见一行,
        // 不会两行字叠在一起(交叉淡出会叠)。滑的同时也淡,边缘不生硬。
        int lh = font.lineHeight;
        g.enableScissor(x, y - 1, limit, y + lh + 1);
        if (statusPrevText != null && p < 1f) {
            txt(g, Component.literal(Nb.clip(font, statusPrevText, room)), x, y - Math.round(lh * e), fade(ON_BAND_FAINT, 1f - e));
        }
        if (st != null && e > 0.02f) {
            txt(g, Component.literal(Nb.clip(font, st.text(), room)), x, y + Math.round(lh * (1f - e)), fade(ON_BAND_FAINT, e));
        }
        g.disableScissor();
    }

    private String lastStatusText;

    /** 按比例压透明度。字体把接近全透明的颜色当不透明画,所以压到底时直接不画(调用方判)。 */
    private static int fade(int argb, float f) {
        int a = Math.max(8, Math.round((argb >>> 24) * Math.max(0f, Math.min(1f, f))));
        return (argb & 0xFFFFFF) | (a << 24);
    }


    /**
     * 面板对着的会话(左栏切换就地换);null = 空面板(没同伴,或只开设置页)。
     * 就他俩时它就是那只同伴本身,见 {@link #solo()}——面板没有第二个"当前是谁"。
     */
    private Conversation conv;
    private Tab tab = Tab.CHAT;
    /** 盖在对话上的那页(资料或设置)滑进来多少像素(0 = 全在外面,panelW = 全进来);按趋近走。 */
    private float overlayT;
    /** 正在滑的是哪页;收回去的过程中 tab 已经是 CHAT,它记着该往哪边收。 */
    private Tab overlayKind = Tab.ITEMS;
    /**
     * 滑着的那页底下垫的是哪页:平时是对话;从群资料页点人开她的资料时是群资料页——
     * Telegram 一层层推进去,← 一层层退出来。
     */
    private Tab baseTab = Tab.CHAT;
    private MembersPage membersPage;
    private long lastOverlayFrameMs;


    /** 聊天输入行(NumenUI):四颗图标钮 + 输入框,见 ChatInputBar。 */
    private com.dwinovo.numen.api.client.screen.chat.ChatInputBar inputBar;
    private String savedInput = "";
    /** 重建输入行时带过去的引用(和 savedInput 一样只活过这一次重建)。 */
    private com.dwinovo.numen.api.client.screen.chat.ChatInputBar.QuoteState savedQuote;

    /** 召唤卡(NumenUI):名字 + 配置行,见 SummonPanel。 */
    private SummonPanel summonPanel;
    /** 召唤卡上点头像开的选皮肤卡:选定进召唤卡的草稿,收卡回到召唤卡。 */
    private SkinPickerPanel summonSkinPanel;
    /**
     * 模态卡的槽:召唤、编辑同伴、改会话名、邀请、分组同一时刻只开一张,当前 tab 内容照常渲染作背景。
     * 关卡时卡还留在槽里画完淡出({@link #cardBox}),淡没了才拆;这期间背景仍被挡着、卡也不接事件。
     */
    private ModalCard modalCard;
    /** 模态卡的暗幕、外框与出没(和确认卡同一个 DialogBox)。 */
    private final com.dwinovo.numen.api.client.ui.widget.DialogBox cardBox =
            new com.dwinovo.numen.api.client.ui.widget.DialogBox();
    private CompanionEditPanel editPanel;
    /** 选皮肤卡(NumenUI):从编辑卡的头像点开,见 SkinPickerPanel。 */
    private SkinPickerPanel skinPanel;
    private ConversationEditPanel convEditPanel;
    private InvitePanel invitePanel;
    /** 屏幕级浮层根:承载遣散/解散的确认卡;浮层在场时背景全屏蔽。 */
    private final com.dwinovo.numen.api.client.ui.widget.UiRoot overlayUi =
            new com.dwinovo.numen.api.client.ui.widget.UiRoot();
    private final com.dwinovo.numen.api.client.ui.widget.ConfirmDialog dismissDialog =
            new com.dwinovo.numen.api.client.ui.widget.ConfirmDialog();

    /** The Settings tab, extracted whole (state + build + render + input) — see SettingsView. */
    private final com.dwinovo.numen.api.client.screen.settings.SettingsView settings =
            new com.dwinovo.numen.api.client.screen.settings.SettingsView(
                    new com.dwinovo.numen.api.client.screen.settings.SettingsView.Host() {
                        @Override public <T extends AbstractWidget> T add(T w) { return NumenScreen.this.add(w); }
                        @Override public void rebuild() { NumenScreen.this.rebuild(); }
                        @Override public void focus(AbstractWidget w) { setInitialFocus(w); }
                                        @Override public Font font() { return NumenScreen.this.font; }
                        @Override public int left() { return left; }
                        @Override public int top() { return top; }
                        @Override public int panelW() { return panelW; }
                        @Override public int panelH() { return panelH; }
                        @Override public int railX() { return railX; }
                        @Override public UUID uuid() { return solo(); }
                        @Override public void tip(List<Component> lines, int x, int y) {
                            pendingTip = lines;
                            pendingTipX = x;
                            pendingTipY = y;
                        }
                        @Override public void repaintPalette() { repaint(); }
                    });

    private String micNotice;
    private long micNoticeUntil;

    // A hovered-row tooltip (MCP / skill list) collected during section render, drawn last so
    // it sits above every later draw. Cleared each frame.
    private List<Component> pendingTip;
    private int pendingTipX, pendingTipY;

    // Widgets are registered for EVENTS only (addWidget) and rendered MANUALLY at the end of the
    // frame, so they sit ON TOP of the panel background instead of being painted over by it (the
    // "dim fields" bug — the panel fill ran after the auto-rendered widgets).
    private final List<AbstractWidget> overlay = new ArrayList<>();

    // geometry resolved in init(): the whole panel rectangle in Numen's virtual units
    private int left, top, railX;
    private int panelW, panelH;
    /** 窗口(物理像素)与游戏界面尺寸算出的 Numen 缩放:每个虚拟单位占多少物理像素,以及屏幕上再乘的系数。 */
    private com.dwinovo.numen.api.client.ui.PanelFrame frame;
    private float uiK = 1f;

    private static final float PANEL_RADIUS = 6f;

    private static com.dwinovo.numen.api.client.ui.PanelPalette palette() {
        return com.dwinovo.numen.api.client.ui.PanelPalette.of(UiTheme.current().isDark(),
                com.dwinovo.numen.api.client.ui.PanelPalette.DEFAULT_ACCENT);
    }
    /** 聊天页的外壳:会话列、名字胶囊、资料面板;对话与输入行画在它留出来的那一块里。 */
    private final com.dwinovo.numen.api.client.screen.chat.ChatPage page =
            new com.dwinovo.numen.api.client.screen.chat.ChatPage(new PageHost(), Minecraft.getInstance().font);
    /** 输入行:一行单行框,底边离面板底 6,左右各离 6(照原型的输入区)。 */
    private static final int COMPOSER_H = 20;
    private static final int COMPOSER_PAD_X = 6;
    private static final int COMPOSER_PAD_BOTTOM = 6;
    /** 对话顶上给名字胶囊留的空(胶囊浮在对话上面)。 */
    private static final int PILL_ROOM = 32;

    /** Chat transcript view (bubbles + tool chips + eased scroll); reset on companion/tab switch. */
    private final com.dwinovo.numen.api.client.screen.chat.ChatView chatView =
            new com.dwinovo.numen.api.client.screen.chat.ChatView(
                    Minecraft.getInstance().font, () -> conv, this::submitChat);
    /** Re-request the backpack every ~1 s while the Items tab is open. */
    private static final int INV_REFRESH_TICKS = 20;
    private int tickCounter;

    private NumenScreen(Conversation conv) {
        super(Component.literal(titleOf(conv)));
        this.conv = conv;
        // 面板对着谁 = 当前交互对象:开在谁身上、切到谁,R/Y/V 就对着谁——一个"当前",不是两个
        if (conv != null) SelectedCompanion.set(conv);
        if (conv != null) savedInput = Conversations.instance().draft(conv);   // 上次没发完的话还在
    }

    private static String titleOf(Conversation c) {
        return c == null ? "Numen" : "Numen - " + c.displayName(NumenRoster.instance()::name);
    }

    /** Open the panel focused on a specific companion. */
    public static void open(UUID uuid) {
        Minecraft.getInstance().setScreen(new NumenScreen(Conversations.instance().of(uuid)));
    }

    /** {@code /numen settings} 入口:直接落在设置页(全局配置与同伴无关,空面板也能用)。 */
    public static void openSettings() {
        var entries = NumenRoster.instance().entries();
        NumenScreen screen = new NumenScreen(
                entries.isEmpty() ? null : Conversations.instance().of(entries.get(0).uuid()));
        screen.tab = Tab.SETTINGS;
        screen.overlayKind = Tab.SETTINGS;   // 从命令开的:直接开在设置页,init 里把它摆到位
        Minecraft.getInstance().setScreen(screen);
    }

    /**
     * Hotkey entry: open the workspace on the companion that is waiting for the owner's consent (the one the
     * HUD hint names — her request sits in the chat with its buttons), else the first companion (or an empty panel
     * to summon from).
     */
    public static void openWorkspace() {
        var asking = com.dwinovo.numen.api.client.consent.ConsentCards.first();
        if (asking != null) {
            Minecraft.getInstance().setScreen(
                    new NumenScreen(Conversations.instance().of(asking.companion())));
            return;
        }
        // 开在当前交互对象上(转盘选的、面板上次对着的);没选过就落在第一只。
        // 不看准星:准星是 Y/V"走到跟前说话"的规矩,开面板时正好看着谁不该把选择改成她的私聊。
        Conversation target = SelectedCompanion.get();
        if (target == null) {
            var entries = NumenRoster.instance().entries();
            target = entries.isEmpty() ? null : Conversations.instance().of(entries.get(0).uuid());
        }
        Minecraft.getInstance().setScreen(new NumenScreen(target));
    }

    /** 聊天页要屏幕做的事:都落回屏幕自己已有的入口。 */
    private final class PageHost implements com.dwinovo.numen.api.client.screen.chat.ChatPage.Host {
        @Override public List<Conversation> rows() { return rail(); }

        @Override public Conversation current() { return conv; }

        @Override public void open(Conversation c) {
            if (cardLive()) closeCard();
            if (!sameAs(c, conv)) switchTo(c);
        }

        @Override public void summon() { openSummon(); }

        @Override public void openSettings() { selectTab(Tab.SETTINGS); }

        @Override public void rowMenu(Conversation c, double mx, double my) { openRailMenu(c, mx, my); }

        @Override public void pillMenu(double mx, double my) { openHeaderMenu((int) mx, (int) my); }

        @Override public String statusLine(Conversation c, long nowMs) {
            UUID her = Conversations.instance().soloOf(c);
            HeaderStatus st = headerStatus(her, nowMs);
            return st == null ? "" : st.text();
        }

        @Override public String activity(Conversation c, long nowMs) { return activityOf(c, nowMs); }

        @Override public void tip(String text, int x, int y) {
            NumenScreen.this.tip(java.util.List.of(Component.literal(text)), x, y);
        }

        @Override public boolean covered() { return modalOpen() || overlayOpen() || !pageLive(); }

        @Override public void placeSearch(int x, int y, int w, int h, boolean visible) {
            searchX = x;
            searchY = y;
            searchW = w;
            searchH = h;
            searchVisible = visible;
            if (searchField != null) searchField.setBounds(x, y, w, h);
        }
    }

    /** 聊天页的外壳此刻接指针:在对话页上,盖着的页(设置/资料)已经滑走。 */
    private boolean pageLive() {
        return tab == Tab.CHAT && overlayT < 1f;
    }

    /** Switch the panel to another conversation in place (left-rail click) — no reopen. */
    private void switchTo(Conversation c) {
        if (sameAs(c, conv)) {
            conv = c;   // 同一个会话也换成最新的那份——成员表、名字可能刚变
            SelectedCompanion.set(c);
            return;
        }
        // 没发出去的话留在原来那个会话里(Telegram 的草稿),切到的会话拿回它自己的
        if (conv != null && inputBar != null) Conversations.instance().setDraft(conv, inputBar.text());
        show(c);
    }

    /**
     * 面板对着的会话没了(遣散了就他俩的那只、解散了它):跳到另一个会话,没有就回空面板。它的草稿随它去,不再存。
     */
    private void leave(Conversation gone) {
        show(firstOther(gone));
    }

    /**
     * 面板换成对着 {@code c}(null = 空面板):对话视图连同上一个会话画出来的样子一起清掉,之后的点击、滚轮只落在这一帧真画出来的
     * 东西上。
     */
    private void show(Conversation c) {
        conv = c;
        SelectedCompanion.set(c);
        inputBar = null;
        savedInput = c == null ? "" : Conversations.instance().draft(c);
        savedQuote = null;   // 引用是对着原来那个会话里的话,不跟过去
        if (tab == Tab.ITEMS || tab == Tab.MEMBERS) selectTab(Tab.CHAT);   // 换了会话,资料页收起(Telegram 也这样)
        chatView.reset();
        rebuild();
        if (tab == Tab.ITEMS && solo() != null) requestInventory();
    }

    private static boolean sameAs(Conversation a, Conversation b) {
        return a == null ? b == null : b != null && a.id().equals(b.id());
    }

    /**
     * 就他俩时是她;落过盘的会话没有单一的主,null——那时背包、用量、目标行、人设、遣散这些
     * 同伴专属的东西没有主,不画。判据在 {@link Conversations#soloOf}。
     */
    private UUID solo() {
        return conv == null ? null : Conversations.instance().soloOf(conv);
    }

    /** 抬头上的名字:主人起的,或拼成员名。 */
    private String name() {
        return conv == null ? null : conv.displayName(NumenRoster.instance()::name);
    }

    /** 就他俩那只的大脑;会话没有单一的主时 null。 */
    private CompanionView loop() {
        UUID her = solo();
        return her == null ? null : ClientCompanions.getOrCreate(her);
    }

    /**
     * 左栏列的会话:每帧现取,名册一变它就跟着变。搜索框的字在这一处筛——
     * 左栏、上下切会话、回车开第一个认的都是这一份。
     */
    private List<Conversation> rail() {
        Conversations convos = Conversations.instance();
        // 搜索框里有字:只列名字对得上的(不分大小写)
        String q = railQuery.strip().toLowerCase(java.util.Locale.ROOT);
        return convos.all().stream()
                .filter(c -> q.isEmpty()
                        || c.displayName(NumenRoster.instance()::name).toLowerCase(java.util.Locale.ROOT).contains(q))
                .toList();
    }

    // ---- 左栏顶上的搜索框:框的外形与位置归 ChatPage,真输入框摆在它给的矩形里 ----

    /** 搜索框里的字;空 = 不筛。 */
    private String railQuery = "";
    /** 搜索框在接字。控件每次重建都跟着重建(真编辑器挂在屏幕的控件表上),这一位把焦点带过去。 */
    private boolean searchActive;
    private final com.dwinovo.numen.api.client.ui.widget.UiRoot searchUi = new com.dwinovo.numen.api.client.ui.widget.UiRoot();
    private com.dwinovo.numen.api.client.ui.widget.TextField searchField;
    /** 侧栏给搜索框划的矩形(每帧由 ChatPage 按侧栏的宽算);收起时不可见、不接字。 */
    private int searchX, searchY, searchW, searchH;
    private boolean searchVisible;

    /** 搜索框随控件一起重建。 */
    private void buildSearch() {
        searchUi.clear();
        var mc = net.minecraft.client.Minecraft.getInstance();
        searchUi.setClipboard(() -> mc.keyboardHandler.getClipboard(), s -> mc.keyboardHandler.setClipboard(s));
        searchUi.setInputFactory(com.dwinovo.numen.api.client.ui.mc.McTextInput.factory());
        searchField = searchUi.add(new com.dwinovo.numen.api.client.ui.widget.TextField(railQuery, v -> railQuery = v)
                .placeholder(I18n.get(ModLanguageData.Keys.RAIL_SEARCH)).bare(true));
        searchField.setBounds(searchX, searchY, searchW, searchH);
        if (searchActive) searchUi.requestFocus(searchField);
    }

    private boolean overSearch(double mx, double my) {
        return searchField != null && searchVisible && mx >= searchX - 13 && mx < searchX + searchW + 4
                && my >= searchY - 1 && my < searchY + searchH + 1;
    }

    /** 搜索框交出焦点,输入框接回来(点别处回到写消息)。 */
    private void blurSearch() {
        searchActive = false;
        searchUi.requestFocus(null);
        if (inputBar != null) inputBar.setFocused(true);
    }

    private void clearSearch() {
        railQuery = "";
        if (searchField != null) searchField.setValue("");
        blurSearch();
    }

    @Override
    protected void init() {
        // 输入框的真控件挂到本屏上:只注册事件、不进 renderables,画面归 NumenUI。
        // 屏幕作用域——关屏时在 removed() 卸掉。
        com.dwinovo.numen.api.client.ui.mc.McTextInput.mountVia(this::addWidget, this::setFocused);
        // 面板按 Numen 自己的缩放摆:屏幕的宽高换成它的虚拟尺寸,画的时候再整体缩 我们的/游戏的
        var window = this.minecraft.getWindow();
        float gameScale = (float) window.getGuiScale();
        frame = com.dwinovo.numen.api.client.ui.PanelFrame.of(window.getWidth(), window.getHeight(), gameScale);
        uiK = com.dwinovo.numen.api.client.ui.UiScale.factor(gameScale);
        this.width = frame.virtualW();
        this.height = frame.virtualH();
        this.railX = this.left = frame.x();
        this.top = frame.y();
        this.panelW = frame.w();
        this.panelH = frame.h();
        overlayT = tab == baseTab ? 0f : panelW;   // 开屏就在哪页就摆在哪,不从外面滑
        rebuild();
    }

    /** 屏幕上的点(游戏的界面像素)换成面板的虚拟单位。 */
    private double virtual(double screenPx) {
        return screenPx / uiK;
    }

    /** 面板底不压暗世界、不模糊:打开面板时世界照常看得见。 */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
    }

    /** Rebuild the widgets for the active tab. */
    private void rebuild() {
        if (inputBar != null) {
            savedInput = inputBar.text();
            savedQuote = inputBar.quoteState();
        }
        clearWidgets();
        overlay.clear();
        inputBar = null;
        settings.clearWidgets();
        buildSearch();
        if (modalCard != null) {   // 淡出中的卡不重建:它只剩画面,控件已交还
            if (cardBox.shown()) buildCard();
            return;
        }
        switch (tab) {
            case CHAT -> { if (conv != null) buildChatWidgets(); }
            case SETTINGS -> settings.buildWidgets();
            case ITEMS -> { /* no widgets */ }
        }
        if (searchActive && inputBar != null) inputBar.setFocused(false);   // 搜索框在接字,输入框别抢
    }

    private SummonPanel summonPanel() {
        if (summonPanel == null) {
            summonPanel = new SummonPanel(new SummonHost());
        }
        return summonPanel;
    }

    /** 召唤卡的宿主面:发包与开选皮肤卡留在屏幕这边。 */
    private final class SummonHost implements SummonPanel.Host {
        @Override public void onCreate(String name, com.dwinovo.numen.api.entity.SummonSetup setup,
                                       java.util.Map<com.dwinovo.numen.api.mind.Slot, String> bindings,
                                       com.dwinovo.numen.api.client.skin.SkinChoices.Pick skin) {
            // 名字与模式一包发出,服务端在她到达时落下;库绑定与皮肤留在这台电脑上,她到达、她的大脑建起来时落下;
            // 新同伴经 CompanionListPayload 到达——点它的头像即可开工
            com.dwinovo.numen.api.client.seat.ClientSeats.expect(name, bindings, skin);
            NumenNetwork.sendToServer(new com.dwinovo.numen.api.network.payload.SummonRequestPayload(name, setup));
            closeCard();
        }

        @Override public void onCancel() {
            closeCard();
        }

        @Override public boolean canChooseMode() {
            return mayChooseMode();
        }

        @Override public void openSkins() {
            openCard(summonSkinPanel());
        }
    }

    /** 召唤卡上的选皮肤卡:她还不存在,选定写进召唤卡的草稿;收卡回到召唤卡,草稿原样。 */
    private final class SummonSkinHost implements SkinPickerPanel.Host {
        @Override public UUID uuid() { return null; }

        @Override public String name() { return summonPanel().draftName(); }

        @Override public void onClose() {
            backTo(summonPanel());
        }

        @Override public SetupDraft draft() { return summonPanel().draft(); }
    }

    /**
     * 让同伴进创造的门,召唤卡与编辑卡的模式行都看它;与服务端 {@code Companions.mayChooseCreative} 同一判据:有 gamemode 权限
     * (等级 2,原版已同步到客户端),或主人本人在创造。
     */
    private boolean mayChooseMode() {
        return minecraft != null && minecraft.player != null
                && (minecraft.player.hasPermissions(2) || minecraft.player.isCreative());
    }

    private CompanionEditPanel editPanel() {
        if (editPanel == null) {
            editPanel = new CompanionEditPanel(new EditHost());
        }
        return editPanel;
    }

    private SkinPickerPanel skinPanel() {
        if (skinPanel == null) {
            skinPanel = new SkinPickerPanel(new SkinHost());
        }
        return skinPanel;
    }

    private SkinPickerPanel summonSkinPanel() {
        if (summonSkinPanel == null) {
            summonSkinPanel = new SkinPickerPanel(new SummonSkinHost());
        }
        return summonSkinPanel;
    }

    private ConversationEditPanel convEditPanel() {
        if (convEditPanel == null) {
            convEditPanel = new ConversationEditPanel(new ConvEditHost());
        }
        return convEditPanel;
    }

    private InvitePanel invitePanel() {
        if (invitePanel == null) {
            invitePanel = new InvitePanel(new InviteHost());
        }
        return invitePanel;
    }

    /** 铅笔:开卡。作用在左栏选中的那一格——就他俩时改她,落过盘的会话改名。 */
    private void openEditCard() {
        if (solo() != null) {
            editCompanion(solo());
        } else {
            openCard(convEditPanel());
        }
    }

    /** 编辑这一只(抬头菜单、资料页的编辑块都走这里)。 */
    private void editCompanion(UUID who) {
        editTarget = who;
        openCard(editPanel());
    }

    /** 「＋」:邀请卡。勾完就进去——请进来的那个会话成为面板对着的。 */
    private void openInvite() {
        openCard(invitePanel());
    }

    /** 模态卡只有一个槽:开哪张都是同一套暗幕、居中、出没、Esc 收卡。 */
    private void openCard(ModalCard which) {
        modalCard = which;
        modalCard.reset();   // 开卡:草稿从当下真相取基线
        cardBox.show();
        rebuild();
    }

    /** 回到上一张卡(从召唤卡开的选皮肤卡收起时):不取新基线,那张卡的草稿原样。 */
    private void backTo(ModalCard which) {
        modalCard.release();
        modalCard = which;
        rebuild();
    }

    /** 收卡:卡转进淡出,控件当场交还(重建一次,淡出中的卡不再建控件);淡没了 render 里再拆。 */
    private void closeCard() {
        modalCard.release();
        cardBox.hide();
        rebuild();
    }

    /** 开着、接事件的那张卡;淡出中的不算。 */
    private boolean cardLive() {
        return modalCard != null && cardBox.shown();
    }

    /** 札记编辑卡对着哪只、哪一条({@code null} = 新增)。 */
    private UUID noteOf;
    private String noteName;
    private NoteEditPanel noteEditPanel;

    private NoteEditPanel noteEditPanel() {
        if (noteEditPanel == null) {
            noteEditPanel = new NoteEditPanel(new NoteHost());
        }
        return noteEditPanel;
    }

    /** 新增或编辑她的一条札记。编辑要先向服务端要这条的全文(索引里没有),答复到了才开卡。 */
    private void openNote(UUID who, String name) {
        noteOf = who;
        noteName = name;
        if (name == null) {
            openCard(noteEditPanel());
            return;
        }
        ClientLibraries.askNote(who, name, reply -> {
            if (reply.ok()) {
                openCard(noteEditPanel());
            } else {
                warn(reply.problem());
            }
        });
    }

    private static void warn(String text) {
        com.dwinovo.numen.api.client.hud.NumenHudToasts.push(
                com.dwinovo.numen.api.client.ui.NumenToasts.Severity.WARN, text);
    }

    /** 札记编辑卡的宿主面:存与删都发给服务端(谁能动由它判),没办成的原因进 toast;删先过确认卡。 */
    private final class NoteHost implements NoteEditPanel.Host {
        @Override public UUID companion() { return noteOf; }

        @Override public String note() { return noteName; }

        @Override public void onSave(String name, String description, String type, String content) {
            ClientLibraries.saveNote(noteOf, name, description, type, content, reply -> {
                if (!reply.ok()) warn(reply.problem());
            });
            closeCard();
        }

        @Override public void onDelete(String name) {
            UUID her = noteOf;
            closeCard();
            dismissDialog.open(overlayUi, railX, top, panelW, panelH,
                    I18n.get(ModLanguageData.Keys.NOTE_DELETE_TITLE),
                    I18n.get(ModLanguageData.Keys.NOTE_DELETE_WARNING),
                    I18n.get(ModLanguageData.Keys.GUI_SETTINGS_CANCEL), I18n.get(ModLanguageData.Keys.NOTE_DELETE),
                    () -> ClientLibraries.deleteNote(her, name, reply -> {
                        if (!reply.ok()) warn(reply.problem());
                    }));
            rebuild();
        }

        @Override public void onClose() {
            closeCard();
        }
    }

    /** 定时编辑卡对着哪只、哪一条({@code null} = 新增)。 */
    private UUID scheduleOf;
    private ClientLibraries.Schedule scheduleEdited;
    private ScheduleEditPanel scheduleEditPanel;

    /** 新增或编辑她的一条定时:全部内容都在表里,直接开卡。 */
    private void openSchedule(UUID who, String id) {
        scheduleOf = who;
        scheduleEdited = id == null ? null : ClientLibraries.schedules(who).stream()
                .filter(s -> s.id().equals(id)).findFirst().orElse(null);
        if (scheduleEditPanel == null) {
            scheduleEditPanel = new ScheduleEditPanel(new ScheduleHost());
        }
        openCard(scheduleEditPanel);
    }

    /** 定时编辑卡的宿主面:存与删都发给服务端(谁能动、够不够格由它判),没办成的原因进 toast;删先过确认卡。 */
    private final class ScheduleHost implements ScheduleEditPanel.Host {
        @Override public UUID companion() { return scheduleOf; }

        @Override public ClientLibraries.Schedule schedule() { return scheduleEdited; }

        @Override public void onSave(String id, String text, long everyTicks) {
            ClientLibraries.saveSchedule(scheduleOf, id, text, everyTicks, reply -> {
                if (!reply.ok()) warn(reply.problem());
            });
            closeCard();
        }

        @Override public void onDelete(String id) {
            UUID her = scheduleOf;
            closeCard();
            dismissDialog.open(overlayUi, railX, top, panelW, panelH,
                    I18n.get(ModLanguageData.Keys.SCHEDULE_DELETE_TITLE),
                    I18n.get(ModLanguageData.Keys.SCHEDULE_DELETE_WARNING),
                    I18n.get(ModLanguageData.Keys.GUI_SETTINGS_CANCEL), I18n.get(ModLanguageData.Keys.SCHEDULE_DELETE),
                    () -> ClientLibraries.deleteSchedule(her, id, reply -> {
                        if (!reply.ok()) warn(reply.problem());
                    }));
            rebuild();
        }

        @Override public void onClose() {
            closeCard();
        }
    }

    /** 邀请卡的宿主面:请进来的人拉进会话,然后面板对着它。 */
    private final class InviteHost implements InvitePanel.Host {
        @Override public Conversation conversation() { return conv; }

        @Override public void onInvite(List<UUID> picked) {
            Conversation c = conv;
            for (UUID u : picked) c = Conversations.instance().pullIn(c, u);
            closeCard();
            switchTo(c);
        }

        @Override public void onClose() {
            closeCard();
        }
    }

    private void buildCard() {
        modalCard.build(modalCardX(), modalCardY(), modalCardW(), modalCardBottom() - modalCardY(),
                top + panelH - 2);
    }

    /** 会话编辑卡的宿主面:改名落库、关卡。 */
    private final class ConvEditHost implements ConversationEditPanel.Host {
        @Override public Conversation conversation() { return conv; }

        @Override public void onSave(String name) {
            conv = Conversations.instance().rename(conv, name);
        }

        @Override public void onClose() {
            closeCard();
        }
    }

    /** 编辑卡的宿主面:身份、网络动作(模式发包)与关卡留在屏幕这边。 */
    /** 编辑卡对着哪只:抬头菜单开的是就他俩那只,资料页开的是页上那只(群成员也一样)。 */
    private UUID editTarget;

    /** 选皮肤卡的宿主面:对着编辑卡正在改的那只,关卡。 */
    private final class SkinHost implements SkinPickerPanel.Host {
        @Override public UUID uuid() { return editTarget; }

        @Override public String name() {
            return editTarget == null ? "?" : nameFor(editTarget);
        }

        @Override public void onClose() {
            closeCard();
        }
    }

    private final class EditHost implements CompanionEditPanel.Host {
        @Override public UUID uuid() { return editTarget; }

        @Override public String name() {
            return editTarget == null ? "?" : nameFor(editTarget);
        }

        @Override public void onClose() {
            closeCard();
        }

        @Override public boolean canChooseMode() {
            return mayChooseMode();
        }

        @Override public void openSkins() {
            openCard(skinPanel());
        }

        @Override public boolean currentCreative() {
            for (NumenRoster.Entry e : NumenRoster.instance().entries()) {
                if (e.uuid().equals(editTarget)) return e.creative();
            }
            return false;
        }

        @Override public void setCreative(boolean creative) {
            NumenNetwork.sendToServer(
                    new com.dwinovo.numen.api.network.payload.SetGameModePayload(editTarget, creative));
        }
    }

    // ---- modal cards(召唤/编辑/改名/邀请/分组): 居中卡 + 暗幕,当前 tab 内容照常渲染作背景 ----
    private int modalCardH() { return modalCard.height(); }
    private int modalCardW() { return Math.min(modalCard.width(), panelW - 24); }
    private int modalCardX() { return left + (panelW - modalCardW()) / 2; }
    private int modalCardY() { return top + Math.max(10, (panelH - modalCardH()) / 2); }
    private int modalCardBottom() { return modalCardY() + Math.min(modalCardH(), panelH - 20); }

    /** 让她下线:服务端把她像真玩家那样登出,背包与位置随存档留着;名册与对话都不变,这一边没有什么要收拾的。 */
    private void sendOffline(UUID target) {
        NumenNetwork.sendToServer(new com.dwinovo.numen.api.network.payload.OfflineRequestPayload(target));
    }

    /** 让留在外面的她上线:就是按她的名字再召唤一次,服务端把她带回她下线时的位置。 */
    private void sendOnline(UUID target) {
        String name = NumenRoster.instance().name(target);
        if (name != null) {
            NumenNetwork.sendToServer(new com.dwinovo.numen.api.network.payload.SummonRequestPayload(name,
                    com.dwinovo.numen.api.entity.SummonSetup.NONE));
        }
    }

    /** 菜单里管她在不在线的那一项:在线的是"下线",留在外面的是"上线"。 */
    private PopupMenu.Item attendanceItem(UUID her) {
        return NumenRoster.instance().outside(her).isOutside()
                ? new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.USER_PLUS,
                        I18n.get(ModLanguageData.Keys.EDIT_ONLINE), false, () -> sendOnline(her))
                : new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.USER_X,
                        I18n.get(ModLanguageData.Keys.EDIT_OFFLINE), false, () -> sendOffline(her));
    }

    /** 删除确认:危险操作的最后一道闸——卡外点击吞掉、Esc 取消、删除钮红色。 */
    private void openDismissConfirm(UUID target) {
        dismissDialog.open(overlayUi, railX, top, panelW, panelH,
                I18n.get("numen.dismiss.title", nameFor(target)),
                I18n.get("numen.dismiss.warning"),
                I18n.get(ModLanguageData.Keys.GUI_SETTINGS_CANCEL), I18n.get("numen.dismiss.delete"),
                () -> {
                    NumenNetwork.sendToServer(
                            new com.dwinovo.numen.api.network.payload.DismissRequestPayload(target));
                    if (target.equals(solo())) {   // 走的是当前这只:跳到另一个会话/回空屏
                        leave(conv);
                        return;
                    }
                    rebuild();
                });
        rebuild();
    }

    /**
     * 清空她的记忆的确认:对话记录、札记、长期目标都会删掉(并告诉她),确认之后才发给服务端。她正在想事情、死着、外接大脑
     * 驾驶着的时候服务端不清,这里先把原因说出来,不让主人白点一遍确认。
     */
    private void openWipeConfirm(UUID target) {
        var her = ClientCompanions.getOrCreate(target);
        String problem = her.clearProblem() != null ? her.clearProblem()
                : her.status().phase() != null ? ModLanguageData.Keys.LOOP_WIPE_BUSY : null;
        if (problem != null) {
            com.dwinovo.numen.api.client.hud.NumenHudToasts.push(
                    com.dwinovo.numen.api.client.ui.NumenToasts.Severity.WARN, I18n.get(problem));
            return;
        }
        dismissDialog.open(overlayUi, railX, top, panelW, panelH,
                I18n.get(ModLanguageData.Keys.WIPE_TITLE, nameFor(target)),
                I18n.get(ModLanguageData.Keys.WIPE_WARNING),
                I18n.get(ModLanguageData.Keys.GUI_SETTINGS_CANCEL), I18n.get(ModLanguageData.Keys.WIPE_CONFIRM),
                () -> {
                    her.requestWipe();
                    rebuild();
                });
        rebuild();
    }

    /** 分享卡对着哪只。 */
    private UUID shareOf;
    private SharePanel sharePanel;

    /** 创建者把她分享给一位玩家:开分享卡(填名字,后果写在卡上)。 */
    private void openShare(UUID who) {
        shareOf = who;
        if (sharePanel == null) {
            sharePanel = new SharePanel(new ShareHost());
        }
        openCard(sharePanel);
    }

    /** 分享卡的宿主面:发给服务端(办不办得成由它判,结局回在聊天里,办成了名册推回来、主人表多一行),关卡。 */
    private final class ShareHost implements SharePanel.Host {
        @Override public UUID uuid() { return shareOf; }

        @Override public String name() { return nameFor(shareOf); }

        @Override public void onShare(String player) {
            ClientCompanions.getOrCreate(shareOf).share(player);
            closeCard();
        }

        @Override public void onClose() {
            closeCard();
        }
    }

    /** 创建者不再把她分享给这一位:过确认卡,写明他绑的那几项会退回未绑定。 */
    private void openUnshareConfirm(UUID target, Keeper keeper) {
        dismissDialog.open(overlayUi, railX, top, panelW, panelH,
                I18n.get(ModLanguageData.Keys.UNSHARE_TITLE, nameFor(target), keeper.shown()),
                I18n.get(ModLanguageData.Keys.UNSHARE_WARNING),
                I18n.get(ModLanguageData.Keys.GUI_SETTINGS_CANCEL), I18n.get(ModLanguageData.Keys.UNSHARE_CONFIRM),
                () -> {
                    ClientCompanions.getOrCreate(target).unshare(keeper.uuid());
                    rebuild();
                });
        rebuild();
    }

    /**
     * 被分享的人退出:过确认卡。确认之后只发给服务端;她从名册上没了,面板自己跟上({@link #followRoster})。
     */
    private void openLeaveConfirm(UUID target) {
        NumenRoster.Entry row = NumenRoster.instance().entry(target);
        dismissDialog.open(overlayUi, railX, top, panelW, panelH,
                I18n.get(ModLanguageData.Keys.LEAVE_TITLE, nameFor(target)),
                I18n.get(ModLanguageData.Keys.LEAVE_WARNING, row.creator().shown()),
                I18n.get(ModLanguageData.Keys.GUI_SETTINGS_CANCEL), I18n.get(ModLanguageData.Keys.SHARE_LEAVE),
                () -> {
                    ClientCompanions.getOrCreate(target).unshare(ClientCompanions.viewer());
                    rebuild();
                });
        rebuild();
    }

    /**
     * 面板对着的那只不在名册上了(创建者不再分享给我、我退出了、她在别处被删了):名册是服务端推来的,这里跟上——开着的卡收掉,
     * 换到另一个会话(没有就回空面板);资料页对着的那只没了,资料页退回去。
     */
    private void followRoster() {
        NumenRoster roster = NumenRoster.instance();
        UUID her = solo();
        if (her != null && roster.entry(her) == null) {
            if (cardLive()) closeCard();
            leave(conv);
        } else if (tab == Tab.ITEMS && profileOf != null && roster.entry(profileOf) == null) {
            if (cardLive()) closeCard();
            back();
        }
    }

    /** 解散确认:记录留在成员各自的日志里,所以副文本说的是"不会丢",不是"无法撤销"。 */
    private void openDissolveConfirm(Conversation target) {
        dismissDialog.open(overlayUi, railX, top, panelW, panelH,
                I18n.get(ModLanguageData.Keys.CONVO_DISSOLVE_TITLE,
                        target.displayName(NumenRoster.instance()::name)),
                I18n.get(ModLanguageData.Keys.CONVO_DISSOLVE_WARNING),
                I18n.get(ModLanguageData.Keys.GUI_SETTINGS_CANCEL), I18n.get(ModLanguageData.Keys.CONVO_DISSOLVE),
                () -> {
                    Conversations.instance().dissolve(target);
                    if (sameAs(target, conv)) {   // 解散的是当前这个:跳到另一个会话/回空屏
                        leave(target);
                        return;
                    }
                    rebuild();
                });
        rebuild();
    }

    /**
     * 抬头下面的正文:对话永远在底下;资料页从右、设置页从左滑进来盖住它(Telegram 在窄窗口下就是
     * 这样整页滑),滑的过程裁在正文区里。滑到位之前不接鼠标——mouseClickedInner 按 tab 路由,
     * 半路的点击落在还没到位的页上也只是这一帧的事。
     */
    private void renderOverlayPage(GuiGraphics g, int mouseX, int mouseY) {
        long now = System.currentTimeMillis();
        float dt = lastOverlayFrameMs == 0 ? 0.016f : Math.min(0.1f, (now - lastOverlayFrameMs) / 1000f);
        lastOverlayFrameMs = now;
        overlayT = com.dwinovo.numen.api.client.ui.Anim.approach(overlayT, tab == baseTab ? 0f : panelW, 16f, dt);
        if (tab == baseTab || overlayT < panelW - 0.5f) {
            if (baseTab == Tab.MEMBERS) renderMembers(g, mouseX, mouseY);
            else if (conv != null) renderChat(g, mouseX, mouseY); else emptyHint(g, mouseX, mouseY);
        }
        if (overlayT <= 0.5f) return;
        // 设置从左边滑进来(☰ 在左),资料页和群资料从右边(点的名字、脸在正文里)
        int dx = overlayKind == Tab.SETTINGS ? -Math.round(panelW - overlayT) : Math.round(panelW - overlayT);
        int bodyTop = top + HEADER_H, bodyBottom = top + panelH - 3;
        g.enableScissor(left + 3, bodyTop, left + panelW - 3, bodyBottom);
        g.pose().pushPose();
        g.pose().translate(dx, 0, Z_LAYER);   // 盖着的页在对话之上,见 Z_LAYER
        UiTheme t = UiTheme.current();
        g.fill(left + 3, bodyTop, left + panelW - 3, bodyBottom, palette().solid());   // 盖着的页是面板的不透明底色,盖住下面的对话
        if (overlayKind == Tab.SETTINGS) {
            settings.render(g, mouseX - dx, mouseY);   // global — works with no companion
        } else if (overlayKind == Tab.MEMBERS) {
            renderMembers(g, mouseX - dx, mouseY);
        } else if (profileOf != null) {
            renderProfile(g, mouseX - dx, mouseY);
        }
        g.pose().popPose();
        g.disableScissor();
        overlayDx = dx;
        if (overlayKind == Tab.SETTINGS) {
            // 设置里的表单卡盖住整个面板:在页的裁剪框与滑动之外画,且在页之上
            g.pose().pushPose();
            g.pose().translate(0, 0, Z_LAYER);
            settings.renderCard(g, mouseX, mouseY);
            g.pose().popPose();
        }
    }

    /** 盖着的那页这一帧偏了多少(滑动中);设置页的真控件跟着它画。 */
    private int overlayDx;

    /** 屏幕级浮层(确认卡)在场——屏幕据此屏蔽背景交互。 */
    private boolean overlayOpen() {
        return overlayUi.hasOverlay();
    }

    /** 模态卡在场(含淡出中)——背景(页签/聊天/设置)交互一律屏蔽,侧栏留作逃生口。 */
    private boolean modalOpen() {
        return modalCard != null;
    }

    /** First rail conversation that isn't {@code exclude}, or null if none. */
    private Conversation firstOther(Conversation exclude) {
        for (Conversation c : Conversations.instance().all()) {   // 不管搜索框筛成什么样
            if (!sameAs(c, exclude)) return c;
        }
        return null;
    }

    private String nameFor(UUID u) {
        for (NumenRoster.Entry e : NumenRoster.instance().entries()) {
            if (e.uuid().equals(u)) return e.name();
        }
        return "?";
    }

    /** Register a widget for EVENTS only; it's rendered manually (on top of the panel) in {@link
     *  #render}. */
    private <T extends AbstractWidget> T add(T w) {
        addWidget(w);
        overlay.add(w);
        return w;
    }

    // Shadowless text — BlockFrame is flat, and a drop shadow on DARK text over a LIGHT ground makes
    // the glyph merge with its own shadow ("smudged"). This build's shadowless path ignores the colour
    // PARAM, so we bake the colour into the text's Style instead.
    private void txt(GuiGraphics g, Component c, int x, int y, int color) {
        Nb.text(g, font, c, x, y, color);
    }

    /** The FormattedCharSequence must already carry its colour in its Style. */
    private void txt(GuiGraphics g, FormattedCharSequence c, int x, int y, int color) {
        Nb.text(g, font, c, x, y);
    }


    private void buildChatWidgets() {
        inputBar = new com.dwinovo.numen.api.client.screen.chat.ChatInputBar(new ChatBarHost(),
                java.util.EnumSet.allOf(com.dwinovo.numen.api.client.screen.chat.ChatInputBar.Key.class));
        inputBar.build(page.mainX() + COMPOSER_PAD_X, top + panelH - COMPOSER_PAD_BOTTOM - COMPOSER_H,
                page.mainW() - COMPOSER_PAD_X * 2, COMPOSER_H, 0);
        if (!savedInput.isEmpty()) {
            inputBar.setText(savedInput);
            savedInput = "";
        }
        inputBar.restoreQuote(savedQuote);
        savedQuote = null;
    }

    /** 输入行的宿主回调面:发言闸门与可按性判据都在屏幕这边。 */
    private final class ChatBarHost implements com.dwinovo.numen.api.client.screen.chat.ChatInputBar.Host {
        @Override public void onSend(String text) { submitChat(text); }

        @Override public String lastSent() { return chatView.lastOwnText(); }

        @Override public void onMicToggle() { NumenScreen.this.onMicToggle(); }

        @Override public void onAbort() {
            if (conv != null) Conversations.instance().abort(conv);   // 停止停全体
        }

        @Override public boolean canAbort() {
            return conv != null && Conversations.instance().canAbort(conv);
        }

        @Override public String hint() {
            if (micNotice != null && micNoticeUntil > System.currentTimeMillis()) return micNotice;
            String n = NumenScreen.this.name();
            return I18n.get("numen.chat.hint", n == null ? "" : n);
        }

        @Override public CompanionView loop() {
            return NumenScreen.this.loop();
        }

        @Override public com.dwinovo.numen.api.agent.tool.Asking asking() {
            return conv == null ? null : Conversations.asking(conv);
        }

        @Override public Conversation conversation() {
            return conv;
        }

        /** 只注册事件,不进 renderables——画面归 NumenUI。见 {@code McTextInput}。 */


        @Override public void onCommandReply(String reply) {
            showCommandReply(reply);
            chatView.pinToBottom();
        }

        /** /memory:翻到她的资料页,滚到记忆那一节。群里没有"她",给不了。 */
        @Override public boolean openPage(com.dwinovo.numen.api.client.command.PageCommand.Page page) {
            UUID her = solo();
            if (her == null) return false;
            if (!(tab == Tab.ITEMS && her.equals(profileOf))) toggleInfo(her);
            if (profilePage == null) profilePage = new ProfilePage(font);
            profilePage.showMemory();
            return true;
        }
    }

    /** 斜杠命令回给主人的话,画在输入框上方,几秒后自己消失。 */
    private java.util.List<String> cmdReply = java.util.List.of();
    private long cmdReplyUntil;

    private void showCommandReply(String reply) {
        if (reply == null || reply.isBlank()) {
            cmdReply = java.util.List.of();
            cmdReplyUntil = 0;
            return;
        }
        cmdReply = java.util.List.of(reply.split("\n"));
        // 行数越多给的时间越长——一屏技能清单三秒看不完。
        cmdReplyUntil = System.currentTimeMillis() + 4000L + cmdReply.size() * 600L;
    }

    /** 正常的输入框占位文案("说点什么…, {name}");麦克风状态提示消失后用它复位。 */
    /** 麦克风按钮:点击开录/再点停;转写文本(批量结尾一次、流式边说边刷)落进输入框。 */
    private void onMicToggle() {
        com.dwinovo.numen.api.client.stt.VoiceInputController.toggle(
                com.dwinovo.numen.api.client.platform.ClientServices.STT,
                text -> { if (inputBar != null) inputBar.setText(text); },
                // 状态提示(未配置/无麦克风/失败)落在输入框的占位文案上——眼睛正看的
                // 地方,醒目却不写进真实输入(输入行每帧现取 hint());框里已有文字时
                // 占位不显示,由渲染里的底部一行兜底。
                status -> {
                    micNotice = status;
                    micNoticeUntil = System.currentTimeMillis() + 4000;
                });
        // 录音中图标换成停止方块——同一颗键,两种含义都一眼可读。
        if (inputBar != null) {
            inputBar.setRecording(com.dwinovo.numen.api.client.stt.VoiceInputController.isActive());
        }
    }

    private void selectTab(Tab t) {
        if (t == tab) return;
        tab = t;
        baseTab = Tab.CHAT;   // 直接开关的页都垫在对话上;一层层推进去的见 pushProfile
        if (t != Tab.CHAT) overlayKind = t;   // 收回去时 tab 已是 CHAT,靠它记住往哪边收
        if (t == Tab.SETTINGS) settings.showList();   // 设置页每次从首页开始
        chatView.reset();
        if (t == Tab.ITEMS) requestInventory();
        rebuild();
    }

    /** 资料页对着哪只:点抬头名字是就他俩那只,点对话里的脸是那张脸的主人(群里点谁看谁)。 */
    private UUID profileOf;

    /** 资料页开/收:同一只再点是收,换一只是直接换页里的人;在群资料页里点是推进去一层。 */
    private void toggleInfo(UUID who) {
        if (who == null) return;
        if (tab == Tab.MEMBERS) {
            pushProfile(who);
            return;
        }
        if (tab == Tab.ITEMS && who.equals(profileOf)) {
            selectTab(Tab.CHAT);
            return;
        }
        profileOf = who;
        if (profilePage != null) profilePage.reset();
        if (tab == Tab.ITEMS) {
            requestInventory();
        } else {
            selectTab(Tab.ITEMS);
        }
    }

    /** 群资料页里点了一个人:她的资料页从右边推进来,盖在群资料页上;← 退回群资料页。 */
    private void pushProfile(UUID who) {
        profileOf = who;
        if (profilePage != null) profilePage.reset();
        baseTab = Tab.MEMBERS;
        overlayKind = Tab.ITEMS;
        tab = Tab.ITEMS;
        overlayT = 0f;
        requestInventory();
    }

    /** ← 与 Esc:退一层。设置的分区退回设置首页;资料页底下垫着群资料页就退回群资料页;否则回对话。 */
    private void back() {
        if (tab == Tab.SETTINGS && settings.inSection()) {
            settings.leaveSection();
            return;
        }
        if (tab == Tab.ITEMS && baseTab == Tab.MEMBERS) {
            tab = Tab.MEMBERS;   // 资料页滑出去,露出底下的群资料页
            return;
        }
        if (tab == Tab.MEMBERS && baseTab == Tab.MEMBERS) {
            // 群资料页这时垫在底下:换成滑着的那页,再往外收
            overlayKind = Tab.MEMBERS;
            baseTab = Tab.CHAT;
            overlayT = panelW;
        }
        selectTab(Tab.CHAT);
    }

    /**
     * 抬头 ⋮ 的菜单,作用在左栏选中的那一格:就他俩时是查看她的资料、编辑她、邀请、下线;
     * 群是查看群资料、改名、邀请、解散。邀请有人可请才有;下线点了就生效(东西随她留着,召唤她就回来),
     * 解散在最下面标红,点了还要过确认卡;删除她放在资料页页底,也要过确认卡。
     */
    private void openHeaderMenu(int x, int y) {
        if (headerMenu == null) headerMenu = new PopupMenu(font);
        UUID her = solo();
        java.util.List<PopupMenu.Item> items = new java.util.ArrayList<>();
        items.add(new PopupMenu.Item(her != null ? com.dwinovo.numen.api.client.ui.mc.Sprites.USER
                : com.dwinovo.numen.api.client.ui.mc.Sprites.USERS,
                I18n.get(her != null ? ModLanguageData.Keys.MENU_PROFILE : ModLanguageData.Keys.MENU_GROUP_INFO),
                false, this::openInfo));
        items.add(new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.EDIT,
                I18n.get(her != null ? ModLanguageData.Keys.EDIT_TITLE : ModLanguageData.Keys.CONVO_RENAME),
                false, this::openEditCard));
        if (!Conversations.instance().pullable(conv).isEmpty()) {
            items.add(new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.USER_PLUS,
                    I18n.get(ModLanguageData.Keys.CONVO_INVITE), false, this::openInvite));
        }
        items.add(PopupMenu.SEPARATOR);
        Conversation c = conv;
        items.add(her != null
                ? attendanceItem(her)
                : new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.DELETE,
                        I18n.get(ModLanguageData.Keys.CONVO_DISSOLVE), true, () -> openDissolveConfirm(c)));
        headerMenu.open(overlayUi, items, x, y, x + 120 < this.width);
    }

    /** 抬头名字:就他俩开她的资料页,群开群资料页。 */
    private void openInfo() {
        if (solo() != null) toggleInfo(solo()); else selectTab(Tab.MEMBERS);
    }

    /** 资料页(Telegram 资料页那样一整页可滚)。 */
    private ProfilePage profilePage;

    private void renderProfile(GuiGraphics g, int mouseX, int mouseY) {
        if (profilePage == null) profilePage = new ProfilePage(font);
        boolean live = tab == Tab.ITEMS && !modalOpen() && !overlayOpen() && Math.abs(overlayT - panelW) < 1f;
        long now = System.currentTimeMillis();
        profilePage.render(g, profileOf, left + 3, top + HEADER_H, panelW - 6, panelH - HEADER_H - 3,
                mouseX, mouseY, live, m -> {
                    HeaderStatus s = headerStatus(m, now);
                    return s == null ? "" : s.text();
                });
    }

    /** 资料页上的点击:发消息回到和她的对话,编辑开她的编辑卡,点群进那个群,加人开分享卡,删除、移人、退出先过确认卡;背包开合页内自己管。 */
    private boolean profileClicked(double mx, double my) {
        if (tab != Tab.ITEMS || profilePage == null || profileOf == null) return false;
        boolean eaten = profilePage.consumes(mx, my);
        ProfilePage.Hit hit = profilePage.click(mx, my);
        if (hit == null) return eaten;
        UUID who = profileOf;
        switch (hit) {
            case ProfilePage.Hit.Message ignored -> openConversation(Conversations.instance().of(who));
            case ProfilePage.Hit.Edit ignored -> editCompanion(who);
            case ProfilePage.Hit.Dismiss ignored -> openDismissConfirm(who);
            case ProfilePage.Hit.Export ignored -> com.dwinovo.numen.api.client.agent.MemoryFiles.ask(who, nameFor(who));
            case ProfilePage.Hit.Wipe ignored -> openWipeConfirm(who);
            case ProfilePage.Hit.Share ignored -> openShare(who);
            case ProfilePage.Hit.Unshare unshare -> openUnshareConfirm(who, unshare.keeper());
            case ProfilePage.Hit.Leave ignored -> openLeaveConfirm(who);
            case ProfilePage.Hit.Note note -> openNote(who, note.name());
            case ProfilePage.Hit.NewNote ignored -> openNote(who, null);
            case ProfilePage.Hit.Schedule schedule -> openSchedule(who, schedule.id());
            case ProfilePage.Hit.NewSchedule ignored -> openSchedule(who, null);
            case ProfilePage.Hit.Open open -> openConversation(open.conversation());
        }
        return true;
    }

    /** 从资料页进一个会话:切过去并收起资料页(本来就在那个会话里时 switchTo 什么都不做,收页得自己来)。 */
    private void openConversation(Conversation c) {
        switchTo(c);
        selectTab(Tab.CHAT);
    }

    /** 群资料页:成员一行一个。垫在底下时也画,只是不亮悬停、不接点击。 */
    private void renderMembers(GuiGraphics g, int mouseX, int mouseY) {
        if (conv == null) return;
        if (membersPage == null) membersPage = new MembersPage(font);
        int bodyTop = top + HEADER_H;
        g.fill(left + 3, bodyTop, left + panelW - 3, top + panelH - 3, palette().solid());
        boolean live = tab == Tab.MEMBERS && !modalOpen() && !overlayOpen()
                && Math.abs(overlayT - (tab == baseTab ? 0f : panelW)) < 1f;
        long now = System.currentTimeMillis();
        membersPage.render(g, conv, left + PAD, bodyTop + 4, panelW - PAD * 2, mouseX, mouseY, live, m -> {
            HeaderStatus s = headerStatus(m, now);
            return s == null ? "" : s.text();
        });
        String t = live ? membersPage.tipAt(mouseX, mouseY) : null;
        if (t != null) tip(java.util.List.of(Component.literal(t)), mouseX, mouseY);
    }

    /** 群资料页上的点击:点人推她的资料页,＋ 邀请。 */
    private boolean membersClicked(double mx, double my) {
        if (tab != Tab.MEMBERS || conv == null || membersPage == null) return false;
        switch (membersPage.click(mx, my)) {
            case MembersPage.Hit.Open o -> pushProfile(o.who());
            case MembersPage.Hit.Invite ignored -> openInvite();
            case null -> { return false; }
        }
        return true;
    }


    /** 右键菜单(消息、左栏的行、群成员共用一个):挂在指针处,右边放不下就往左长。 */
    private PopupMenu contextMenu;

    private void openContextMenu(java.util.List<PopupMenu.Item> items, double mx, double my) {
        if (contextMenu == null) contextMenu = new PopupMenu(font);
        contextMenu.open(overlayUi, items, (int) mx, (int) my, mx + 120 < this.width);
    }

    private void openMemberMenu(UUID who, double mx, double my) {
        java.util.List<PopupMenu.Item> items = new java.util.ArrayList<>();
        items.add(new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.USER,
                I18n.get(ModLanguageData.Keys.MENU_PROFILE), false, () -> pushProfile(who)));
        if (membersPage.droppable()) {
            Conversation c = conv;
            items.add(PopupMenu.SEPARATOR);
            items.add(new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.USER_X,
                    I18n.get(ModLanguageData.Keys.CONVO_DROP, nameFor(who)), true,
                    () -> conv = Conversations.instance().drop(c, who)));
        }
        openContextMenu(items, mx, my);
    }

    private void openRailMenu(Conversation c, double mx, double my) {
        Conversations convos = Conversations.instance();
        UUID her = convos.soloOf(c);
        java.util.List<PopupMenu.Item> items = new java.util.ArrayList<>();
        items.add(new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.PIN,
                I18n.get(convos.pinned(c) ? "numen.menu.unpin" : "numen.menu.pin"), false, () -> convos.togglePin(c)));
        var last = com.dwinovo.numen.api.client.screen.chat.ConversationPreview.last(c);
        if (last != null && com.dwinovo.numen.api.client.screen.chat.ConversationPreview.unseen(c, convos.lastSeen(c))) {
            items.add(new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.READ, I18n.get("numen.menu.read"),
                    false, () -> convos.markSeen(c, last.ts())));
        }
        items.add(PopupMenu.SEPARATOR);
        items.add(her != null
                ? attendanceItem(her)
                : new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.DELETE,
                        I18n.get(ModLanguageData.Keys.CONVO_DISSOLVE), true, () -> openDissolveConfirm(c)));
        openContextMenu(items, mx, my);
    }

    private void openMessageMenu(com.dwinovo.numen.api.client.screen.chat.ChatView.Picked p, double mx, double my) {
        String who = p.name();
        java.util.List<PopupMenu.Item> items = new java.util.ArrayList<>();
        items.add(new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.COPY, I18n.get("numen.menu.copy"), false,
                () -> Minecraft.getInstance().keyboardHandler.setClipboard(p.text())));
        if (inputBar != null) {
            items.add(new PopupMenu.Item(com.dwinovo.numen.api.client.ui.mc.Sprites.REPLY, I18n.get("numen.menu.reply"),
                    false, () -> replyTo(p, who)));
        }
        openContextMenu(items, mx, my);
    }

    /**
     * 引用回复:输入行上面出引用栏。群里回的是她的话,就在开头替你写上 @ 她——看得见、删得掉,
     * 谁回照旧只看 @,引用本身不叫醒谁。
     */
    private void replyTo(com.dwinovo.numen.api.client.screen.chat.ChatView.Picked p, String who) {
        if (inputBar == null) return;
        if (p.who() != null && solo() == null) {
            String at = "@" + who;
            if (!inputBar.text().contains(at)) inputBar.setText(at + " " + inputBar.text());
        }
        inputBar.quote(who, p.text());
    }

    /** 按左栏的顺序切到上一个或下一个会话,到头绕回去。 */
    private void stepConversation(int dir) {
        List<Conversation> items = rail();
        if (items.isEmpty()) return;
        int at = -1;
        for (int i = 0; i < items.size(); i++) if (sameAs(items.get(i), conv)) { at = i; break; }
        switchTo(items.get(Math.floorMod(at + dir, items.size())));
    }

    /** 召唤卡:每次开都是新的一张(名字空着,配置都是默认,"更多选项"收着)。 */
    private void openSummon() {
        openCard(summonPanel());
    }

    /** 设置页抬头右端的图标钮(当前库页要有),与 ⋮ 同一条右缘。 */
    private int headerActionX() {
        return left + panelW - PAD - ICON_N;
    }

    private boolean overHeaderAction(double mx, double my) {
        return tab == Tab.SETTINGS && settings.headerAction() != null
                && mx >= headerActionX() - 3 && mx < headerActionX() + ICON_N + 3
                && my >= top + 3 && my < top + HEADER_H;
    }

    /** 设置页抬头的 ←。 */
    private boolean backAt(double mx, double my) {
        return tab != Tab.CHAT && mx >= left + PAD - 3 && mx < left + PAD + ICON_N + 3
                && my >= top + 3 && my < top + HEADER_H;
    }


    @Override
    public void tick() {
        if (tab == Tab.ITEMS && ++tickCounter % INV_REFRESH_TICKS == 0) {
            requestInventory();
        }
        if (inputBar != null) {
            inputBar.tick();
        }
    }

    private void requestInventory() {
        // No companion selected (empty roster / hotkey-opened blank panel) → nothing to fetch.
        // The payload's UUID stream-codec can't encode null, so this guard also prevents a crash.
        UUID her = tab == Tab.ITEMS ? profileOf : solo();
        if (her == null) return;
        if (Minecraft.getInstance().getConnection() != null) {
            NumenNetwork.sendToServer(new RequestStatePayload(her));
        }
    }

    /**
     * 说出去——和快捷对话、桥接同一个入口({@link com.dwinovo.numen.api.NumenGateway#emit})。
     * 这里不查端点:话一律进收件箱,内核要开 run 时发现没绑模型就停在 BLOCKED,原因画在输入行上面,
     * 绑好了排着的话自己接着走。外脑驱动时话由外脑经 get_events 取走。斜杠命令到不了这儿——输入行在本地跑完了。
     */
    private void submitChat(String text) {
        if (text == null || text.isBlank()) return;
        conv = Conversations.instance().say(conv, text).conversation();
        if (inputBar != null) inputBar.setText("");
        chatView.pinToBottom();
    }

    // ---- input ----

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        keyCode = com.dwinovo.numen.api.client.ui.KeyCodes.canonical(keyCode);   // 小键盘回车并成回车
        int k = keyCode;
        if (overlayOpen()) {   // 确认卡在场:Esc = 取消(UiRoot 浮层通道保证),其余键不下传
            if (overlayUi.keyPressed(keyCode, modifiers)) { rebuild(); return true; }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (searchActive && searchField != null && !modalOpen()) {
            if (k == 256) {   // Esc:清空、交回输入框
                clearSearch();
                return true;
            }
            if (k == com.dwinovo.numen.api.client.ui.KeyCodes.ENTER) {   // 回车:开第一个对得上的
                List<Conversation> hits = rail();
                if (!hits.isEmpty()) switchTo(hits.get(0));
                clearSearch();
                return true;
            }
            // 编辑键:这里不接的,落到屏幕上的真输入框
            return searchUi.keyPressed(keyCode, modifiers) || super.keyPressed(keyCode, scanCode, modifiers);
        }
        // 设置页的模态(删除确认卡 / 新建编辑表单卡):Esc 收起卡片而不是关掉整个面板。
        if (k == 256 && tab == Tab.SETTINGS && !modalOpen()
                && settings.cancelForm()) {
            return true;
        }
        // "连接"分区的内嵌 NumenUI 面板(输入框光标键/粘贴、下拉 Esc 收浮层)。
        if (tab == Tab.SETTINGS && !modalOpen() && settings.keyPressed(keyCode, modifiers)) {
            return true;
        }
        if (modalOpen()) {
            if (!cardLive()) return true;   // 淡出那几帧:键一概不接,免得 Esc 落到面板上把它整个关了
            if (modalCard.keyPressed(keyCode, modifiers)) return true;   // Tab/回车/Esc 归卡(Esc 收卡,不关面板)
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        // Alt+↑/↓、Ctrl+Tab / Ctrl+Shift+Tab:切到上一个、下一个会话(Telegram 桌面版的键)
        boolean altArrow = com.dwinovo.numen.api.client.ui.KeyCodes.alt(modifiers)
                && (k == com.dwinovo.numen.api.client.ui.KeyCodes.UP || k == com.dwinovo.numen.api.client.ui.KeyCodes.DOWN);
        boolean ctrlTab = com.dwinovo.numen.api.client.ui.KeyCodes.ctrl(modifiers) && k == com.dwinovo.numen.api.client.ui.KeyCodes.TAB;
        if ((altArrow || ctrlTab) && conv != null) {
            boolean back = k == com.dwinovo.numen.api.client.ui.KeyCodes.UP
                    || (ctrlTab && com.dwinovo.numen.api.client.ui.KeyCodes.shift(modifiers));
            stepConversation(back ? -1 : 1);
            return true;
        }
        if (tab == Tab.CHAT && inputBar != null && inputBar.keyPressed(keyCode, modifiers)) {
            return true;
        }
        if (k == 256 && tab != Tab.CHAT) {   // Esc 先退盖着的那页(资料/群资料/设置),退到对话再一次才关面板
            back();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char ch, int modifiers) {
        if (searchActive && searchField != null && !modalOpen()) {
            return searchUi.charTyped(ch) || super.charTyped(ch, modifiers);
        }
        if (tab == Tab.SETTINGS && !modalOpen() && settings.charTyped(ch)) {
            return true;
        }
        if (tab == Tab.CHAT && !modalOpen() && inputBar != null && inputBar.charTyped(ch)) {
            return true;
        }
        if (cardLive() && modalCard.charTyped(ch)) {
            return true;
        }
        return super.charTyped(ch, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // 崩溃护栏:点击处理出错按"未消费"降级,面板还能继续用
        double vx = virtual(mouseX), vy = virtual(mouseY);
        return com.dwinovo.numen.api.client.ui.SafeUi.click("panel-click",
                () -> mouseClickedInner(vx, vy, button));
    }

    private boolean mouseClickedInner(double mouseX, double mouseY, int button) {
        if (overlayOpen()) {   // 确认卡:卡上按钮生效,卡外点击一律吞掉(危险操作不给误触留门)
            boolean handled = overlayUi.mouseClicked(mouseX, mouseY, button);
            if (!overlayOpen()) rebuild();   // 卡关了(取消/确认):背景 widget 复位
            return handled;
        }
        if (!modalOpen() && tab == Tab.SETTINGS && settings.formActive()) {
            // 设置页的表单模态:先给表单自己的下拉路由,其余只放行 widget 通道
            // (卡上字段/按钮),侧栏/页签/背景列表全部屏蔽。
            if (button == 0 && settings.mouseClicked(mouseX, mouseY, button)) return true;
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (button == 1 && !modalOpen() && tab == Tab.MEMBERS && membersPage != null && conv != null) {
            UUID who = membersPage.rowAt(mouseX, mouseY);   // 右键群成员:查看资料、移出
            if (who != null) {
                openMemberMenu(who, mouseX, mouseY);
                return true;
            }
        }
        if (button == 1 && !modalOpen() && !overlayOpen() && pageLive() && page.mouseClicked(mouseX, mouseY, button)) {
            return true;   // 右键左栏一行、名字胶囊:弹对应的菜单
        }
        if (button == 1 && !modalOpen() && tab == Tab.SETTINGS && settings.mouseClicked(mouseX, mouseY, button)) {
            return true;   // 右键设置里条目库的一行:编辑、删除
        }
        if (button == 1 && !modalOpen() && tab == Tab.CHAT && conv != null) {   // 右键一条话:复制、引用回复
            var picked = chatView.bubbleAt(mouseX, mouseY);
            if (picked != null) {
                openMessageMenu(picked, mouseX, mouseY);
                return true;
            }
        }
        if (button == 0) {
            // Summon dropdowns get first pick (their open lists overlay the panel).
            // 遮挡关系:先路由"正展开"的那一个——下排下拉向上翻时,展开列表盖住
            // 上排的折叠框,固定顺序会让上排先吞掉点击。
            if (cardLive() && modalCard.mouseClicked(mouseX, mouseY, button)) {
                return true;
            }
            if (!modalOpen() && overSearch(mouseX, mouseY)) {   // 搜索框:接字,输入框交出焦点
                searchActive = true;
                searchUi.mouseClicked(mouseX, mouseY, button);
                if (inputBar != null) inputBar.setFocused(false);
                return true;
            }
            if (searchActive) blurSearch();   // 点在别处:搜索框交回焦点,这一下照常往下走
            if (!modalOpen() && overEmptyButton(mouseX, mouseY)) {   // 空面板的召唤钮
                openSummon();
                return true;
            }
            if (!modalOpen() && !overlayOpen() && pageLive() && page.mouseClicked(mouseX, mouseY, button)) {
                return true;   // 会话列、名字胶囊、资料面板
            }
            if (modalOpen()) {
                // 召唤模态:页签/聊天/设置全在暗幕之下,只放行 widget 通道(卡上控件);
                // 侧栏的 +/头像在上面已处理(保留为模态的逃生口)。
                return super.mouseClicked(mouseX, mouseY, button);
            }
            if (tab == Tab.SETTINGS && settings.mouseClicked(mouseX, mouseY, button)) return true;
            if (button == 0 && !overlayOpen() && overHeaderAction(mouseX, mouseY)) {
                settings.headerAction().run().run();
                return true;
            }
            if (backAt(mouseX, mouseY)) {   // 盖着的页的 ← 退一层
                back();
                return true;
            }
            if (!overlayOpen() && membersClicked(mouseX, mouseY)) return true;
            if (!overlayOpen() && profileClicked(mouseX, mouseY)) return true;
            if (tab == Tab.CHAT && inputBar != null
                    && inputBar.mouseClicked(mouseX, mouseY, button)) {
                return true;
            }
            if (tab == Tab.CHAT) {
                UUID who = chatView.faceAt(mouseX, mouseY);   // 消息旁的脸 → 她的资料页
                if (who != null) {
                    toggleInfo(who);
                    return true;
                }
            }
            if (tab == Tab.CHAT && chatView.mouseClicked(mouseX, mouseY)) return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double screenX, double screenY, int button, double screenDx, double screenDy) {
        double mx = virtual(screenX), my = virtual(screenY), dx = virtual(screenDx), dy = virtual(screenDy);
        // 声线表单的音量滑条拖动(NumenUI 面板)。
        if (tab == Tab.CHAT && !modalOpen() && !overlayOpen() && chatView.mouseDragged(mx, my)) {
            return true;   // 拖对话流的滑块
        }
        if (tab == Tab.SETTINGS && !modalOpen() && settings.mouseDragged(mx, my, dx, dy)) {
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double screenX, double screenY, int button) {
        double mx = virtual(screenX), my = virtual(screenY);
        if (tab == Tab.CHAT && chatView.mouseReleased()) {
            return true;
        }
        if (tab == Tab.SETTINGS && !modalOpen() && settings.mouseReleased(mx, my, button)) {
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double screenX, double screenY, double sx, double sy) {
        double mx = virtual(screenX), my = virtual(screenY);
        // 浮层在场:滚轮归它(多选卡翻行),背景(侧栏名册/设置列表)不响应。
        if (overlayOpen()) {
            return overlayUi.mouseScrolled(mx, my, sy);
        }
        // 打开着的下拉列表优先吃滚轮(列表被面板截断时滚动余下的行)。
        if (sy != 0) {
            if (cardLive() && modalCard.mouseScrolled(mx, my, sy)) return true;
        }
        if (modalOpen()) return false;   // 召唤/编辑模态:背景(侧栏/聊天/设置)不响应滚轮
        if (tab == Tab.SETTINGS && settings.formActive()) {
            // 表单模态:只放行表单自己的滚动(下拉列表 + 声线表单视口),背景列表/侧栏屏蔽。
            return sy != 0 && settings.mouseScrolledEarly(mx, my, sy);
        }
        // 设置页第一段:表单下拉 + 声线表单整体滚动(顺位与拆分前一致)。
        if (sy != 0 && tab == Tab.SETTINGS && settings.mouseScrolledEarly(mx, my, sy)) return true;
        if (sy != 0 && !modalOpen() && pageLive() && page.mouseScrolled(mx, my, sy)) return true;
        if (tab == Tab.CHAT && sy != 0) {
            return chatView.mouseScrolled(sy);
        }
        if (tab == Tab.ITEMS && sy != 0 && profilePage != null) {
            return profilePage.scroll(sy);
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    // ---- render ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        // 崩溃护栏:面板渲染的任何异常都不许带走游戏——降级成一行红字
        int vx = (int) Math.floor(virtual(mouseX)), vy = (int) Math.floor(virtual(mouseY));
        g.pose().pushPose();   // renderInner 为分层把深度一路往前推,画完把干净的位姿还给后画的(通知卡、别的模组)
        g.pose().scale(uiK, uiK, 1f);   // 面板自己的缩放:之后画的一切都是虚拟单位
        com.dwinovo.numen.api.client.ui.mc.VectorTextures.scope(frame.scale());
        boolean drawn;
        try {
            drawn = com.dwinovo.numen.api.client.ui.SafeUi.run("panel-render",
                    () -> renderInner(g, vx, vy, partial));
        } finally {
            com.dwinovo.numen.api.client.ui.mc.VectorTextures.unscope();
            g.pose().popPose();
        }
        if (!drawn) {
            g.drawString(font, I18n.get(ModLanguageData.Keys.SCREEN_RENDER_FAILED),
                    10, 10, 0xFFFF6B6B, true);
            return;
        }
        drawTip(g);
    }

    /** 悬停提示按原版的样子画在缩放之外(位置换回游戏的界面像素):停了一会儿才出,扫过去不闪。 */
    private void drawTip(GuiGraphics g) {
        if (pendingTip != null && !overlayOpen()) {
            String key = pendingTip.toString();
            long now = System.currentTimeMillis();
            if (!key.equals(tipKey)) {
                tipKey = key;
                // 上一条提示刚消失不久 = 指针是从它挪过来的:不再等
                tipSince = now - tipLastShownMs <= TIP_SKIP_MS ? now - TIP_DELAY_MS : now;
            }
            if (now - tipSince >= TIP_DELAY_MS) {
                g.renderComponentTooltip(font, pendingTip, Math.round(pendingTipX * uiK), Math.round(pendingTipY * uiK));
                tipLastShownMs = now;
            }
        } else {
            tipKey = null;
        }
    }

    private void renderInner(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        pendingTip = null;   // recollected each frame by the section renderers
        followRoster();      // 这一帧画的得是名册上还有的

        long frameNow = System.currentTimeMillis();
        // 面板底、会话列、资料面板:聊天页的外壳(对话与输入行随后画在它留出来的那一块里)
        page.renderBase(g, railX, top, panelW, panelH, mouseX, mouseY, frameNow);

        UUID her = solo();
        int headerLimit = left + panelW - PAD;
        if (tab == Tab.CHAT && searchVisible && searchField != null) {
            searchUi.render(new com.dwinovo.numen.api.client.ui.mc.McDrawSurface(g, font),
                    com.dwinovo.numen.api.client.screen.settings.HostThemeColors.current(),
                    mouseX, mouseY, net.minecraft.Util.getMillis());
        }
        if (tab != Tab.CHAT) {
            // 盖着的页(设置/资料/群资料)是整块面板的一页:抬头铺窗口底色、盖住聊天页的外壳
            var band = new com.dwinovo.numen.api.client.ui.mc.McDrawSurface(g, font);
            band.pushScissor(left, top, panelW, HEADER_H);
            band.roundRect(left, top, panelW, panelH, PANEL_RADIUS, palette().solid(), 0, 0f);
            band.popScissor();
            // 盖着的页的抬头(Telegram 设置页/资料页那一条):← 回到对话,后面是这页的标题——
            // 设置页是"设置",群资料页是群名 + 成员数,资料页是"资料"(她的名字和状态在页顶上)
            boolean hotBack = backAt(mouseX, mouseY) && !modalOpen() && !overlayOpen();
            com.dwinovo.numen.api.client.ui.mc.Sprites.draw(g, com.dwinovo.numen.api.client.ui.mc.Sprites.BACK,
                    left + PAD, top + (HEADER_H - ICON_N) / 2, ICON_N, hotBack ? CTA : ON_BAND);
            int tx = left + PAD + ICON_N + 6;
            if (tab == Tab.SETTINGS) {
                txt(g, Component.literal(settings.title()), tx,
                        top + (HEADER_H - font.lineHeight) / 2 + 1, ON_BAND);
                var action = settings.headerAction();
                if (action != null) {
                    // 库页的图标钮在抬头右端(Telegram 子页抬头右端的图标),悬停亮一档、停一会儿出提示
                    boolean hot = overHeaderAction(mouseX, mouseY) && !modalOpen() && !overlayOpen();
                    com.dwinovo.numen.api.client.ui.mc.Sprites.draw(g, action.icon(), headerActionX(),
                            top + (HEADER_H - ICON_N) / 2, ICON_N, hot ? CTA : ON_BAND);
                    if (hot) tip(java.util.List.of(Component.literal(action.tooltip())), mouseX, mouseY);
                }
            } else if (tab == Tab.MEMBERS) {
                String title = name();
                txt(g, Component.literal(Nb.clip(font, title == null ? "?" : title, headerLimit - tx)), tx, top + NAME_Y, ON_BAND);
                renderStatusText(g, null, tx, headerLimit);
            } else {
                // 资料页的名字和状态在页顶上(Telegram 资料页),抬头只说这是资料
                txt(g, Component.translatable(ModLanguageData.Keys.HEADER_PROFILE), tx,
                        top + (HEADER_H - font.lineHeight) / 2 + 1, ON_BAND);
            }
        }
        // 抬头以下所有页共用一段:页面本身,再往上是模态卡、浮层、提示——盖着的页上开的卡也得画得出来
        renderOverlayPage(g, mouseX, mouseY);
        g.pose().translate(0, 0, Z_LAYER);   // 之后画的一切(模态卡、菜单、确认卡)都在盖着的页之上
        // 对话里悬停的那张脸:提示能点开资料
        if (tab == Tab.CHAT && !modalOpen() && !overlayOpen() && chatView.faceAt(mouseX, mouseY) != null) {
            tip(java.util.List.of(Component.translatable(ModLanguageData.Keys.HEADER_PROFILE)), mouseX, mouseY);
        }
        if (modalCard != null) {
            // 模态卡:暗幕 + 居中卡(与确认卡同一个 DialogBox),卡里的东西(含脸)由卡自己画,
            // 跟着卡的不透明度一起淡。
            long now = net.minecraft.Util.getMillis();
            if (!cardBox.advance(now)) {   // 淡没了:这才拆,背景的控件接着建回来
                modalCard = null;
                rebuild();
            } else {
                var s = new com.dwinovo.numen.api.client.ui.mc.McDrawSurface(g, font);
                var c = com.dwinovo.numen.api.client.screen.settings.HostThemeColors.current();
                // 卡里的过渡(可展开的一截)先走一帧,卡按新高度重新居中,控件跟着挪
                modalCard.advance(now);
                modalCard.place(modalCardY(), modalCardBottom() - modalCardY());
                cardBox.paint(s, c, railX, top, panelW, panelH,
                        modalCardX(), modalCardY(), modalCardW(), modalCardBottom() - modalCardY());
                boolean live = cardBox.shown();
                int mx = live ? mouseX : Integer.MIN_VALUE, my = live ? mouseY : Integer.MIN_VALUE;
                modalCard.render(s, c, mx, my, now, cardBox.card());
                String modeTip = live ? modalCard.tooltipAt(mouseX, mouseY) : null;
                if (modeTip != null) {
                    pendingTip = java.util.List.of(Component.literal(modeTip));
                    pendingTipX = mouseX;
                    pendingTipY = mouseY;
                }
            }
        }


        boolean sliding = tab == Tab.SETTINGS && overlayDx != 0;
        if (sliding) {
            g.enableScissor(left + 3, top + HEADER_H, left + panelW - 3, top + panelH - 3);
            g.pose().pushPose();
            g.pose().translate(overlayDx, 0, 0);
        }
        for (AbstractWidget w : overlay) {
            w.render(g, mouseX, mouseY, partial);
        }
        if (sliding) {
            g.pose().popPose();
            g.disableScissor();
        }
        // Settings-tab overlay pass: field placeholders, voice-form row labels, and the form
        // dropdowns' open lists (drawn last so they sit above the fields) — see SettingsView.
        // 同伴删除模态在场时跳过——占位符/行标题不能画到暗幕上面。
        if (tab == Tab.SETTINGS && !overlayOpen() && !modalOpen()) {
            settings.renderOverlays(g, mouseX, mouseY);
        }
        // Summon warn — shown only when 创建 was clicked and something is missing
        // (error at the action, never ambient text). Takes the hint line's spot.

        // 屏幕级浮层(菜单、确认卡,连同刚收起还在淡出的):压在一切之上,tooltip 之前。
        overlayUi.render(new com.dwinovo.numen.api.client.ui.mc.McDrawSurface(g, font),
                com.dwinovo.numen.api.client.screen.settings.HostThemeColors.current(),
                mouseX, mouseY, net.minecraft.Util.getMillis());

    }

    /**
     * 左栏这一行此刻该说她在干什么(Telegram 列表里的"正在输入…"):会话里有人在想、在干活、在整理记忆;
     * 都没有是 null。只算她此刻所在的会话——在群里忙,私聊那行不跟着亮。群里带名字。
     */
    private String activityOf(Conversation c, long now) {
        String tag = Conversations.instance().tagOf(c);
        boolean group = Conversations.instance().soloOf(c) == null;
        for (UUID m : Conversations.instance().membersAlive(c)) {
            CompanionView lp = ClientCompanions.get(m).orElse(null);
            if (lp == null || !java.util.Objects.equals(lp.conversation(), tag)) continue;
            HeaderStatus s = headerStatus(m, now);
            if (s == null || !(s.key().equals("typing") || s.key().equals("busy") || s.key().equals("compacting"))) {
                continue;
            }
            return group ? NumenRoster.instance().name(m) + " " + s.text() : s.text();
        }
        return null;
    }

    /**
     * 空面板(一只同伴都没有):正中一句话,下面一颗强调色的召唤钮——Telegram 空列表那颗"新消息"。
     * 有了同伴以后召唤只留在 ☰ 菜单里,不常驻占地方。
     */
    private void emptyHint(GuiGraphics g, int mouseX, int mouseY) {
        Component msg = Component.translatable("numen.empty.no_companions");
        int cx = page.mainX() + page.mainW() / 2;
        txt(g, msg, cx - font.width(msg) / 2, emptyButtonY() - 16, TXT_MUTED);
        boolean hot = !modalOpen() && !overlayOpen() && overEmptyButton(mouseX, mouseY);
        int bx = emptyButtonX(), by = emptyButtonY(), bw = emptyButtonW();
        g.fill(bx, by, bx + bw, by + EMPTY_BTN_H, hot ? UiTheme.mix(CTA, 0xFFFFFFFF, 0.15f) : CTA);
        String label = I18n.get("numen.summon.title");
        txt(g, Component.literal(label), bx + (bw - font.width(label)) / 2, by + (EMPTY_BTN_H - 8) / 2, ON_CTA);
    }

    private static final int EMPTY_BTN_H = 18;

    private int emptyButtonW() {
        return font.width(I18n.get("numen.summon.title")) + 24;
    }

    private int emptyButtonX() {
        return page.mainX() + (page.mainW() - emptyButtonW()) / 2;
    }

    private int emptyButtonY() {
        return top + HEADER_H + (panelH - HEADER_H) / 2;
    }

    private boolean overEmptyButton(double mx, double my) {
        return conv == null && tab == Tab.CHAT && mx >= emptyButtonX() && mx < emptyButtonX() + emptyButtonW()
                && my >= emptyButtonY() && my < emptyButtonY() + EMPTY_BTN_H;
    }

    // ---- chat transcript + plan ----

    private void tip(List<Component> lines, int x, int y) {
        pendingTip = lines;
        pendingTipX = x;
        pendingTipY = y;
    }


    /**
     * 输入行此刻占多高:平时一行,上面长出引用栏(或"说一句再拒绝"的提示栏)时连它一起——正文往上让,不压在对话流上。
     */
    private int inputH() {
        return inputBar == null ? INPUT_H : inputBar.height();
    }

    /**
     * 对话与输入行,画在聊天页留出来的中间那一块里:对话铺满它(顶上给名字胶囊让出一截),底下是输入区;
     * 输入框上方那一行只给一时的提示(整理记忆的进度、没绑模型的原因、命令的回话、麦克风提示),平时不占地方。
     */
    private void renderChat(GuiGraphics g, int mouseX, int mouseY) {
        CompanionView lp = loop();
        long now = System.currentTimeMillis();
        float dt = lastPinFrameMs == 0 ? 0.016f : Math.min(0.1f, (now - lastPinFrameMs) / 1000f);
        lastPinFrameMs = now;
        int mainX = page.mainX(), mainW = page.mainW();
        int composerY = top + panelH - COMPOSER_PAD_BOTTOM - COMPOSER_H;
        int inputTop = composerY - (inputH() - COMPOSER_H);
        int dockY = inputTop - STATUS_H;
        boolean compacting = lp != null && lp.status().phase() == com.dwinovo.numen.api.agent.loop.Phase.COMPACT;
        boolean blocked = lp != null && lp.status().hold() == com.dwinovo.numen.api.agent.loop.Hold.BLOCKED
                && lp.status().holdReason() != null;
        boolean external = lp != null && lp.status().hold() == com.dwinovo.numen.api.agent.loop.Hold.EXTERNAL;
        boolean cmdLive = cmdReplyUntil > System.currentTimeMillis() && !cmdReply.isEmpty();
        boolean noticeLive = micNotice != null && micNoticeUntil > System.currentTimeMillis();
        if (!noticeLive && micNoticeUntil != 0) {   // 过期一次性复位(占位文案由输入行现取)
            micNoticeUntil = 0;
            micNotice = null;
        }
        boolean noticeLine = noticeLive && inputBar != null && !inputBar.text().isEmpty();
        boolean dock = compacting || blocked || external || cmdLive || noticeLine;
        dockShown = com.dwinovo.numen.api.client.ui.Anim.approach(dockShown, dock ? STATUS_H : 0f, 18f, dt);
        int bodyBottom = inputTop - 5 - Math.round(dockShown);
        int textX = mainX + COMPOSER_PAD_X + 3;

        // 对话铺满中间那一块,顶上 PILL_ROOM 是名字胶囊下面的留白(对话从那里往上滚进渐隐里)
        chatView.scrollbarRight(mainX + mainW - 3);
        chatView.render(g, mainX + 8, top, mainW - 16, bodyBottom - top, mouseX, mouseY, PILL_ROOM);

        // 框里已有文字时占位不显示,这条兜底行接管(用醒目的 FAIL 色)
        if (noticeLine) {
            txt(g, Component.literal(micNotice), textX, dockY, FAIL);
        }
        // 没绑模型/没填 key:她停在 BLOCKED,原因一直挂在输入行上面,绑好了自己消失
        if (blocked && !compacting) {
            txt(g, Component.literal(com.dwinovo.numen.api.client.agent.CauseWords.text(lp.status().holdReason())),
                    textX, dockY, FAIL);
        }
        // 外接大脑握着驾驶席:她自己不开轮,主人得知道话是谁在回
        if (external && !blocked && !compacting && !cmdLive && !noticeLine) {
            txt(g, Component.literal(I18n.get("numen.brain.driving")), textX, dockY, TXT_MUTED);
        }
        // 整理记忆:一条随摘要流回来的字数逼近满格的进度条。摘要多长事先不知道,所以它
        // 报的是"还在动",不是"完成了百分之几"——永远差一点,收尾时整条消失。
        if (compacting) {
            double p = lp.status().compactProgress();
            int bw = mainW - COMPOSER_PAD_X * 2;
            int by = inputTop - 10;
            txt(g, Component.literal(I18n.get(ModLanguageData.Keys.LOOP_COMPACT_PROGRESS, Math.round(p * 100))),
                    textX, by - 11, TXT_MUTED);
            g.fill(mainX + COMPOSER_PAD_X, by, mainX + COMPOSER_PAD_X + bw, by + 3, FIELD);
            g.fill(mainX + COMPOSER_PAD_X, by, mainX + COMPOSER_PAD_X + (int) Math.round(bw * p), by + 3, ACCENT);
        } else if (cmdLive) {
            int ly = dockY;
            for (int i = cmdReply.size() - 1; i >= 0 && ly > top + PILL_ROOM; i--, ly -= 10) {
                txt(g, Component.literal(cmdReply.get(i)), textX, ly, TXT_MUTED);
            }
        }

        // 输入区顶上一道发丝线;输入行(NumenUI)贴在对话那一块里,宽随侧栏与资料面板伸缩
        var surface = new com.dwinovo.numen.api.client.ui.mc.McDrawSurface(g, font);
        float hp = 1f / com.dwinovo.numen.api.client.ui.mc.VectorTextures.unit();
        surface.roundRect(mainX, top + panelH - COMPOSER_PAD_BOTTOM - COMPOSER_H - 5 - hp, mainW, hp, 0f,
                com.dwinovo.numen.api.client.ui.PanelPalette.of(UiTheme.current().isDark(),
                        com.dwinovo.numen.api.client.ui.PanelPalette.DEFAULT_ACCENT).hair(), 0, 0f);
        if (inputBar != null) {
            inputBar.place(mainX + COMPOSER_PAD_X, composerY, mainW - COMPOSER_PAD_X * 2, COMPOSER_H);
            inputBar.render(g, mouseX, mouseY, net.minecraft.Util.getMillis(),
                    com.dwinovo.numen.api.client.screen.settings.HostThemeColors.current());
            String tip = inputBar.tooltipAt(mouseX, mouseY);
            if (tip != null) {
                pendingTip = java.util.List.of(Component.literal(tip));
                pendingTipX = mouseX;
                pendingTipY = mouseY;
            }
        }
        page.renderPill(g, mouseX, mouseY, now);
        page.hover(mouseX, mouseY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }


    @Override
    public void removed() {
        if (conv != null && inputBar != null) Conversations.instance().setDraft(conv, inputBar.text());
        com.dwinovo.numen.api.client.ui.mc.McTextInput.mountVia(null, null);
        super.removed();
    }
}
