// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: conversion and hunting of {@code AbstractPiglin}. Reason: {@code PiglinBridge} (ADR-071
 * "Mob data"). The calls dispatch virtually and nothing is injected.
 */
@Mixin(value = AbstractPiglin.class, priority = ProtectionMixinPriority.VALUE)
public interface AbstractPiglinAccess {

    @Invoker("isImmuneToZombification")
    boolean eris$immune();

    @Invoker("canHunt")
    boolean eris$canHunt();

    @Accessor("timeInOverworld")
    int eris$timeInOverworld();

    @Accessor("timeInOverworld")
    void eris$setTimeInOverworld(int ticks);
}
