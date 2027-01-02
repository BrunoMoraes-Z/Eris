// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.Set;

/**
 * Which {@code ItemMeta} subtype an item has, by item key, and the components that subtype reads
 * and writes (ADR-048). Only vanilla items have a subtype: a modded item keeps the generic meta,
 * which carries every component untouched.
 */
enum MetaKind {
    BASE,
    BOOK("minecraft:writable_book_content"),
    SIGNED_BOOK("minecraft:written_book_content"),
    POTION("minecraft:potion_contents"),
    FIREWORK("minecraft:fireworks"),
    FIREWORK_EFFECT("minecraft:firework_explosion"),
    SKULL("minecraft:profile", "minecraft:note_block_sound"),
    ENCHANTED_BOOK("minecraft:stored_enchantments"),
    LEATHER("minecraft:dyed_color"),
    BANNER("minecraft:banner_patterns"),
    SHIELD("minecraft:banner_patterns", "minecraft:base_color", "minecraft:block_entity_data"),
    CROSSBOW("minecraft:charged_projectiles"),
    BLOCK_STATE(
            "minecraft:block_entity_data",
            "minecraft:container",
            "minecraft:container_loot",
            "minecraft:lock");

    private final Set<String> components;

    MetaKind(String... components) {
        this.components = Set.of(components);
    }

    Set<String> components() {
        return components;
    }

    private static final Set<String> BLOCK_STATES =
            Set.of(
                    "furnace",
                    "chest",
                    "trapped_chest",
                    "jukebox",
                    "dispenser",
                    "dropper",
                    "spawner",
                    "trial_spawner",
                    "vault",
                    "crafter",
                    "brewing_stand",
                    "enchanting_table",
                    "command_block",
                    "chain_command_block",
                    "repeating_command_block",
                    "beacon",
                    "daylight_detector",
                    "hopper",
                    "comparator",
                    "structure_block",
                    "ender_chest",
                    "barrel",
                    "bell",
                    "blast_furnace",
                    "campfire",
                    "soul_campfire",
                    "jigsaw",
                    "lectern",
                    "smoker",
                    "beehive",
                    "bee_nest",
                    "sculk_catalyst",
                    "sculk_shrieker",
                    "sculk_sensor",
                    "calibrated_sculk_sensor",
                    "chiseled_bookshelf",
                    "decorated_pot",
                    "suspicious_sand",
                    "suspicious_gravel");

    private static final Set<String> SKULLS =
            Set.of(
                    "player_head",
                    "skeleton_skull",
                    "wither_skeleton_skull",
                    "zombie_head",
                    "creeper_head",
                    "dragon_head",
                    "piglin_head");

    static MetaKind of(String key) {
        if (!key.startsWith("minecraft:")) {
            return BASE;
        }
        String path = key.substring("minecraft:".length());
        return switch (path) {
            case "writable_book" -> BOOK;
            case "written_book" -> SIGNED_BOOK;
            case "potion", "splash_potion", "lingering_potion", "tipped_arrow" -> POTION;
            case "firework_rocket" -> FIREWORK;
            case "firework_star" -> FIREWORK_EFFECT;
            case "enchanted_book" -> ENCHANTED_BOOK;
            case "shield" -> SHIELD;
            case "crossbow" -> CROSSBOW;
            case "leather_helmet",
                    "leather_chestplate",
                    "leather_leggings",
                    "leather_boots",
                    "leather_horse_armor",
                    "wolf_armor" ->
                    LEATHER;
            default -> {
                if (SKULLS.contains(path)) {
                    yield SKULL;
                }
                if (path.endsWith("_banner")) {
                    yield BANNER;
                }
                if (BLOCK_STATES.contains(path)
                        || path.endsWith("shulker_box")
                        || path.endsWith("_sign")) {
                    yield BLOCK_STATE;
                }
                yield BASE;
            }
        };
    }
}
