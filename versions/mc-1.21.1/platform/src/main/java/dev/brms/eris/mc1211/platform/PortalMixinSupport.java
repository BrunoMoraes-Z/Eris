// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.PortalEnter;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.portal.PortalShape;

/**
 * Entry of the portal Mixins into the bridge (ADR-064 section 1). Each switch is one volatile
 * handler field, null unless a plugin listens. A handler never throws. Server thread only.
 */
public final class PortalMixinSupport {

    /** What the search on the other side is done with, set around it for {@code PortalForcer}. */
    public static final class Scope {
        /** A radius nobody changed: what the game or a mod passes is used. */
        public static final int UNSET = -1;

        private final Entity traveller;
        private final int searchRadius;
        private final int creationRadius;
        private final boolean canCreate;
        private boolean refused;

        public Scope(Entity traveller, int searchRadius, int creationRadius, boolean canCreate) {
            this.traveller = traveller;
            this.searchRadius = searchRadius;
            this.creationRadius = creationRadius;
            this.canCreate = canCreate;
        }

        public Entity traveller() {
            return traveller;
        }

        public int searchRadius() {
            return searchRadius;
        }

        public int creationRadius() {
            return creationRadius;
        }

        public boolean canCreate() {
            return canCreate;
        }

        /** Whether a plugin is why no portal is built. */
        public boolean refused() {
            return refused;
        }

        public void refuse() {
            refused = true;
        }
    }

    /** Where a nether portal search goes; {@code scope} is null when the travel is cancelled. */
    public record Search(
            ServerLevel level, BlockPos exit, boolean toNether, WorldBorder border, Scope scope) {}

    /** One block write the portal builder held back. */
    public record Write(BlockPos pos, BlockState state, int flags) {}

    /** A mod's portal was asked about; a null transition keeps the entity where it is. */
    public record ModTravel(DimensionTransition transition) {}

    public interface Portals {
        /**
         * A portal that is none of the game's three answered {@code transition}.
         *
         * @return null when no plugin was asked: the travel is none of this hook's
         */
        ModTravel mod(Entity entity, ServerLevel from, DimensionTransition transition);

        /** A search for the exit of a nether portal is about to start. */
        Search nether(
                Entity entity,
                ServerLevel level,
                BlockPos exit,
                boolean toNether,
                WorldBorder border);

        /** The transition through an End portal; null keeps the entity where it is. */
        DimensionTransition end(Entity entity, DimensionTransition transition);

        /** Whether a portal builder has to hold its writes back and ask. */
        boolean watchesCreation();

        /** Whether the collected portal may be built. */
        boolean pair(ServerLevel level, Scope scope, List<Write> writes);

        /** Whether the End platform may be built. */
        boolean platform(ServerLevel level, BlockPos origin, Entity entity);

        /** The shape a fire is about to light, or empty when refused. */
        Optional<PortalShape> fire(ServerLevel level, Optional<PortalShape> shape);
    }

    public interface Causes {
        /** {@code entity} is about to leave through {@code portal} to {@code transition}. */
        void leaving(Entity entity, Portal portal, DimensionTransition transition);
    }

    /** Whether an entity may be taken in by the portal it stands in (ADR-071). Every tick there. */
    public interface Entering {
        boolean enter(Entity entity, Level level, BlockPos pos, PortalEnter.Type type);
    }

    /** A wait in a nether portal is over (ADR-071). */
    public interface Ready {
        /**
         * {@code target} is the world the game is about to search, possibly null.
         *
         * @return the world to search; null keeps the entity where it is
         */
        ServerLevel ready(Entity entity, ServerLevel target);
    }

    /**
     * The last word on where {@code Entity#changeDimension} takes an entity that is no player,
     * after every mod agreed to the travel (ADR-071).
     */
    public interface Transit {
        /**
         * @return {@code transition} itself when nothing changes, another one for a change, or null
         *     to keep the entity where it is
         */
        DimensionTransition transit(Entity entity, DimensionTransition transition);
    }

    private static volatile Entering entering;
    private static volatile Ready ready;
    private static volatile Transit gateway;
    private static volatile Transit exit;
    private static volatile Portals portals;
    private static volatile Causes causes;
    // Server thread only.
    private static Scope scope;
    private static boolean asked;

    private PortalMixinSupport() {}

    public static Portals portals() {
        return portals;
    }

    public static Causes causes() {
        return causes;
    }

    public static void set(Portals handler) {
        portals = handler;
    }

    public static void setCauses(Causes handler) {
        causes = handler;
    }

    public static Entering entering() {
        return entering;
    }

    public static Ready ready() {
        return ready;
    }

    public static Transit gateway() {
        return gateway;
    }

    public static Transit exit() {
        return exit;
    }

    public static void setEntering(Entering handler) {
        entering = handler;
    }

    public static void setReady(Ready handler) {
        ready = handler;
    }

    public static void setGateway(Transit handler) {
        gateway = handler;
    }

    public static void setExit(Transit handler) {
        exit = handler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clear(Object handler) {
        if (portals == handler) {
            portals = null;
        }
        if (causes == handler) {
            causes = null;
        }
        if (entering == handler) {
            entering = null;
        }
        if (ready == handler) {
            ready = null;
        }
        if (gateway == handler) {
            gateway = null;
        }
        if (exit == handler) {
            exit = null;
        }
    }

    /** Whether the nether or End hook asked the plugins since the flag was last reset. */
    public static boolean asked() {
        return asked;
    }

    public static void asked(boolean value) {
        asked = value;
    }

    /** Sets the scope and answers the one to {@link #restore} afterwards. */
    public static Scope enter(Scope next) {
        Scope previous = scope;
        scope = next;
        return previous;
    }

    public static void restore(Scope previous) {
        scope = previous;
    }

    /** The scope of the search on this thread, or null. */
    public static Scope scope(ServerLevel level) {
        Scope current = scope;
        return current != null && level.getServer().isSameThread() ? current : null;
    }
}
