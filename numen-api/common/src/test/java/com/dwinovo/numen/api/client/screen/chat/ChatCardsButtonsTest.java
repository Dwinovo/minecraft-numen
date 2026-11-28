package com.dwinovo.numen.api.client.screen.chat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 许可卡的按钮行:每颗不窄过自己的字,整行正好铺满。 */
class ChatCardsButtonsTest {

    private static final int GAP = 4;

    @Test
    void roomyRowSplitsEvenlyAndFillsTheRow() {
        int[] w = ChatCards.flexRow(new int[] {30, 60, 36}, 0, 3, 200);
        assertEquals(200, w[0] + w[1] + w[2] + GAP * 2);
        assertTrue(w[0] >= 30 && w[1] >= 60 && w[2] >= 36);
    }

    @Test
    void aLongLabelKeepsItsWidthAndTheOthersShareTheRest() {
        int[] w = ChatCards.flexRow(new int[] {30, 90, 36}, 0, 3, 170);
        assertEquals(170, w[0] + w[1] + w[2] + GAP * 2);
        assertEquals(90, w[1]);
        assertTrue(Math.abs(w[0] - w[2]) <= 1);
    }

    @Test
    void anSingleButtonTakesTheWholeRow() {
        assertEquals(120, ChatCards.flexRow(new int[] {30, 60, 36}, 2, 3, 120)[0]);
    }
}
