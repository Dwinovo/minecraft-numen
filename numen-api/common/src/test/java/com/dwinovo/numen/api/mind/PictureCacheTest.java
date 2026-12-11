package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.provider.Picture;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class PictureCacheTest {

    @Test
    void aPictureComesBackByItsIdAndAnUnknownIdIsNull() {
        PictureCache cache = new PictureCache();
        Picture picture = new Picture("image/png", new byte[] {1, 2});
        cache.put("a", picture);

        assertSame(picture, cache.get("a"));
        assertNull(cache.get("b"));
    }

    @Test
    void thePictureFirstPutUnderAnIdIsTheOneKept() {
        PictureCache cache = new PictureCache();
        Picture first = new Picture("image/png", new byte[] {1});
        cache.put("a", first);
        cache.put("a", new Picture("image/png", new byte[] {2}));

        assertSame(first, cache.get("a"));
    }
}
