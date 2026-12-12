package com.dwinovo.numen.api.text;

import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;

/**
 * 服务端这一头读"这位玩家的客户端用什么语言"的唯一一处。给玩家看的话都是带语言键的,由他自己的客户端翻;服务端要知道他的语言,
 * 只为告诉同伴主人说什么语言。
 *
 * <p>线程:任何线程。
 */
public final class ServerLang {

    private ServerLang() {}

    /**
     * 这位玩家的客户端选的语言,原版的写法({@code zh_cn}、{@code en_us})。客户端进服时报上来,中途改了会再报。
     */
    public static String localeOf(ServerPlayer player) {
        return com.dwinovo.numen.api.platform.Services.clientLanguage().of(player);
    }

    /**
     * 一种语言给模型看的叫法:英文全名,带地区({@code zh_cn} 是 {@code Chinese (China)},{@code en_us} 是
     * {@code English (United States)});Java 不认识的代码原样交回。
     */
    public static String languageName(String locale) {
        String name = Locale.forLanguageTag(locale.replace('_', '-')).getDisplayName(Locale.ENGLISH);
        return name.isBlank() ? locale : name;
    }
}
