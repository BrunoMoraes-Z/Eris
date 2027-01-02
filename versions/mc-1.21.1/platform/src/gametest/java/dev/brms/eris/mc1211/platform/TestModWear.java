// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.function.Consumer;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Stand-in for a mod's powered tool: its own {@code damageItem} takes the damage from somewhere
 * else, so the item loses no durability (ADR-071 I2).
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModWear {

    /** Created when the registry event runs. */
    public static volatile Item POWERED;

    private TestModWear() {}

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        event.register(
                Registries.ITEM,
                helper -> {
                    POWERED = new Powered();
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "powered_tool"),
                            POWERED);
                });
    }

    private static final class Powered extends Item {

        Powered() {
            super(new Item.Properties().durability(100));
        }

        @Override
        public <T extends LivingEntity> int damageItem(
                ItemStack stack, int amount, T entity, Consumer<Item> onBroken) {
            return 0;
        }
    }
}
