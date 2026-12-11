package com.dwinovo.numen.plugins.minecraft.tools;

import com.dwinovo.numen.plugins.minecraft.scan.BlockSearch;
import com.dwinovo.numen.plugins.minecraft.scan.Coverage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScanOpsTest {

    private static Coverage result(int scanned, int unloaded, int total, boolean sectionCapHit) {
        return new Coverage(scanned, unloaded, total, sectionCapHit, false, false);
    }

    @Test
    void aScanThatCoveredEverythingSaysNothingExtra() {
        assertNull(ScanOps.coverageNote(result(625, 0, 625, false)));
    }

    @Test
    void skippedColumnsReadAsUnknownNotAsEmpty() {
        String note = ScanOps.coverageNote(result(25, 600, 625, false));
        assertTrue(note.contains("600 of 625"), note);
        assertTrue(note.contains("UNKNOWN, not absent"), note);
    }

    @Test
    void aSectionCapSaysHowFarTheWalkGot() {
        String note = ScanOps.coverageNote(result(180, 0, 625, true));
        assertTrue(note.contains("180/625"), note);
        assertTrue(note.contains("reads at most"), note);
    }

    /** Both limits can bite in one scan; neither may silently swallow the other. */
    @Test
    void aSectionCapDoesNotHideTheUnsearchedColumns() {
        String note = ScanOps.coverageNote(result(180, 300, 625, true));
        assertTrue(note.contains("reads at most"), note);
        assertTrue(note.contains("300 of 625"), note);
    }

    /**
     * Stopping early is a proof, not a shortcut: the nearest ones are already closer than
     * anything the unwalked rings could hold, so warning about coverage would be a lie.
     */
    @Test
    void stoppingEarlyOnTheRingBoundWarnsAboutNothing() {
        assertNull(ScanOps.coverageNote(new Coverage(41, 0, 625, false, true, false)));
    }

    /** Unloaded ground is still unloaded even when the quota was met early. */
    @Test
    void stoppingEarlyStillReportsGroundNobodyLookedAt() {
        String note = ScanOps.coverageNote(new Coverage(41, 12, 625, false, true, false));
        assertTrue(note.contains("12 of 625"), note);
    }

    /** The collect cap cuts a scan short like the section cap does, and the model has to be told so. */
    @Test
    void theCollectCapSaysOnlyTheNearestPartWasRead() {
        Coverage capped = new Coverage(3, 0, 625, false, false, true);
        assertFalse(capped.coveredEverything());
        String note = ScanOps.coverageNote(capped);
        assertTrue(note.contains("stopped at " + BlockSearch.MAX_COLLECT), note);
        assertTrue(note.contains("nearest you"), note);
    }
}
