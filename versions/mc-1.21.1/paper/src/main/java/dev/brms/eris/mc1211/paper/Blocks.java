// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockTypeInfo;
import dev.brms.eris.bridge.PistonReaction;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Material;
import org.bukkit.block.Biome;
import org.bukkit.block.PistonMoveReaction;
import org.bukkit.block.data.BlockData;

/**
 * Block facts and block data for the binding (ADR-022): the bridge's registry facts cached by key,
 * the state-string helpers, and the one place that maps a block key to a {@link Material} (a modded
 * block without a constant answers the placeholder of ADR-020, its key stays on the data) and a
 * biome key to a {@link Biome}.
 */
public final class Blocks {

    private final ErisServer server;
    private final ConcurrentHashMap<String, Optional<BlockTypeInfo>> infos =
            new ConcurrentHashMap<>();

    /**
     * Material per canonical state string, so that reading a cell of a chunk snapshot allocates
     * nothing (ADR-022 Amendment E). Bounded by the game's block states.
     */
    private final ConcurrentHashMap<String, Material> materials = new ConcurrentHashMap<>();

    private static final Map<String, Biome> BIOMES = biomes();

    Blocks(ErisServer server) {
        this.server = server;
    }

    /** Facts about a block by key. */
    Optional<BlockTypeInfo> info(String key) {
        return infos.computeIfAbsent(key, k -> server.bridge().blocks().type(k));
    }

    /** The block key of a state string: the text before the property list. */
    public static String keyOf(String state) {
        int open = state.indexOf('[');
        return open < 0 ? state : state.substring(0, open);
    }

    private static Map<String, Biome> biomes() {
        Map<String, Biome> map = new HashMap<>();
        for (Biome biome : Biome.values()) {
            if (biome != Biome.CUSTOM) {
                map.put(biome.getKey().toString(), biome);
            }
        }
        return Map.copyOf(map);
    }

    /**
     * The Bukkit biome of a registry key. A mod's or a datapack's biome has its own constant
     * (ADR-057, where Paper says {@code CUSTOM}); a key without one is {@link Biome#CUSTOM}.
     */
    static Biome biomeOf(String biomeKey) {
        Biome biome = BIOMES.get(biomeKey);
        return biome != null ? biome : Biome.CUSTOM;
    }

    /** The material of a canonical state string, cached; see {@link #materialOf}. */
    Material material(String state) {
        Material material = materials.get(state);
        if (material == null) {
            material = materialOfState(state);
            materials.put(state, material);
        }
        return material;
    }

    /** The material of a block key; the placeholder for a block without a constant. */
    static Material materialOf(String blockKey) {
        Material vanilla = MaterialMapping.materialOf(blockKey);
        return vanilla != null ? vanilla : ErisItems.PLACEHOLDER;
    }

    /** The material of a state string. */
    static Material materialOfState(String state) {
        return materialOf(keyOf(state));
    }

    /** The block data of a canonical state string, as plugins get it from a block. */
    public ErisBlockData dataOf(String state) {
        return data(state);
    }

    /**
     * How a state answers a piston, read from the game on every call (ADR-022 Amendment G). The
     * bridge has no answer for a state text the game cannot parse back, such as one with a mod's
     * property value name outside the parser's characters. That block answers {@code BLOCK}, so a
     * plugin takes it for one a piston does not move.
     */
    PistonMoveReaction pistonReaction(String state) {
        var reaction = server.bridge().blocks().pistonReaction(state);
        return switch (reaction.orElse(PistonReaction.BLOCK)) {
            case NORMAL -> PistonMoveReaction.MOVE;
            case DESTROY -> PistonMoveReaction.BREAK;
            case BLOCK -> PistonMoveReaction.BLOCK;
            case IGNORE -> PistonMoveReaction.IGNORE;
            case PUSH_ONLY -> PistonMoveReaction.PUSH_ONLY;
        };
    }

    /** The block data of a canonical state string. */
    ErisBlockData data(String state) {
        return server.objects().blockData(state, null);
    }

    /** The default block data of a block key, or null when no block has this key. */
    ErisBlockData defaultData(String blockKey) {
        // Paper: data made from a bare type has no explicitly set state, so getAsString(true) is
        // the bare key and matches() puts no constraint on it (verified in the blocks
        // differential).
        return info(blockKey)
                .map(i -> server.objects().blockData(i.defaultState(), java.util.Set.of()))
                .orElse(null);
    }

    /**
     * Parses a state text the way {@code Bukkit.createBlockData(String)} does.
     *
     * @throws IllegalArgumentException when the text is not a valid state
     */
    BlockData parse(String text) {
        String canonical =
                server.bridge()
                        .blocks()
                        .parseState(text)
                        .orElseThrow(() ->
                                new IllegalArgumentException("Could not parse data: " + text));
        return server.objects().blockData(canonical, explicitProperties(text));
    }

    /** The property names written in a state text, in order. */
    static java.util.Set<String> explicitProperties(String text) {
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        int open = text.indexOf('[');
        if (open >= 0 && text.endsWith("]")) {
            for (String pair : text.substring(open + 1, text.length() - 1).split(",")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    names.add(pair.substring(0, eq).trim());
                }
            }
        }
        return names;
    }
}
