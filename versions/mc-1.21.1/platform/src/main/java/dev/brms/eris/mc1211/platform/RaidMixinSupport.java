// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.raid.Raid;

/**
 * Entry of the raid Mixins into the bridge (ADR-070 track R). One volatile handler, null unless a
 * plugin listens to a raid event.
 */
public final class RaidMixinSupport {

    /** What the Mixins call; implemented by the bridge's raid hooks. None of them throws. */
    public interface Handler {
        /** A player is about to start a raid or add omen to one. False when a plugin refused. */
        boolean trigger(Raid raid, ServerPlayer player);

        /** The raid spawned a wave. */
        void wave(Raid raid);

        /** The raid just became a victory or a loss. */
        void finish(Raid raid);

        /** The raid is about to stop. */
        void stop(Raid raid);
    }

    private static volatile Handler handler;

    private RaidMixinSupport() {}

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
}
