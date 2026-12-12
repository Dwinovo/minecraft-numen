package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.client.agent.ClientContacts;
import com.dwinovo.numen.api.client.agent.ContactData.Chat;
import com.dwinovo.numen.api.client.agent.ContactData.Request;
import com.dwinovo.numen.api.client.agent.ContactData.Side;
import com.dwinovo.numen.api.client.agent.ContactData.Who;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.seat.ClientSeats;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.part.Avatar;
import com.dwinovo.numen.api.client.ui.part.RequestsPage;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

/**
 * 申请页在中间那一块里的样子:服务端镜像过来的申请({@link ClientContacts})翻译成 {@link RequestsPage} 要的卡与行。
 * 一条申请读作什么(谁、要什么、为什么是这位玩家来点头)只在这里写。
 *
 * <p>不做乐观更新:点了同意或拒绝,卡先不接点击,等服务端答了才收成一行;服务端拒绝就原样留着,原因交给 {@code failed}。
 * 答过的卡在这一页开着的时候留着那一行,离开这一页再回来就没有了。
 */
public final class RequestsView implements CenterView {

    private final Font font;
    private final BiConsumer<String, Throwable> failed;
    private final Frame frame = new Frame(ClientPrefs::motion);
    private final RequestsPage part = new RequestsPage();
    /** 这一页开着期间见过的卡,按第一次见到的先后;答过的留着它收起的那一行。 */
    private final Map<String, RequestsPage.Card> cards = new LinkedHashMap<>();
    /** 主人在这一页答掉的卡:收成一行的样子。 */
    private final Map<String, RequestsPage.Card> settled = new LinkedHashMap<>();
    private final Set<String> busy = new HashSet<>();
    /** 每张卡问的是哪件事,读成一个短语(答过之后那一行用)。 */
    private final Map<String, String> what = new java.util.HashMap<>();

    /**
     * @param failed 一个请求没成:哪条申请、为什么
     */
    public RequestsView(Font font, BiConsumer<String, Throwable> failed) {
        this.font = font;
        this.failed = failed;
    }

    @Override
    public void reset() {
        part.reset();
        frame.forget();
        cards.clear();
        what.clear();
        settled.clear();
        busy.clear();
    }

    @Override
    public boolean mouseClicked(double mx, double my) {
        return frame.click(mx, my);
    }

    @Override
    public boolean mouseScrolled(double sy) {
        return frame.scroll(frame.mouseX(), frame.mouseY(), sy);
    }

