package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.catalog.ThinkingLevel;
import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.dwinovo.numen.api.agent.provider.ThinkingPlan;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.agent.ConversationStatus;
import com.dwinovo.numen.api.client.agent.ConversationStatuses;
import com.dwinovo.numen.api.client.agent.Conversations;
import com.dwinovo.numen.api.client.agent.KnownSkins;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.skin.CompanionFace;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.VectorTextures;
import com.dwinovo.numen.api.client.ui.part.Avatar;
import com.dwinovo.numen.api.client.ui.part.NamePill;
import com.dwinovo.numen.api.client.ui.part.ProfilePane;
import com.dwinovo.numen.api.client.ui.part.Rail;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.owner.Libraries;
import com.dwinovo.numen.api.mind.Slot;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 聊天页的外壳:左边一条可以收起的会话列({@link Rail}),中间是对话(名字胶囊 {@link NamePill} 浮在它上面),右边点胶囊滑出她的
 * 资料面板({@link ProfilePane})。这三样怎么画、哪里能点是零件的事;本类只做两件事:把会话、同伴、库里的数据翻译成零件要的记录,
 * 和把零件报出来的事件接到屏幕上。对话与输入行(中间那块里的东西)归屏幕摆,本类只告诉屏幕中间留给它的矩形。
 */
public final class ChatPage {

    /** 屏幕要告诉本页的事,与它此刻能做的事。 */
    public interface Host {
        /** 左栏列出的会话(已按搜索词筛过)。 */
        List<Conversation> rows();

        /** 面板对着的会话;没有 = null。 */
        Conversation current();

        void open(Conversation c);

        /** 底部"新同伴"。 */
        void summon();

        /** 底部"设置":设置的首页。 */
        void openSettings();

        /** 资料面板的"声线"一行:设置里的声线一节。 */
        void openVoiceSettings();

        /** 资料面板的"权限"一行:设置里的权限一节。 */
        void openPermissionSettings();

        /** 她此刻的一行状态("在线"、"正在输入…"),群是成员数;和左栏第二行的"在干什么"同一个出处。 */
        String statusLine(Conversation c, long nowMs);

        /** 她此刻在干什么(第二行),没有 = null。 */
        String activity(Conversation c, long nowMs);

        void tip(String text, int x, int y);

        /** 有模态卡或浮层在场:本页不接指针。 */
        boolean covered();

        /** 搜索框:左栏顶上的输入框住在这个矩形里,由屏幕摆它的真控件。 */
        void placeSearch(int x, int y, int w, int h, boolean visible);
    }

    private final Host host;
    private final Font font;
    /** 这一页的交互上下文:侧栏、胶囊、资料面板登记的可点处、可滚处与它们的过渡。 */
    private final Frame frame = new Frame(ClientPrefs::motion);
    private final Rail rail = new Rail();
    private final ProfilePane pane = new ProfilePane();

    /** 侧栏收没收、资料面板开没开:记在这台电脑的界面偏好里,面板关了再开还是原样(一打开就在位,不重放过渡)。 */
    private boolean mini = ClientPrefs.railCollapsed();
    private boolean paneOpen = ClientPrefs.paneOpen();

    // 这一帧的几何
    private int px, py, pw, ph;
    private float sideW;
    private float paneW;

    public ChatPage(Host host, Font font) {
        this.host = host;
        this.font = font;
        if (paneOpen) askPaneData();
    }

    // ---- 几何,屏幕摆中间那块要用 ----

    /** 对话那块的左缘、宽(侧栏与资料面板让出来之后)。 */
    public int mainX() {
        return px + Math.round(sideW);
    }

    public int mainW() {
        return pw - Math.round(sideW) - Math.round(paneW);
    }

    public boolean paneOpen() {
        return paneOpen;
    }

    public void togglePane() {
        setPane(!paneOpen);
    }

    private void setPane(boolean open) {
        paneOpen = open;
        ClientPrefs.setPaneOpen(open);
        if (open) askPaneData();
    }

