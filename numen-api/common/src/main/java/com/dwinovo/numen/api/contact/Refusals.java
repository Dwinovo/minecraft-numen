package com.dwinovo.numen.api.contact;

import com.dwinovo.numen.api.social.Refusal;

import java.util.Optional;

/**
 * 她的三个联系人工具可能遇到的拒绝,说成她读得懂、知道接下来做什么的英文。每个原因一句:这三个操作碰不到的原因抛出,
 * 不悄悄换成一句笼统的话。
 */
public final class Refusals {

    private Refusals() {
    }

    /** 失败的原因链里的拒绝;不是拒绝(库坏了、编程错误)是空,调用方照实失败。 */
    public static Optional<Refusal> in(Throwable failed) {
        for (Throwable cause = failed; cause != null; cause = cause.getCause()) {
            if (cause instanceof Refusal refusal) {
                return Optional.of(refusal);
            }
        }
        return Optional.empty();
    }

    /**
     * @param typed 她写的那个联系人的 id,原样回给她
     */
    public static String say(Refusal refusal, String typed) {
        return switch (refusal.reason()) {
            case UNKNOWN_CHAT -> "\"" + typed + "\" is not one of your contacts. ListContacts shows them.";
            case NOT_A_MEMBER -> "You are no longer in that chat. ListContacts shows the contacts you have.";
            case INVALID_TARGET -> "\"" + typed + "\" matches more than one of your contacts. ListContacts shows them with their full ids.";
            case NOT_A_GROUP -> "\"everyone\" only works in a group; this chat has just the one other contact.";
            case RELAY_LIMIT_REACHED -> "This exchange has gone several messages between companions without a person. "
                    + "It stops here: tell your owner what is going on.";
            default -> throw new IllegalStateException("a refusal the contact tools do not expect: " + refusal.reason(), refusal);
        };
    }
}
