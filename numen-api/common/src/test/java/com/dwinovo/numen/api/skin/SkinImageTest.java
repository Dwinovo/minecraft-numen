package com.dwinovo.numen.api.skin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 什么图能当皮肤。 */
class SkinImageTest {

    @Test
    void aSkinIs64By64OrTheLegacy64By32Png() {
        SkinImage.check(SkinFixtures.header(64, 64));
        SkinImage.check(SkinFixtures.header(64, 32));
        assertEquals(SkinError.BAD_IMAGE, assertThrows(SkinError.class, () -> SkinImage.check(SkinFixtures.header(128, 128))).code());
        assertEquals(SkinError.BAD_IMAGE, assertThrows(SkinError.class, () -> SkinImage.check(SkinFixtures.header(64, 48))).code());
    }

    @Test
    void somethingThatIsNotAPngOrIsTooBigIsRefused() {
        assertThrows(SkinError.class, () -> SkinImage.check(new byte[40]));
        assertThrows(SkinError.class, () -> SkinImage.check(new byte[] {1, 2, 3}));
        assertThrows(SkinError.class, () -> SkinImage.check(new byte[SkinImage.MAX_BYTES + 1]));
    }
}
