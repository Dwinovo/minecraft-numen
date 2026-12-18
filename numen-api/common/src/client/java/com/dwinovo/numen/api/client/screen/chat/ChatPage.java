package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientContacts;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.agent.ContactData;
import com.dwinovo.numen.api.client.agent.ContactData.Chat;
import com.dwinovo.numen.api.client.agent.ContactData.Line;
import com.dwinovo.numen.api.client.agent.ContactData.Request;
import com.dwinovo.numen.api.client.agent.ContactData.Who;
import com.dwinovo.numen.api.client.agent.ConversationStatus;
import com.dwinovo.numen.api.client.agent.ConversationStatuses;
import com.dwinovo.numen.api.client.agent.Conversations;
import com.dwinovo.numen.api.client.agent.ThinkingWords;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.entity.CompanionOption;
import com.dwinovo.numen.api.client.data.ClientNumenState;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.seat.ClientSeats;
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
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.entity.BackpackMenu;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.owner.Libraries;
import com.dwinovo.numen.api.mind.Slot;
import com.dwinovo.numen.api.social.Party;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 聊天页的外壳:左边一条可以收起的会话列({@link Rail}),中间是对话(名字胶囊 {@link NamePill} 浮在它上面),右边点胶囊滑出
 * 资料面板({@link ProfilePane})。这三样怎么画、哪里能点是零件的事;本类只做两件事:把同伴、聊天、申请、库里的数据翻译成零件要的记录,
 * 和把零件报出来的事件接出去(换面板对着谁交给屏幕,联系人与群上的操作交给 {@link ContactActions})。
 * 中间那块里的东西归屏幕摆,本类只告诉屏幕中间留给它的矩形。
 *
 * <p>面板对着的是三样里的一样:一只同伴的记录、一段聊天、申请页({@link Host#room}),左栏按这个顺序分节列它们。
 */
public final class ChatPage {

    /** 申请页在 {@link Host#room} 里的写法,也是它在左栏那一行的标识。 */
    public static final String REQUESTS = "@requests";
    /** 一段聊天在左栏那一行的标识:这个前缀加聊天的编号。 */
    private static final String CHAT_ROW = "chat:";
    private static final int PAGE = 40;

    /** 屏幕要告诉本页的事,与它此刻能做的事。 */
    public interface Host {
        /** 左栏列出的同伴(已按搜索词筛过)。 */
        List<Conversation> rows();

        /** 面板对着的同伴的记录(对着聊天或申请页时,是之前对着的那一只);没有 = null。 */
        Conversation current();

        /** 面板对着的聊天的编号,或 {@link #REQUESTS};对着同伴的记录是 null。 */
        String room();

        /** 搜索框里的字(去了首尾空白、小写);空串 = 没搜。 */
        String query();

        void open(Conversation c);

        void openRoom(String chat);

        void openRequests();

        /** 底部"设置":设置的首页。 */
        void openSettings();

        /** 资料面板的"声线"一行:设置里的声线一节。 */
        void openVoiceSettings();

        /** 资料面板的"权限"一行:设置里的权限一节。 */
        void openPermissionSettings();

        /** 她此刻的一行状态("在线"、"正在输入…");和左栏第二行的"在干什么"同一个出处。 */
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
    private final ContactActions actions;
    private final HerActions herActions;
    private final HerRecords records;
    /** 这一页的交互上下文:侧栏、胶囊、资料面板登记的可点处、可滚处与它们的过渡。 */
    private final Frame frame = new Frame(ClientPrefs::motion);
    private final Rail rail = new Rail();
    private final ProfilePane pane = new ProfilePane();
    /** 已经要过最新一页的聊天(左栏第二行要它的最后一条):取不回来的不每帧重要。 */
    private final Set<String> asked = new HashSet<>();

    /** 侧栏收没收、资料面板开没开:记在这台电脑的界面偏好里,面板关了再开还是原样(一打开就在位,不重放过渡)。 */
    private boolean mini = ClientPrefs.railCollapsed();
    private boolean paneOpen = ClientPrefs.paneOpen();

    // 这一帧的几何
    private int px, py, pw, ph;
    private float sideW;
    private float paneW;

    public ChatPage(Host host, Font font, ContactActions actions, HerActions herActions) {
        this.host = host;
        this.font = font;
        this.actions = actions;
        this.herActions = herActions;
        this.records = new HerRecords(herActions);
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

    /** 她的各节在资料面板里的次序;{@link #paneModel} 照它排,{@link #showMemory} 按它找记忆那一节。 */
    private enum HerSection { BODY, DETAILS, CONTACTS, MEMORY, SCHEDULES, FAREWELL }

    /** 翻到她的记忆:资料面板开着、记忆那一组整个展开、滚到眼前。面板对着的不是她的记录(空面板、聊天、申请页)时给不了,返回 false。 */
    public boolean showMemory() {
        Conversation c = host.current();
        if (c == null || host.room() != null) return false;
        if (!paneOpen) setPane(true);
        records.unfold(Conversations.instance().soloOf(c));
        pane.reveal(HerSection.MEMORY.ordinal());
        return true;
    }

    private void setMini(boolean collapsed) {
        mini = collapsed;
        ClientPrefs.setRailCollapsed(collapsed);
    }

    // ---- 面板对着什么 ----

    private static ClientContacts contacts() {
        return ClientSeats.contacts();
    }

    /** 面板对着的那段聊天;对着的不是聊天(或它已经没了)是 null。 */
    private Chat room() {
        String id = host.room();
        ClientContacts contacts = contacts();
        return id == null || REQUESTS.equals(id) || contacts == null ? null : contacts.chat(id).orElse(null);
    }

    private boolean onRequests() {
        return REQUESTS.equals(host.room());
    }

    // ---- 画 ----

    /**
     * 画侧栏、资料面板({@code away}:被别的页推走了多少 0..1,满了什么也不画);面板的底由屏幕铺。中间那块在这之后由屏幕画在 {@link #mainX} 起的矩形里,名字胶囊再用 {@link #renderPill} 压在它上面。
     */
    public void renderBase(GuiGraphicsExtractor g, int px, int py, int pw, int ph, int mouseX, int mouseY, long now, float away) {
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
        // 申请页没有"资料":面板在它那里收着
        paneW = ProfilePane.width(frame, paneOpen && !onRequests());

        if (away >= 0.99f) return;   // 整页盖着(设置、召唤)
        // 别的页推进来时,这一页往左退 30% 并淡出(原型的 .page.out-l);退出面板的那一截由屏幕的面板层裁掉
        s.pushPose();
        s.translate(-0.3f * pw * away, 0);
        s.pushAlpha(1f - away);
        rail.render(frame, railModel(now), px, py, pw, ph, railEvents);
        Rail.SearchSlot slot = rail.searchSlot();
        host.placeSearch(slot.x(), slot.y(), slot.w(), slot.h(), slot.visible());
        if (paneW > 0.5f) renderPane(now);
        s.popAlpha();
        s.popPose();
    }

    private void renderPane(long now) {
        Chat room = room();
        Conversation c = host.current();
        if (room != null) {
            pane.render(frame, roomPane(room), px, py, pw, ph, paneW, roomEvents(room));
        } else if (host.room() == null && c != null) {
            records.refresh(now);
            pane.render(frame, paneModel(c, now), px, py, pw, ph, paneW, paneEvents(c));
        }
    }

    /** 浮在中间那块上面的名字胶囊:点它开关资料面板。 */
    public void renderPill(GuiGraphicsExtractor g, int mouseX, int mouseY, long now) {
        if (onRequests()) {
            NamePill.render(frame, new NamePill.Model(REQUESTS, null, "inbox", I18n.get(Keys.CONTACTS_REQUESTS), null, null, true),
                    mainX(), mainW(), py, () -> { });
            return;
        }
        Chat room = room();
        if (room != null) {
            NamePill.render(frame, new NamePill.Model(room.id(), ContactLook.avatar(room, contacts().working(room.id())), null,
                    ContactLook.title(room), ContactLook.count(room), room.member() ? null : "eye", paneOpen),
                    mainX(), mainW(), py, this::togglePane);
            return;
        }
        Conversation c = host.current();
        if (c == null || host.room() != null) return;
        NamePill.render(frame, new NamePill.Model(c.id(), ContactLook.avatar(c, ConversationStatuses.of(c, true)), null, name(c), null, null,
                paneOpen), mainX(), mainW(), py, this::togglePane);
    }

    // ---- 翻译:侧栏 ----

    private final Rail.Listener railEvents = new Rail.Listener() {
        @Override
        public void open(String rowId) {
            if (rowId.equals(REQUESTS)) {
                host.openRequests();
                return;
            }
            if (rowId.startsWith(CHAT_ROW)) {
                host.openRoom(rowId.substring(CHAT_ROW.length()));
                return;
            }
            for (Conversation c : host.rows()) {
                if (c.id().equals(rowId)) {
                    host.open(c);
                    return;
                }
            }
        }

        @Override
        public void add(int x, int y) {
            actions.newMenu(x, y);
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

    /**
     * 左栏从上往下:有申请时(或正对着申请页时)最上面是"申请"那一行;然后是自己的同伴、他在里面的两方聊天(加了他的别人的同伴)、他在的群,
     * 各一节。一段聊天都没有时不标节名(只有同伴,不用分);搜索时也不标。
     */
    private Rail.Model railModel(long now) {
        List<Rail.Entry> entries = new ArrayList<>();
        ClientContacts contacts = contacts();
        String query = host.query();
        List<Chat> directs = new ArrayList<>(), groups = new ArrayList<>();
        if (contacts != null) {
            int waiting = contacts.awaiting().size(), sent = contacts.started().size();
            if (waiting + sent > 0 || onRequests()) {
                String line = waiting > 0 ? I18n.get(Keys.CONTACTS_REQUESTS_WAITING, waiting)
                        : sent > 0 ? I18n.get(Keys.CONTACTS_REQUESTS_SENT, sent) : I18n.get(Keys.CONTACTS_REQUESTS_NONE);
                entries.add(new Rail.Row(REQUESTS, null, "inbox", I18n.get(Keys.CONTACTS_REQUESTS), line,
                        waiting > 0 ? Rail.Tone.WAITING : Rail.Tone.NORMAL, waiting > 0 ? String.valueOf(waiting) : "",
                        waiting > 0 ? Rail.Badge.WAITING : Rail.Badge.NONE, onRequests()));
            }
            for (Chat chat : contacts.chats()) {
                if (!chat.member() || !ContactLook.title(chat).toLowerCase(Locale.ROOT).contains(query)) continue;
                (chat.group() ? groups : directs).add(chat);
            }
        }
        // 每一节里最近说过话的在上(最后一条还没取回来的排在后面)
        java.util.Comparator<Chat> recent = java.util.Comparator.comparingLong((Chat chat) -> {
            Line last = ContactLook.last(contacts, chat.id());
            return last == null ? 0L : last.ts();
        }).reversed();
        directs.sort(recent);
        groups.sort(recent);
        boolean sections = query.isEmpty() && !(directs.isEmpty() && groups.isEmpty());
        List<Conversation> mine = host.rows();
        if (sections && !mine.isEmpty()) entries.add(new Rail.Section(I18n.get(Keys.CONTACTS_SECTION_COMPANIONS)));
        for (Conversation c : mine) {
            boolean selected = isCurrent(c);
            ConversationStatus st = ConversationStatuses.of(c, selected);
            String act = host.activity(c, now);
            Meta meta = metaOf(c, st, now);
            entries.add(new Rail.Row(c.id(), ContactLook.avatar(c, st), null, name(c), act != null ? act : previewLine(c),
                    st == ConversationStatus.WAITING ? Rail.Tone.WAITING
                            : st == ConversationStatus.ERROR ? Rail.Tone.ERROR : Rail.Tone.NORMAL,
                    meta.text(), meta.badge(), selected));
        }
        if (sections && !directs.isEmpty()) entries.add(new Rail.Section(I18n.get(Keys.CONTACTS_SECTION_CONTACTS)));
        for (Chat chat : directs) entries.add(chatRow(contacts, chat, now));
        if (sections && !groups.isEmpty()) entries.add(new Rail.Section(I18n.get(Keys.CONTACTS_SECTION_GROUPS)));
        for (Chat chat : groups) entries.add(chatRow(contacts, chat, now));
        return new Rail.Model(entries, mini, I18n.get(Keys.CONTACTS_NEW), I18n.get(ModLanguageData.Keys.SIDE_SETTINGS),
                I18n.get(mini ? ModLanguageData.Keys.SIDE_EXPAND : ModLanguageData.Keys.SIDE_COLLAPSE));
    }

    /** 一段聊天的那一行:第二行是它最后那一条(要先取回最新一页),右端是没读的条数,或离最后一条多久。 */
    private Rail.Row chatRow(ClientContacts contacts, Chat chat, long now) {
        if (!contacts.pageLoaded(chat.id()) && asked.add(chat.id())) contacts.loadPage(chat.id(), PAGE);
        Line last = ContactLook.last(contacts, chat.id());
        Meta meta = chat.unread() > 0 ? new Meta(String.valueOf(chat.unread()), Rail.Badge.NEW)
                : last == null ? Meta.NONE : new Meta(ago(now - last.ts()), Rail.Badge.NONE);
        return new Rail.Row(CHAT_ROW + chat.id(), ContactLook.avatar(chat, contacts.working(chat.id())), null, ContactLook.title(chat),
                last == null ? "" : ContactLook.preview(chat, last), Rail.Tone.NORMAL, meta.text(), meta.badge(),
                chat.id().equals(host.room()));
    }

    /** 面板正对着这只同伴的记录(对着聊天或申请页时,哪只都不算)。 */
    private boolean isCurrent(Conversation c) {
        return host.room() == null && host.current() != null && host.current().id().equals(c.id());
    }

    /**
     * 行右端那一小块(原型的 metaHTML):有新话是未读数的徽标、等你是"?"、出错是"!"、在干活是干了多久(身体自己在做的事从它开始算)、
     * 闲着的是离最后一句话多久。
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
        return switch (st) {
            case NEW -> new Meta(String.valueOf(Math.max(1, ConversationPreview.unseenCount(c, convos.lastSeen(c)))),
                    Rail.Badge.NEW);
            case WAITING -> new Meta("?", Rail.Badge.WAITING);
            case ERROR -> new Meta("!", Rail.Badge.ERROR);
            case WORKING -> {
                var held = ClientNumenState.hold(her);
                if (held != null) yield new Meta(clock(ClientNumenState.heldMs(held)), Rail.Badge.NONE);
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

    // ---- 翻译:她的资料面板 ----

    private ProfilePane.Model paneModel(Conversation c, long now) {
        UUID her = Conversations.instance().soloOf(c);
        List<ProfilePane.Section> sections = new ArrayList<>();
        for (HerSection section : HerSection.values()) {
            sections.add(switch (section) {
                case BODY -> body(her);
                case DETAILS -> details(her);
                case CONTACTS -> herContacts(her);
                case MEMORY -> records.memory(her);
                case SCHEDULES -> records.schedules(her);
                case FAREWELL -> records.farewell();
            });
        }
        return new ProfilePane.Model(c.id(), ContactLook.avatar(c, ConversationStatuses.of(c, isCurrent(c))), name(c), host.statusLine(c, now),
                sections, I18n.get(ModLanguageData.Keys.PANE_CLOSE), I18n.get(ModLanguageData.Keys.EDIT_TITLE));
    }

    private static final String ITEM_ONLINE = "online", ITEM_BACKPACK = "backpack", ITEM_OPTION = "option:";

    /**
     * 她的身体那一组:在不在线的开关,她的背包,和插件声明的各项设置(每项一行,写着此刻挑的那一样,点开换)。她不在世界里时背包那一行收起;
     * 在世界里但主人够不着她({@link BackpackMenu#reachable})时,那一行是淡的、点不了,写着为什么。设置记在名册里,她不在世界里也能改。
     */
    private ProfilePane.Group body(UUID her) {
        boolean online = ConversationStatuses.online(her);
        var me = Minecraft.getInstance().player;
        var there = me == null ? null : me.level().getPlayerByUUID(her);
        boolean far = online && !(there != null && BackpackMenu.reachable(me, there));
        long stacks = ClientNumenState.get(her).map(body -> body.items().stream().filter(stack -> !stack.isEmpty()).count()
                + (body.offhand().isEmpty() ? 0 : 1)).orElse(0L);
        ProfilePane.Item backpack = far
                ? ProfilePane.Item.icon(null, "chest", I18n.get(Keys.PANE_BACKPACK), I18n.get(Keys.PANE_BACKPACK_FAR),
                        ProfilePane.Tone.FAINT)
                : ProfilePane.Item.icon(ITEM_BACKPACK, "chest", I18n.get(Keys.PANE_BACKPACK), I18n.get(Keys.PANE_BACKPACK_STACKS, stacks),
                        ProfilePane.Tone.NORMAL);
        List<ProfilePane.Item> items = new ArrayList<>();
        items.add(ProfilePane.Item.icon(ITEM_ONLINE, "power", I18n.get(Keys.PANE_ONLINE), null, ProfilePane.Tone.NORMAL).withToggle(online));
        items.add(backpack.withFolded(!online));
        NumenRoster.Entry entry = NumenRoster.instance().entry(her);
        if (entry != null) {
            for (CompanionOption option : NumenRoster.instance().options()) {
                String picked = entry.options().get(option.id());
                String chosen = option.choices().stream().filter(choice -> choice.id().equals(picked))
                        .map(choice -> I18n.get(choice.nameKey())).findFirst().orElse("");
                items.add(ProfilePane.Item.icon(ITEM_OPTION + option.id(), option.icon(), I18n.get(option.nameKey()), chosen,
                        ProfilePane.Tone.NORMAL).withPicks());
            }
        }
        return new ProfilePane.Group(null, items, null);
    }

    /** 她自己的那几行:人设、模型(连同她能用的模型档案,各带着自己的思考档位)、声线、权限。 */
    private ProfilePane.Details details(UUID her) {
        CompanionView view = ClientCompanions.getOrCreate(her);
        String none = I18n.get(ModLanguageData.Keys.PANE_NONE);
        var personaBound = view.binding(Slot.PERSONA);
        List<ProfilePane.Choice> personaChoices = new ArrayList<>();
        personaChoices.add(new ProfilePane.Choice(null, I18n.get(ModLanguageData.Keys.PANE_DEFAULT), "", null,
                personaBound == null));
        for (ClientLibraries.Persona p : personas()) {
            personaChoices.add(new ProfilePane.Choice(p.id(), p.name(), "", null,
                    personaBound != null && p.id().equals(personaBound.toString())));
        }
        var bound = view.binding(Slot.PROVIDER);
        ClientLibraries.Provider cur = bound == null ? null : ClientLibraries.provider(bound);
        List<ProfilePane.Choice> choices = new ArrayList<>();
        for (ClientLibraries.Provider p : providers()) {
            String logo = "provider/" + p.provider();
            choices.add(new ProfilePane.Choice(p.id(), p.name(), ThinkingWords.tag(p.thinking()),
                    p.provider() != null && VectorTextures.has(logo) ? logo : null, cur != null && cur.id().equals(p.id())));
        }
        String persona = view.personaName();
        var voiceBound = view.binding(Slot.VOICE);
        var voice = voiceBound == null ? null : ClientLibraries.voice(voiceBound);
        return new ProfilePane.Details(
                I18n.get(ModLanguageData.Keys.PANE_PERSONA), persona == null ? none : persona, personaChoices,
                I18n.get(ModLanguageData.Keys.PANE_MODEL), cur == null ? none : ThinkingWords.named(cur.name(), cur.thinking()),
                choices,
                I18n.get(ModLanguageData.Keys.PANE_VOICE), voiceBound == null ? none : voice == null ? voiceBound.toString() : voice.name(),
                I18n.get(ModLanguageData.Keys.PANE_PERMISSIONS), permissionCounts(her));
    }

    private static final String ITEM_OPEN = "open:", ITEM_ADD = "add-contact";

    /**
     * 她的联系人那一组:她在里面的每一段聊天一行(对面那一位,或那个群),行尾是她还没读的条数;替她发出去还没成的各一行淡的;最后是"加联系人"。
     */
    private ProfilePane.Group herContacts(UUID her) {
        ClientContacts contacts = contacts();
        List<ProfilePane.Item> items = new ArrayList<>();
        Party self = Party.companion(her.toString());
        if (contacts != null) {
            for (Chat chat : contacts.chats()) {
                if (chat.members().stream().noneMatch(who -> who.party().equals(self))) continue;
                long unread = chat.lastSeq() - contacts.readPosition(chat.id(), self).orElse(0L);
                ProfilePane.Item item;
                if (chat.group()) {
                    item = ProfilePane.Item.icon(ITEM_OPEN + chat.id(), "users", chat.name(),
                            I18n.get(Keys.CONTACTS_MEMBERS, chat.members().size()), ProfilePane.Tone.NORMAL);
                } else {
                    Who other = chat.members().stream().filter(who -> !who.party().equals(self)).findFirst().orElseThrow();
                    item = ProfilePane.Item.face(ITEM_OPEN + chat.id(), ContactLook.face(other), ContactLook.name(other),
                            ContactLook.caption(other));
                }
                items.add(unread > 0 ? item.withBadge(String.valueOf(unread)) : item);
            }
            for (Request request : contacts.started()) {
                // 两方在申请里的先后是服务端排的:她是哪一方都算,列的是另一方
                if (!request.code().equals("contacts")) continue;
                Who other = request.subject().party().equals(self) ? request.object()
                        : request.object().party().equals(self) ? request.subject() : null;
                if (other == null) continue;
                items.add(ProfilePane.Item.face(null, ContactLook.face(other), ContactLook.name(other),
                        I18n.get(Keys.CONTACTS_NOT_ACCEPTED)).withTone(ProfilePane.Tone.FAINT));
            }
        }
        items.add(ProfilePane.Item.icon(ITEM_ADD, "plus", I18n.get(Keys.CONTACTS_ADD), null, ProfilePane.Tone.ADD));
        return new ProfilePane.Group(I18n.get(Keys.CONTACTS_SECTION_CONTACTS), items, null);
    }

    private ProfilePane.Listener paneEvents(Conversation c) {
        UUID her = Conversations.instance().soloOf(c);
        return new ProfilePane.Listener() {
            @Override
            public void close() {
                setPane(false);
            }

            @Override
            public void edit() {
                herActions.edit(her);
            }

            @Override
            public void pickModel(String choiceId) {
                ClientCompanions.getOrCreate(her).bind(Slot.PROVIDER, choiceId);
            }

            @Override
            public void pickPersona(String choiceId) {
                ClientCompanions.getOrCreate(her).bind(Slot.PERSONA, choiceId);
            }

            @Override
            public void voice() {
                host.openVoiceSettings();
            }

            @Override
            public void permissions() {
                host.openPermissionSettings();
            }

            @Override
            public void item(String id, int x, int y) {
                if (records.click(her, id)) return;
                if (id.equals(ITEM_ADD)) actions.addContact(her);
                else if (id.startsWith(ITEM_OPEN)) host.openRoom(id.substring(ITEM_OPEN.length()));
                else if (id.startsWith(ITEM_OPTION)) herActions.option(her, id.substring(ITEM_OPTION.length()), x, y);
                else if (id.equals(ITEM_BACKPACK)) BodyActions.backpack(her);
                else if (id.equals(ITEM_ONLINE)) {
                    if (ConversationStatuses.online(her)) BodyActions.offline(her);
                    else BodyActions.online(her);
                }
            }
        };
    }

    // ---- 翻译:一段聊天的资料面板 ----

    private static final String ITEM_MEMBER = "member:", ITEM_INVITE = "invite", ITEM_BRING = "bring", ITEM_MODE = "mode:",
            ITEM_APPROVAL = "approval", ITEM_LEAVE = "leave", ITEM_DISSOLVE = "dissolve", ITEM_REMOVE = "remove-contact";

    private ProfilePane.Model roomPane(Chat room) {
        ClientContacts contacts = contacts();
        Avatar.Model avatar = ContactLook.avatar(room, contacts.working(room.id()));
        String close = I18n.get(ModLanguageData.Keys.PANE_CLOSE);
        if (room.group()) {
            boolean owner = ContactLook.isMe(room.owner());
            return new ProfilePane.Model(room.id(), avatar, room.name(), I18n.get(Keys.CONTACTS_MEMBERS, room.members().size()),
                    groupGroups(contacts, room, owner), close, owner ? I18n.get(Keys.CONTACTS_RENAME_TITLE) : null);
        }
        ProfilePane.Group leave = new ProfilePane.Group(null, List.of(ProfilePane.Item.icon(ITEM_REMOVE, "x",
                I18n.get(Keys.CONTACTS_REMOVE), null, ProfilePane.Tone.DANGER)), null);
        if (room.member()) {
            Who peer = ContactLook.peer(room);
            String note = peer.ownerName().isBlank() ? I18n.get(Keys.CONTACTS_DIRECT_NOTE_NO_OWNER, ContactLook.name(peer))
                    : I18n.get(Keys.CONTACTS_DIRECT_NOTE, ContactLook.name(peer), peer.ownerName());
            return new ProfilePane.Model(room.id(), avatar, ContactLook.name(peer), ContactLook.caption(peer),
                    List.of(new ProfilePane.Group(null, List.of(), note), leave), close, null);
        }
        // 只是看着的两方聊天:两位各一行,说明为什么看得到
        List<ProfilePane.Item> two = new ArrayList<>();
        for (Who who : room.members()) two.add(ProfilePane.Item.face(null, ContactLook.face(who), ContactLook.name(who), ContactLook.caption(who)));
        Who ours = room.members().stream().filter(ContactLook::mine).findFirst().orElse(room.members().get(0));
        return new ProfilePane.Model(room.id(), avatar, ContactLook.title(room), I18n.get(Keys.CONTACTS_SECTION_CONTACTS),
                List.of(new ProfilePane.Group(null, two, I18n.get(Keys.CONTACTS_WATCHING_NOTE, ContactLook.name(ours))), leave),
                close, null);
    }

    /** 群的各组:成员(连同邀请中的、"邀请"与"带同伴")、没人被点名时谁回、入群要不要审批、退群与解散。只有群主改得了设置。 */
    private List<ProfilePane.Group> groupGroups(ClientContacts contacts, Chat room, boolean owner) {
        List<ProfilePane.Item> members = new ArrayList<>();
        for (Who who : room.members()) {
            boolean chief = who.party().equals(room.owner().party());
            ProfilePane.Item item = ProfilePane.Item.face(null, ContactLook.face(who), ContactLook.name(who),
                    chief ? I18n.get(Keys.CONTACTS_GROUP_OWNER) : ContactLook.caption(who));
            // 能对他做点什么的才有"更多":自己的同伴(带她出去),或者自己是群主时的别人
            boolean can = !ContactLook.isMe(who) && (owner || ContactLook.mine(who));
            members.add(can ? ProfilePane.Item.face(ITEM_MEMBER + who.party().id(), item.face(), item.title(), item.value()).withMore()
                    : item);
        }
        for (Request request : contacts.started()) {
            if (!room.id().equals(request.chat())) continue;
            // 还没进来的:被邀请的人在等他自己点头,要带进来的同伴在等群主审批
            members.add(ProfilePane.Item.face(null, ContactLook.face(request.subject()), ContactLook.name(request.subject()),
                    I18n.get(request.code().equals("invite") ? Keys.CONTACTS_INVITED : Keys.CONTACTS_AWAITS_APPROVAL))
                    .withTone(ProfilePane.Tone.FAINT));
        }
        members.add(ProfilePane.Item.icon(ITEM_INVITE, "plus", I18n.get(Keys.CONTACTS_INVITE), I18n.get(Keys.CONTACTS_INVITE_SUB),
                ProfilePane.Tone.ADD));
        members.add(ProfilePane.Item.icon(ITEM_BRING, "plus", I18n.get(Keys.CONTACTS_BRING), I18n.get(Keys.CONTACTS_BRING_SUB),
                ProfilePane.Tone.ADD));

        ContactData.Responder responder = room.responder();
        String mode = responder == null ? "everyone" : responder.mode();
        String lead = responder == null || responder.lead() == null ? null : room.members().stream()
                .filter(who -> who.party().id().equals(responder.lead())).map(ContactLook::name).findFirst().orElse(null);
        String leadLine = lead == null ? I18n.get(Keys.CONTACTS_MODE_LEAD_PICK) : I18n.get(Keys.CONTACTS_MODE_LEAD_SUB, lead);
        List<ProfilePane.Item> who = new ArrayList<>();
        if (owner) {
            who.add(ProfilePane.Item.radio(ITEM_MODE + "everyone", mode.equals("everyone"), I18n.get(Keys.CONTACTS_MODE_EVERYONE),
                    I18n.get(Keys.CONTACTS_MODE_EVERYONE_SUB)));
            who.add(ProfilePane.Item.radio(ITEM_MODE + "lead", mode.equals("lead"), I18n.get(Keys.CONTACTS_MODE_LEAD), leadLine));
            who.add(ProfilePane.Item.radio(ITEM_MODE + "mentions", mode.equals("mentions"), I18n.get(Keys.CONTACTS_MODE_MENTIONS),
                    I18n.get(Keys.CONTACTS_MODE_MENTIONS_SUB)));
        } else {
            who.add(switch (mode) {
                case "lead" -> ProfilePane.Item.readout(I18n.get(Keys.CONTACTS_MODE_LEAD), leadLine, null);
                case "mentions" -> ProfilePane.Item.readout(I18n.get(Keys.CONTACTS_MODE_MENTIONS), I18n.get(Keys.CONTACTS_MODE_MENTIONS_SUB), null);
                default -> ProfilePane.Item.readout(I18n.get(Keys.CONTACTS_MODE_EVERYONE), I18n.get(Keys.CONTACTS_MODE_EVERYONE_SUB), null);
            });
        }
        String approves = owner ? I18n.get(Keys.CONTACTS_APPROVAL_YOU) : I18n.get(Keys.CONTACTS_APPROVAL_OWNER, ContactLook.name(room.owner()));
        ProfilePane.Item approval = owner ? ProfilePane.Item.toggle(ITEM_APPROVAL, room.approval(), I18n.get(Keys.CONTACTS_APPROVAL), approves)
                : ProfilePane.Item.readout(I18n.get(Keys.CONTACTS_APPROVAL), approves,
                        I18n.get(room.approval() ? Keys.CONTACTS_ON : Keys.CONTACTS_OFF));
        List<ProfilePane.Item> out = new ArrayList<>();
        out.add(ProfilePane.Item.icon(ITEM_LEAVE, "out", I18n.get(Keys.CONTACTS_LEAVE), null, ProfilePane.Tone.DANGER));
        if (owner) out.add(ProfilePane.Item.icon(ITEM_DISSOLVE, "trash", I18n.get(Keys.CONTACTS_DISSOLVE), null, ProfilePane.Tone.DANGER));
        return List.of(new ProfilePane.Group(I18n.get(Keys.CONTACTS_MEMBERS_TITLE), members, null),
                new ProfilePane.Group(I18n.get(Keys.CONTACTS_MODE_TITLE), who, null),
                new ProfilePane.Group(null, List.of(approval), null),
                new ProfilePane.Group(null, out, null));
    }

    private ProfilePane.Listener roomEvents(Chat room) {
        return new ProfilePane.Listener() {
            @Override
            public void close() {
                setPane(false);
            }

            @Override
            public void pickModel(String choiceId) {
            }

            @Override
            public void voice() {
            }

            @Override
            public void permissions() {
            }

            @Override
            public void edit() {
                actions.rename(room.id());
            }

            @Override
            public void item(String id, int x, int y) {
                switch (id) {
                    case ITEM_INVITE -> actions.invite(room.id());
                    case ITEM_BRING -> actions.bring(room.id());
                    case ITEM_APPROVAL -> actions.approval(room.id(), !room.approval());
                    case ITEM_LEAVE -> actions.leave(room.id(), room.name());
                    case ITEM_DISSOLVE -> actions.dissolve(room.id(), room.name());
                    case ITEM_REMOVE -> actions.removeContact(room.id(), ContactLook.title(room));
                    default -> {
                        if (id.startsWith(ITEM_MODE)) actions.responder(room.id(), id.substring(ITEM_MODE.length()), x, y);
                        else more(id, x + ProfilePane.WIDTH - 14, y);   // 成员那一行:点哪儿都是开它的菜单
                    }
                }
            }

            @Override
            public void more(String id, int x, int y) {
                if (!id.startsWith(ITEM_MEMBER)) return;
                String party = id.substring(ITEM_MEMBER.length());
                room.members().stream().filter(who -> who.party().id().equals(party)).findFirst()
                        .ifPresent(who -> actions.memberMenu(room.id(), who, x, y));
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

    private List<ClientLibraries.Persona> personas = List.of();
    private long personasVersion = -1;

    private List<ClientLibraries.Persona> personas() {
        long version = ClientCompanions.library().version(LibraryDesk.PERSONA);
        if (version != personasVersion) {
            personasVersion = version;
            personas = ClientLibraries.personasInUse();
        }
        return personas;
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
