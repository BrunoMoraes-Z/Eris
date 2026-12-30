// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.alchemy.Potion;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Stand-in for a mod's potion. GameTest source set only; it never ships. */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModPotions {

    /** An endless, ambient, hidden speed potion. */
    public static final ResourceLocation ENDLESS_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "endless_brew");

    /** A mod's own effect. */
    public static final ResourceLocation EFFECT_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "tingle");

    private TestModPotions() {}

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        event.register(
                Registries.MOB_EFFECT,
                helper ->
                        helper.register(
                                EFFECT_ID,
                                new net.minecraft.world.effect.MobEffect(
                                        net.minecraft.world.effect.MobEffectCategory.NEUTRAL,
                                        0x336699) {}));
        event.register(
                Registries.POTION,
                helper ->
                        helper.register(
                                ENDLESS_ID,
                                new Potion(
                                        new MobEffectInstance(
                                                MobEffects.MOVEMENT_SPEED,
                                                MobEffectInstance.INFINITE_DURATION,
                                                2,
                                                true,
                                                false,
                                                false))));
    }
}
