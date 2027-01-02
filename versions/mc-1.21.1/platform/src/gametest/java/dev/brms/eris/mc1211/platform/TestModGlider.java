// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Stand-in for a mod's elytra: not an {@code ElytraItem}, it glides through NeoForge's item
 * methods, and stops when its stack is damaged, as a jetpack out of fuel (ADR-071 E2).
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModGlider {

    /** Created when the registry event runs. */
    public static volatile Item GLIDER;

    private TestModGlider() {}

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        event.register(
                Registries.ITEM,
                helper -> {
                    GLIDER = new Glider();
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "glider"), GLIDER);
                });
    }

    private static final class Glider extends Item {

        Glider() {
            super(new Item.Properties().durability(100));
        }

        @Override
        public boolean canElytraFly(ItemStack stack, LivingEntity entity) {
            return true;
        }

        @Override
        public boolean elytraFlightTick(ItemStack stack, LivingEntity entity, int flightTicks) {
            return stack.getDamageValue() == 0;
        }
    }
}
