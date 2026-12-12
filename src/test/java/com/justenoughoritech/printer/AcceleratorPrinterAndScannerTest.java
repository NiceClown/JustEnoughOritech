package com.justenoughoritech.printer;

import com.google.gson.JsonParser;
import com.justenoughoritech.accel.AcceleratorConfig;
import com.justenoughoritech.accel.AcceleratorDesigner;
import com.justenoughoritech.accel.AcceleratorLayout;
import com.justenoughoritech.accel.AcceleratorParts;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AcceleratorPrinterAndScannerTest {

    @Test
    void legacy10xPrinterLayoutJsonDefaultsToReactorKind() {
        String legacyJson = """
                {
                  "width": 1,
                  "length": 1,
                  "height": 1,
                  "ports": 1,
                  "cells": ["oritech:reactor_rod"]
                }
                """;
        var parsed = PrinterLayout.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(legacyJson)).result();
        assertTrue(parsed.isPresent(), "Legacy 1.0.x JSON without 'kind' must decode cleanly");
        assertEquals(PrinterLayout.REACTOR, parsed.get().kind());
        assertTrue(parsed.get().isReactor());
        assertFalse(parsed.get().isAccelerator());
    }

    @Test
    void acceleratorPrinterLayoutRoundTripsJsonAndNetworkBuffer() {
        var designed = AcceleratorDesigner.design(
                AcceleratorDesigner.Request.compactCollider(500), AcceleratorConfig.DEFAULT);
        PrinterLayout pl = PrinterLayout.from(designed.layout());
        assertTrue(pl.isAccelerator());
        assertEquals(0, pl.ports());
        assertEquals(1, pl.height());
        assertEquals(designed.layout().totalBlocks(), ReactorBlueprintItem.Stats.totalBlocks(pl));

        // JSON round-trip
        var encoded = PrinterLayout.CODEC.encodeStart(JsonOps.INSTANCE, pl).result().orElseThrow();
        var decodedJson = PrinterLayout.CODEC.parse(JsonOps.INSTANCE, encoded).result().orElseThrow();
        assertEquals(pl, decodedJson);

        // Network buffer round-trip
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            pl.encode(buf);
            PrinterLayout decodedNet = PrinterLayout.decode(buf);
            assertEquals(0, buf.readableBytes());
            assertEquals(pl, decodedNet);
            AcceleratorLayout resolved = decodedNet.resolveAccelerator();
            assertNotNull(resolved);
            assertEquals(designed.layout().totalBlocks(), resolved.totalBlocks());
        } finally {
            buf.release();
        }
    }

    @Test
    void placementStatesSupportsPoweredSwitchAndSymmetricAxisEquivalence() {
        // Unpowered & powered switch ring both match expected unpowered switch plan
        var expectedSwitch = Map.of("facing", "east", "bent", "2", "redstone_state", "0");
        assertTrue(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "east", "bent", "2", "redstone_state", "0"), expectedSwitch));
        assertTrue(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "east", "bent", "0", "redstone_state", "2"), expectedSwitch));
        assertFalse(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "west", "bent", "2", "redstone_state", "0"), expectedSwitch));
        assertFalse(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "east", "bent", "0", "redstone_state", "3"), expectedSwitch));

        // Straight ring symmetric X-axis (east == west), not Z-axis
        var expectedStraight = Map.of("facing", "east", "bent", "0", "redstone_state", "3");
        assertTrue(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "west", "bent", "0", "redstone_state", "3"), expectedStraight));
        assertFalse(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "north", "bent", "0", "redstone_state", "3"), expectedStraight));

        // Motor symmetric perpendicular axis (north == south), not east
        assertTrue(PlacementStates.matchesProperties(AcceleratorParts.MOTOR_BLOCK,
                Map.of("facing", "south"), Map.of("facing", "north")));
        assertFalse(PlacementStates.matchesProperties(AcceleratorParts.MOTOR_BLOCK,
                Map.of("facing", "east"), Map.of("facing", "north")));

        // Normal 45° bent ring requires exact facing & bent
        var expectedCorner = Map.of("facing", "east", "bent", "1", "redstone_state", "3");
        assertTrue(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK, expectedCorner, expectedCorner));
        assertFalse(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "east", "bent", "2", "redstone_state", "3"), expectedCorner));
    }

    @Test
    void ghostOrientRequestRoundTripsCodecAndChecksWhitelist() {
        var req = new GhostOrientRequest(new BlockPos(12, 65, -34), AcceleratorParts.RING_BLOCK,
                Map.of("facing", "east", "bent", "1", "redstone_state", "3"));
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            GhostOrientRequest.CODEC.encode(buf, req);
            GhostOrientRequest decoded = GhostOrientRequest.CODEC.decode(buf);
            assertEquals(0, buf.readableBytes());
            assertEquals(req, decoded);
        } finally {
            buf.release();
        }
        assertTrue(PlacementStates.isOrientableBlock(AcceleratorParts.RING_BLOCK));
        assertTrue(PlacementStates.isOrientableBlock(AcceleratorParts.MOTOR_BLOCK));
        assertFalse(PlacementStates.isOrientableBlock("minecraft:diamond_block"));
    }

    @Test
    void worldScannerReconstructsBuiltAcceleratorExactly() {
        var designed = AcceleratorDesigner.design(
                AcceleratorDesigner.Request.switchEjector(AcceleratorDesigner.GoalMode.NETHER_PORTAL, 5000, true),
                AcceleratorConfig.DEFAULT);
        var world = new HashMap<BlockPos, AcceleratorParts.Kind>();
        BlockPos origin = new BlockPos(100, 70, -50);
        BlockPos anyStart = null;
        for (int z = 0; z < designed.layout().length(); z++) {
            for (int x = 0; x < designed.layout().width(); x++) {
                var k = designed.layout().get(x, z);
                if (k == AcceleratorParts.Kind.EMPTY) continue;
                BlockPos wp = origin.offset(x, 0, z);
                world.put(wp, k);
                if (k == AcceleratorParts.Kind.CONTROLLER) anyStart = wp;
            }
        }
        assertNotNull(anyStart);

        var scannedOpt = AcceleratorWorldScanner.scan(
                pos -> world.getOrDefault(pos, AcceleratorParts.Kind.EMPTY), anyStart, 10);
        assertTrue(scannedOpt.isPresent(), "Scanner must reconstruct valid accelerator");
        var scanned = scannedOpt.get();
        assertEquals(origin, scanned.origin());
        assertEquals(designed.layout().width(), scanned.layout().width());
        assertEquals(designed.layout().length(), scanned.layout().length());
        assertEquals(designed.layout().totalBlocks(), scanned.layout().totalBlocks());
        assertEquals(1, scanned.layout().count(AcceleratorParts.Kind.SWITCH_RING));
    }
}
