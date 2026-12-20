// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedSignData;
import java.util.Set;
import org.bukkit.block.BlockFace;

/**
 * The block data of a standing sign (M4): {@code instanceof org.bukkit.block.data.type.Sign}, which
 * ChestShop and others test, plus {@code Rotatable} and {@code Waterlogged}. The sixteen rotations
 * map to {@link BlockFace} as in Paper's {@code CraftRotatable}.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"})
final class ErisSignData extends UnsupportedSignData {

    /** Rotation 0 is south, increasing clockwise, as in the game. */
    private static final BlockFace[] ROTATIONS = {
        BlockFace.SOUTH,
        BlockFace.SOUTH_SOUTH_WEST,
        BlockFace.SOUTH_WEST,
        BlockFace.WEST_SOUTH_WEST,
        BlockFace.WEST,
        BlockFace.WEST_NORTH_WEST,
        BlockFace.NORTH_WEST,
        BlockFace.NORTH_NORTH_WEST,
        BlockFace.NORTH,
        BlockFace.NORTH_NORTH_EAST,
        BlockFace.NORTH_EAST,
        BlockFace.EAST_NORTH_EAST,
        BlockFace.EAST,
        BlockFace.EAST_SOUTH_EAST,
        BlockFace.SOUTH_EAST,
        BlockFace.SOUTH_SOUTH_EAST
    };

    ErisSignData(ErisServer server, String state, Set<String> explicit) {
        super(server, state, explicit);
    }

    @Override
    public BlockFace getRotation() {
        return ROTATIONS[Integer.parseInt(property("rotation"))];
    }

    @Override
    public void setRotation(BlockFace face) {
        for (int i = 0; i < ROTATIONS.length; i++) {
            if (ROTATIONS[i] == face) {
                setProperty("rotation", Integer.toString(i));
                return;
            }
        }
        throw new IllegalArgumentException("Invalid face, must be one of the sixteen rotations");
    }

    @Override
    public boolean isWaterlogged() {
        return Boolean.parseBoolean(property("waterlogged"));
    }

    @Override
    public void setWaterlogged(boolean waterlogged) {
        setProperty("waterlogged", Boolean.toString(waterlogged));
    }
}
