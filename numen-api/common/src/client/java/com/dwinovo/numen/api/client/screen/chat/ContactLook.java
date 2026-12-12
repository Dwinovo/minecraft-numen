package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.agent.conversation.Mentions;
import com.dwinovo.numen.api.client.agent.ClientContacts;
import com.dwinovo.numen.api.client.agent.ContactData.Chat;
import com.dwinovo.numen.api.client.agent.ContactData.Event;
import com.dwinovo.numen.api.client.agent.ContactData.Line;
import com.dwinovo.numen.api.client.agent.ContactData.Said;
import com.dwinovo.numen.api.client.agent.ContactData.Who;
import com.dwinovo.numen.api.client.agent.ConversationStatus;
import com.dwinovo.numen.api.client.agent.ConversationStatuses;
import com.dwinovo.numen.api.client.agent.Conversations;
import com.dwinovo.numen.api.client.agent.KnownSkins;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.skin.CompanionFace;
import com.dwinovo.numen.api.client.ui.HeadMotion;
import com.dwinovo.numen.api.client.ui.HeadPainter;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.McHeadSkin;
import com.dwinovo.numen.api.client.ui.part.Avatar;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.social.Party;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 聊天、群与各方在面板上怎么称呼、长什么脸——只在这一处定,左栏、名字胶囊、资料面板、对话流、申请页用的是同一份:
 * 一方的名字与一句身份("玩家"、"你的同伴"、"某某的同伴")、一段聊天的名字与头像、一条消息在列表里读作什么。
 */
public final class ContactLook {

    /** "所有人"在点名匹配里占的那一位:不是谁的编号。 */
    private static final UUID EVERYONE = new UUID(0L, 0L);
    /** 喊所有人的那个词:补全给的、发出去时认的、对话流里画亮的都是它。 */
    public static final String EVERYONE_WORD = "everyone";

    private ContactLook() {
    }

    // ---- 谁 ----

    public static UUID myId() {
        return Minecraft.getInstance().getUser().getProfileId();
    }

    public static Party me() {
        return Party.person(myId().toString());
    }

    public static boolean isMe(Who who) {
        return who.party().equals(me());
    }

    /** 这一方是这位玩家自己的同伴。 */
    public static boolean mine(Who who) {
        return who.party().isCompanion() && NumenRoster.instance().entry(who.id()) != null;
    }

    public static String name(Who who) {
        if (isMe(who)) return I18n.get(Keys.CONTACTS_YOU);
        if (!who.name().isBlank()) return who.name();
        String known = who.party().isCompanion() ? NumenRoster.instance().name(who.id()) : null;
        return known == null || known.isBlank() ? I18n.get(Keys.CONTACTS_SOMEONE) : known;
    }

