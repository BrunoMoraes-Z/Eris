// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.ThrownEgg;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the egg Mixin into the bridge (ADR-062 section 5). The switch is one volatile handler
 * field, null unless a plugin listens. A handler never throws.
 */
public final class EggMixinSupport {

    public interface Handler {
        /**
         * An egg a real player threw hit something, with the game's two rolls {@code first} (of 8)
         * and {@code second} (of 32).
         *
         * @return true when a plugin changed the outcome: the handler then spawned what hatches and
         *     the game must hatch nothing
         */
        boolean hatched(ThrownEgg egg, ServerPlayer owner, int first, int second);
    }

    private static volatile Handler egg;

    private EggMixinSupport() {}

    public static Handler egg() {
        return egg;
    }

    public static void set(Handler handler) {
        egg = handler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clear(Object handler) {
        if (egg == handler) {
            egg = null;
        }
    }

    /** The thrower when it is a real player on the server thread, else null (ADR-016). */
    public static ServerPlayer owner(ThrownEgg egg) {
        return egg.getOwner() instanceof ServerPlayer player
                        && !(player instanceof FakePlayer)
                        && player.getServer().isSameThread()
                ? player
                : null;
    }
}
