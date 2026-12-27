// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * What a particle needs besides its type (ADR-066): the closed set of the game's own forms. A
 * particle type of a mod with a form of its own cannot be sent through the bridge.
 */
public sealed interface ParticleData {

    /** No data, for every simple particle type, a mod's included. */
    ParticleData NONE = new None();

    /** See {@link #NONE}. */
    record None() implements ParticleData {}

    /** Coloured dust; {@code rgb} without alpha. The game limits the size. */
    record Dust(int rgb, float size) implements ParticleData {}

    /** Dust that changes colour. */
    record DustTransition(int fromRgb, int toRgb, float size) implements ParticleData {}

    /** A particle with the look of a block; the state in the form of {@link BlockTypeInfo}. */
    record Block(String state) implements ParticleData {
        public Block {
            Objects.requireNonNull(state, "state");
        }
    }

    /** A particle with the look of an item. */
    record Item(ItemSnapshot stack) implements ParticleData {
        public Item {
            Objects.requireNonNull(stack, "stack");
        }
    }

    /** A tinted particle; {@code argb} with alpha. */
    record Tint(int argb) implements ParticleData {}

    /** The rotation of a sculk charge, in radians. */
    record Roll(float radians) implements ParticleData {}

    /** The delay of a shriek, in ticks. */
    record Delay(int ticks) implements ParticleData {}

    /** A vibration that travels to a block. */
    record VibrationToBlock(BlockCoord target, int arrivalTicks) implements ParticleData {
        public VibrationToBlock {
            Objects.requireNonNull(target, "target");
        }
    }

    /** A vibration that travels to an entity. */
    record VibrationToEntity(EntityBridge target, int arrivalTicks) implements ParticleData {
        public VibrationToEntity {
            Objects.requireNonNull(target, "target");
        }
    }
}