    /**
     * 写给模型的一个身份({@code player@短码}、{@code group@短码})在这位玩家读来叫什么:他看得到的群、他的同伴、聊天里的各方、
     * 此刻在这个世界里的玩家;都对不上是 null。
     */
    public static String nameOf(String identity) {
        ClientContacts contacts = com.dwinovo.numen.api.client.seat.ClientSeats.contacts();
        List<Chat> chats = contacts == null ? List.of() : contacts.chats();
        for (Chat chat : chats) {
            if (chat.group() && com.dwinovo.numen.api.contact.Roster.groupId(chat.id()).equals(identity)) return title(chat);
        }
        for (NumenRoster.Entry mine : NumenRoster.instance().entries()) {
            if (com.dwinovo.numen.api.sdk.EntityLabel.shown(mine.uuid(), null).equals(identity)) return mine.name();
        }
        for (Chat chat : chats) {
            for (Who who : chat.members()) {
                if (!who.name().isBlank() && com.dwinovo.numen.api.contact.Roster.id(who.party()).equals(identity)) return who.name();
            }
        }
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            for (var online : connection.getOnlinePlayers()) {
                if (com.dwinovo.numen.api.sdk.EntityLabel.shown(online.getProfile().id(), null).equals(identity)) {
                    return online.getProfile().name();
                }
            }
        }
        return null;
    }

    /** 名字下面那一句身份。 */
    public static String caption(Who who) {
        if (!who.party().isCompanion()) return I18n.get(Keys.CONTACTS_KIND_PLAYER);
        if (mine(who)) return I18n.get(Keys.CONTACTS_KIND_MINE);
        return who.ownerName().isBlank() ? I18n.get(Keys.CONTACTS_KIND_COMPANION)
                : I18n.get(Keys.CONTACTS_KIND_THEIRS, who.ownerName());
    }

    /** 群里一段话上面名字后面那一小截:别人的同伴标是谁的,其余不标。 */
    public static String tag(Who who) {
        return who.party().isCompanion() && !mine(who) && !who.ownerName().isBlank()
                ? I18n.get(Keys.CONTACTS_TAG_THEIRS, who.ownerName()) : null;
    }

    public static Avatar.Face face(Who who) {
        return who.party().isCompanion() ? CompanionFace.face(who.id(), KnownSkins.of(who.id())) : person(who.id());
    }

    /** 一位玩家的脸:他自己的皮肤,不问改外观的插件(那只管同伴)。 */
    private static Avatar.Face person(UUID player) {
        return new Avatar.Face() {
            @Override
            public void head(IDrawSurface s, String place, boolean busy, HeadMotion.Look look, long nowMs, float x, float y,
                             float size, int tint) {
                HeadPainter.draw(s, new McHeadSkin(KnownSkins.of(player).body().texturePath()), CompanionFace.motion(place, busy, look, nowMs),
                        x, y, size, tint);
            }

            @Override
            public void flat(IDrawSurface s, int x, int y, int size) {
                PlayerFaceExtractor.extractRenderState(McDrawSurface.unwrap(s), KnownSkins.of(player), x, y, size);
            }
        };
    }

    /** 此刻在这个世界的玩家表里(真玩家与同伴都在那张表上)。 */
    public static boolean online(UUID player) {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.getPlayerInfo(player) != null;
    }

    // ---- 一段聊天 ----

    /** 这段聊天里除这位玩家以外的各方,按服务端给的顺序。 */
    public static List<Who> others(Chat chat) {
        return chat.members().stream().filter(who -> !isMe(who)).toList();
    }

    /** 两方的聊天里对面那一方:他自己在里面时是另一方;只是看着时(两方都不是他)是不属于他的那一方,都属于他就是后一方。 */
    public static Who peer(Chat chat) {
        List<Who> others = others(chat);
        if (others.size() <= 1) return others.isEmpty() ? chat.members().get(0) : others.get(0);
        return others.stream().filter(who -> !mine(who)).findFirst().orElse(others.get(1));
    }

    public static String title(Chat chat) {
        if (chat.group()) return chat.name();
        if (chat.member()) return name(peer(chat));
        List<Who> two = chat.members();
        return I18n.get(Keys.CONTACTS_PAIR, name(two.get(0)), name(two.get(two.size() - 1)));
    }

    /** 群的人数;不是群是 null。 */
    public static String count(Chat chat) {
        return chat.group() ? String.valueOf(chat.members().size()) : null;
    }

    /**
     * 一段聊天的头像:群与"只是看着的两方"是叠着的两张脸;他自己在里面的两方聊天是对面那一位的头(她在为这段聊天忙时缩成小方块)。
     */
    public static Avatar.Model avatar(Chat chat, Set<UUID> working) {
        if (!chat.group() && chat.member()) {
            Who peer = peer(chat);
            return new Avatar.Model(List.of(face(peer)), false, online(peer.id()), working.contains(peer.id()), false,
                    Avatar.Dot.NONE);
        }
        List<Avatar.Face> faces = new ArrayList<>();
        for (Who who : chat.group() ? others(chat) : chat.members()) {
            if (faces.size() < 2) faces.add(face(who));
        }
        if (faces.isEmpty()) faces.add(face(chat.members().get(0)));
        return new Avatar.Model(faces, true, true, false, false, Avatar.Dot.NONE);
    }

    /** 她自己同伴的头像:她的头与这个会话此刻的状态(等你时的圈、有新话与出错的点、忙碌、不在线)。 */
    public static Avatar.Model avatar(Conversation c, ConversationStatus st) {
        UUID her = Conversations.instance().soloOf(c);
        Avatar.Dot dot = st == ConversationStatus.NEW ? Avatar.Dot.NEW
                : st == ConversationStatus.ERROR ? Avatar.Dot.ERROR : Avatar.Dot.NONE;
        return new Avatar.Model(List.of(CompanionFace.face(her, KnownSkins.of(her))), false, ConversationStatuses.online(her),
                st == ConversationStatus.WORKING, st == ConversationStatus.WAITING, dot);
    }

    // ---- 一条消息 ----

    /** 成员进出、换群主那一行读作什么。 */
    public static String event(Event event) {
        String who = event.parties().isEmpty() ? I18n.get(Keys.CONTACTS_SOMEONE) : name(event.parties().get(0));
        return switch (event.code()) {
            case "joined" -> I18n.get(Keys.CONTACTS_EVENT_JOINED, who);
            case "left" -> I18n.get(Keys.CONTACTS_EVENT_LEFT, who);
            case "removed" -> I18n.get(Keys.CONTACTS_EVENT_REMOVED, who);
            case "owner_changed" -> I18n.get(Keys.CONTACTS_EVENT_OWNER, who);
            default -> event.code();
        };
    }

    /** 左栏第二行:最后那一条读作什么(群里带上是谁说的)。 */
    public static String preview(Chat chat, Line line) {
        if (line instanceof Event event) return event(event);
        Said said = (Said) line;
        String text = said.text().replace('\n', ' ');
        return chat.group() || !chat.member() ? name(said.author()) + ": " + text : text;
    }

    // ---- 点名 ----

    /** 这段聊天里喊得到的各方(不含他自己),连同"所有人"那一位。 */
    public static List<Mentions.Member> callable(Chat chat) {
        return named(chat, others(chat));
    }

    /** 这段聊天里一句话可能点到的各方(连他自己:别人点他,气泡里也亮),连同"所有人"那一位。 */
    public static List<Mentions.Member> mentionable(Chat chat) {
        return named(chat, chat.members());
    }

    private static List<Mentions.Member> named(Chat chat, List<Who> parties) {
        List<Mentions.Member> out = new ArrayList<>();
        if (chat.group()) out.add(new Mentions.Member(EVERYONE, EVERYONE_WORD));
        for (Who who : parties) {
            if (!who.name().isBlank()) out.add(new Mentions.Member(who.id(), who.name()));
        }
        return out;
    }

    /** 这句话喊没喊所有人。 */
    public static boolean callsEveryone(Chat chat, String text) {
        return chat.group() && Mentions.mentioned(text, callable(chat)).contains(EVERYONE);
    }

    /** 这句话点了这段聊天里的哪几方。 */
    public static List<Party> called(Chat chat, String text) {
        List<UUID> hit = Mentions.mentioned(text, callable(chat));
        return others(chat).stream().filter(who -> hit.contains(who.id())).map(Who::party).toList();
    }

    /**
     * 她的记录里写着的一段聊天(它在她看来的身份:群是 {@code group@短码},两方的是对面那一方的身份)是镜像里的哪一段;
     * 这位玩家看不到它(或它已经没了)是空。
     */
    public static java.util.Optional<String> chatSeenAs(UUID her, String herView) {
        ClientContacts contacts = com.dwinovo.numen.api.client.seat.ClientSeats.contacts();
        if (contacts == null) return java.util.Optional.empty();
        Party self = Party.companion(her.toString());
        for (Chat chat : contacts.chats()) {
            if (chat.members().stream().noneMatch(who -> who.party().equals(self))) continue;
            String seen = chat.group() ? com.dwinovo.numen.api.contact.Roster.groupId(chat.id())
                    : chat.members().stream().filter(who -> !who.party().equals(self)).findFirst()
                            .map(who -> com.dwinovo.numen.api.contact.Roster.id(who.party())).orElse("");
            if (seen.equals(herView)) return java.util.Optional.of(chat.id());
        }
        return java.util.Optional.empty();
    }

    /** 这段聊天最后那一条;一页都没取回来是 null。 */
    public static Line last(ClientContacts contacts, String chat) {
        List<Line> lines = contacts.lines(chat);
        return lines.isEmpty() ? null : lines.get(lines.size() - 1);
    }
}
