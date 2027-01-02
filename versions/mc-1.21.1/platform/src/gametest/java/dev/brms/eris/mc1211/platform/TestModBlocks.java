// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.serialization.MapCodec;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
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

    /** The id of the loot crate block. */
    public static final ResourceLocation CRATE_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "crate");

    /** What the last {@code onRemove} saw: {@code ran:true} when the block entity was present. */
    public static volatile String cleanup = "none";

    /**
     * When true the machine has drop logic of its own: its loot (an iron ingot, rolled with the
     * block entity present), the contents of its block entity thrown out when it is removed (a
     * diamond, the way a mod's container drops its stacks), and 7 experience points. A test turns
     * it on for itself; off, the machine drops nothing, as before.
     */
    public static volatile boolean dropsOn;

    /** Created when the registry event runs, as a mod's deferred register does. */
    public static volatile MachineBlock MACHINE;

    static volatile BlockEntityType<MachineEntity> MACHINE_ENTITY;

    /** A mod's own flammable block, which reacts to fire in code of its own. */
    public static volatile KindlingBlock KINDLING;

    /** A mod's signal source. */
    public static volatile EmitterBlock EMITTER;

    /** Times the change callback of {@link #MOD_RULE} ran. */
    public static final java.util.concurrent.atomic.AtomicInteger RULE_CHANGES =
            new java.util.concurrent.atomic.AtomicInteger();

    /** A game rule a mod registers, before any world has its rules. */
    public static final net.minecraft.world.level.GameRules.Key<
                    net.minecraft.world.level.GameRules.IntegerValue>
            MOD_RULE =
                    net.minecraft.world.level.GameRules.register(
                            "erismodLevel",
                            net.minecraft.world.level.GameRules.Category.MISC,
                            net.minecraft.world.level.GameRules.IntegerValue.create(
                                    1, (server, value) -> RULE_CHANGES.incrementAndGet()));

    /** Times {@code onCaughtFire} of the kindling ran. */
    public static final java.util.concurrent.atomic.AtomicInteger CAUGHT =
            new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Stand-in for a mod's loot container: a modded block with a property and a block entity that
     * can hold a loot table (the game's {@code RandomizableContainer}).
     */
    public static volatile CrateBlock CRATE;

    static volatile BlockEntityType<CrateEntity> CRATE_ENTITY;

    /** A mod's block that answers a piston per state: powered, it stops the piston. */
    public static volatile ShifterBlock SHIFTER;

    /**
     * A mod's block whose block entity saves and loads without calling {@code super}. The block
     * counts the neighbour changes it is told about, which is how a comparator update reaches it.
     */
    public static volatile BoxBlock BOX;

    static volatile BlockEntityType<BoxEntity> BOX_ENTITY;

    /** Neighbour change notifications of the box block. */
    public static final java.util.concurrent.atomic.AtomicInteger NEIGHBOUR_CHANGES =
            new java.util.concurrent.atomic.AtomicInteger();

    /** Calls of the box entity's {@code setChanged} override. */
    public static final java.util.concurrent.atomic.AtomicInteger BOX_CHANGED =
            new java.util.concurrent.atomic.AtomicInteger();

    /** A mod's data attached to vanilla block entities. */
    public static final net.neoforged.neoforge.attachment.AttachmentType<
                    net.neoforged.neoforge.items.ItemStackHandler>
            ATTACHMENT =
                    net.neoforged.neoforge.attachment.AttachmentType.serializable(
                                    () -> new net.neoforged.neoforge.items.ItemStackHandler(1))
                            .build();

    /**
     * A mod's block that records the neighbour updates it is given, and can pass each on once, so
     * that a test sees the order of a chain.
     */
    public static volatile ProbeBlock PROBE;

    /** The positions the probe blocks were updated at, in order. */
    public static final java.util.List<BlockPos> PROBED = new java.util.ArrayList<>();

    /** The probe positions that still pass an update on; empty for no chain. */
    public static final java.util.Set<BlockPos> CHAINING = new java.util.HashSet<>();

    public static final class ProbeBlock extends Block {

        ProbeBlock(BlockBehaviour.Properties properties) {
            super(properties);
        }

        @Override
        protected void neighborChanged(
                BlockState state,
                net.minecraft.world.level.Level level,
                BlockPos pos,
                Block block,
                BlockPos fromPos,
                boolean movedByPiston) {
            PROBED.add(pos.immutable());
            if (CHAINING.remove(pos)) {
                level.updateNeighborsAt(pos, this);
            }
        }
    }

    private TestModBlocks() {}

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        event.register(
                Registries.BLOCK,
                helper -> {
                    MACHINE = new MachineBlock(BlockBehaviour.Properties.of().strength(1.0f));
                    helper.register(MACHINE_ID, MACHINE);
                    KINDLING =
                            new KindlingBlock(
                                    BlockBehaviour.Properties.of().strength(1.0f).ignitedByLava());
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "kindling"), KINDLING);
                    CRATE = new CrateBlock(BlockBehaviour.Properties.of().strength(1.0f));
                    helper.register(CRATE_ID, CRATE);
                    EMITTER = new EmitterBlock(BlockBehaviour.Properties.of().strength(1.0f));
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "emitter"), EMITTER);
                    SHIFTER = new ShifterBlock(BlockBehaviour.Properties.of().strength(1.0f));
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "shifter"), SHIFTER);
                    BOX = new BoxBlock(BlockBehaviour.Properties.of().strength(1.0f));
                    helper.register(ResourceLocation.fromNamespaceAndPath("erismod", "box"), BOX);
                    PROBE = new ProbeBlock(BlockBehaviour.Properties.of().strength(1.0f));
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "probe"), PROBE);
                });
        event.register(
                net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.ATTACHMENT_TYPES,
                helper ->
                        helper.register(
                                ResourceLocation.fromNamespaceAndPath("erismod", "attached"),
                                ATTACHMENT));
        event.register(
                Registries.BLOCK_ENTITY_TYPE,
                helper -> {
                    MACHINE_ENTITY =
                            BlockEntityType.Builder.of(MachineEntity::new, MACHINE).build(null);
                    helper.register(MACHINE_ID, MACHINE_ENTITY);
                    CRATE_ENTITY = BlockEntityType.Builder.of(CrateEntity::new, CRATE).build(null);
                    helper.register(CRATE_ID, CRATE_ENTITY);
                    BOX_ENTITY = BlockEntityType.Builder.of(BoxEntity::new, BOX).build(null);
                    helper.register(
                            ResourceLocation.fromNamespaceAndPath("erismod", "box"), BOX_ENTITY);
                });
    }

    /** Flammability comes from the block's own methods, not from the fire block's tables. */
    public static final class KindlingBlock extends net.minecraft.world.level.block.Block {

        KindlingBlock(BlockBehaviour.Properties properties) {
            super(properties);
        }

        @Override
        public int getFlammability(
                BlockState state,
                net.minecraft.world.level.BlockGetter level,
                BlockPos pos,
                net.minecraft.core.Direction direction) {
            return 20;
        }

        @Override
        public int getFireSpreadSpeed(
                BlockState state,
                net.minecraft.world.level.BlockGetter level,
                BlockPos pos,
                net.minecraft.core.Direction direction) {
            return 5;
        }

        @Override
        public void onCaughtFire(
                BlockState state,
                Level level,
                BlockPos pos,
                net.minecraft.core.Direction direction,
                net.minecraft.world.entity.LivingEntity igniter) {
            CAUGHT.incrementAndGet();
        }
    }

    /** A mod's own signal source: 9 when asked towards the east, nothing otherwise. */
    public static final class EmitterBlock extends Block {

        EmitterBlock(BlockBehaviour.Properties properties) {
            super(properties);
        }

        @Override
        protected boolean isSignalSource(BlockState state) {
            return true;
        }

        @Override
        protected int getSignal(
                BlockState state,
                net.minecraft.world.level.BlockGetter level,
                BlockPos pos,
                net.minecraft.core.Direction direction) {
            return direction == net.minecraft.core.Direction.EAST ? 9 : 0;
        }
    }

    /** The block with a piston answer of its own. */
    public static final class ShifterBlock extends Block {

        ShifterBlock(BlockBehaviour.Properties properties) {
            super(properties);
            registerDefaultState(
                    stateDefinition.any().setValue(BlockStateProperties.POWERED, false));
        }

        @Override
        protected void createBlockStateDefinition(
                StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(BlockStateProperties.POWERED);
        }

        @Override
        public PushReaction getPistonPushReaction(BlockState state) {
            return state.getValue(BlockStateProperties.POWERED)
                    ? PushReaction.BLOCK
                    : PushReaction.DESTROY;
        }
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
                if (dropsOn && level.getBlockEntity(pos) instanceof MachineEntity) {
                    Containers.dropItemStack(
                            level,
                            pos.getX(),
                            pos.getY(),
                            pos.getZ(),
                            new ItemStack(Items.DIAMOND));
                }
            }
            super.onRemove(state, level, pos, newState, moved);
        }

        @Override
        protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
            if (dropsOn && params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) != null) {
                return List.of(new ItemStack(Items.IRON_INGOT));
            }
            return List.of();
        }

        @Override
        public int getExpDrop(
                BlockState state,
                LevelAccessor level,
                BlockPos pos,
                BlockEntity blockEntity,
                Entity breaker,
                ItemStack tool) {
            return dropsOn ? 7 : 0;
        }
    }

    /** The loot crate block. */
    public static final class CrateBlock extends BaseEntityBlock {

        CrateBlock(BlockBehaviour.Properties properties) {
            super(properties);
            registerDefaultState(
                    stateDefinition.any().setValue(BlockStateProperties.POWERED, false));
        }

        @Override
        protected void createBlockStateDefinition(
                StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(BlockStateProperties.POWERED);
        }

        @Override
        protected MapCodec<? extends BaseEntityBlock> codec() {
            return simpleCodec(CrateBlock::new);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new CrateEntity(pos, state);
        }

        @Override
        protected RenderShape getRenderShape(BlockState state) {
            return RenderShape.MODEL;
        }
    }

    /** The loot crate's block entity. */
    public static final class CrateEntity extends RandomizableContainerBlockEntity {
        private NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);

        CrateEntity(BlockPos pos, BlockState state) {
            super(CRATE_ENTITY, pos, state);
        }

        @Override
        public int getContainerSize() {
            return 27;
        }

        @Override
        protected NonNullList<ItemStack> getItems() {
            return items;
        }

        @Override
        protected void setItems(NonNullList<ItemStack> replacement) {
            items = replacement;
        }

        @Override
        protected Component getDefaultName() {
            return Component.literal("Crate");
        }

        @Override
        protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
            return ChestMenu.threeRows(id, inventory, this);
        }
    }

    /** The block that counts neighbour changes. */
    public static final class BoxBlock extends BaseEntityBlock {

        BoxBlock(BlockBehaviour.Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends BaseEntityBlock> codec() {
            return simpleCodec(BoxBlock::new);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new BoxEntity(pos, state);
        }

        @Override
        protected RenderShape getRenderShape(BlockState state) {
            return RenderShape.MODEL;
        }

        @Override
        public void onNeighborChange(
                BlockState state,
                net.minecraft.world.level.LevelReader level,
                BlockPos pos,
                BlockPos neighbor) {
            NEIGHBOUR_CHANGES.incrementAndGet();
        }
    }

    /** The box's block entity: its own data only, without the game's. */
    public static final class BoxEntity extends BlockEntity {
        BoxEntity(BlockPos pos, BlockState state) {
            super(BOX_ENTITY, pos, state);
        }

        @Override
        protected void saveAdditional(
                net.minecraft.nbt.CompoundTag tag,
                net.minecraft.core.HolderLookup.Provider registries) {
            tag.putInt("erismod:box", 1);
        }

        @Override
        protected void loadAdditional(
                net.minecraft.nbt.CompoundTag tag,
                net.minecraft.core.HolderLookup.Provider registries) {}

        @Override
        public void setChanged() {
            BOX_CHANGED.incrementAndGet();
            super.setChanged();
        }
    }

    /** The machine's block entity. */
    public static final class MachineEntity extends BlockEntity {
        MachineEntity(BlockPos pos, BlockState state) {
            super(MACHINE_ENTITY, pos, state);
        }
    }
}