    /** 资料面板要读她的模型档案与权限档位:开的时候要一次最新的。 */
    private void askPaneData() {
        ClientCompanions.library().ask(LibraryDesk.PROVIDER);
        ClientCompanions.library().ask(Libraries.PERMISSION);
    }

    private void setMini(boolean collapsed) {
        mini = collapsed;
        ClientPrefs.setRailCollapsed(collapsed);
    }

    // ---- 画 ----

    /**
     * 画侧栏、资料面板({@code away}:被别的页推走了多少 0..1,满了什么也不画);面板的底由屏幕铺。对话与输入行在这之后由屏幕画在 {@link #mainX} 起的矩形里,名字胶囊再用 {@link #renderPill} 压在它们上面。
     */
    public void renderBase(GuiGraphics g, int px, int py, int pw, int ph, int mouseX, int mouseY, long now, float away) {
        this.px = px;
        this.py = py;
        this.pw = pw;
        this.ph = ph;
        PanelPalette pal = PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT);
        IDrawSurface s = new McDrawSurface(g, font);
        // 有模态卡或浮层盖着时照常画,但什么都不算被指着
        if (host.covered()) frame.begin(s, pal, now);
        else frame.begin(s, pal, mouseX, mouseY, now);
        sideW = Rail.width(frame, mini);
        paneW = ProfilePane.width(frame, paneOpen);

