package com.dwinovo.numen.api.agent.catalog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderLogosTest {

    @Test
    void bundledLogosAreFoundByProviderId() {
        String svg = ProviderLogos.of("anthropic");
        assertNotNull(svg);
        assertTrue(svg.contains("<svg"));
    }

    @Test
    void aProviderWithoutALogoHasNone() {
        assertNull(ProviderLogos.of("no-such-provider"));
    }

    @Test
    void everyBundledProviderWithALogoShipsOnlyDrawableMarks() {
        int found = 0;
        for (String id : BundledSnapshot.INSTANCE.providers().keySet()) {
            String svg = ProviderLogos.of(id);
            if (svg == null) continue;
            found++;
            assertTrue(ProviderLogos.monochromeMark(svg), id + " must be a single-colour vector mark");
        }
        assertTrue(found > 100, "most providers have a logo, got " + found);
    }

    @Test
    void policyRejectsWhatCannotBeDrawnAsAMark() {
        String head = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 24 24\">";
        assertTrue(ProviderLogos.monochromeMark(head + "<path fill=\"currentColor\" d=\"M0 0h1v1z\"/></svg>"));
        assertFalse(ProviderLogos.monochromeMark(head + "<text>x</text></svg>"));
        assertFalse(ProviderLogos.monochromeMark(head + "<path fill=\"#ff0000\" d=\"M0 0h1v1z\"/></svg>"));
        assertFalse(ProviderLogos.monochromeMark(head + "<path style=\"fill:red\" d=\"M0 0h1v1z\"/></svg>"));
        assertFalse(ProviderLogos.monochromeMark(head + "<path fill=\"url(#a)\" d=\"M0 0h1v1z\"/></svg>"));
        assertFalse(ProviderLogos.monochromeMark("<svg width=\"24\" height=\"24\"><path d=\"M0 0h1v1z\"/></svg>"));
        assertFalse(ProviderLogos.monochromeMark("not xml"));
    }
}
