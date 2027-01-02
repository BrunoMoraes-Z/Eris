// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;

/**
 * Block registry facts and block-state text handling (ADR-022). Both are {@link AnyThread}: the
 * block registry is frozen once the server runs and the platform serves it from an immutable
 * snapshot, the guarantee Paper gives for {@code Registry.get}.
 */
public interface BlockBridge {

    /** Facts about a block by key, or empty when no block has this key. */
    @AnyThread
    Optional<BlockTypeInfo> type(String key);

    /**
     * Parses and canonicalises a block state with the game's own parser ({@code BlockStateParser}),
     * so mod properties are understood: {@code oak_log[axis=x]} (the namespace defaults to {@code
     * minecraft}) becomes {@code minecraft:oak_log[axis=x]}; a bare key gives the default state.
     * Empty when the key or a property is invalid. Block tags and NBT are not accepted.
     */
    @AnyThread
    Optional<String> parseState(String text);

    /** Block break and place hooks. */
    @AnyThread
    BlockHooks hooks();

    /** Gameplay hooks of milestone M4: interaction, damage, explosions, pistons, signs. */
    @AnyThread
    GameplayHooks gameplay();

    /**
     * The game's raw id of a block state ({@code Block#getId}), the data of the {@code STEP_SOUND}
     * level event; -1 when the state is invalid.
     */
    @AnyThread
    int stateRawId(String state);

    /**
     * How a block state answers a piston ({@code BlockState#getPistonPushReaction}), empty when the
     * state is invalid (ADR-022 Amendment G). NeoForge lets a block decide this per state, so the
     * platform asks the game on every call and never keeps the answer, and it is not a fact of
     * {@link BlockTypeInfo}, which describes the default state only.
     */
    @AnyThread
    Optional<PistonReaction> pistonReaction(String state);

    /** Every game event of the frozen registry, mod events included (ADR-069). */
    @AnyThread
    default List<GameEventInfo> gameEvents() {
        return List.of();
    }

    // --- ADR-072: silent defaults, so that a call without an implementation does no harm ---------

    /** Facts about a state in the form of {@link WorldBridge#blockState}; empty when unknown. */
    @AnyThread
    default Optional<BlockStateInfo> stateInfo(String state) {
        return Optional.empty();
    }

    /**
     * Whether a tool gets the drops of a state: the state needs no tool, or this is a right one.
     *
     * @param tool an empty stack for the bare hand
     */
    @AnyThread
    default boolean isPreferredTool(String state, ItemSnapshot tool) {
        return true;
    }
}
