// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;

/**
 * Entry of the entity state Mixins into the bridge (ADR-050). Each hook has its own switch, one
 * volatile handler field that is null unless a plugin listens. The notes (who is about to set an
 * entity on fire; the timer a conversion may need back) are one main thread record each, written
 * only while their hook is on, matched by identity and cleared by the next decision.
 */
public final class EntityStateMixinSupport {

    /** What set an entity on fire. */
    public enum Fire {
        /** No event: the game ignites as if Eris were absent. */
        SILENT,
        LAVA,
        FIRE_BLOCK,
        LIGHTNING,
        ENTITY
    }

    /**
     * @param block the fire block, or null
     * @param combuster the entity that ignites, or null
     */
    public record Ignition(Fire fire, BlockPos block, Entity combuster) {}

    /** Implemented by the bridge. No method throws. */
    public interface Combust {
        /**
         * {@code entity} is about to burn for {@code seconds}. False: the game must not ignite it.
         */
        boolean allows(Entity entity, float seconds);
    }

    public interface Tame {
        /** True when a plugin refused. */
        boolean refuses(Animal animal, Player tamer);
    }

    public interface Conversion {
        /** {@code Mob#convertTo}. False: keep the original. */
        boolean allows(Mob original, Mob replacement);

        /** A pig or villager struck by lightning. False: nothing happens to it. */
        boolean allowsZap(LivingEntity original, LivingEntity replacement, LightningBolt bolt);
    }

    public interface Power {
        /** False: the creeper stays uncharged. */
        boolean allows(Creeper creeper, LightningBolt bolt);
    }

    private static volatile Combust combust;
    private static volatile Tame tame;
    private static volatile Conversion conversion;
    private static volatile Power power;
    // Server thread only.
    private static Entity ignited;
    private static Ignition ignition;
    private static LivingEntity converting;
    private static Consumer<Integer> timer;

    private EntityStateMixinSupport() {}

    public static Combust combust() {
        return combust;
    }

    public static Tame tame() {
        return tame;
    }

    public static Conversion conversion() {
        return conversion;
    }

    public static Power power() {
        return power;
    }

    /** Sets every switch; null turns one off. Any thread. */
    public static void set(Combust nextCombust, Tame nextTame, Conversion next, Power nextPower) {
        combust = nextCombust;
        tame = nextTame;
        conversion = next;
        power = nextPower;
    }

    /** {@code victim} is about to be ignited; nothing happens while the combust hook is off. */
    public static void note(Entity victim, Fire fire, BlockPos block, Entity combuster) {
        if (combust != null && !victim.level().isClientSide) {
            ignited = victim;
            ignition = new Ignition(fire, block == null ? null : block.immutable(), combuster);
        }
    }

    /** What was noted for {@code victim}, or null; forgets the note. Server thread. */
    public static Ignition takeIgnition(Entity victim) {
        Ignition noted = ignited == victim ? ignition : null;
        ignited = null;
        ignition = null;
        return noted;
    }

    /** NeoForge asked whether {@code entity} may convert, and handed over its timer's setter. */
    public static void noteTimer(LivingEntity entity, Consumer<Integer> setter) {
        if (conversion != null && !entity.level().isClientSide) {
            converting = entity;
            timer = setter;
        }
    }

    /** The noted timer setter of {@code entity}, or null; forgets the note. Server thread. */
    public static Consumer<Integer> takeTimer(LivingEntity entity) {
        Consumer<Integer> noted = converting == entity ? timer : null;
        converting = null;
        timer = null;
        return noted;
    }

    /** Forgets every note. Server thread. */
    public static void clearNotes() {
        ignited = null;
        ignition = null;
        converting = null;
        timer = null;
    }
}
