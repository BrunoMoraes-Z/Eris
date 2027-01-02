// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * Facts about one block state (ADR-072), beside those of the block in {@link BlockTypeInfo}.
 *
 * @param solid {@code BlockState#isSolid}, Bukkit's {@code Block#isBuildable}
 * @param replaceable whether a block can be placed into it, such as tall grass
 * @param burnable whether lava sets it on fire
 * @param collidable whether the block stops entities at all
 * @param sounds its sounds
 */
public record BlockStateInfo(
        boolean solid, boolean replaceable, boolean burnable, boolean collidable, Sounds sounds) {

    /** The sounds of a block, by sound key; a mod's are not Bukkit constants. */
    public record Sounds(
            float volume,
            float pitch,
            String breakKey,
            String stepKey,
            String placeKey,
            String hitKey,
            String fallKey) {
        public Sounds {
            Objects.requireNonNull(breakKey, "breakKey");
            Objects.requireNonNull(stepKey, "stepKey");
            Objects.requireNonNull(placeKey, "placeKey");
            Objects.requireNonNull(hitKey, "hitKey");
            Objects.requireNonNull(fallKey, "fallKey");
        }
    }

    public BlockStateInfo {
        Objects.requireNonNull(sounds, "sounds");
    }
}
