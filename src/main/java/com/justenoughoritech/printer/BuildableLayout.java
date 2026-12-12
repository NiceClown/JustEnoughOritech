package com.justenoughoritech.printer;

import com.justenoughoritech.sim.ReactorLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;

import java.util.List;
import java.util.Map;

/**
 * Common multiblock layout contract shared by Nuclear Reactors (with an outer wall shell)
 * and Particle Accelerators (single-plane track with exact blockstate properties).
 */
public interface BuildableLayout {
    String kind();

    default boolean isAccelerator() {
        return PrinterLayout.ACCELERATOR.equals(kind());
    }

    int width();
    int height();
    int length();

    int buildWidth(Rotation rotation);
    int buildLength(Rotation rotation);

    int outerWidth(Rotation rotation);
    int outerHeight();
    int outerLength(Rotation rotation);

    BlockPos buildOrigin(BlockPos corner, Direction face, Rotation rotation);
    BlockPos faceOrigin(BlockPos printerPos, Direction face, Rotation rotation);

    List<ReactorLayout.Placement> placements(Rotation rotation, Mirror mirror);
    List<ReactorLayout.Placement> previewPlacements(Rotation rotation, Mirror mirror);
    List<ReactorLayout.Placement> layerPlacements(int layer, Rotation rotation, Mirror mirror);

    Map<String, Integer> blockCounts();
    PrinterLayout toPrinterLayout();
}
