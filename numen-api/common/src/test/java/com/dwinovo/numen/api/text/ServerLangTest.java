package com.dwinovo.numen.api.text;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ServerLangTest {

    /** 客户端报上来的语言代码,给模型看的是英文全名、带地区;Java 不认识的代码原样交回。 */
    @Test
    void aClientLocaleIsNamedInEnglishWithItsRegion() {
        assertEquals("Chinese (China)", ServerLang.languageName("zh_cn"));
        assertEquals("Chinese (Taiwan)", ServerLang.languageName("zh_tw"));
        assertEquals("English (United States)", ServerLang.languageName("en_us"));
        assertEquals("Portuguese (Brazil)", ServerLang.languageName("pt_br"));
    }
}
