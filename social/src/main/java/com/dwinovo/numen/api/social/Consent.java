package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Reads;

import java.util.List;
import java.util.function.Function;

/**
 * 同意的规则,所有申请共用这一处:一件事涉及若干"边",每一边有一个能替它点头的人(决定者);
 * 点头的人从来只按下面这一条规则算——人这一边是他自己,同伴这一边是她的主人,群这一边是群主。
 * 申请自己的动作只说"涉及哪几边";谁还差一个同意,由发起人的举动抵掉哪一边来决定。
 */
public final class Consent {

    private Consent() {
    }

    /** 一边:一个人、一只同伴、或一个群(只有群开了审批才会成为一边)。 */
    public record Side(Type type, String id) {

        public enum Type {
            PERSON,
            COMPANION,
            GROUP
        }

        public static Side of(Party party) {
            return new Side(party.isCompanion() ? Type.COMPANION : Type.PERSON, party.id());
        }

        public static Side group(String chat) {
            return new Side(Type.GROUP, chat);
        }
    }

    /**
     * 发起人的举动本身点过头的边:他替之行事的那一边({@code actedFor}),而且只有他本人正是这一边的决定者才算;
     * 别的每一边都得它的决定者点头,哪怕是同一个人再点一次。{@code actedFor} 可以不在 {@code sides} 里
     * (比如群没开审批,就没有群这一边;群主发起的邀请,日后开了审批仍算他点过)。
     * 每一边的决定者都问一遍:不存在的同伴在这里就报出来,不留到有人要点头的时候。除了 {@code decider},纯函数。
     */
    public static List<Side> initial(List<Side> sides, Side actedFor, String initiator, Function<Side, String> decider) {
        for (Side side : sides) {
            decider.apply(side);
        }
        return actedFor != null && decider.apply(actedFor).equals(initiator) ? List.of(actedFor) : List.of();
    }

    /** 现在还差哪几边点头:涉及的各边里没点过头的,保持原顺序。纯函数。 */
    public static List<Side> remaining(List<Side> sides, List<Side> consented) {
        return sides.stream().filter(side -> !consented.contains(side)).toList();
    }

    /** 一边的决定者(一个人的编号)。每次现算:群主换了,群这一边的决定者跟着换。 */
    public static String decider(Reads reads, Directory directory, Side side) {
        return switch (side.type()) {
            case PERSON -> side.id();
            case COMPANION -> directory.ownerOf(side.id());
            case GROUP -> Chats.require(reads, side.id()).owner();
        };
    }
}
