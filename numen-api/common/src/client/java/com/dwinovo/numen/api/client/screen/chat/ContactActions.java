package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.client.agent.ClientContacts;
import com.dwinovo.numen.api.client.agent.ContactData;
import com.dwinovo.numen.api.client.agent.ContactData.Chat;
import com.dwinovo.numen.api.client.agent.ContactData.Who;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.hud.NumenHudToasts;
import com.dwinovo.numen.api.client.screen.PopupMenu;
import com.dwinovo.numen.api.client.seat.ClientSeats;
import com.dwinovo.numen.api.client.ui.NumenToasts;
import com.dwinovo.numen.api.client.ui.widget.ConfirmDialog;
import com.dwinovo.numen.api.client.ui.widget.PickerBox;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.social.Party;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * 联系人、群、申请上主人能做的每一件事,点下去之后发生什么:开哪张菜单、哪个选择框、要不要先确认,然后向服务端发哪个请求。
 * 能不能做一律是服务端判,这里不预判;被拒绝的把原因按代码读成一句话,弹一条提示。状态不在这里改——请求成了,
 * 服务端推来的变化自己会换进镜像({@link ClientContacts})。
 *
 * <p>菜单、选择框、确认卡都开在屏幕的浮层上({@link Host#overlay})。
 */
public final class ContactActions {

    /** 屏幕给的东西。 */
    public interface Host {
        /** 屏幕级的浮层根。 */
        UiRoot overlay();

        /** 面板的外框:暗幕与居中的卡按它摆。 */
        int left();

        int top();

        int panelW();

        int panelH();

        Font font();

        /** 面板换成对着这段聊天。 */
        void openRoom(String chat);

        /** 面板对着的那段聊天没了:回到她的记录。 */
        void leaveRoom();

        /** 开"新同伴"那一页。 */
        void summon();

        /** 浮层要开了:背景上的真输入框交出键盘(与确认卡开时同一件事)。 */
        void yieldKeyboard();
    }

    private final Host host;
    private PopupMenu menu;
    private final ConfirmDialog confirm = new ConfirmDialog();

    public ContactActions(Host host) {
        this.host = host;
    }

    private static ClientContacts contacts() {
        return ClientSeats.contacts();
    }

    // ---- 左栏底下的"新建" ----

    /** "新建"的菜单:新同伴、新群;贴着那一行往上开。 */
    public void newMenu(int x, int y) {
        menu(List.of(new PopupMenu.Item("person", I18n.get(Keys.SIDE_NEW_COMPANION), false, host::summon),
                new PopupMenu.Item("users", I18n.get(Keys.CONTACTS_NEW_GROUP), false, this::newGroup)), x, y - 44);
    }

    /** 新群:填一个名字就建,建好面板对着它。 */
    public void newGroup() {
        typeName(I18n.get(Keys.CONTACTS_NEW_GROUP), I18n.get(Keys.CONTACTS_NEW_GROUP_HINT),
                name -> I18n.get(Keys.CONTACTS_NEW_GROUP_CREATE, name),
                name -> contacts().createGroup(name).whenComplete((chat, error) -> onMain(() -> {
                    if (error != null) refused(error);
                    else contacts().listChats().whenComplete((done, ignored) -> onMain(() -> host.openRoom(chat)));
                })));
    }

    // ---- 她的联系人 ----

    /** 替她加一个联系人:挑一位此刻在线的,或者填一个名字(服务端按名字认是哪一方)。 */
    public void addContact(UUID her) {
        String herName = NumenRoster.instance().name(her);
        pickSomeone(I18n.get(Keys.CONTACTS_ADD_TITLE, herName == null ? "" : herName), I18n.get(Keys.CONTACTS_ADD_HINT), her, true,
                who -> contacts().contact(her, who.party()).whenComplete((pending, error) -> onMain(() -> {
                    if (error != null) refused(error);
                    else told(pending, I18n.get(Keys.CONTACTS_ADDED, ContactLook.name(who)));
                })));
    }

    // ---- 群 ----

    /** 拉一位玩家进群。 */
    public void invite(String chat) {
        pickSomeone(I18n.get(Keys.CONTACTS_INVITE_TITLE), I18n.get(Keys.CONTACTS_INVITE_HINT), null, false, who -> {
            if (who.party().isCompanion()) {
                warn(I18n.get(Keys.CONTACTS_INVITE_NOT_PLAYER, ContactLook.name(who)));
                return;
            }
            contacts().invite(chat, who.id()).whenComplete((pending, error) -> onMain(() -> {
                if (error != null) refused(error);
                else told(pending, I18n.get(Keys.CONTACTS_JOINED, ContactLook.name(who)));
            }));
        });
    }

    /** 带自己的一只同伴进群:列的是还不在这个群里的那几只。 */
    public void bring(String chat) {
        Chat room = contacts().chat(chat).orElse(null);
        if (room == null) return;
        List<PickerBox.Item> mine = new ArrayList<>();
        for (NumenRoster.Entry entry : NumenRoster.instance().entries()) {
            boolean inside = room.members().stream().anyMatch(m -> m.party().equals(Party.companion(entry.uuid().toString())));
            if (!inside) mine.add(new PickerBox.Item(entry.uuid().toString(), entry.name(), "", List.of(), false));
        }
        picker(new PickerBox.Labels(I18n.get(Keys.CONTACTS_BRING_TITLE), I18n.get(Keys.CONTACTS_BRING_HINT),
                        I18n.get(Keys.RAIL_SEARCH), keys(), q -> I18n.get(Keys.CONTACTS_BRING_NONE)),
                q -> List.of(new PickerBox.Section("", mine.stream()
                        .filter(item -> item.title().toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))).toList())),
                null, item -> contacts().bring(chat, UUID.fromString(item.id())).whenComplete((pending, error) -> onMain(() -> {
                    if (error != null) refused(error);
                    else told(pending, I18n.get(Keys.CONTACTS_JOINED, item.title()));
                })));
    }

    /** 没人被点名时谁回:换成全体或谁也不;换成"领头的一只"先挑是哪只。 */
    public void responder(String chat, String mode, int x, int y) {
        Chat room = contacts().chat(chat).orElse(null);
        if (room == null) return;
        if (!mode.equals("lead")) {
            settings(chat, null, new ContactData.Responder(mode, null), null);
            return;
        }
        List<PopupMenu.Item> items = new ArrayList<>();
        for (Who who : room.members()) {
            if (who.party().isCompanion()) {
                items.add(new PopupMenu.Item(null, ContactLook.name(who), false,
                        () -> settings(chat, null, new ContactData.Responder("lead", who.party().id()), null)));
            }
        }
        if (items.isEmpty()) warn(I18n.get(Keys.CONTACTS_LEAD_NONE));
        else menu(items, x, y);
    }

    public void approval(String chat, boolean on) {
        settings(chat, null, null, on);
    }

    /** 改群名。 */
    public void rename(String chat) {
        typeName(I18n.get(Keys.CONTACTS_RENAME_TITLE), I18n.get(Keys.CONTACTS_RENAME_HINT),
                name -> I18n.get(Keys.CONTACTS_RENAME_USE, name), name -> settings(chat, name, null, null));
    }

    private void settings(String chat, String name, ContactData.Responder responder, Boolean approval) {
        watch(contacts().settings(chat, name, responder, approval));
    }

    /** 成员那一行的"更多":自己的同伴是带她出去;群主对别人是转让(只对人)与移出。 */
    public void memberMenu(String chat, Who who, int x, int y) {
        String name = ContactLook.name(who);
        List<PopupMenu.Item> items = new ArrayList<>();
        if (ContactLook.mine(who)) {
            items.add(new PopupMenu.Item("out", I18n.get(Keys.CONTACTS_TAKE_OUT, name), false,
                    () -> watch(contacts().removeFromGroup(chat, who.party()))));
        } else {
            if (!who.party().isCompanion()) {
                items.add(new PopupMenu.Item("crown", I18n.get(Keys.CONTACTS_MAKE_OWNER), false,
                        () -> watch(contacts().transfer(chat, who.id()))));
                items.add(PopupMenu.SEPARATOR);
            }
            items.add(new PopupMenu.Item("x", I18n.get(Keys.CONTACTS_REMOVE_MEMBER), true,
                    () -> watch(contacts().removeFromGroup(chat, who.party()))));
        }
        menu(items, x - 112, y);
    }

    public void leave(String chat, String groupName) {
        confirm(I18n.get(Keys.CONTACTS_LEAVE_TITLE, groupName), I18n.get(Keys.CONTACTS_LEAVE_WARNING),
                I18n.get(Keys.CONTACTS_LEAVE), () -> gone(contacts().leave(chat)));
    }

    public void dissolve(String chat, String groupName) {
        confirm(I18n.get(Keys.CONTACTS_DISSOLVE_TITLE, groupName), I18n.get(Keys.CONTACTS_DISSOLVE_WARNING),
                I18n.get(Keys.CONTACTS_DISSOLVE), () -> gone(contacts().dissolve(chat)));
    }

    /** 撤掉一个联系人(两方的聊天连同它的消息)。 */
    public void removeContact(String chat, String title) {
        confirm(I18n.get(Keys.CONTACTS_REMOVE_TITLE, title), I18n.get(Keys.CONTACTS_REMOVE_WARNING),
                I18n.get(Keys.CONTACTS_REMOVE), () -> gone(contacts().removeContact(chat)));
    }

    // ---- 拒绝与提示 ----

    /** 一个请求没成:被服务端拒绝的按原因代码说一句,别的(断线、超时)说一句没连上。 */
    public void refused(Throwable error) {
        Optional<String> reason = ClientContacts.refusal(error);
        if (reason.isEmpty()) {
            warn(I18n.get(Keys.CONTACTS_FAILED));
            return;
        }
        String key = Keys.CONTACTS_REFUSED + reason.get().toLowerCase(Locale.ROOT);
        warn(net.minecraft.locale.Language.getInstance().has(key) ? I18n.get(key) : I18n.get(Keys.CONTACTS_REFUSED_OTHER, reason.get()));
    }

    private static void warn(String text) {
        NumenHudToasts.push(NumenToasts.Severity.WARN, text);
    }

    /** 一件要别人点头的事发出去了:还在等就说在等,当场成了说成了。 */
    private static void told(Optional<ContactData.Request> pending, String done) {
        NumenHudToasts.push(NumenToasts.Severity.INFO, pending.isPresent() ? I18n.get(Keys.CONTACTS_REQUEST_SENT) : done);
    }

    private void watch(CompletableFuture<?> sent) {
        sent.whenComplete((done, error) -> {
            if (error != null) onMain(() -> refused(error));
        });
    }

    /** 这段聊天要没了(退群、解散、撤联系人):成了就不再对着它。 */
    private void gone(CompletableFuture<?> sent) {
        sent.whenComplete((done, error) -> onMain(() -> {
            if (error != null) refused(error);
            else host.leaveRoom();
        }));
    }

    private static void onMain(Runnable run) {
        Minecraft.getInstance().execute(run);
    }

    // ---- 浮层 ----

    private void menu(List<PopupMenu.Item> items, int x, int y) {
        if (menu == null) menu = new PopupMenu(host.font());
        menu.open(host.overlay(), items, x, y, x + 124 < host.left() + host.panelW());
    }

    private void confirm(String message, String detail, String label, Runnable run) {
        host.yieldKeyboard();
        confirm.open(host.overlay(), host.left(), host.top(), host.panelW(), host.panelH(), message, detail,
                I18n.get(Keys.GUI_SETTINGS_CANCEL), label, run);
    }

    private static List<String> keys() {
        return List.of(I18n.get(Keys.GUI_PROVIDERS_PICK_KEY_MOVE), I18n.get(Keys.GUI_PROVIDERS_PICK_KEY_ENTER),
                I18n.get(Keys.GUI_PROVIDERS_PICK_KEY_ESC));
    }

    /** 开一个选择框。每次开都是新的一个:它的搜索框是挂在屏幕上的真输入框,屏幕重建时旧的就不在了。 */
    private PickerBox picker(PickerBox.Labels labels, PickerBox.Source source, PickerBox.FreeEntry free, Consumer<PickerBox.Item> pick) {
        host.yieldKeyboard();
        PickerBox box = new PickerBox();
        box.open(host.overlay(), host.left(), host.top(), host.panelW(), host.panelH(), labels, null, source, free, pick);
        return box;
    }

    /** 填一个名字:选择框只留手填的那一行,回车就用。 */
    private void typeName(String title, String hint, java.util.function.UnaryOperator<String> use, Consumer<String> then) {
        picker(new PickerBox.Labels(title, hint, I18n.get(Keys.CONTACTS_NAME_PLACEHOLDER), keys(), q -> hint), q -> List.of(),
                new PickerBox.FreeEntry("", use, ""), item -> then.accept(item.id().strip()));
    }

    /**
     * 挑一方:此刻在线的玩家表里的名字,自己别的同伴(只在 {@code withMine} 时),或者手填一个名字。挑中的只是一个名字,
     * 再问服务端这个名字是哪一方(人,还是谁的同伴),认出来了交给 {@code then}。
     *
     * @param except 不列的那一只(替她加联系人时她自己);没有是 null
     */
    private void pickSomeone(String title, String hint, UUID except, boolean withMine, Consumer<Who> then) {
        picker(new PickerBox.Labels(title, hint, I18n.get(Keys.CONTACTS_NAME_PLACEHOLDER), keys(),
                        q -> I18n.get(Keys.CONTACTS_PICK_NO_MATCH, q)),
                q -> {
                    String lq = q.toLowerCase(Locale.ROOT);
                    List<PickerBox.Item> online = new ArrayList<>(), mine = new ArrayList<>();
                    var connection = Minecraft.getInstance().getConnection();
                    if (connection != null) {
                        for (var info : connection.getOnlinePlayers()) {
                            UUID id = info.getProfile().id();
                            String name = info.getProfile().name();
                            if (id.equals(ContactLook.myId()) || id.equals(except) || !name.toLowerCase(Locale.ROOT).contains(lq)) continue;
                            boolean own = NumenRoster.instance().entry(id) != null;
                            if (own && !withMine) continue;
                            (own ? mine : online).add(new PickerBox.Item(name, name, "", List.of(), false));
                        }
                    }
                    return List.of(new PickerBox.Section(I18n.get(Keys.CONTACTS_PICK_ONLINE), online),
                            new PickerBox.Section(I18n.get(Keys.CONTACTS_PICK_MINE), mine));
                },
                new PickerBox.FreeEntry(I18n.get(Keys.CONTACTS_PICK_BY_NAME), q -> I18n.get(Keys.CONTACTS_PICK_LOOK_UP, q), ""),
                item -> contacts().find(item.id()).whenComplete((found, error) -> onMain(() -> {
                    if (error != null) {
                        refused(error);
                        return;
                    }
                    Optional<Who> who = found.stream().filter(one -> !one.party().equals(ContactLook.me())
                            && (except == null || !one.party().id().equals(except.toString()))).findFirst();
                    if (who.isEmpty()) warn(I18n.get(Keys.CONTACTS_PICK_UNKNOWN, item.id()));
                    else then.accept(who.get());
                })));
    }
}
