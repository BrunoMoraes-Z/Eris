// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import javax.annotation.Nullable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import net.minecraft.world.entity.player.Player;

/**
 * Entry of the Mixins of ADR-071 track E2 (movement states of mobs) into the bridge. Each switch is
 * one volatile field, null unless a plugin listens to that hook. The handler never throws. The
 * answers "true" and the unchanged value are the game's own behaviour.
 */
public final class MobMovementMixinSupport {

    /** Escape reasons the game has a site for (Paper 1.21.1 build 133). */
    public enum Escape {
        RUNAWAY,
        INDIRECT,
        STARE
    }

    public interface Handler {
        /** Whether gliding may change to {@code on}. */
        boolean glide(LivingEntity entity, boolean on);

        /** Whether swimming may change to {@code on}. */
        boolean swim(LivingEntity entity, boolean on);

        /** The pose is about to change. Only reports. */
        void pose(Entity entity, Pose pose);

        /** Whether a ridden horse may jump. */
        boolean horseJump(AbstractHorse horse, int strength);

        /** Whether the creeper is lit: {@code true} unless a plugin refused. */
        boolean ignite(Creeper creeper);

        /** The anger time to write, or a negative number to refuse the anger. */
        int anger(ZombifiedPiglin piglin, int time);

        /** Whether the enderman takes the look as a challenge, given the game's answer. */
        boolean stare(EnderMan enderman, Player player, boolean looking);

        /** Whether the enderman may teleport away. */
        boolean escape(EnderMan enderman, Escape reason);
    }

    private static volatile Handler glide;
    private static volatile Handler swim;
    private static volatile Handler pose;
    private static volatile Handler horseJump;
    private static volatile Handler ignite;
    private static volatile Handler anger;
    private static volatile Handler stare;
    private static volatile Handler escape;

    private MobMovementMixinSupport() {}

    @Nullable
    public static Handler glide() {
        return glide;
    }

    @Nullable
    public static Handler swim() {
        return swim;
    }

    @Nullable
    public static Handler pose() {
        return pose;
    }

    @Nullable
    public static Handler horseJump() {
        return horseJump;
    }

    @Nullable
    public static Handler ignite() {
        return ignite;
    }

    @Nullable
    public static Handler anger() {
        return anger;
    }

    @Nullable
    public static Handler stare() {
        return stare;
    }

    @Nullable
    public static Handler escape() {
        return escape;
    }

    public static void set(
            @Nullable Handler glideHandler,
            @Nullable Handler swimHandler,
            @Nullable Handler poseHandler,
            @Nullable Handler horseJumpHandler,
            @Nullable Handler igniteHandler,
            @Nullable Handler angerHandler,
            @Nullable Handler stareHandler,
            @Nullable Handler escapeHandler) {
        glide = glideHandler;
        swim = swimHandler;
        pose = poseHandler;
        horseJump = horseJumpHandler;
        ignite = igniteHandler;
        anger = angerHandler;
        stare = stareHandler;
        escape = escapeHandler;
    }
}
