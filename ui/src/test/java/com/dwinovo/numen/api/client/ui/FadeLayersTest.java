package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FadeLayersTest {

    @Test
    void theFirstLayerIsThereAtOnce() {
        FadeLayers layers = new FadeLayers();
        List<FadeLayers.View> v = layers.update("a", 0, false);
        assertEquals(1, v.size());
        assertEquals(1f, v.get(0).opacity(), 1e-4);
        assertEquals(1f, v.get(0).scale(), 1e-4);
        assertEquals(0f, v.get(0).dy(), 1e-4);
    }

    @Test
    void aChangeCrossfadesOverTheSameFrames() {
        FadeLayers layers = new FadeLayers();
        layers.update("a", 0, false);
        layers.update("b", 100, false);
        List<FadeLayers.View> later = layers.update("b", 100 + Ease.T2 / 2, false);
        assertEquals(2, later.size(), "the old layer is still fading while the new one comes in");
        List<FadeLayers.View> done = layers.update("b", 100 + Ease.T3 + 10, false);
        assertEquals(1, done.size());
        assertEquals("b", done.get(0).name());
        assertEquals(1f, done.get(0).opacity(), 1e-3);
    }

    @Test
    void theEnteringLayerOvershootsItsFullSizeBeforeSettling() {
        FadeLayers layers = new FadeLayers();
        layers.update("a", 0, false);
        layers.update("b", 0, false);
        float max = 0f;
        for (long t = 0; t <= Ease.T3; t += 8) {
            for (FadeLayers.View v : layers.update("b", t, false)) {
                if (v.name().equals("b")) max = Math.max(max, v.scale());
            }
        }
        assertTrue(max > 1.01f, "spring curve goes past 1, got " + max);
    }

    @Test
    void reducedMotionSnaps() {
        FadeLayers layers = new FadeLayers();
        layers.update("a", 0, true);
        List<FadeLayers.View> v = layers.update("b", 1, true);
        assertEquals(1, v.size());
        assertEquals("b", v.get(0).name());
    }
}
