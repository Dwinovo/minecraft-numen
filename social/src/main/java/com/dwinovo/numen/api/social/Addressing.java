package com.dwinovo.numen.api.social;

import java.util.List;

/**
 * 一条话说给谁:"所有人"一个标志加被点名的各方。这是数据,不是从正文里认出来的——本模块从不解析 {@code @}。
 *
 * @param everyone 说给所有人
 * @param mentions 被点名的各方,按点名的顺序
 */
public record Addressing(boolean everyone, List<Party> mentions) {

    /** 谁也没点。 */
    public static final Addressing NONE = new Addressing(false, List.of());

    /** 点了所有人。 */
    public static final Addressing ALL = new Addressing(true, List.of());

    public Addressing {
        mentions = List.copyOf(mentions);
    }

    public static Addressing mentioning(Party... parties) {
        return new Addressing(false, List.of(parties));
    }
}