        if (away >= 0.99f) return;   // 整页盖着(设置、召唤)
        // 别的页推进来时,这一页往左退 30% 并淡出(原型的 .page.out-l);退出面板的那一截由屏幕的面板层裁掉
        s.pushPose();
        s.translate(-0.3f * pw * away, 0);
        s.pushAlpha(1f - away);
        rail.render(frame, railModel(now), px, py, pw, ph, railEvents);
        Rail.SearchSlot slot = rail.searchSlot();
        host.placeSearch(slot.x(), slot.y(), slot.w(), slot.h(), slot.visible());
        Conversation c = host.current();
        if (paneW > 0.5f && c != null) pane.render(frame, paneModel(c, now), px, py, pw, ph, paneW, paneEvents(c));
        s.popAlpha();
        s.popPose();
    }

    /** 浮在对话上面的名字胶囊:点它开关资料面板。 */
    public void renderPill(GuiGraphics g, int mouseX, int mouseY, long now) {
        Conversation c = host.current();
        if (c == null) return;
        NamePill.render(frame, new NamePill.Model(c.id(), avatar(c, ConversationStatuses.of(c, true)), name(c), paneOpen),
                mainX(), mainW(), py, this::togglePane);
    }

    // ---- 翻译:侧栏 ----

    private final Rail.Listener railEvents = new Rail.Listener() {
        @Override
        public void open(String rowId) {
            for (Conversation c : host.rows()) {
                if (c.id().equals(rowId)) {
                    host.open(c);
                    return;
                }
            }
        }

        @Override
        public void summon() {
            host.summon();
        }

        @Override
        public void settings() {
            host.openSettings();
        }

        @Override
        public void collapse(boolean collapsed) {
            setMini(collapsed);
        }
    };

    private Rail.Model railModel(long now) {
        List<Rail.Row> rows = new ArrayList<>();
        for (Conversation c : host.rows()) {
            boolean selected = isCurrent(c);
            ConversationStatus st = ConversationStatuses.of(c, selected);
            String act = host.activity(c, now);
            Meta meta = metaOf(c, st, now);
            rows.add(new Rail.Row(c.id(), avatar(c, st), name(c), act != null ? act : previewLine(c),
                    st == ConversationStatus.WAITING ? Rail.Tone.WAITING
                            : st == ConversationStatus.ERROR ? Rail.Tone.ERROR : Rail.Tone.NORMAL,
                    meta.text(), meta.badge(), selected));
        }
        return new Rail.Model(rows, mini, I18n.get(ModLanguageData.Keys.SIDE_NEW_COMPANION),
                I18n.get(ModLanguageData.Keys.SIDE_SETTINGS),
                I18n.get(mini ? ModLanguageData.Keys.SIDE_EXPAND : ModLanguageData.Keys.SIDE_COLLAPSE));
    }

    private boolean isCurrent(Conversation c) {
        return host.current() != null && host.current().id().equals(c.id());
    }

    /**
     * 行右端那一小块(原型的 metaHTML):有新话是未读数的徽标、等你是"?"、出错是"!"、在干活是干了多久、群与闲着的是离最后一句话多久。
     * 都从已有的数据来:会话记录的时间戳、她的状态。不在线的"离开多久"没有来源,留空。
     */
    private record Meta(String text, Rail.Badge badge) {
        static final Meta NONE = new Meta("", Rail.Badge.NONE);
    }

    private Meta metaOf(Conversation c, ConversationStatus st, long now) {
        Conversations convos = Conversations.instance();
        UUID her = convos.soloOf(c);
        var last = ConversationPreview.last(c);
        Meta ago = last == null ? Meta.NONE : new Meta(ago(now - last.ts()), Rail.Badge.NONE);
        if (her == null) return ago;
        return switch (st) {
            case NEW -> new Meta(String.valueOf(Math.max(1, ConversationPreview.unseenCount(c, convos.lastSeen(c)))),
                    Rail.Badge.NEW);
            case WAITING -> new Meta("?", Rail.Badge.WAITING);
            case ERROR -> new Meta("!", Rail.Badge.ERROR);
            case WORKING -> {
                long woke = ConversationPreview.wokeAt(c);
                yield woke <= 0 ? Meta.NONE : new Meta(clock(now - woke), Rail.Badge.NONE);
            }
            case NONE -> ConversationStatuses.online(her) ? ago : Meta.NONE;
        };
    }

    /** 离现在多久:一分钟内"现在",再按分、时、天。 */
    private static String ago(long ms) {
        if (ms < 60_000L) return I18n.get(ModLanguageData.Keys.RAIL_WHEN_NOW);
        if (ms < 3_600_000L) return I18n.get(ModLanguageData.Keys.RAIL_WHEN_MIN, ms / 60_000L);
        if (ms < 86_400_000L) return I18n.get(ModLanguageData.Keys.RAIL_WHEN_HOUR, ms / 3_600_000L);
        return I18n.get(ModLanguageData.Keys.RAIL_WHEN_DAY, ms / 86_400_000L);
    }

    /** 干活干了多久:分:秒。 */
    private static String clock(long ms) {
        long secs = Math.max(0L, ms / 1000L);
        return secs / 60 + ":" + (secs % 60 < 10 ? "0" : "") + secs % 60;
    }

    private String previewLine(Conversation c) {
        String draft = Conversations.instance().draft(c);
        if (!draft.isEmpty() && !isCurrent(c)) {
            return I18n.get(ModLanguageData.Keys.RAIL_DRAFT) + ": " + draft;
        }
        var last = ConversationPreview.last(c);
        return last == null ? I18n.get(ModLanguageData.Keys.RAIL_EMPTY) : last.text().replace('\n', ' ');
    }

    private String name(Conversation c) {
        return c.displayName(NumenRoster.instance()::name);
    }

    // ---- 翻译:头像 ----

    /** 一个会话的头像:她一个人的会话是她的头与她此刻的状态,群是活着的成员的脸。 */
    private static Avatar.Model avatar(Conversation c, ConversationStatus st) {
        UUID her = Conversations.instance().soloOf(c);
        if (her == null) {
            List<Avatar.Face> faces = new ArrayList<>();
            for (UUID member : Conversations.instance().membersAlive(c)) faces.add(face(member));
            return new Avatar.Model(faces, true, true, false, false, Avatar.Dot.NONE);
        }
        Avatar.Dot dot = st == ConversationStatus.NEW ? Avatar.Dot.NEW
                : st == ConversationStatus.ERROR ? Avatar.Dot.ERROR : Avatar.Dot.NONE;
        return new Avatar.Model(List.of(face(her)), false, ConversationStatuses.online(her), st == ConversationStatus.WORKING,
                st == ConversationStatus.WAITING, dot);
    }

    private static Avatar.Face face(UUID companion) {
        return CompanionFace.face(companion, KnownSkins.of(companion));
    }

    // ---- 翻译:资料面板 ----

    private ProfilePane.Model paneModel(Conversation c, long now) {
        UUID her = Conversations.instance().soloOf(c);
        return new ProfilePane.Model(c.id(), avatar(c, ConversationStatuses.of(c, isCurrent(c))), name(c), host.statusLine(c, now),
                her == null ? null : details(her), I18n.get(ModLanguageData.Keys.PANE_CLOSE));
    }

    /** 她自己的那几行:人设、模型(连同她能用的模型与这个型号的思考档位)、声线、权限。 */
    private ProfilePane.Details details(UUID her) {
        CompanionView view = ClientCompanions.getOrCreate(her);
        String none = I18n.get(ModLanguageData.Keys.PANE_NONE);
        var bound = view.binding(Slot.PROVIDER);
        ClientLibraries.Provider cur = bound == null ? null : ClientLibraries.provider(bound);
        // 她的档位按她绑的这个型号的思考计划解析:型号不提供的档位照 ThinkingPlan 的规矩落回自动
        ThinkingPlan plan = planOf(cur);
        ThinkingLevel level = plan.effective(view.thinking());
        List<ProfilePane.Choice> choices = new ArrayList<>();
        for (ClientLibraries.Provider p : providers()) {
            String logo = "provider/" + p.provider();
            choices.add(new ProfilePane.Choice(p.id(), p.name(), p.provider() != null && VectorTextures.has(logo) ? logo : null,
                    cur != null && cur.id().equals(p.id())));
        }
        List<ProfilePane.Step> steps = new ArrayList<>();
        for (ThinkingPlan.Step step : plan.steps()) {
            steps.add(new ProfilePane.Step(step.level().id(), levelLabel(step), step.level() == level,
                    step.level() == ThinkingLevel.AUTO));
        }
        String persona = view.personaName();
        var voiceBound = view.binding(Slot.VOICE);
        var voice = voiceBound == null ? null : ClientLibraries.voice(voiceBound);
        return new ProfilePane.Details(
                I18n.get(ModLanguageData.Keys.PANE_PERSONA), persona == null ? none : persona,
                I18n.get(ModLanguageData.Keys.PANE_MODEL), cur == null ? none : cur.name() + " · " + levelLabel(plan, level),
                I18n.get(ModLanguageData.Keys.PANE_VOICE), voiceBound == null ? none : voice == null ? voiceBound.toString() : voice.name(),
                I18n.get(ModLanguageData.Keys.PANE_PERMISSIONS), permissionCounts(her),
                choices, I18n.get(ModLanguageData.Keys.GUI_PROVIDERS_THINKING), levelLabel(plan, level), steps);
    }

    private ProfilePane.Listener paneEvents(Conversation c) {
        UUID her = Conversations.instance().soloOf(c);
        return new ProfilePane.Listener() {
            @Override
            public void close() {
                setPane(false);
            }

            @Override
            public void pickModel(String choiceId) {
                ClientCompanions.getOrCreate(her).bind(Slot.PROVIDER, choiceId);
            }

            /** 档位是她自己的,换它不动档案。 */
            @Override
            public void pickThinking(String stepId) {
                ClientCompanions.getOrCreate(her).setThinking(ThinkingLevel.byId(stepId));
            }

            @Override
            public void voice() {
                host.openVoiceSettings();
            }

            @Override
            public void permissions() {
                host.openPermissionSettings();
            }
        };
    }

    /** 库里的表按版本缓存:表没变就不重新解析(面板开着时每帧都要用)。 */
    private List<ClientLibraries.Provider> providers = List.of();
    private long providersVersion = -1;
    private ClientLibraries.Permission permission = ClientLibraries.Permission.EMPTY;
    private long permissionVersion = -1;

    private List<ClientLibraries.Provider> providers() {
        long version = ClientCompanions.library().version(LibraryDesk.PROVIDER);
        if (version != providersVersion) {
            providersVersion = version;
            providers = ClientLibraries.providersInUse();
        }
        return providers;
    }

    private ClientLibraries.Permission permission() {
        long version = ClientCompanions.library().version(Libraries.PERMISSION);
        if (version != permissionVersion) {
            permissionVersion = version;
            permission = ClientLibraries.permission();
        }
        return permission;
    }

    private String permissionCounts(UUID her) {
        int allow = 0, ask = 0, deny = 0;
        for (ClientLibraries.PermissionTier t : permission().tiers()) {
            if (!her.equals(t.companion())) continue;
            switch (t.tier()) {
                case "allow" -> allow++;
                case "ask" -> ask++;
                case "deny" -> deny++;
                default -> { }
            }
        }
        return I18n.get(ModLanguageData.Keys.PANE_PERMISSION_COUNTS, allow, ask, deny);
    }

    /**
     * 她绑的这个型号的思考计划;答案还没回来(或没绑)时只有"自动"。问一次、档案换了再问;答案是这一问自己的答复,
     * 不读库表里"最近一次"。
     */
    private ThinkingPlan planOf(ClientLibraries.Provider cur) {
        if (cur == null || cur.full() == null) return ThinkingPlan.ofSteps(List.of());
        if (!cur.id().equals(previewFor)) {
            previewFor = cur.id();
            preview = null;
            JsonObject body = new JsonObject();
            body.add("draft", ProviderLibrary.profileToJson(cur.full().profile().withApiKey("").withBaseUrl("")));
            body.addProperty("models", false);
            String asked = cur.id();
            ClientCompanions.library().request(LibraryDesk.CATALOG, Libraries.LIST, body,
                    ClientLibraries.catalogReply(answer -> {
                        // 问完之前她换了档案:这份答案不是现在要的
                        if (asked.equals(previewFor)) preview = answer.preview();
                    }));
        }
        return preview == null ? ThinkingPlan.ofSteps(List.of()) : ThinkingPlan.ofSteps(preview.steps());
    }

    private String previewFor;
    private ClientLibraries.Preview preview;

    private static String levelLabel(ThinkingPlan plan, ThinkingLevel level) {
        for (ThinkingPlan.Step step : plan.steps()) {
            if (step.level() == level) return levelLabel(step);
        }
        return levelLabel(ThinkingLevel.AUTO);
    }

    /** 一档的名字:只能开关的型号那一档叫"开"。 */
    private static String levelLabel(ThinkingPlan.Step step) {
        if (step.wire().kind() == ThinkingPlan.Wire.Kind.ON) return I18n.get(ModLanguageData.Keys.GUI_PROVIDERS_THINKING_ON);
        return levelLabel(step.level());
    }

    private static String levelLabel(ThinkingLevel l) {
        return I18n.get(switch (l) {
            case AUTO -> ModLanguageData.Keys.GUI_PROVIDERS_THINKING_AUTO;
            case OFF -> ModLanguageData.Keys.GUI_PROVIDERS_THINKING_OFF;
            case LOW -> ModLanguageData.Keys.GUI_PROVIDERS_EFFORT_LOW;
            case MEDIUM -> ModLanguageData.Keys.GUI_PROVIDERS_EFFORT_MEDIUM;
            case HIGH -> ModLanguageData.Keys.GUI_PROVIDERS_EFFORT_HIGH;
            case MAX -> ModLanguageData.Keys.GUI_PROVIDERS_EFFORT_MAX;
        });
    }

    // ---- 输入 ----

    /** 点击:落在本页画出来的东西上返回 true。后画的先接(胶囊压在对话上面)。 */
    public boolean mouseClicked(double mx, double my, int button) {
        return !host.covered() && button == 0 && frame.click(mx, my);
    }

    /** 滚轮:落在会话列或资料面板上滚它;返回是否吃了。 */
    public boolean mouseScrolled(double mx, double my, double sy) {
        return !host.covered() && frame.scroll(mx, my, sy);
    }

    /** 悬停提示:停在带提示的东西上时给一句。 */
    public void hover(double mx, double my) {
        if (host.covered()) return;
        String tip = frame.tipAt(mx, my);
        if (tip != null) host.tip(tip, (int) mx, (int) my);
    }
}
