package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Tx;

import java.util.ArrayList;
import java.util.List;

/**
 * 一条申请通过之后要发生的事。动作只回答四个问题,同意怎么凑、申请怎么存取都在 {@link Requests} 里:
 * 谁能发起、它涉及哪几边({@link #sides})、发起人替哪一边行事({@link #actingFor})、通过之后怎么落地({@link #apply})。
 *
 * <p>存取用统一的几列:{@code chat}(涉及的群,可空)、{@code subject}、{@code object}(可空),见 {@link #of}。
 */
public sealed interface Action {

    /** 存在表里的动作代码。 */
    String code();

    /** 涉及的群;不涉及群的是 null。 */
    String chat();

    Party subject();

    /** 第二方;没有的是 null。 */
    Party object();

    /** 同一件事只有一种写法(两个写法的同一对联系人排成一样),重复的申请靠它认出来。 */
    default Action canonical() {
        return this;
    }

    /**
     * 发起人能不能发起、这件事是不是已经成真。
     *
     * @throws Refusal 不行,带原因
     */
    void check(Reads reads, Directory directory, String initiator);

    /** 这件事涉及的各边;群开了审批才有群这一边。 */
    List<Consent.Side> sides(Reads reads);

    /** 发起人这一举动是替哪一边做的(只有他本人正是这一边的决定者才抵得掉,见 {@link Consent#remaining})。 */
    Consent.Side actingFor();

    /** 通过之后落地。{@code requestId} 同时是这件事若要新建聊天时那段聊天的编号。 */
    void apply(Tx tx, Directory directory, String requestId, long now);

    /** 照存下来的几列还原一个动作。 */
    static Action of(String code, String chat, Party subject, Party object) {
        return switch (code) {
            case MakeContacts.CODE -> new MakeContacts(subject, object);
            case InviteToGroup.CODE -> new InviteToGroup(chat, subject.id());
            case BringCompanion.CODE -> new BringCompanion(chat, subject.id());
            default -> throw new IllegalStateException("Unknown action code '" + code + "'");
        };
    }

    /** 同伴 {@code a} 与 {@code b} 结成联系人:{@code a} 的主人发起并替 {@code a} 点头,对面 {@code b} 那一边另要点头。 */
    record MakeContacts(Party a, Party b) implements Action {

        static final String CODE = "CONTACTS";

        @Override
        public String code() {
            return CODE;
        }

        @Override
        public String chat() {
            return null;
        }

        @Override
        public Party subject() {
            return a;
        }

        @Override
        public Party object() {
            return b;
        }

        @Override
        public Action canonical() {
            return a.compareTo(b) <= 0 ? this : new MakeContacts(b, a);
        }

        @Override
        public void check(Reads reads, Directory directory, String initiator) {
            if (!a.isCompanion()) {
                throw new Refusal(Reason.INVALID_PAIR, "'" + a.id() + "' is not a companion");
            }
            if (!directory.ownerOf(a.id()).equals(initiator)) {
                throw new Refusal(Reason.NOT_COMPANION_OWNER, "'" + initiator + "' does not own companion '" + a.id() + "'");
            }
            Chats.requireNewDirect(reads, a, b);
        }

        @Override
        public List<Consent.Side> sides(Reads reads) {
            return List.of(Consent.Side.of(a), Consent.Side.of(b));
        }

        @Override
        public Consent.Side actingFor() {
            return Consent.Side.of(a);
        }

        @Override
        public void apply(Tx tx, Directory directory, String requestId, long now) {
            Chats.openDirect(tx, requestId, a, b, now);
        }
    }

    /** 群里的一个人把另一个人拉进群:被拉的人点头;群开了审批,群主也要点头,发起的人正是群主就算他点过了。 */
    record InviteToGroup(String chat, String invitee) implements Action {

        static final String CODE = "INVITE";

        @Override
        public String code() {
            return CODE;
        }

        @Override
        public Party subject() {
            return Party.person(invitee);
        }

        @Override
        public Party object() {
            return null;
        }

        @Override
        public void check(Reads reads, Directory directory, String initiator) {
            Groups.requireGroup(reads, chat);
            if (!Chats.isMember(reads, chat, Party.person(initiator))) {
                throw Chats.notAMember(chat, Party.person(initiator));
            }
            if (Chats.isMember(reads, chat, subject())) {
                throw new Refusal(Reason.ALREADY_A_MEMBER, "'" + invitee + "' is already in chat '" + chat + "'");
            }
        }

        @Override
        public List<Consent.Side> sides(Reads reads) {
            return withGroup(reads, chat, Consent.Side.of(subject()));
        }

        @Override
        public Consent.Side actingFor() {
            return Consent.Side.group(chat);
        }

        @Override
        public void apply(Tx tx, Directory directory, String requestId, long now) {
            Groups.admit(tx, directory, chat, subject(), now);
        }
    }

    /** 主人带她的同伴进群(他自己得在群里):替同伴点头;群开了审批,群主另要点头,哪怕就是他自己。 */
    record BringCompanion(String chat, String companion) implements Action {

        static final String CODE = "BRING";

        @Override
        public String code() {
            return CODE;
        }

        @Override
        public Party subject() {
            return Party.companion(companion);
        }

        @Override
        public Party object() {
            return null;
        }

        @Override
        public void check(Reads reads, Directory directory, String initiator) {
            Groups.requireGroup(reads, chat);
            if (!directory.ownerOf(companion).equals(initiator)) {
                throw new Refusal(Reason.NOT_COMPANION_OWNER, "'" + initiator + "' does not own companion '" + companion + "'");
            }
            if (!Chats.isMember(reads, chat, Party.person(initiator))) {
                throw new Refusal(Reason.OWNER_NOT_A_MEMBER, "'" + initiator + "' is not in chat '" + chat + "'");
            }
            if (Chats.isMember(reads, chat, subject())) {
                throw new Refusal(Reason.ALREADY_A_MEMBER, "'" + companion + "' is already in chat '" + chat + "'");
            }
        }

        @Override
        public List<Consent.Side> sides(Reads reads) {
            return withGroup(reads, chat, Consent.Side.of(subject()));
        }

        @Override
        public Consent.Side actingFor() {
            return Consent.Side.of(subject());
        }

        @Override
        public void apply(Tx tx, Directory directory, String requestId, long now) {
            Groups.admit(tx, directory, chat, subject(), now);
        }
    }

    /** {@code side} 加上群这一边(仅当这个群开了审批)。 */
    private static List<Consent.Side> withGroup(Reads reads, String chat, Consent.Side side) {
        List<Consent.Side> sides = new ArrayList<>(List.of(side));
        if (Chats.require(reads, chat).approval()) {
            sides.add(Consent.Side.group(chat));
        }
        return sides;
    }
}
