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

    /**
     * The {@code TreeType} of a growing feature: the table of Paper's {@code
     * TreeGrower#setTreeType} and {@code FungusBlock} (build 133, {@code javap -c}). Every other
     * key is {@code TREE}: Paper stays silent there, and a mod's tree would grow into a claim.
     */
    static TreeType type(String featureKey) {
        return switch (featureKey) {
            case "minecraft:huge_red_mushroom" -> TreeType.RED_MUSHROOM;
            case "minecraft:huge_brown_mushroom" -> TreeType.BROWN_MUSHROOM;
            case "minecraft:jungle_tree" -> TreeType.COCOA_TREE;
            case "minecraft:jungle_tree_no_vine" -> TreeType.SMALL_JUNGLE;
            case "minecraft:pine" -> TreeType.TALL_REDWOOD;
            case "minecraft:spruce" -> TreeType.REDWOOD;
            case "minecraft:acacia" -> TreeType.ACACIA;
            case "minecraft:birch", "minecraft:birch_bees_005" -> TreeType.BIRCH;
            case "minecraft:super_birch_bees_0002" -> TreeType.TALL_BIRCH;
            case "minecraft:swamp_oak" -> TreeType.SWAMP;
            case "minecraft:fancy_oak", "minecraft:fancy_oak_bees_005" -> TreeType.BIG_TREE;
            case "minecraft:jungle_bush" -> TreeType.JUNGLE_BUSH;
            case "minecraft:dark_oak" -> TreeType.DARK_OAK;
            case "minecraft:mega_spruce" -> TreeType.MEGA_REDWOOD;
            case "minecraft:mega_pine" -> TreeType.MEGA_PINE;
            case "minecraft:mega_jungle_tree" -> TreeType.JUNGLE;
            case "minecraft:azalea_tree" -> TreeType.AZALEA;
            case "minecraft:mangrove" -> TreeType.MANGROVE;
            case "minecraft:tall_mangrove" -> TreeType.TALL_MANGROVE;
            case "minecraft:cherry", "minecraft:cherry_bees_005" -> TreeType.CHERRY;
            case "minecraft:crimson_fungus", "minecraft:crimson_fungus_planted" ->
                    TreeType.CRIMSON_FUNGUS;
            case "minecraft:warped_fungus", "minecraft:warped_fungus_planted" ->
                    TreeType.WARPED_FUNGUS;
            default -> TreeType.TREE;
        };
    }
}