    @Override
    public void render(GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, int topInset) {
        ClientContacts contacts = ClientSeats.contacts();
        if (contacts == null) return;
        frame.begin(new McDrawSurface(g, font), PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT),
                mouseX, mouseY, System.currentTimeMillis());
        part.render(frame, model(contacts), x, y, w, h, topInset, new RequestsPage.Listener() {
            @Override
            public void accept(String id) {
                answer(id, contacts.accept(id), RequestsPage.Outcome.ACCEPTED);
            }

            @Override
            public void decline(String id) {
                answer(id, contacts.decline(id), RequestsPage.Outcome.DECLINED);
            }

            @Override
            public void cancel(String id) {
                contacts.cancel(id).whenComplete((done, error) -> {
                    if (error != null) Minecraft.getInstance().execute(() -> failed.accept(id, error));
                });
            }
        });
    }

    private void answer(String id, CompletableFuture<?> sent, RequestsPage.Outcome outcome) {
        if (!busy.add(id)) return;
        sent.whenComplete((done, error) -> Minecraft.getInstance().execute(() -> {
            busy.remove(id);
            RequestsPage.Card card = cards.get(id);
            if (error != null) {
                failed.accept(id, error);
            } else if (card != null) {
                String said = I18n.get(outcome == RequestsPage.Outcome.ACCEPTED ? Keys.CONTACTS_SETTLED_YES : Keys.CONTACTS_SETTLED_NO,
                        what.getOrDefault(id, card.title()));
                settled.put(id, new RequestsPage.Card(id, card.avatar(), card.title(), card.detail(), outcome, said, false));
            }
        }));
    }

    // ---- 翻译 ----

    private RequestsPage.Model model(ClientContacts contacts) {
        Set<String> waiting = new HashSet<>();
        for (Request request : contacts.awaiting()) {
            waiting.add(request.id());
            if (settled.containsKey(request.id())) continue;
            what.put(request.id(), what(contacts, request));
            cards.put(request.id(), new RequestsPage.Card(request.id(), avatar(request), title(contacts, request),
                    detail(request), RequestsPage.Outcome.PENDING, null, busy.contains(request.id())));
        }
        // 不在等了、也不是主人在这一页答掉的(别处成了、对方撤了):这张卡没有了
        cards.keySet().removeIf(id -> !waiting.contains(id) && !settled.containsKey(id) && !busy.contains(id));
        List<RequestsPage.Card> awaiting = new ArrayList<>();
        for (Map.Entry<String, RequestsPage.Card> one : cards.entrySet()) {
            awaiting.add(settled.getOrDefault(one.getKey(), one.getValue()));
        }
        List<RequestsPage.Sent> sent = new ArrayList<>();
        for (Request request : contacts.started()) {
            sent.add(new RequestsPage.Sent(request.id(), avatar(request), title(contacts, request), waitingFor(request)));
        }
        return new RequestsPage.Model(I18n.get(Keys.CONTACTS_AWAITING_TITLE), awaiting, I18n.get(Keys.CONTACTS_SENT_TITLE), sent,
                I18n.get(Keys.CONTACTS_ACCEPT), I18n.get(Keys.CONTACTS_DECLINE), I18n.get(Keys.CONTACTS_CANCEL),
                I18n.get(Keys.CONTACTS_REQUESTS_NONE), I18n.get(Keys.CONTACTS_REQUESTS_NONE_DETAIL));
    }

    /**
     * 加联系人的申请里的两方。服务端存的时候把两方排成固定的先后(同一对只有一种写法),所以哪一方是谁不看先后,看它们是什么:
     * 这位玩家自己在里面,另一方就是要加他的那只同伴;否则由他点头的那一方({@code remaining} 里他的同伴)是 {@code mine},另一方是 {@code other}。
     */
    private record Pair(Who other, Who mine, boolean me) {

        static Pair of(Request request) {
            Who a = request.subject(), b = request.object();
            if (ContactLook.isMe(a)) return new Pair(b, a, true);
            if (ContactLook.isMe(b)) return new Pair(a, b, true);
            boolean decideA = request.remaining().stream().anyMatch(side -> side.type().equals("companion")
                    && side.id().equals(a.party().id()) && ContactLook.mine(a));
            boolean aIsMine = decideA || (ContactLook.mine(a) && !ContactLook.mine(b));
            return aIsMine ? new Pair(b, a, false) : new Pair(a, b, false);
        }
    }

    private static boolean aboutMe(Request request) {
        return request.code().equals("contacts") && Pair.of(request).me();
    }

    private static boolean invitesMe(Request request) {
        return request.code().equals("invite") && ContactLook.isMe(request.subject());
    }

    private static Avatar.Model avatar(Request request) {
        List<Avatar.Face> faces = new ArrayList<>();
        if (invitesMe(request)) {
            faces.add(ContactLook.face(request.initiator()));
        } else if (request.code().equals("contacts")) {
            Pair pair = Pair.of(request);
            faces.add(ContactLook.face(pair.other()));
            if (!pair.me()) faces.add(ContactLook.face(pair.mine()));
        } else {
            faces.add(ContactLook.face(request.subject()));
        }
        return new Avatar.Model(faces, faces.size() > 1, true, false, false, Avatar.Dot.NONE);
    }

    private static String group(ClientContacts contacts, Request request) {
        if (!request.chatName().isBlank()) return request.chatName();
        return contacts.chat(request.chat()).map(Chat::name).filter(name -> !name.isBlank())
                .orElse(I18n.get(Keys.CONTACTS_A_GROUP));
    }

    /** 一条申请的那一句:谁和谁、谁进哪个群。 */
    public static String title(ClientContacts contacts, Request request) {
        String subject = ContactLook.name(request.subject());
        return switch (request.code()) {
            case "contacts" -> {
                Pair pair = Pair.of(request);
                yield pair.me() ? I18n.get(Keys.CONTACTS_REQ_CONTACT_ME, ContactLook.name(pair.other()))
                        : I18n.get(Keys.CONTACTS_PAIR, ContactLook.name(pair.other()), ContactLook.name(pair.mine()));
            }
            case "invite" -> invitesMe(request) ? I18n.get(Keys.CONTACTS_REQ_JOIN, group(contacts, request))
                    : I18n.get(Keys.CONTACTS_REQ_TO_GROUP, subject, group(contacts, request));
            default -> I18n.get(Keys.CONTACTS_REQ_TO_GROUP, subject, group(contacts, request));
        };
    }

    /** 这条申请问的那件事,读成一个短语:"已同意:…""已拒绝:…""新申请:…"后面接的就是它。 */
    public static String what(ClientContacts contacts, Request request) {
        if (request.code().equals("contacts") && Pair.of(request).me()) {
            return I18n.get(Keys.CONTACTS_REQ_CONTACT_ME_WHAT, ContactLook.name(Pair.of(request).other()));
        }
        return invitesMe(request) ? I18n.get(Keys.CONTACTS_REQ_JOIN_WHAT, group(contacts, request)) : title(contacts, request);
    }

    /** 卡上的说明:谁发起的,为什么是这位玩家来点头。 */
    private static String detail(Request request) {
        String by = ContactLook.name(request.initiator()), subject = ContactLook.name(request.subject());
        boolean mine = ContactLook.isMe(request.initiator());
        return switch (request.code()) {
            case "contacts" -> {
                Pair pair = Pair.of(request);
                String other = ContactLook.name(pair.other()), own = ContactLook.name(pair.mine());
                yield pair.me() ? I18n.get(Keys.CONTACTS_REQ_CONTACT_ME_DETAIL, by, other)
                        : mine ? I18n.get(Keys.CONTACTS_REQ_CONTACT_OWN_DETAIL, other, own)
                        : I18n.get(Keys.CONTACTS_REQ_CONTACT_HER_DETAIL, by, other, own);
            }
            case "invite" -> invitesMe(request) ? I18n.get(Keys.CONTACTS_REQ_JOIN_DETAIL, by)
                    : I18n.get(Keys.CONTACTS_REQ_INVITE_APPROVE, by, subject);
            default -> mine ? I18n.get(Keys.CONTACTS_REQ_BRING_OWN, subject)
                    : I18n.get(Keys.CONTACTS_REQ_BRING_APPROVE, by, subject);
        };
    }

    /** 发出去的那一行下面:还在等谁。 */
    private static String waitingFor(Request request) {
        String who = request.remaining().stream().map(RequestsView::decider).collect(Collectors.joining(", "));
        return I18n.get(Keys.CONTACTS_WAITING_FOR, who);
    }

    /** 一边由谁点头:人是他自己,同伴是她的主人,群是群主。 */
    private static String decider(Side side) {
        return switch (side.type()) {
            case "group" -> I18n.get(Keys.CONTACTS_SIDE_GROUP);
            case "companion" -> I18n.get(Keys.CONTACTS_SIDE_COMPANION, side.name().isBlank() ? I18n.get(Keys.CONTACTS_SOMEONE) : side.name());
            default -> side.name().isBlank() ? I18n.get(Keys.CONTACTS_SOMEONE) : side.name();
        };
    }
}
