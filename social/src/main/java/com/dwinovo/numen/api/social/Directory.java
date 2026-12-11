package com.dwinovo.numen.api.social;

/**
 * 本模块向外问的唯一一件事:一只同伴的主人是谁。同意由谁给、同伴随主人进出群,都只靠这一问;
 * 名册、座位、玩家身份都在外面,这里一概不碰。
 */
@FunctionalInterface
public interface Directory {

    /**
     * 这只同伴的主人(一个人的编号)。
     *
     * @throws Refusal 同伴不存在,原因 {@link Reason#UNKNOWN_COMPANION}
     */
    String ownerOf(String companion);
}
