// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Stand-in for a mod's machine: a block with a block entity whose {@code onRemove} cleanup (the
 * place where mods detach networks or notify a multiblock) reads its block entity. Part of the
 * GameTest source set only; it never ships. The cleanup records whether the block entity was still
 * there when it ran, which is what a plugin write must not change (ADR-022).
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModBlocks {

    /** The id of the machine block. */
    public static final ResourceLocation MACHINE_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "machine");

    /** What the last {@code onRemove} saw: {@code ran:true} when the block entity was present. */
    public static volatile String cleanup = "none";

    /** Created when the registry event runs, as a mod's deferred register does. */
    public static volatile MachineBlock MACHINE;

    static volatile BlockEntityType<MachineEntity> MACHINE_ENTITY;

    private TestModBlocks() {}

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        event.register(
                Registries.BLOCK,
                helper -> {
                    MACHINE = new MachineBlock(BlockBehaviour.Properties.of().strength(1.0f));
                    helper.register(MACHINE_ID, MACHINE);
                });
        event.register(
                Registries.BLOCK_ENTITY_TYPE,
                helper -> {
                    MACHINE_ENTITY =
                            BlockEntityType.Builder.of(MachineEntity::new, MACHINE).build(null);
                    helper.register(MACHINE_ID, MACHINE_ENTITY);
                });
    }

    /** The machine block. */
    public static final class MachineBlock extends BaseEntityBlock {

        MachineBlock(BlockBehaviour.Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends BaseEntityBlock> codec() {
            return simpleCodec(MachineBlock::new);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new MachineEntity(pos, state);
        }

        @Override
        protected RenderShape getRenderShape(BlockState state) {
            return RenderShape.MODEL;
        }

        @Override
        protected void onRemove(
                BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
            if (!state.is(newState.getBlock())) {
                cleanup = "ran:" + (level.getBlockEntity(pos) instanceof MachineEntity);
            }
            super.onRemove(state, level, pos, newState, moved);
        }
    }

    /** The machine's block entity. */
    public static final class MachineEntity extends BlockEntity {
        MachineEntity(BlockPos pos, BlockState state) {
            super(MACHINE_ENTITY, pos, state);
        }
    }
}
