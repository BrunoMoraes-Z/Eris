// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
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
 * Stand-ins for a mod's bow (the game's shot through a subclass), for a mod's arrow that builds its
 * entity from the drawn stack itself instead of a copy, and for two ways Supplementaries draws: a
 * copy of a whole stack kept elsewhere, and a Multishot that pays for every arrow.
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModBows {

    /** Created when the registry event runs. */
    public static volatile Item BOW;

    public static volatile Item ARROW;

    public static volatile Item QUIVER_BOW;

    public static volatile Item PAIR_BOW;

    /** The arrows the quiver bow keeps outside the inventory. */
    public static ItemStack quiver = ItemStack.EMPTY;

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
                    QUIVER_BOW = new QuiverBow();
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "quiver_bow"),
                            QUIVER_BOW);
                    PAIR_BOW = new PairBow();
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "pair_bow"),
                            PAIR_BOW);
                });
    }

    private static final class ModBow extends BowItem {

        ModBow() {
            super(new Item.Properties().durability(100));
        }
    }

    /** Takes one arrow from its quiver and shoots a copy of all that is left of the stack. */
    private static final class QuiverBow extends BowItem {

        QuiverBow() {
            super(new Item.Properties().durability(100));
        }

        @Override
        public void releaseUsing(ItemStack bow, Level level, LivingEntity shooter, int timeLeft) {
            quiver.shrink(1);
            shoot(
                    (ServerLevel) level,
                    shooter,
                    InteractionHand.MAIN_HAND,
                    bow,
                    List.of(quiver.copy()),
                    3.0F,
                    1.0F,
                    false,
                    null);
        }
    }

    /** Draws two arrows from the off hand and pays for both. */
    private static final class PairBow extends BowItem {

        PairBow() {
            super(new Item.Properties().durability(100));
        }

        @Override
        public void releaseUsing(ItemStack bow, Level level, LivingEntity shooter, int timeLeft) {
            ItemStack source = shooter.getOffhandItem();
            List<ItemStack> shot = new ArrayList<>(draw(bow, source, shooter));
            shot.add(useAmmo(bow, source, shooter, false));
            shoot(
                    (ServerLevel) level,
                    shooter,
                    InteractionHand.MAIN_HAND,
                    bow,
                    shot,
                    3.0F,
                    1.0F,
                    false,
                    null);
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
