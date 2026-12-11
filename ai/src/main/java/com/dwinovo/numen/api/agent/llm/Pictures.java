package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.provider.Picture;

/**
 * 取图的口:按编号要一张图的字节。{@code ai} 模块只认这个口,不知道图存在哪;持有大脑的一方给它。
 */
@FunctionalInterface
public interface Pictures {

    /** 手边什么图都没有:历史里就算有引用,也都取不到。 */
    Pictures NONE = id -> null;

    /** 这个编号的图;手边没有是 {@code null}。 */
    Picture get(String id);
}
