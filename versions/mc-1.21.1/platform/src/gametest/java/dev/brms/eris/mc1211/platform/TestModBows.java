// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Stand-ins for a mod's bow (the game's shot through a subclass) and for a mod's arrow that builds
 * its entity from the drawn stack itself instead of a copy.
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModBows {

    /** Created when the registry event runs. */
    public static volatile Item BOW;

    public static volatile Item ARROW;

    private TestModBows() {}

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        event.register(
                Registries.ITEM,
                helper -> {
                    BOW = new ModBow();
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "long_bow"), BOW);
                    ARROW = new UncopiedArrow();
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "uncopied_arrow"),
                            ARROW);
                });
    }

    private static final class ModBow extends BowItem {

        ModBow() {
            super(new Item.Properties().durability(100));
        }
    }

    private static final class UncopiedArrow extends ArrowItem {

        UncopiedArrow() {
            super(new Item.Properties());
        }

        @Override
        public AbstractArrow createArrow(
                Level level, ItemStack ammo, LivingEntity shooter, ItemStack weapon) {
            return new Arrow(level, shooter, ammo, weapon);
        }
    }
}
