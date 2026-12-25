// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.Locale;
import java.util.Map;
import org.bukkit.Statistic;

/**
 * The game's names of Bukkit's statistics, as in the constructor arguments of Paper's {@code
 * CraftStatistic} (1.21.1). {@code Statistic#getKey} is only the lower-cased Bukkit name, which the
 * game does not know for the statistics listed here.
 *
 * <p>Public so the platform's GameTest can check every key against the game's registries.
 */
public final class StatisticKeys {

    private static final Map<Statistic, String> RENAMED =
            Map.ofEntries(
                    Map.entry(Statistic.DROP_COUNT, "drop"),
                    Map.entry(Statistic.PLAY_ONE_MINUTE, "play_time"),
                    Map.entry(Statistic.CAKE_SLICES_EATEN, "eat_cake_slice"),
                    Map.entry(Statistic.CAULDRON_FILLED, "fill_cauldron"),
                    Map.entry(Statistic.CAULDRON_USED, "use_cauldron"),
                    Map.entry(Statistic.ARMOR_CLEANED, "clean_armor"),
                    Map.entry(Statistic.BANNER_CLEANED, "clean_banner"),
                    Map.entry(Statistic.BREWINGSTAND_INTERACTION, "interact_with_brewingstand"),
                    Map.entry(Statistic.BEACON_INTERACTION, "interact_with_beacon"),
                    Map.entry(Statistic.DROPPER_INSPECTED, "inspect_dropper"),
                    Map.entry(Statistic.HOPPER_INSPECTED, "inspect_hopper"),
                    Map.entry(Statistic.DISPENSER_INSPECTED, "inspect_dispenser"),
                    Map.entry(Statistic.NOTEBLOCK_PLAYED, "play_noteblock"),
                    Map.entry(Statistic.NOTEBLOCK_TUNED, "tune_noteblock"),
                    Map.entry(Statistic.FLOWER_POTTED, "pot_flower"),
                    Map.entry(Statistic.TRAPPED_CHEST_TRIGGERED, "trigger_trapped_chest"),
                    Map.entry(Statistic.ENDERCHEST_OPENED, "open_enderchest"),
                    Map.entry(Statistic.ITEM_ENCHANTED, "enchant_item"),
                    Map.entry(Statistic.RECORD_PLAYED, "play_record"),
                    Map.entry(Statistic.FURNACE_INTERACTION, "interact_with_furnace"),
                    Map.entry(Statistic.CRAFTING_TABLE_INTERACTION, "interact_with_crafting_table"),
                    Map.entry(Statistic.CHEST_OPENED, "open_chest"),
                    Map.entry(Statistic.SHULKER_BOX_OPENED, "open_shulker_box"));

    private StatisticKeys() {}

    /** The path of an untyped statistic's {@code minecraft:custom} value. */
    public static String custom(Statistic statistic) {
        String renamed = RENAMED.get(statistic);
        return renamed != null ? renamed : statistic.name().toLowerCase(Locale.ROOT);
    }

    /** The statistic type key of a block or item statistic, or null for any other one. */
    public static String type(Statistic statistic) {
        return switch (statistic) {
            case MINE_BLOCK -> "minecraft:mined";
            case BREAK_ITEM -> "minecraft:broken";
            case CRAFT_ITEM -> "minecraft:crafted";
            case USE_ITEM -> "minecraft:used";
            case PICKUP -> "minecraft:picked_up";
            case DROP -> "minecraft:dropped";
            default -> null;
        };
    }
}
