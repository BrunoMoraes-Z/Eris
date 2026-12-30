// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.EntityDiscard;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;

/**
 * Entry of the Mixins of an entity's life in a world into the bridge (ADR-071 track A3): added,
 * removed, discarded, tracked and untracked.
 *
 * <p>No plugin is asked while the game walks its own entity collections. A region counts those
 * walks; what happens inside one is queued and delivered when the outermost region ends, in the
 * order it happened. Regions of the chunk system (status changes, entity loads and unloads, saves)
 * do not deliver at their end: the next entity manager tick does, since a handler that loads a
 * chunk there could wait for itself. A chunk being promoted to full (block entity loads, mods'
 * chunk load listeners, the chunk's entities) delivers nothing at all. A tracking question is
 * queued the same way, and the pairing with the client happens after the answer.
 *
 * <p>Without plugins the handler is null: the region is an integer, nothing is allocated, noted or
 * queued. Server thread only.
 */
public final class EntityLifeSupport {

    /** The plugin side. Each method returns at once when nothing listens to it. */
    public interface Handler {
        void added(Entity entity, ServerLevel level);

        void removed(Entity entity, ServerLevel level);

        void discarded(Entity entity, EntityDiscard.Cause cause);

        void untracked(ServerPlayer viewer, Entity entity);

        /** Whether tracking is asked about at all. */
        boolean wantsTrack();

        /** Whether {@code entity} may be shown to {@code viewer}. */
        boolean mayTrack(ServerPlayer viewer, Entity entity);
    }

    /** Deliveries nested in deliveries; past this the rest waits, so nothing loops for ever. */
    private static final int MAX_NESTING = 8;

    private enum Kind {
        ADDED,
        REMOVED,
        DISCARDED,
        UNTRACKED,
        TRACK
    }

    private record Report(
            Kind kind,
            Entity entity,
            ServerLevel level,
            EntityDiscard.Cause cause,
            ServerPlayer viewer,
            ServerEntity tracker,
            Set<ServerPlayerConnection> seenBy,
            Object trackedEntry) {}

