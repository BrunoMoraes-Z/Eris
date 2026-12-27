// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The positions that come down when one block of a mod is taken down, so that plugins are asked
 * about all of them before any drop is handed out (ADR-067): a Create belt, and a Mekanism block
 * with its bounding blocks. Public methods of the mods are read by reflection; a mod version
 * without them leaves the one position and is warned about once.
 */
public final class TakeDownParts {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");
    private static volatile boolean warned;

    private TakeDownParts() {}

    /** {@code pos} first, then what comes down with it. Server thread. */
    public static Set<BlockPos> of(ServerLevel level, BlockPos pos) {
        Set<BlockPos> parts = new LinkedHashSet<>();
        parts.add(pos.immutable());
        BlockState state = level.getBlockState(pos);
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        try {
            if (id.equals("create:belt")) {
                belt(level, pos, state, parts);
            } else if (id.startsWith("mekanism:")) {
                bounding(level, pos, parts);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!warned) {
                warned = true;
                LOGGER.warn(
                        "Eris could not tell what comes down with {}: plugins are asked about the"
                                + " clicked block only",
                        id,
                        e);
            }
        }
        return parts;
    }

    private static void belt(ServerLevel level, BlockPos pos, BlockState state, Set<BlockPos> parts)
            throws ReflectiveOperationException {
        BlockEntity segment = level.getBlockEntity(pos);
        if (segment == null) {
            return;
        }
        Object controller = segment.getClass().getMethod("getController").invoke(segment);
        Object chain =
                state.getBlock()
                        .getClass()
                        .getMethod("getBeltChain", LevelAccessor.class, BlockPos.class)
                        .invoke(null, level, controller);
        for (Object part : (List<?>) chain) {
            parts.add(((BlockPos) part).immutable());
        }
    }

    // Mekanism's largest footprint around its main block is within two blocks (three upwards).
    private static void bounding(ServerLevel level, BlockPos pos, Set<BlockPos> parts)
            throws ReflectiveOperationException {
        for (BlockPos at : BlockPos.betweenClosed(pos.offset(-2, -2, -2), pos.offset(2, 3, 2))) {
            BlockState state = level.getBlockState(at);
            if (!BuiltInRegistries.BLOCK
                    .getKey(state.getBlock())
                    .toString()
                    .equals("mekanism:bounding_block")) {
                continue;
            }
            BlockEntity bounding = level.getBlockEntity(at);
            if (bounding != null
                    && pos.equals(bounding.getClass().getMethod("getMainPos").invoke(bounding))) {
                parts.add(at.immutable());
            }
        }
    }
}
