package com.dwinovo.numen.api.agent.llm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "不开口"那个词:整句只有它才算;流式时还可能是它就先扣着。 */
class PassMarkupTest {

    @Test
    void onlyAReplyThatIsNothingButTheWordIsAPass() {
        assertTrue(PassMarkup.is("(pass)"));
        assertTrue(PassMarkup.is(" (pass)\n"), "两头的空白不算话");
        assertTrue(PassMarkup.is("**(Pass)**."), "大小写与裹着的排版记号不计较");
        assertTrue(PassMarkup.is("（pass）"), "全角括号是同一个词");
        assertFalse(PassMarkup.is("(pass) I answered Alex."), "夹着别的话的照原样当话说");
        assertFalse(PassMarkup.is("pass"));
        assertFalse(PassMarkup.is(""));
        assertFalse(PassMarkup.is(null));
    }

    @Test
    void theGateHoldsWhatMayStillBeTheWordAndLetsEverythingElseThrough() {
        PassMarkup.Gate quiet = new PassMarkup.Gate();
        assertEquals("", quiet.feed("(pa"));
        assertEquals("", quiet.feed("ss)"));
        assertEquals("", quiet.feed("\n"), "那个词后面跟着的空白也扣着");

        PassMarkup.Gate wide = new PassMarkup.Gate();
        assertEquals("", wide.feed("（pa"), "全角写的也扣着");
        assertEquals("", wide.feed("ss）"));

        PassMarkup.Gate spoken = new PassMarkup.Gate();
        assertEquals("", spoken.feed("("));
        assertEquals("(I think) so", spoken.feed("I think) so"), "看出不是那个词,扣着的一起放出去");
        assertEquals(" too", spoken.feed(" too"));

        assertEquals("Hello", new PassMarkup.Gate().feed("Hello"));
    }
}
