// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedWallSignData;
import java.util.Set;
import org.bukkit.block.BlockFace;

/**
 * The block data of a wall sign (M4): {@code instanceof org.bukkit.block.data.type.WallSign}, plus
 * {@code Directional} (the four horizontal faces) and {@code Waterlogged}.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"})
final class ErisWallSignData extends UnsupportedWallSignData {

    private static final Set<BlockFace> FACES =
            Set.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);

    ErisWallSignData(ErisServer server, String state, Set<String> explicit) {
        super(server, state, explicit);
    }

    @Override
    public BlockFace getFacing() {
        return BlockFace.valueOf(property("facing").toUpperCase(java.util.Locale.ROOT));
    }

    @Override
    public void setFacing(BlockFace face) {
        if (!FACES.contains(face)) {
            throw new IllegalArgumentException("Invalid face, must be one of " + FACES);
        }
        setProperty("facing", face.name().toLowerCase(java.util.Locale.ROOT));
    }

    @Override
    public Set<BlockFace> getFaces() {
        return FACES;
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
