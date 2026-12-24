// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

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
     *
     * <p>The default throws only so that the contract compiles before its implementation. It is
     * removed once the platform and the binding's test fakes both implement the method.
     */
    @AnyThread
    default Optional<PistonReaction> pistonReaction(String state) {
        throw new UnsupportedOperationException("BlockBridge#pistonReaction");
    }
}
