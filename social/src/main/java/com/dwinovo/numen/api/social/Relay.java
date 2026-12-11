package com.dwinovo.numen.api.social;

/**
 * 接力数:同伴之间不会自己一直聊下去的安全网。每条说出口的话都带一个数:
 * 人说的是 0;同伴说的,若这一轮不是被某只同伴的话叫醒的就是 0,否则是叫醒她那条话的数加 1。
 * 数到 {@link #LIMIT} 的话不发。任何一个人再开口,数就从 0 重新起。纯函数。
 */
public final class Relay {

    public static final int LIMIT = 6;

    private Relay() {
    }

    /**
     * @param wokenBy 她这一轮是被哪条话叫醒的;不是被话叫醒的(或发话的是人)传 null
     * @return 这条话的接力数
     * @throws Refusal 数到了上限,原因 {@link Reason#RELAY_LIMIT_REACHED}
     */
    public static int count(Party author, Message.Said wokenBy) {
        if (author.kind() == Party.Kind.PERSON || wokenBy == null || !wokenBy.author().isCompanion()) {
            return 0;
        }
        int count = wokenBy.relay() + 1;
        if (count >= LIMIT) {
            throw new Refusal(Reason.RELAY_LIMIT_REACHED, "relay count " + count + " reaches the limit " + LIMIT);
        }
        return count;
    }
}
