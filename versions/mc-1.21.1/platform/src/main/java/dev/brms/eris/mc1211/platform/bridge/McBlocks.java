// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockBridge;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.BlockTypeInfo;
import dev.brms.eris.bridge.PistonReaction;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Block facts and block-state text (ADR-022). A state is the game's own text form, printed with
 * {@code BlockStateParser.serialize} and read with {@code parseForBlock}, so mod properties
 * round-trip. The block registry is frozen once the server runs: facts and parsed states are cached
 * in concurrent maps filled on first use, which is what makes both reads safe from any thread.
 */
final class McBlocks implements BlockBridge {
    @Override
    public int stateRawId(String state) {
        // state() reads a concurrent cache and the frozen block registry; Block.getId reads the
        // frozen BLOCK_STATE_REGISTRY id map: safe from any thread.
        return state(state).map(Block::getId).orElse(-1);
    }

    private static final Map<BlockState, String> FORMATTED = new ConcurrentHashMap<>();
    private final Map<String, Optional<BlockTypeInfo>> infos = new ConcurrentHashMap<>();
    private final Map<String, Optional<BlockState>> parsed = new ConcurrentHashMap<>();
    private final ErisBlockHooks hooks;
    private final ErisGameplayHooks gameplay;

    McBlocks(ErisGameBridge bridge, System.Logger logger) {
        this.hooks = new ErisBlockHooks(bridge, logger);
        this.gameplay = new ErisGameplayHooks(bridge, logger);
    }

    ErisGameplayHooks gameplayImpl() {
        return gameplay;
    }

    @Override
    public dev.brms.eris.bridge.GameplayHooks gameplay() {
        return gameplay;
    }

    ErisBlockHooks hooksImpl() {
        return hooks;
    }

    /** The canonical text of a state. */
    static String format(BlockState state) {
        // The plain read first: computeIfAbsent may lock, and this runs for every state read.
        String text = FORMATTED.get(state);
        return text != null ? text : FORMATTED.computeIfAbsent(state, BlockStateParser::serialize);
    }

    @Override
    public Optional<BlockTypeInfo> type(String key) {
        return infos.computeIfAbsent(key, McBlocks::describe);
    }

    @SuppressWarnings("deprecation") // blocksMotion and getExplosionResistance: what Paper reads
    private static Optional<BlockTypeInfo> describe(String key) {
        ResourceLocation id = ResourceLocation.tryParse(key);
        if (id == null) {
            return Optional.empty();
        }
        Optional<Block> found = BuiltInRegistries.BLOCK.getOptional(id);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Block block = found.get();
        BlockState state = block.defaultBlockState();
        Map<String, List<String>> properties = new LinkedHashMap<>();
        for (Property<?> property : state.getProperties()) {
            properties.put(property.getName(), valueNames(property));
        }
        var item = block.asItem();
        String itemKey =
                item == net.minecraft.world.item.Items.AIR
                        ? null
                        : BuiltInRegistries.ITEM.getKey(item).toString();
        return Optional.of(
                new BlockTypeInfo(
                        BuiltInRegistries.BLOCK.getKey(block).toString(),
                        format(state),
                        properties,
                        state.isAir(),
                        state.blocksMotion(),
                        state.isRedstoneConductor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO),
                        state.hasBlockEntity(),
                        state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO),
                        block.getExplosionResistance(),
                        block.getDescriptionId(),
                        itemKey));
    }

    private static <T extends Comparable<T>> List<String> valueNames(Property<T> property) {
        List<String> names = new ArrayList<>();
        for (T value : property.getPossibleValues()) {
            names.add(property.getName(value));
        }
        return names;
    }

    @Override
    public Optional<String> parseState(String text) {
        return state(text).map(McBlocks::format);
    }

    /** The game state for a state text, cached. */
    Optional<BlockState> state(String text) {
        return parsed.computeIfAbsent(text, McBlocks::parse);
    }

    /** The game state for a state text, not cached. Safe from any thread. */
    static Optional<BlockState> parse(String text) {
        try {
            var result =
                    BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), text, false);
            return Optional.of(result.blockState());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException | RuntimeException bad) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<PistonReaction> pistonReaction(String state) {
        // Asked on every call: NeoForge lets the block answer per state (ADR-022 Amendment G).
        return state(state)
                .map(parsedState ->
                        switch (parsedState.getPistonPushReaction()) {
                            case NORMAL -> PistonReaction.NORMAL;
                            case DESTROY -> PistonReaction.DESTROY;
                            case BLOCK -> PistonReaction.BLOCK;
                            case IGNORE -> PistonReaction.IGNORE;
                            case PUSH_ONLY -> PistonReaction.PUSH_ONLY;
                        });
    }

    @Override
    public BlockHooks hooks() {
        return hooks;
    }
}