    /** A queued tracking question, by identity: an entity equals any other with its id. */
    private record Asked(ServerEntity tracker, ServerPlayer viewer) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Asked asked
                    && asked.tracker == tracker
                    && asked.viewer == viewer;
        }

        @Override
        public int hashCode() {
            return 31 * System.identityHashCode(tracker) + System.identityHashCode(viewer);
        }
    }

    private static final ArrayDeque<Report> QUEUE = new ArrayDeque<>();
    private static final Set<Asked> ASKED = new HashSet<>();
    private static volatile Handler handler;
    // Server thread only.
    private static int depth;
    // Chunk promotions running; a safe point does not reset it.
    private static int loading;
    private static int delivering;
    private static Entity discarding;
    private static Entity noted;
    private static EntityDiscard.Cause notedCause;

    private EntityLifeSupport() {}

    public static Handler handler() {
        return handler;
    }

    /** Installs the handler; what was queued for an older one is let go. */
    public static void set(Handler next) {
        if (next == null) {
            pairPending();
            QUEUE.clear();
            ASKED.clear();
            noted = null;
        }
        handler = next;
    }

    public static void clear(Handler expected) {
        if (handler == expected) {
            set(null);
        }
    }

    /** Before a walk over the game's entity collections. */
    public static void enter() {
        if (RidingMixinSupport.onServerThread()) {
            depth++;
        }
    }

    /**
     * Before a chunk is promoted to full: nothing is delivered until {@link #exitLoading}, since a
     * handler that loads a chunk there waits for itself.
     *
     * @return whether it counted, which {@link #exitLoading} must then undo
     */
    public static boolean enterLoading() {
        if (!RidingMixinSupport.onServerThread()) {
            return false;
        }
        loading++;
        return true;
    }

    /** After the promotion; what it queued waits for the next entity manager tick. */
    public static void exitLoading() {
        loading--;
    }

    /** After a walk that may deliver what it queued. */
    public static void exit() {
        if (!RidingMixinSupport.onServerThread()) {
            return;
        }
        if (depth > 0) {
            depth--;
        }
        if (!QUEUE.isEmpty()) {
            flush();
        }
    }

    /** After a walk of the chunk system: nothing is delivered here. */
    public static void exitQuietly() {
        if (RidingMixinSupport.onServerThread() && depth > 0) {
            depth--;
        }
    }

    /**
     * A safe point outside every walk (the entity manager tick, a save): delivers what waits. The
     * count starts over, so a walk left by an exception does not stop delivery for good.
     */
    public static void safePoint() {
        if (!RidingMixinSupport.onServerThread()) {
            return;
        }
        depth = 0;
        if (!QUEUE.isEmpty()) {
            flush();
        }
    }

    /** Delivers what waits, unless a walk runs, a chunk is loading or deliveries nest too deep. */
    public static void flush() {
        if (depth != 0
                || loading != 0
                || delivering >= MAX_NESTING
                || RidingMixinSupport.chunkLoading()
                || !RidingMixinSupport.onServerThread()) {
            return;
        }
        delivering++;
        try {
            // Only what waits now: a handler that keeps causing more does not keep the tick.
            for (int left = QUEUE.size(); left > 0 && !QUEUE.isEmpty(); left--) {
                deliver(QUEUE.poll());
            }
        } finally {
            delivering--;
        }
    }

    private static void deliver(Report report) {
        if (report.kind() == Kind.TRACK) {
            ASKED.remove(new Asked(report.tracker(), report.viewer()));
        }
        Handler current = handler;
        if (current == null) {
            return;
        }
        switch (report.kind()) {
            case ADDED -> current.added(report.entity(), report.level());
            case REMOVED -> current.removed(report.entity(), report.level());
            case DISCARDED -> {
                Entity outer = discarding;
                discarding = report.entity();
                try {
                    current.discarded(report.entity(), report.cause());
                } finally {
                    discarding = outer;
                }
            }
            case UNTRACKED -> current.untracked(report.viewer(), report.entity());
            case TRACK -> {
                if (stillWaiting(report)) {
                    boolean shown = current.mayTrack(report.viewer(), report.entity());
                    // The handler may have removed the entity or the player, or hidden it.
                    if (shown && stillWaiting(report)) {
                        report.tracker().addPairing(report.viewer());
                    }
                }
            }
        }
    }

    private static boolean stillWaiting(Report report) {
        return current(report.entity(), report.trackedEntry())
                && !report.entity().isRemoved()
                && !report.viewer().isRemoved()
                && report.viewer().level() == report.entity().level()
                && report.seenBy().contains(report.viewer().connection);
    }

    /**
     * Whether {@code tracked} is still the level's tracker of the entity. A chunk that stops being
     * accessible drops the tracker and leaves the entity and its {@code seenBy} as they are;
     * pairing through the dropped one would leave a ghost on the client.
     */
    private static boolean current(Entity entity, Object tracked) {
        return entity.level() instanceof ServerLevel level
                && level.getChunkSource().chunkMap.entityMap.get(entity.getId()) == tracked;
    }

    /** Nobody is left to ask: what waited for an answer is shown. */
    private static void pairPending() {
        if (QUEUE.isEmpty() || !RidingMixinSupport.onServerThread()) {
            return;
        }
        for (Report report : QUEUE.toArray(Report[]::new)) {
            if (report.kind() == Kind.TRACK && stillWaiting(report)) {
                QUEUE.remove(report);
                ASKED.remove(new Asked(report.tracker(), report.viewer()));
                report.tracker().addPairing(report.viewer());
            }
        }
    }

    private static void report(Report report) {
        QUEUE.add(report);
        if (depth == 0) {
            flush();
        }
    }

    /** An entity started to be tracked by its level. */
    public static void added(Entity entity) {
        if (handler != null
                && entity.level() instanceof ServerLevel level
                && RidingMixinSupport.onServerThread()) {
            report(new Report(Kind.ADDED, entity, level, null, null, null, null, null));
        }
    }

    /** An entity left its level. */
    public static void removed(Entity entity, ServerLevel level) {
        if (handler != null && level.getServer().isSameThread()) {
            report(new Report(Kind.REMOVED, entity, level, null, null, null, null, null));
        }
    }

    /** A viewer no longer sees an entity. */
    public static void untracked(ServerPlayer viewer, Entity entity) {
        if (handler != null && RidingMixinSupport.onServerThread()) {
            report(new Report(Kind.UNTRACKED, entity, null, null, viewer, null, null, null));
        }
    }

    /**
     * The head of {@code Entity#setRemoved}, for an entity that is in a world. Delivered before the
     * game removes it, unless a walk is running.
     */
    public static void removing(Entity entity, Entity.RemovalReason reason) {
        if (handler == null
                || entity == discarding
                || entity instanceof ServerPlayer
                || !(entity.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) {
            return;
        }
        EntityDiscard.Cause cause =
                switch (reason) {
                    case KILLED -> EntityDiscard.Cause.DEATH;
                    case UNLOADED_TO_CHUNK -> EntityDiscard.Cause.UNLOAD;
                    case UNLOADED_WITH_PLAYER -> EntityDiscard.Cause.PLAYER_QUIT;
                    case DISCARDED -> entity == noted ? notedCause : EntityDiscard.Cause.DISCARD;
                    // A change of dimension raises no event, as on Paper.
                    case CHANGED_DIMENSION -> null;
                };
        if (cause != null) {
            report(new Report(Kind.DISCARDED, entity, level, cause, null, null, null, null));
        }
    }

    /**
     * {@code ServerEntity#addPairing} is about to run for a new viewer: whether it may. False also
     * when the question waits for the walk to end, which then pairs.
     */
    public static boolean tracking(
            Object trackedEntry,
            ServerEntity tracker,
            Set<ServerPlayerConnection> seenBy,
            ServerPlayer viewer,
            Entity entity) {
        Handler current = handler;
        if (current == null || !current.wantsTrack() || !RidingMixinSupport.onServerThread()) {
            return true;
        }
        if (depth == 0
                && loading == 0
                && !RidingMixinSupport.chunkLoading()
                && delivering < MAX_NESTING) {
            delivering++;
            try {
                return current.mayTrack(viewer, entity)
                        && current(entity, trackedEntry)
                        && !entity.isRemoved()
                        && !viewer.isRemoved()
                        && seenBy.contains(viewer.connection);
            } finally {
                delivering--;
            }
        }
        if (!ASKED.add(new Asked(tracker, viewer))) {
            return false;
        }
        QUEUE.add(
                new Report(Kind.TRACK, entity, null, null, viewer, tracker, seenBy, trackedEntry));
        return false;
    }

    /**
     * The game is about to discard {@code entity} for {@code cause}. Returns what {@link #endNote}
     * needs; a no-op without plugins.
     */
    public static Object[] note(Entity entity, EntityDiscard.Cause cause) {
        if (handler == null || !RidingMixinSupport.onServerThread()) {
            return null;
        }
        Object[] outer = {noted, notedCause};
        noted = entity;
        notedCause = cause;
        return outer;
    }

    public static void endNote(Object[] outer) {
        if (outer != null) {
            noted = (Entity) outer[0];
            notedCause = (EntityDiscard.Cause) outer[1];
        }
    }
}
