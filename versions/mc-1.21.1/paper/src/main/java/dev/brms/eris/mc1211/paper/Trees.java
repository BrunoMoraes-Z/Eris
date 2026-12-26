// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.TreeType;

/**
 * The configured feature of each {@link TreeType}, as the switch of Paper's {@code
 * CraftRegionAccessor#generateTree} (build 133); the fungi in their planted form, as in a world.
 */
final class Trees {

    private Trees() {}

    static String featureKey(TreeType type) {
        String path =
                switch (type) {
                    case BIG_TREE -> "fancy_oak";
                    case BIRCH -> "birch";
                    case REDWOOD -> "spruce";
                    case TALL_REDWOOD -> "pine";
                    case JUNGLE -> "mega_jungle_tree";
                    case SMALL_JUNGLE -> "jungle_tree_no_vine";
                    case COCOA_TREE -> "jungle_tree";
                    case JUNGLE_BUSH -> "jungle_bush";
                    case RED_MUSHROOM -> "huge_red_mushroom";
                    case BROWN_MUSHROOM -> "huge_brown_mushroom";
                    case SWAMP -> "swamp_oak";
                    case ACACIA -> "acacia";
                    case DARK_OAK -> "dark_oak";
                    case MEGA_REDWOOD -> "mega_spruce";
                    case MEGA_PINE -> "mega_pine";
                    case TALL_BIRCH -> "super_birch_bees_0002";
                    case CHORUS_PLANT -> "chorus_plant";
                    case CRIMSON_FUNGUS -> "crimson_fungus_planted";
                    case WARPED_FUNGUS -> "warped_fungus_planted";
                    case AZALEA -> "azalea_tree";
                    case MANGROVE -> "mangrove";
                    case TALL_MANGROVE -> "tall_mangrove";
                    case CHERRY -> "cherry";
                    default -> "oak";
                };
        return "minecraft:" + path;
    }
}
