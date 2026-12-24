// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.Collection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;

/**
 * Entry of {@code LivingDeathMixin} and {@code LivingDropsMixin} into the bridge (ADR-044 sections
 * 4 and 4a): one volatile handler field each, null unless a plugin listens. A handler never throws.
 */
public final class DeathMixinSupport {

    /** The drops of a death, after every mod had its say. */
    public interface Drops {
        /**
         * @param drops the entities the game is about to add; the handler may change it
         * @param cancelled whether the game will add none of them
         */
        void dropping(LivingEntity entity, Collection<ItemEntity> drops, boolean cancelled);
    }

    /** The death of a real player, after every mod had the chance to prevent it. */
    public interface PlayerDeaths {
        void died(ServerPlayer player, DamageSource source);
    }

    private static volatile Drops drops;
    private static volatile PlayerDeaths playerDeaths;

    private DeathMixinSupport() {}

    public static Drops drops() {
        return drops;
    }

    public static PlayerDeaths playerDeaths() {
        return playerDeaths;
    }

    public static void set(Drops handler) {
        drops = handler;
    }

    public static void setPlayers(PlayerDeaths handler) {
        playerDeaths = handler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clear(Object handler) {
        if (drops == handler) {
            drops = null;
        }
        if (playerDeaths == handler) {
            playerDeaths = null;
        }
    }
}
