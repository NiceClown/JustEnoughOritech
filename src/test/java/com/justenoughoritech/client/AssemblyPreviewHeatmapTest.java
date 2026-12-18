package com.justenoughoritech.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssemblyPreviewHeatmapTest {

    @Test
    void shouldSkipHeatmapShellCapRespectsModeAndHeight() {
        assertFalse(AssemblyPreview.shouldSkipHeatmapShellCap(false, 4, 3));
        assertFalse(AssemblyPreview.shouldSkipHeatmapShellCap(false, 5, 3));
        assertFalse(AssemblyPreview.shouldSkipHeatmapShellCap(true, 0, 3));
        assertFalse(AssemblyPreview.shouldSkipHeatmapShellCap(true, 3, 3));
        assertTrue(AssemblyPreview.shouldSkipHeatmapShellCap(true, 4, 3));
        assertTrue(AssemblyPreview.shouldSkipHeatmapShellCap(true, 5, 3));
    }

    @Test
    void isCriticalHotspotChecksThresholdsAndInvalidMaxHeat() {
        int maxHeat = 10_000;
        assertFalse(AssemblyPreview.isCriticalHotspot(0, maxHeat));
        assertFalse(AssemblyPreview.isCriticalHotspot(6_400, maxHeat));
        assertFalse(AssemblyPreview.isCriticalHotspot(6_499, maxHeat));
        assertTrue(AssemblyPreview.isCriticalHotspot(6_500, maxHeat));
        assertTrue(AssemblyPreview.isCriticalHotspot(9_000, maxHeat));
        assertTrue(AssemblyPreview.isCriticalHotspot(10_000, maxHeat));
        assertTrue(AssemblyPreview.isCriticalHotspot(12_000, maxHeat));

        assertFalse(AssemblyPreview.isCriticalHotspot(0, 0));
        assertFalse(AssemblyPreview.isCriticalHotspot(1_000, 0));
        assertFalse(AssemblyPreview.isCriticalHotspot(1_000, -100));
    }
}
