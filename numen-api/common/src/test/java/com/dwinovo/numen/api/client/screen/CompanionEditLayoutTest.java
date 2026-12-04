package com.dwinovo.numen.api.client.screen;

import com.dwinovo.numen.api.client.ui.widget.DialogBox;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionEditLayoutTest {
    @Test void clippedRowsAlwaysEndBeforeTheFixedFooterAtSmallGuiSizes() {
        int contentH = 7 * ModalCard.ROW_H;
        for (int cardH : new int[]{160, 180, 200, 220, 260}) {
            int viewH = CompanionEditPanel.rowsViewportHeight(cardH);
            int bottom = DialogBox.TITLE_H + ModalCard.COVER_H + viewH;
            assertTrue(bottom <= cardH - DialogBox.FOOTER_H - ModalCard.BODY_BOTTOM);
            if (cardH <= 220) assertTrue(viewH < contentH, "small screens require scrolling");
        }
        assertEquals(0, CompanionEditPanel.rowsViewportHeight(50));
    }
}
