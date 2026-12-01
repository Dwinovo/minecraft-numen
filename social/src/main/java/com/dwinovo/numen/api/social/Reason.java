package com.dwinovo.numen.api.social;

/** 一次操作被拒绝的原因。只是代码:给人看的话由调用方按代码去说,本模块不带任何显示文字。 */
public enum Reason {
    UNKNOWN_CHAT,
    UNKNOWN_REQUEST,
    UNKNOWN_MESSAGE,
    /** 向 {@link Directory} 问一只不存在的同伴。 */
    UNKNOWN_COMPANION,
    /** 要新建的聊天或申请的编号已经有了。 */
    ID_TAKEN,
    /** 这件事只有群能做,而这段聊天是两方的。 */
    NOT_A_GROUP,
    /** 这件事只有两方的聊天(联系人)能做,而这是个群。 */
    NOT_A_CONTACT,
    NOT_A_MEMBER,
    ALREADY_A_MEMBER,
    /** 不是群主。 */
    NOT_OWNER,
    /** 不是这只同伴的主人。 */
    NOT_COMPANION_OWNER,
    /** 同伴要进群,她的主人得先在群里。 */
    OWNER_NOT_A_MEMBER,
    /** 两方的聊天要有至少一只同伴、且是两个不同的人;申请里的同伴一方要真是同伴。 */
    INVALID_PAIR,
    /** 操作的对象不行:对自己、或对不该接这件事的种类(转让给同伴、群主踢自己)。 */
    INVALID_TARGET,
    ALREADY_CONTACTS,
    /** 同一件事已经有一条申请在等了。 */
    ALREADY_PENDING,
    /** 领头的必须是群里的一只同伴。 */
    LEAD_NOT_A_COMPANION_MEMBER,
    /** 这条申请里没有轮到你点头的一边。 */
    NOT_A_DECIDER,
    NOT_INITIATOR,
    /** 同伴之间的接力数到了上限,这条消息不发。 */
    RELAY_LIMIT_REACHED,
    /** 群名去掉两头的空白之后是空的,或超过 {@link Groups#NAME_MAX} 个字符。 */
    INVALID_NAME,
    /** 已读不能标到最后一条之后。 */
    BEYOND_LAST_MESSAGE
}
