package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.conversation.Mentions;
import com.dwinovo.numen.api.client.agent.ClientContacts;
import com.dwinovo.numen.api.client.agent.ContactData.Chat;
import com.dwinovo.numen.api.client.agent.ContactData.Event;
import com.dwinovo.numen.api.client.agent.ContactData.Line;
import com.dwinovo.numen.api.client.agent.ContactData.Said;
import com.dwinovo.numen.api.client.agent.ContactData.Who;
import com.dwinovo.numen.api.client.command.Completion;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.screen.settings.HostThemeColors;
import com.dwinovo.numen.api.client.seat.ClientSeats;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.part.AskCards;
import com.dwinovo.numen.api.client.ui.part.transcript.Transcript;
import com.dwinovo.numen.api.client.ui.richtext.Doc;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.social.Party;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * 一段聊天(两方的,或群)在中间那一块里的样子:把服务端镜像过来的消息({@link ClientContacts})翻译成对话流零件
 * ({@link Transcript})要的块——一句话是一个气泡,成员进出是居中的一行,谁读到哪句谁的小脸贴在那句旁边,
 * 哪只同伴正为这段聊天忙着,末尾就有她的一行"在想"。
 *
 * <p>这里只读镜像,不改它:主人看到了哪(视图停在最底)报给服务端,更早的一页翻到顶才取。发消息、点名怎么写在 {@link #bar}。
 */
public final class RoomView implements CenterView {

    private static final int PAGE = 40;
    private static final String ME = "me";

    private final Font font;
    private final Supplier<String> chat;
    /** 发消息被拒绝时怎么告诉主人:原因代码。 */
    private final BiConsumer<String, Throwable> failed;
    private final Frame frame = new Frame(ClientPrefs::motion);
    private final Transcript part;
    /** 已经要过最新一页的聊天:取不回来的不每帧重要。 */
    private final Set<String> asked = new HashSet<>();
    /** 每段聊天上一次报给服务端的"看到哪"。 */
    private final Map<String, Long> reported = new HashMap<>();

    /**
     * @param chat   面板对着的聊天的编号
     * @param failed 一个请求没成:哪件事、为什么
     */
    public RoomView(Font font, Supplier<String> chat, BiConsumer<String, Throwable> failed) {
        this.font = font;
        this.chat = chat;
        this.failed = failed;
        this.part = new Transcript(new Transcript.Listener() {
            @Override
            public void say(String suggestion) {
            }

            @Override
            public void openSettings() {
            }

            /** 点链接走原版聊天那一套:看"聊天链接"选项、按需先弹确认框。 */
            @Override
            public void openLink(String url) {
                // 链接先过原版对不可信网址的那道校验(只认 http/https),过不了的和原版一样记一条错误、不打开
                java.net.URI uri;
                try {
                    uri = net.minecraft.Util.parseAndValidateUntrustedUri(url);
                } catch (java.net.URISyntaxException e) {
                    com.dwinovo.numen.api.Constants.LOG.error("Can't open url for {}", url, e);
                    return;
                }
                Minecraft.getInstance().screen.handleComponentClicked(net.minecraft.network.chat.Style.EMPTY
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent.OpenUrl(uri)));
            }

            @Override
            public void reachedTop() {
                ClientContacts contacts = ClientSeats.contacts();
                String id = chat.get();
                if (contacts != null && id != null && contacts.pageLoaded(id) && contacts.hasOlder(id)) contacts.loadPage(id, PAGE);
            }
        }, NO_CARDS, () -> null, HostThemeColors::current);
    }

    @Override
    public void reset() {
        part.reset();
        frame.forget();
        asked.clear();
    }

    @Override
    public void pinToBottom() {
        part.pinToBottom();
    }

    @Override
    public void scrollbarRight(int x) {
        part.scrollbarRight(x);
    }

    @Override
    public boolean mouseClicked(double mx, double my) {
        return part.click(frame, mx, my);
    }

    @Override
    public boolean mouseDragged(double mx, double my) {
        return part.dragged(mx, my);
    }

    @Override
    public boolean mouseReleased() {
        return part.released();
    }

    @Override
    public boolean mouseScrolled(double sy) {
        part.scroll(sy);
        return true;
    }

    @Override
    public void render(GuiGraphics g, int x, int y, int w, int h, int mouseX, int mouseY, int topInset) {
        ClientContacts contacts = ClientSeats.contacts();
        String id = chat.get();
        Chat room = contacts == null || id == null ? null : contacts.chat(id).orElse(null);
        if (room == null) return;
        if (!contacts.pageLoaded(id) && asked.add(id)) contacts.loadPage(id, PAGE);
        List<Line> lines = contacts.lines(id);
        // 看过 = 视图停在最底时的最后一条:只有他自己在里面的聊天才有"他看到哪"
        if (room.member() && part.pinned() && !lines.isEmpty()) {
            long last = lines.get(lines.size() - 1).seq();
            long mine = contacts.readPosition(id, ContactLook.me()).orElse(0L);
            if (last > mine && reported.getOrDefault(id, 0L) < last) {
                reported.put(id, last);
                contacts.markRead(id, last);
            }
        }
        frame.begin(new McDrawSurface(g, font), PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT),
                mouseX, mouseY, System.currentTimeMillis());
        part.render(frame, model(contacts, room, lines), x, y, w, h, topInset);
    }

    // ---- 翻译 ----

    private Transcript.Model model(ClientContacts contacts, Chat room, List<Line> lines) {
        // 多人的写法(每段话上面标名字与脸):群,和他只是看着的两方聊天
        boolean labelled = room.group() || !room.member();
        Map<Long, List<Transcript.Seen>> seen = seen(contacts, room, lines);
        Map<Party, Transcript.Speaker> speakers = new HashMap<>();
        List<Transcript.Block> out = new ArrayList<>();
        for (Line line : lines) {
            if (line instanceof Event event) {
                out.add(new Transcript.Notice(ContactLook.event(event)));
                continue;
            }
            Said said = (Said) line;
            Who author = said.author();
            boolean own = ContactLook.isMe(author);
            List<Transcript.Seen> marks = seen.getOrDefault(said.seq(), List.of());
            Doc body = body(room, said.text(), own);
            if (own) {
                out.add(new Transcript.Bubble(true, new Transcript.Speaker(ME, null, null), body, Transcript.Ink.ON_ACCENT,
                        Transcript.Fill.OWN, (int) said.seq(), said.text(), null, ContactLook.name(author), marks));
            } else {
                out.add(new Transcript.Bubble(false, speakers.computeIfAbsent(author.party(), k -> speaker(author, labelled)), body,
                        Transcript.Ink.TEXT, author.party().isCompanion() ? Transcript.Fill.HERS : Transcript.Fill.OUTLINE,
                        (int) said.seq(), said.text(), null, ContactLook.name(author), marks));
            }
        }
        // 正为这段聊天忙着的同伴:末尾各一行"在想"(主人看她的记录才看得到她想什么)
        for (UUID busy : contacts.working(room.id())) {
            Who who = room.members().stream().filter(m -> m.party().equals(Party.companion(busy.toString()))).findFirst().orElse(null);
            if (who == null) continue;
            // 这一行自己带着她的名字,不再另标;它也不并进她前面那段话里
            out.add(new Transcript.Process(new Transcript.Speaker("busy:" + busy, null, ContactLook.face(who)), "busy:" + busy,
                    new Transcript.Head(I18n.get(Keys.CONTACTS_THINKING, ContactLook.name(who)), true, "", false), List.of(), -1));
        }
        int entries = lines.isEmpty() ? 0 : (int) lines.get(lines.size() - 1).seq() + 1;
        Transcript.Welcome welcome = null;
        if (!room.group() && room.member()) {
            Who peer = ContactLook.peer(room);
            welcome = new Transcript.Welcome(room.id(), ContactLook.face(peer), false, ContactLook.name(peer),
                    ContactLook.caption(peer), List.of());
        }
        return new Transcript.Model(out, labelled, true, entries, lines.isEmpty() ? null : String.valueOf(lines.get(0).seq()),
                welcome, false, "", new Transcript.ClearedPictures(id -> false, ""));
    }

    private static Transcript.Speaker speaker(Who who, boolean labelled) {
        String key = (who.party().isCompanion() ? "c:" : "p:") + who.party().id();
        if (!labelled) return new Transcript.Speaker(key, null, ContactLook.face(who));
        String tag = ContactLook.tag(who);
        return new Transcript.Speaker(key, tag == null ? ContactLook.name(who) : ContactLook.name(who) + " §7" + tag,
                ContactLook.face(who));
    }

    /** 一句话的正文:点到的名字用强调色(主人自己的气泡本来就是强调色的底,那里改用粗体)。 */
    private static Doc body(Chat room, String text, boolean own) {
        List<Mentions.Span> spans = Mentions.spans(text, ContactLook.mentionable(room));
        if (spans.isEmpty()) return Doc.plain(text);
        List<Doc.Block> blocks = new ArrayList<>();
        List<Doc.Run> runs = new ArrayList<>();
        int at = 0;
        for (Mentions.Span span : spans) {
            at = plain(text, at, span.start(), runs, blocks);
            runs.add(new Doc.Run(text.substring(span.start(), span.end()), own ? Doc.BOLD : Doc.ACCENT, null));
            at = span.end();
        }
        plain(text, at, text.length(), runs, blocks);
        blocks.add(Doc.Para.of(runs));
        return new Doc(blocks);
    }

    /** {@code [from, to)} 这一截原样的字接进去:换行处另起一段。返回 {@code to}。 */
    private static int plain(String text, int from, int to, List<Doc.Run> runs, List<Doc.Block> blocks) {
        String[] parts = text.substring(from, to).split("\n", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                blocks.add(Doc.Para.of(List.copyOf(runs)));
                runs.clear();
            }
            if (!parts[i].isEmpty()) runs.add(Doc.Run.of(parts[i]));
        }
        return to;
    }

    /**
     * 谁读到哪句:每位成员(不含这位玩家自己)的小脸贴在他读到的最后那句话上。最新那句的作者不标——那句是他写的,自然读过。
     */
    private static Map<Long, List<Transcript.Seen>> seen(ClientContacts contacts, Chat room, List<Line> lines) {
        Map<Long, List<Transcript.Seen>> out = new HashMap<>();
        Said newest = null;
        for (int i = lines.size() - 1; i >= 0 && newest == null; i--) {
            if (lines.get(i) instanceof Said said) newest = said;
        }
        for (Who who : ContactLook.others(room)) {
            OptionalLong read = contacts.readPosition(room.id(), who.party());
            if (read.isEmpty()) continue;
            Said at = null;
            for (Line line : lines) {
                if (line.seq() > read.getAsLong()) break;
                if (line instanceof Said said) at = said;
            }
            if (at == null || (at == newest && at.author().party().equals(who.party()))) continue;
            out.computeIfAbsent(at.seq(), k -> new ArrayList<>())
                    .add(new Transcript.Seen(who.party().id(), ContactLook.face(who)));
        }
        return out;
    }

    // ---- 输入行 ----

    /** 这段聊天的输入行要的宿主:发出去是往这段聊天里说一句,{@code @} 补全是这段聊天里喊得到的各方。 */
    public ChatInputBar.Host bar() {
        return new ChatInputBar.Host() {
            @Override
            public boolean onSend(String text) {
                ClientContacts contacts = ClientSeats.contacts();
                Chat room = room();
                if (contacts == null || room == null) return false;
                contacts.send(room.id(), text, ContactLook.callsEveryone(room, text), ContactLook.called(room, text))
                        .whenComplete((seq, error) -> {
                            if (error != null) Minecraft.getInstance().execute(() -> failed.accept(room.id(), error));
                        });
                part.pinToBottom();
                return true;
            }

            @Override
            public void onAbort() {
            }

            @Override
            public boolean canAbort() {
                return false;
            }

            @Override
            public String hint() {
                Chat room = room();
                return I18n.get("numen.chat.hint", room == null ? "" : ContactLook.title(room));
            }

            @Override
            public com.dwinovo.numen.api.client.agent.CompanionView loop() {
                return null;
            }

            @Override
            public void onCommandReply(String reply) {
            }

            @Override
            public boolean commands() {
                return false;
            }

            @Override
            public List<Completion> complete(String text) {
                Chat room = room();
                int at = text.lastIndexOf('@');
                if (room == null || at < 0 || (at > 0 && !Character.isWhitespace(text.charAt(at - 1)))) return List.of();
                String typed = text.substring(at + 1).toLowerCase(java.util.Locale.ROOT);
                if (typed.chars().anyMatch(Character::isWhitespace)) return List.of();
                List<Completion> out = new ArrayList<>();
                if (room.group() && ContactLook.EVERYONE_WORD.startsWith(typed)) {
                    out.add(new Completion(text.substring(0, at) + Mentions.word(ContactLook.EVERYONE_WORD) + " ",
                            Mentions.word(ContactLook.EVERYONE_WORD), I18n.get(Keys.CONTACTS_EVERYONE_NOTE), true, false));
                }
                for (Who who : ContactLook.others(room)) {
                    if (who.name().isBlank() || !who.name().toLowerCase(java.util.Locale.ROOT).startsWith(typed)) continue;
                    out.add(new Completion(text.substring(0, at) + Mentions.word(who.name()) + " ", Mentions.word(who.name()),
                            ContactLook.caption(who), true, false));
                }
                return out;
            }

            @Override
            public String note(String text) {
                Chat room = room();
                return room == null ? null : whoAnswers(room, text);
            }

            @Override
            public String lastSent() {
                ClientContacts contacts = ClientSeats.contacts();
                Chat room = room();
                if (contacts == null || room == null) return null;
                List<Line> lines = contacts.lines(room.id());
                for (int i = lines.size() - 1; i >= 0; i--) {
                    if (lines.get(i) instanceof Said said && ContactLook.isMe(said.author())) return said.text();
                }
                return null;
            }
        };
    }

    private Chat room() {
        ClientContacts contacts = ClientSeats.contacts();
        String id = chat.get();
        return contacts == null || id == null ? null : contacts.chat(id).orElse(null);
    }

    /**
     * 这句话发出去哪些同伴会回,读成一句话;不是群(或群里没有同伴)是 null。规则与服务端叫醒的那一条相同:
     * 喊所有人是全体同伴;点了名是被点到的同伴;都没有时看群的设置(全体、领头的一只、谁也不)。
     */
    private static String whoAnswers(Chat room, String text) {
        if (!room.group()) return null;
        List<Who> companions = ContactLook.others(room).stream().filter(who -> who.party().isCompanion()).toList();
        if (companions.isEmpty()) return null;
        List<Who> woken;
        List<Party> called = ContactLook.called(room, text);
        if (ContactLook.callsEveryone(room, text)) {
            woken = companions;
        } else if (!called.isEmpty()) {
            woken = companions.stream().filter(who -> called.contains(who.party())).toList();
        } else {
            String mode = room.responder() == null ? "everyone" : room.responder().mode();
            woken = switch (mode) {
                case "lead" -> companions.stream().filter(who -> who.party().id().equals(room.responder().lead())).toList();
                case "mentions" -> List.of();
                default -> companions;
            };
        }
        if (woken.isEmpty()) return I18n.get(Keys.CONTACTS_ANSWERS_NOBODY);
        if (woken.size() == 1) return I18n.get(Keys.CONTACTS_ANSWERS_ONE, ContactLook.name(woken.get(0)));
        if (woken.size() == companions.size()) return I18n.get(Keys.CONTACTS_ANSWERS_EVERYONE);
        if (woken.size() == 2) return I18n.get(Keys.CONTACTS_ANSWERS_TWO, ContactLook.name(woken.get(0)), ContactLook.name(woken.get(1)));
        return I18n.get(Keys.CONTACTS_ANSWERS_SOME, woken.size());
    }

    /** 一段聊天里没有许可卡、提问卡:对话流零件要的那个面是空的。 */
    private static final AskCards.Listener NO_CARDS = new AskCards.Listener() {
        @Override public void deny(Object key, String reason) { }
        @Override public void allowAlways(Object key) { }
        @Override public void allowOnce(Object key) { }
        @Override public void pick(Object key, int option) { }
        @Override public void other(Object key, String text) { }
        @Override public void submit(Object key) { }
        @Override public void next(Object key) { }
        @Override public void decline(Object key) { }
        @Override public void back(Object key) { }
    };
}
