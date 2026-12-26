// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.SpecialPlantable;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Stand-in for a mod's seed that both of the villager's ways of planting accept: a {@code
 * BlockItem} in {@code villager_plantable_seeds} (the tag file of the GameTest resources) that is
 * also a {@code SpecialPlantable}. The first way plants wheat, the second carrots, so a test can
 * tell which ran.
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModSeeds {

    /** Created when the registry event runs. */
    public static volatile Item SEED;

    private TestModSeeds() {}

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        event.register(
                Registries.ITEM,
                helper -> {
                    SEED = new SpecialSeed();
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "special_seed"), SEED);
                });
    }

    private static final class SpecialSeed extends BlockItem implements SpecialPlantable {

        SpecialSeed() {
            super(Blocks.WHEAT, new Item.Properties());
        }

        /** Wheat keeps the game's seed as its item. */
        @Override
        public void registerBlocks(Map<Block, Item> blocks, Item item) {}

        @Override
        public boolean canPlacePlantAtPosition(
                ItemStack stack, LevelReader level, BlockPos pos, Direction direction) {
            return true;
        }

        @Override
        public void spawnPlantAtPosition(
                ItemStack stack, LevelAccessor level, BlockPos pos, Direction direction) {
            level.setBlock(pos, Blocks.CARROTS.defaultBlockState(), 3);
        }

        @Override
        public boolean villagerCanPlantItem(Villager villager) {
            return true;
        }
    }
}
