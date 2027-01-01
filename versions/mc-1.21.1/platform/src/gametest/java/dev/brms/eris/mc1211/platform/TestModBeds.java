// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Stand-in for a mod's bed: a {@code BedBlock} of its own. GameTest source set only. */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModBeds {

    public static volatile BedBlock COT;

    private TestModBeds() {}

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        event.register(
                Registries.BLOCK,
                helper -> {
                    COT = new Cot(BlockBehaviour.Properties.of().strength(0.2f).noOcclusion());
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "cot"), COT);
                });
    }

    private static final class Cot extends BedBlock {
        Cot(BlockBehaviour.Properties properties) {
            super(DyeColor.RED, properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return null;
        }
    }
}
