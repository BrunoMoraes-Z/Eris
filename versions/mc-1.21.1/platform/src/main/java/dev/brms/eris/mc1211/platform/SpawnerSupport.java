// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * What a mob spawner, a trial spawner or {@code /summon} is adding right now (ADR-071 track A3),
 * for the spawn hook: the reason, the spawner's block (none for a command), and whether a plugin
 * refused the root, which then refuses its riders too, as a cancelled {@code SpawnerSpawnEvent}
 * does on Paper. Server thread only; the fields cost nothing and a spawner adds rarely.
 */
public final class SpawnerSupport {

    /** One addition of a spawner. */
    public static final class Note {
        private final Entity root;
        private final ServerLevel level;
        private final BlockPos pos;
        private final boolean trial;
        private boolean refused;

        private Note(Entity root, ServerLevel level, BlockPos pos, boolean trial) {
            this.root = root;
            this.level = level;
            this.pos = pos;
            this.trial = trial;
        }

        public Entity root() {
            return root;
        }

        public ServerLevel level() {
            return level;
        }

        /** The spawner's block, or null for {@code /summon}. */
        public BlockPos pos() {
            return pos;
        }

        public boolean trial() {
            return trial;
        }

        public boolean refused() {
            return refused;
        }

        public void refuse() {
            refused = true;
        }

        /** Whether {@code entity} is the root or rides it. */
        public boolean covers(Entity entity) {
            return entity == root || entity.getRootVehicle() == root;
        }
    }

    private static Note current;

    private SpawnerSupport() {}

    public static Note current() {
        return current;
    }

    /** Returns the note that was there, for {@link #end}. */
    public static Note begin(Entity root, ServerLevel level, BlockPos pos, boolean trial) {
        Note outer = current;
        current = new Note(root, level, pos, trial);
        return outer;
    }

    public static void end(Note outer) {
        current = outer;
    }
}
