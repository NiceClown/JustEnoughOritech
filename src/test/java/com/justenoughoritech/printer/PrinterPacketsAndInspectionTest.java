package com.justenoughoritech.printer;

import com.justenoughoritech.sim.ReactorLayout;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrinterPacketsAndInspectionTest {
    private static RegistryFriendlyByteBuf buf() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), null, null);
    }

    @Test
    void printerReportCodecRoundTripsWithAndWithoutObstruction() {
        var withObstruction = new PrinterReport(
                new BlockPos(10, 64, -30),
                new BlockPos(11, 64, -29),
                new BlockPos(13, 65, -28),
                true,
                List.of(
                        new PrinterReport.Missing(ResourceLocation.fromNamespaceAndPath("oritech", "reactor_wall"), 42),
                        new PrinterReport.Missing(ResourceLocation.fromNamespaceAndPath("oritech", "reactor_rod"), 6)
                ));
        var b1 = buf();
        PrinterReport.CODEC.encode(b1, withObstruction);
        var decoded1 = PrinterReport.CODEC.decode(b1);
        assertEquals(withObstruction, decoded1);
        assertEquals(0, b1.readableBytes());
        assertEquals(PrinterReport.TYPE, withObstruction.type());
        assertEquals("just_enough_oritech:printer_report", PrinterReport.TYPE.id().toString());

        var clear = new PrinterReport(
                new BlockPos(-5, -60, 100),
                new BlockPos(-4, -60, 100),
                null,
                false,
                List.of());
        var b2 = buf();
        PrinterReport.CODEC.encode(b2, clear);
        var decoded2 = PrinterReport.CODEC.decode(b2);
        assertEquals(clear, decoded2);
        assertNull(decoded2.obstruction());
        assertFalse(decoded2.unloaded());
        assertTrue(decoded2.missing().isEmpty());
        assertEquals(0, b2.readableBytes());
    }

    @Test
    void printerReportCodecEnforcesMissingCountBoundary64() {
        var atLimit = new ArrayList<PrinterReport.Missing>();
        for (int i = 0; i < 64; i++) {
            atLimit.add(new PrinterReport.Missing(ResourceLocation.fromNamespaceAndPath("test", "item_" + i), i + 1));
        }
        var report64 = new PrinterReport(BlockPos.ZERO, BlockPos.ZERO, null, false, atLimit);
        var b64 = buf();
        PrinterReport.CODEC.encode(b64, report64);
        assertEquals(report64, PrinterReport.CODEC.decode(b64));

        for (int badCount : new int[]{-1, 65}) {
            var bad = buf();
            bad.writeBlockPos(BlockPos.ZERO);
            bad.writeBlockPos(BlockPos.ZERO);
            bad.writeBoolean(false);
            bad.writeBoolean(false);
            bad.writeVarInt(badCount);
            assertThrows(IllegalArgumentException.class, () -> PrinterReport.CODEC.decode(bad));
        }
    }

    @Test
    void blueprintDataAndRequestsCodecRoundTripAnchoredAndUnanchored() {
        var layout = new PrinterLayout(2, 3, 2, 2,
                List.of("oritech:reactor_rod", "", "oritech:reactor_vent", "", "", ""));
        var dim = ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");
        var pos = new BlockPos(-123, 72, 456);

        var unanchored = new BlueprintData(layout, Optional.empty());
        var bUnanchored = buf();
        BlueprintData.STREAM_CODEC.encode(bUnanchored, unanchored);
        assertEquals(unanchored, BlueprintData.STREAM_CODEC.decode(bUnanchored));
        assertEquals(0, bUnanchored.readableBytes());
        assertEquals(unanchored, BlueprintData.CODEC.parse(JsonOps.INSTANCE,
                BlueprintData.CODEC.encodeStart(JsonOps.INSTANCE, unanchored).getOrThrow()).getOrThrow());

        for (Rotation rot : Rotation.values()) {
            var anchor = new BlueprintData.Anchor(dim, pos, rot);
            var anchored = new BlueprintData(layout, Optional.of(anchor));
            var bAnchored = buf();
            BlueprintData.STREAM_CODEC.encode(bAnchored, anchored);
            assertEquals(anchored, BlueprintData.STREAM_CODEC.decode(bAnchored));
            assertEquals(0, bAnchored.readableBytes());
            assertEquals(anchored, BlueprintData.CODEC.parse(JsonOps.INSTANCE,
                    BlueprintData.CODEC.encodeStart(JsonOps.INSTANCE, anchored).getOrThrow()).getOrThrow());

            var writeReq = new WriteBlueprintRequest(layout, Optional.of(anchor));
            var bWrite = buf();
            WriteBlueprintRequest.CODEC.encode(bWrite, writeReq);
            assertEquals(writeReq, WriteBlueprintRequest.CODEC.decode(bWrite));
            assertEquals(0, bWrite.readableBytes());
            assertEquals("just_enough_oritech:write_blueprint", WriteBlueprintRequest.TYPE.id().toString());
        }

        var writeAuto = new WriteBlueprintRequest(layout, Optional.empty(), "  My   Core\n1  ");
        assertEquals("My   Core1", writeAuto.name());
        var bWriteAuto = buf();
        WriteBlueprintRequest.CODEC.encode(bWriteAuto, writeAuto);
        assertEquals(writeAuto, WriteBlueprintRequest.CODEC.decode(bWriteAuto));
        assertEquals(0, bWriteAuto.readableBytes());

        // Legacy JSON without "name" field deserializes safely to empty name.
        var legacyJson = new com.google.gson.JsonObject();
        legacyJson.add("layout", PrinterLayout.CODEC.encodeStart(JsonOps.INSTANCE, layout).getOrThrow());
        var parsedLegacy = BlueprintData.CODEC.parse(JsonOps.INSTANCE, legacyJson).getOrThrow();
        assertEquals("", parsedLegacy.name());

        var benchUnanchored = new OpenBlueprintBenchRequest(layout, Optional.empty(), "  Mega\nBase  ");
        assertEquals("MegaBase", benchUnanchored.name());
        var bBench1 = buf();
        OpenBlueprintBenchRequest.CODEC.encode(bBench1, benchUnanchored);
        assertEquals(benchUnanchored, OpenBlueprintBenchRequest.CODEC.decode(bBench1));
        assertEquals(0, bBench1.readableBytes());

        var benchAnchored = new OpenBlueprintBenchRequest(layout,
                Optional.of(new BlueprintData.Anchor(dim, pos, Rotation.CLOCKWISE_90)), "Alpha");
        var bBench2 = buf();
        OpenBlueprintBenchRequest.CODEC.encode(bBench2, benchAnchored);
        assertEquals(benchAnchored, OpenBlueprintBenchRequest.CODEC.decode(bBench2));
        assertEquals(0, bBench2.readableBytes());
        assertEquals("just_enough_oritech:open_blueprint_bench", OpenBlueprintBenchRequest.TYPE.id().toString());

        var renameReq = new UpdateBlueprintBenchNameRequest("  Renamed\tReactor  ");
        assertEquals("RenamedReactor", renameReq.name());
        var bRename = buf();
        UpdateBlueprintBenchNameRequest.CODEC.encode(bRename, renameReq);
        assertEquals(renameReq, UpdateBlueprintBenchNameRequest.CODEC.decode(bRename));
        assertEquals(0, bRename.readableBytes());
        assertEquals("just_enough_oritech:blueprint_bench_name", UpdateBlueprintBenchNameRequest.TYPE.id().toString());
    }

    @Test
    void printerMenuPacksAndUnpacks32BitProgressCountsCleanly() {
        for (int v : new int[]{0, 1, 125, 32_767, 32_768, 65_535, 65_536, 125_000, 17_173_512}) {
            int low = PrinterMenu.packLow(v);
            int high = PrinterMenu.packHigh(v);
            assertEquals(v, PrinterMenu.unpackInt(low, high), "32-bit unpack failed for " + v);
        }
    }

    @Test
    void comparatorSignalAndRedstoneModesCoverAllStates() {
        assertEquals(0, PrinterControlRequest.analogOutputSignal(false, 0, 0, false));
        assertEquals(0, PrinterControlRequest.analogOutputSignal(false, 5, 10, true));
        assertEquals(1, PrinterControlRequest.analogOutputSignal(true, 0, 100, false));
        assertEquals(7, PrinterControlRequest.analogOutputSignal(true, 50, 100, false));
        assertEquals(14, PrinterControlRequest.analogOutputSignal(true, 99, 100, false));
        assertEquals(15, PrinterControlRequest.analogOutputSignal(true, 100, 100, true));

        assertTrue(PrinterControlRequest.isRedstoneSatisfied(PrinterControlRequest.RedstoneMode.HIGH, true));
        assertFalse(PrinterControlRequest.isRedstoneSatisfied(PrinterControlRequest.RedstoneMode.HIGH, false));
        assertFalse(PrinterControlRequest.isRedstoneSatisfied(PrinterControlRequest.RedstoneMode.LOW, true));
        assertTrue(PrinterControlRequest.isRedstoneSatisfied(PrinterControlRequest.RedstoneMode.LOW, false));
        assertTrue(PrinterControlRequest.isRedstoneSatisfied(PrinterControlRequest.RedstoneMode.ALWAYS, true));
        assertTrue(PrinterControlRequest.isRedstoneSatisfied(PrinterControlRequest.RedstoneMode.ALWAYS, false));
    }

    @Test
    void printerControlRequestCodecRoundTripsAcrossAllActionsFacesAndRotations() {
        var pos = new BlockPos(-45, 70, 999);
        for (var action : PrinterControlRequest.Action.values()) {
            for (Direction dir : Direction.values()) {
                for (Rotation rot : Rotation.values()) {
                    var req = new PrinterControlRequest(pos, action, -10, 50, 2, dir, rot);
                    var b = buf();
                    PrinterControlRequest.CODEC.encode(b, req);
                    assertEquals(req, PrinterControlRequest.CODEC.decode(b));
                    assertEquals(0, b.readableBytes());
                }
            }
        }
        assertEquals("just_enough_oritech:printer_control", PrinterControlRequest.TYPE.id().toString());
        assertEquals(PrinterControlRequest.Action.MOVE, PrinterControlRequest.move(pos, 1, -2, 3).action());
        assertEquals(PrinterControlRequest.Action.SET_FACE, PrinterControlRequest.setFace(pos, Direction.EAST).action());
        assertEquals(PrinterControlRequest.Action.SET_ANCHOR,
                PrinterControlRequest.setAnchor(pos, new BlockPos(1, 2, 3), Rotation.CLOCKWISE_90).action());
        assertEquals(PrinterControlRequest.Action.FLIP_X,
                PrinterControlRequest.simple(pos, PrinterControlRequest.Action.FLIP_X).action());
    }

    @Test
    void buildInspectionHandlesEmptyFromClampingBudgetOverflowAndOutOfRangePlaced() {
        var origin = new BlockPos(5, 70, -12);
        var empty = new BuildInspection(List.of(), origin, 0);
        assertEquals(origin, empty.origin());
        assertTrue(empty.scan((pos, id) -> BuildInspection.CellStatus.AIR, 2048, false));
        assertNull(empty.obstruction());
        assertFalse(empty.unloaded());
        assertTrue(empty.requiredIds().isEmpty());

        var placements = List.of(
                new ReactorLayout.Placement(0, 0, 0, ReactorLayout.WALL),
                new ReactorLayout.Placement(1, 0, 0, ReactorLayout.WALL)
        );
        var clampedLow = new BuildInspection(placements, origin, -10);
        assertFalse(clampedLow.scan((pos, id) -> BuildInspection.CellStatus.AIR, 0, false));
        assertFalse(clampedLow.scan((pos, id) -> BuildInspection.CellStatus.AIR, -5, false));

        var clampedHigh = new BuildInspection(placements, origin, 999);
        assertTrue(clampedHigh.scan((pos, id) -> BuildInspection.CellStatus.AIR, Integer.MAX_VALUE, false));
        assertNull(clampedHigh.obstruction());
        assertTrue(clampedHigh.requiredIds().isEmpty());

        clampedLow.placed(-1);
        clampedLow.placed(0);
        clampedLow.placed(99);
        assertTrue(clampedLow.requiredIds().isEmpty());
    }

    @Test
    void buildInspectionScansAirMatchingObstructionUnloadedAndPlacedDecrement() {
        var origin = new BlockPos(10, 64, 20);
        // Non-zero x, y, z offsets verify origin.get{X,Y,Z}() + placement.{x,y,z}() on all 3 axes.
        var placements = List.of(
                new ReactorLayout.Placement(1, 2, 3, ReactorLayout.WALL),        // slot 0: air -> counted WALL +1 (tests placed(0)!)
                new ReactorLayout.Placement(2, 1, 1, ReactorLayout.WALL),        // slot 1: already placed -> skip
                new ReactorLayout.Placement(3, 4, 5, ReactorLayout.ENERGY_PORT), // slot 2: obstructed -> first obstruction + count ENERGY_PORT +1
                new ReactorLayout.Placement(4, 2, 1, ReactorLayout.WALL),        // slot 3: unloaded -> unloaded=true + count WALL +1
                new ReactorLayout.Placement(5, 3, 2, ReactorLayout.CONTROLLER)   // slot 4: obstructed -> keeps first obstruction (slot 2) + count CONTROLLER +1
        );
        var loaded = Map.of(
                origin.offset(1, 2, 3), true,
                origin.offset(2, 1, 1), true,
                origin.offset(3, 4, 5), true,
                origin.offset(4, 2, 1), false,
                origin.offset(5, 3, 2), true
        );
        var existing = Map.of(
                origin.offset(1, 2, 3), "minecraft:air",
                origin.offset(2, 1, 1), ReactorLayout.WALL,
                origin.offset(3, 4, 5), "minecraft:dirt",
                origin.offset(5, 3, 2), "minecraft:oak_log"
        );
        java.util.function.BiFunction<BlockPos, String, BuildInspection.CellStatus> probe = (pos, blockId) -> {
            if (!loaded.getOrDefault(pos, false)) return BuildInspection.CellStatus.UNLOADED;
            String present = existing.getOrDefault(pos, "minecraft:air");
            if (blockId.equals(present)) return BuildInspection.CellStatus.MATCH;
            return "minecraft:air".equals(present) ? BuildInspection.CellStatus.AIR : BuildInspection.CellStatus.OBSTRUCTED;
        };

        // Paginated scan: first budget=2 covers slot 0 (air) and slot 1 (already placed).
        var full = new BuildInspection(placements, origin, 0);
        assertFalse(full.scan(probe, 2, false));
        assertEquals(Map.of(ReactorLayout.WALL, 1), full.requiredIds());
        assertNull(full.obstruction());
        assertFalse(full.unloaded());

        // Second step finishes slots 2..4 (also tests Integer.MAX_VALUE budget without int overflow!).
        assertTrue(full.scan(probe, Integer.MAX_VALUE, false));
        assertEquals(origin.offset(3, 4, 5), full.obstruction(), "must retain FIRST obstruction only");
        assertTrue(full.unloaded(), "must record unloaded chunk");
        assertEquals(Map.of(ReactorLayout.WALL, 2, ReactorLayout.ENERGY_PORT, 1, ReactorLayout.CONTROLLER, 1),
                full.requiredIds());

        // placed() handles slot 0 (kills slot < 0 -> <= 0), uncounted slot 1, exact boundary slot==size, and idempotency.
        full.placed(-1);
        full.placed(placements.size());
        full.placed(1); // already placed -> not counted
        assertEquals(2, full.requiredIds().get(ReactorLayout.WALL));
        full.placed(0); // slot 0 IS counted -> decrements WALL 2 -> 1
        assertEquals(1, full.requiredIds().get(ReactorLayout.WALL));
        full.placed(0); // repeated call is a no-op
        assertEquals(1, full.requiredIds().get(ReactorLayout.WALL));
        full.placed(3);
        assertFalse(full.requiredIds().containsKey(ReactorLayout.WALL), "reaching 0 must remove key");
        full.placed(2);
        assertFalse(full.requiredIds().containsKey(ReactorLayout.ENERGY_PORT));
        assertEquals(Map.of(ReactorLayout.CONTROLLER, 1), full.requiredIds());

        // stopAtObstruction = true returns immediately at slot 2 without populating requiredIds or scanning slot 3.
        var fast = new BuildInspection(placements, origin, 0);
        assertTrue(fast.scan(probe, 10, true));
        assertEquals(origin.offset(3, 4, 5), fast.obstruction());
        assertFalse(fast.unloaded(), "must stop at slot 2 before reaching unloaded slot 3");
        assertTrue(fast.requiredIds().isEmpty());

        // Starting from cursor=3 skips earlier slots and detects unloaded + slot 4 obstruction.
        var mid = new BuildInspection(placements, origin, 3);
        assertTrue(mid.scan(probe, 10, false));
        assertTrue(mid.unloaded());
        assertEquals(origin.offset(5, 3, 2), mid.obstruction());
        assertEquals(Map.of(ReactorLayout.WALL, 1, ReactorLayout.CONTROLLER, 1), mid.requiredIds());
    }

    @Test
    void printerBlocksPerTickScalesLinearlyUnderThreeMinutesForVanillaMax() {
        assertEquals(1, PrinterControlRequest.blocksPerTick(0));
        assertEquals(1, PrinterControlRequest.blocksPerTick(125));
        assertEquals(1, PrinterControlRequest.blocksPerTick(3_600));
        assertEquals(2, PrinterControlRequest.blocksPerTick(3_601));

        int vanillaMax = 66 * 66 * 66; // 287,496 blocks
        int vanillaRate = PrinterControlRequest.blocksPerTick(vanillaMax);
        assertEquals(80, vanillaRate);
        assertTrue(Math.ceil((double) vanillaMax / vanillaRate) <= 3_600,
                "Vanilla 66^3 reactor must complete in <= 3600 ticks (3 min)");

        int millionRate = PrinterControlRequest.blocksPerTick(1_000_000);
        assertEquals(278, millionRate);
        assertTrue(Math.ceil(1_000_000.0 / millionRate) <= 3_600);

        assertEquals(PrinterControlRequest.MAX_BLOCKS_PER_TICK, PrinterControlRequest.blocksPerTick(10_000_000));
    }

    @Test
    void printerEtaSecondsHandlesBoundsSmallVanillaMaxAndPartialProgress() {
        assertEquals(0, PrinterControlRequest.etaSeconds(0, 100));
        assertEquals(0, PrinterControlRequest.etaSeconds(-5, 100));
        assertEquals(0, PrinterControlRequest.etaSeconds(10, 0));
        assertEquals(0, PrinterControlRequest.etaSeconds(10, -1));

        // Small reactor (1 blk/t)
        assertEquals(1, PrinterControlRequest.etaSeconds(1, 125));
        assertEquals(1, PrinterControlRequest.etaSeconds(20, 125));
        assertEquals(2, PrinterControlRequest.etaSeconds(21, 125));
        assertEquals(7, PrinterControlRequest.etaSeconds(125, 125));

        // Vanilla max 66x66x66 (287,496 blocks -> 80 blk/t -> <= 180s)
        int vanillaMax = 66 * 66 * 66;
        int vanillaEta = PrinterControlRequest.etaSeconds(vanillaMax, vanillaMax);
        assertEquals(180, vanillaEta);
        assertTrue(vanillaEta <= 180, "Vanilla 66^3 reactor ETA must be <= 180s (3 min)");

        // Partial progress on vanilla max
        assertEquals(90, PrinterControlRequest.etaSeconds(vanillaMax / 2, vanillaMax));
        assertEquals(63, PrinterControlRequest.etaSeconds(100_000, vanillaMax));
        assertEquals(1, PrinterControlRequest.etaSeconds(1, vanillaMax));

        // Large capped rate (512 blk/t)
        assertEquals(977, PrinterControlRequest.etaSeconds(10_000_000, 10_000_000));
    }

    @Test
    void printerFormatEtaFormatsSecondsMinutesAndHours() {
        assertEquals("0s", PrinterControlRequest.formatEta(-10));
        assertEquals("0s", PrinterControlRequest.formatEta(0));
        assertEquals("1s", PrinterControlRequest.formatEta(1));
        assertEquals("59s", PrinterControlRequest.formatEta(59));
        assertEquals("1m 00s", PrinterControlRequest.formatEta(60));
        assertEquals("1m 05s", PrinterControlRequest.formatEta(65));
        assertEquals("3m 00s", PrinterControlRequest.formatEta(180));
        assertEquals("59m 59s", PrinterControlRequest.formatEta(3599));
        assertEquals("1h 00m", PrinterControlRequest.formatEta(3600));
        assertEquals("1h 01m", PrinterControlRequest.formatEta(3660));
        assertEquals("2h 05m", PrinterControlRequest.formatEta(7500));
        assertEquals("2h 05m", PrinterControlRequest.formatEta(7559));
    }
}
