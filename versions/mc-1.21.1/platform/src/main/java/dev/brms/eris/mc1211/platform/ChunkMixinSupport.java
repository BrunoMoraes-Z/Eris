// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;

/**
 * Entry of the chunk Mixins into the bridge (ADR-070 track K). The switch is one volatile handler
 * field, null unless a plugin listens, so a server without such plugins pays one volatile read.
 *
 * <p>It also holds the chunk that is <em>offered</em> while plugins are asked about its unload: the
 * holder has left the game's updating map and may have left its visible map, so without the offer a
 * read of the chunk (a mod's, the game's or a plugin's {@code getBlockEntity}) would add a ticket
 * and revive it, and a changed block entity would not mark the chunk unsaved and be lost.
 */
public final class ChunkMixinSupport {

    /** What the Mixins call; implemented by the bridge's chunk hooks. Never throws. */
    public interface Handler {

        /**
         * A holder is about to leave the pending unloads and be saved. Returns true when plugins
         * were asked, so {@link #unloadDone} may find the holder revived.
         */
        boolean unloading(ServerLevel level, long pos, ChunkHolder holder);

        /** The unload happened ({@code removed}) or the holder was taken back. */
        void unloadDone(
                ServerLevel level, long pos, ChunkHolder holder, boolean removed, boolean asked);

        /** Whether the entity unload is asked at all. */
        boolean wantsEntityUnload();

        /**
         * Whether plugins were asked about the entities of this chunk too recently to ask again:
         * the chunk then keeps them and is tried again later.
         */
        boolean entitiesHeld(PersistentEntitySectionManager<?> manager, long pos);

        /** The entities of a chunk are about to be stored and removed. */
        void entitiesUnloading(PersistentEntitySectionManager<?> manager, long pos);

        /** A plugin made the chunk visible again while asked about the unload of its entities. */
        void entitiesKept(PersistentEntitySectionManager<?> manager, long pos);

        /** The entities of a chunk arrived from disk and are in the world. */
        void entitiesLoaded(PersistentEntitySectionManager<?> manager, long pos);

        /** The packet that drops a chunk from a player's client was sent. */
        void chunkDropped(ServerPlayer player, ChunkPos pos);
    }

    /** One offered chunk; a chunk may be offered while another one already is. */
    private record Offer(
            ServerLevel level, long pos, ChunkHolder holder, Thread thread, Offer previous) {}

    private static volatile Handler handler;
    private static volatile Offer offered;

    private ChunkMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void set(Handler next) {
        handler = next;
    }

    /** Switches off what {@code held} still holds; a newer handler stays. */
    public static void clear(Handler held) {
        if (handler == held) {
            handler = null;
        }
    }

    /**
     * Makes {@code chunk} readable through the game's chunk lookups until {@link #withdraw}.
     * Returns what {@code withdraw} needs back.
     */
    public static LevelChunk offer(ServerLevel level, ChunkHolder holder, LevelChunk chunk) {
        LevelChunk before = holder.currentlyLoading;
        offered =
                new Offer(level, chunk.getPos().toLong(), holder, Thread.currentThread(), offered);
        holder.currentlyLoading = chunk;
        return before;
    }

    /** Ends the last {@link #offer} of {@code holder}. */
    public static void withdraw(ChunkHolder holder, LevelChunk before) {
        holder.currentlyLoading = before;
        Offer current = offered;
        if (current != null) {
            offered = current.previous();
        }
    }

    /** The offered holder at {@code pos}, or null; only for the thread that offered it. */
    public static ChunkHolder offered(ServerLevel level, long pos) {
        for (Offer offer = offered; offer != null; offer = offer.previous()) {
            if (offer.pos() == pos
                    && offer.level() == level
                    && offer.thread() == Thread.currentThread()) {
                return offer.holder();
            }
        }
        return null;
    }
}
