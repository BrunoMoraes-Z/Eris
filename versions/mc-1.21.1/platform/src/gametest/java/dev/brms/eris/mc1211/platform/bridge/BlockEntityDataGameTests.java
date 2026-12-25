// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static dev.brms.eris.mc1211.platform.bridge.EntityDataGameTests.bytes;
import static dev.brms.eris.mc1211.platform.bridge.EntityDataGameTests.everyType;
import static dev.brms.eris.mc1211.platform.bridge.EntityDataGameTests.one;
import static dev.brms.eris.mc1211.platform.bridge.EntityDataGameTests.parse;
import static dev.brms.eris.mc1211.platform.bridge.EntityDataGameTests.same;

import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.BlockEntityPluginData;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.OrderProbe;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModBlocks;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-019 Amendment A: the plugin data of block entities, saved as Paper does under {@code
 * PublicBukkitValues} and never sent to clients.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BlockEntityDataGameTests {

    private static final String BATCH = "block_entity_data";
    private static final String KEY = "PublicBukkitValues";
    private static final BlockPos AT = new BlockPos(1, 2, 1);

    private BlockEntityDataGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void blockDataRoundTripsForEveryBlockEntity(GameTestHelper helper) {
        CompoundTag values = everyType();
        List<Block> blocks =
                List.of(Blocks.OAK_SIGN, Blocks.CHEST, TestModBlocks.MACHINE, TestModBlocks.BOX);
        for (Block block : blocks) {
            BlockEntity entity = place(helper, AT, block);
            set(helper, AT, bytes(values));
            require(helper, same(values, read(helper, AT)), block + ": read");

            var registries = helper.getLevel().registryAccess();
            for (CompoundTag saved :
                    List.of(
                            entity.saveWithoutMetadata(registries),
                            entity.saveCustomOnly(registries))) {
                require(helper, same(values, saved.getCompound(KEY)), block + ": " + saved);
            }
            CompoundTag full = entity.saveWithFullMetadata(registries);
            require(helper, same(values, data(load(helper, entity, full))), block + ": loaded");
            BlockEntity custom = place(helper, AT, block);
            custom.loadCustomOnly(full, registries);
            require(helper, same(values, data(custom)), block + ": loadCustomOnly");

            // A tag in Paper's form on a block entity Eris never wrote to.
            BlockEntity fresh = place(helper, AT, Blocks.AIR, block);
            CompoundTag paper = fresh.saveWithFullMetadata(registries);
            require(helper, !paper.contains(KEY), block + ": key without data");
            paper.put(KEY, values.copy());
            require(helper, same(values, data(load(helper, fresh, paper))), block + ": Paper");
        }
        for (String mixin :
                List.of(
                        "BlockEntityPluginDataMixin",
                        "BlockEntityDataPacketMixin",
                        "BlockEntityInfoMixin")) {
            sign(helper, AT).getUpdatePacket();
            chunkPacketTag(helper, AT);
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    /** A mod that sets the return value of a save at {@code RETURN} does not drop the data. */
    @GameTest(template = "empty", batch = BATCH)
    public static void blockDataSurvivesAModThatSetsTheSavedTag(GameTestHelper helper) {
        BlockEntity chest = place(helper, AT, Blocks.CHEST);
        set(helper, AT, bytes(one("a:b", 1)));
        var registries = helper.getLevel().registryAccess();

        int probed = OrderProbe.BLOCK_SAVE.get();
        CompoundTag full = chest.saveWithoutMetadata(registries);
        CompoundTag custom = chest.saveCustomOnly(registries);
        require(helper, OrderProbe.BLOCK_SAVE.get() == probed + 2, "the probe did not run");
        require(helper, one("a:b", 1).equals(full.getCompound(KEY)), "saveWithoutMetadata");
        require(helper, one("a:b", 1).equals(custom.getCompound(KEY)), "saveCustomOnly");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void blockDataLoadReplacesAndSharesNothing(GameTestHelper helper) {
        BlockEntity chest = place(helper, AT, Blocks.CHEST);
        var registries = helper.getLevel().registryAccess();
        CompoundTag first = new CompoundTag();
        first.put("a:nested", one("x", 1));
        set(helper, AT, bytes(first));

        CompoundTag tag = chest.saveWithoutMetadata(registries);
        tag.getCompound(KEY).getCompound("a:nested").putInt("x", 99);
        require(helper, first.equals(data(chest)), "the saved tag is shared");

        CompoundTag incoming = one("b:new", 2);
        tag.put(KEY, incoming);
        chest.loadWithComponents(tag, registries);
        incoming.putInt("b:new", 99);
        require(helper, one("b:new", 2).equals(data(chest)), "replaced: " + data(chest));

        tag.remove(KEY);
        chest.loadWithComponents(tag, registries);
        require(helper, data(chest).isEmpty(), "not cleared by a load without the key");

        set(helper, AT, bytes(first));
        tag.putInt(KEY, 3);
        chest.loadCustomOnly(tag, registries);
        require(helper, data(chest).isEmpty(), "not cleared by a key that is no compound");

        set(helper, AT, bytes(first));
        tag.put(KEY, new CompoundTag());
        chest.loadWithComponents(tag, registries);
        require(helper, data(chest).isEmpty(), "not cleared by an empty compound");
        require(helper, !chest.saveWithoutMetadata(registries).contains(KEY), "cleared but saved");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void blockDataIsSavedButNeverSent(GameTestHelper helper) {
        SignBlockEntity sign = sign(helper, AT);
        var registries = helper.getLevel().registryAccess();
        sign.updateText(text -> text.setMessage(0, Component.literal("shop")), true);
        CompoundTag saved = sign.saveWithFullMetadata(registries);
        CompoundTag update = sign.getUpdatePacket().getTag();
        CompoundTag chunk = chunkPacketTag(helper, AT);
        require(helper, !saved.contains(KEY) && !update.contains(KEY), "a key without data");

        set(helper, AT, bytes(one("a:owner", 1)));
        CompoundTag withData = sign.saveWithFullMetadata(registries);
        require(helper, withData.contains(KEY), "not saved");
        require(helper, sign.getUpdateTag(registries).contains(KEY), "not a full save tag");
        require(
                helper,
                update.equals(sign.getUpdatePacket().getTag()),
                "update packet: " + sign.getUpdatePacket().getTag());
        require(
                helper,
                chunk.equals(chunkPacketTag(helper, AT)),
                "chunk packet: " + chunkPacketTag(helper, AT));

        // A getUpdateTag that answers a tag it keeps: it is not changed.
        CompoundTag kept = sign.getUpdateTag(registries);
        CompoundTag sent =
                ClientboundBlockEntityDataPacket.create(sign, (entity, access) -> kept).getTag();
        require(helper, !sent.contains(KEY) && kept.contains(KEY), "the kept tag was changed");

        set(helper, AT, new byte[0]);
        require(helper, saved.equals(sign.saveWithFullMetadata(registries)), "saved differs");
        require(helper, update.equals(sign.getUpdatePacket().getTag()), "update differs");
        require(helper, chunk.equals(chunkPacketTag(helper, AT)), "chunk differs");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void blockDataSurvivesAChunkRoundTrip(GameTestHelper helper) {
        BlockPos box = new BlockPos(2, 2, 1);
        place(helper, AT, Blocks.OAK_SIGN);
        place(helper, box, TestModBlocks.BOX);
        set(helper, AT, bytes(one("a:sign", 1)));
        set(helper, box, bytes(one("a:box", 2)));
        ServerLevel level = helper.getLevel();
        for (BlockPos relative : List.of(AT, box)) {
            BlockPos absolute = helper.absolutePos(relative);
            LevelChunk chunk = level.getChunkAt(absolute);
            CompoundTag written = ChunkSerializer.write(level, chunk);
            var read =
                    ChunkSerializer.read(
                            level,
                            level.getPoiManager(),
                            new RegionStorageInfo("eris-test", level.dimension(), "chunk"),
                            chunk.getPos(),
                            written);
            LevelChunk loaded = ((ImposterProtoChunk) read).getWrapped();
            loaded.runPostLoad();
            BlockEntity again = loaded.getBlockEntities().get(absolute);
            require(helper, again != null, "no block entity after the round trip");
            require(helper, data(again).equals(read(helper, relative)), "lost: " + data(again));
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void blockDataWriteMarksTheChunkAndNothingElse(GameTestHelper helper) {
        BlockPos beside = new BlockPos(2, 2, 1);
        BlockPos box = new BlockPos(3, 2, 1);
        place(helper, AT, TestModBlocks.BOX);
        BlockEntity chest = place(helper, beside, Blocks.CHEST);
        place(helper, box, TestModBlocks.BOX);
        LevelChunk chunk = helper.getLevel().getChunkAt(helper.absolutePos(beside));

        int neighbours = TestModBlocks.NEIGHBOUR_CHANGES.get();
        chest.setChanged();
        require(
                helper,
                TestModBlocks.NEIGHBOUR_CHANGES.get() > neighbours,
                "the probe does not see a comparator update");

        neighbours = TestModBlocks.NEIGHBOUR_CHANGES.get();
        int changed = TestModBlocks.BOX_CHANGED.get();
        chunk.setUnsaved(false);
        set(helper, beside, bytes(one("a:b", 1)));
        require(helper, chunk.isUnsaved(), "a write did not mark the chunk");
        chunk.setUnsaved(false);
        set(helper, beside, bytes(one("a:b", 1)));
        set(helper, AT, new byte[0]);
        require(helper, !chunk.isUnsaved(), "equal data marked the chunk");
        set(helper, box, bytes(one("a:b", 1)));
        require(helper, TestModBlocks.BOX_CHANGED.get() == changed, "setChanged was called");
        require(
                helper,
                TestModBlocks.NEIGHBOUR_CHANGES.get() == neighbours,
                "a neighbour was told");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void blockDataStaysWithTheBlockEntity(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SignBlockEntity sign = sign(helper, AT);
        BlockPos absolute = helper.absolutePos(AT);
        set(helper, AT, bytes(one("a:b", 1)));
        CompoundTag expected = one("a:b", 1);

        sign.updateText(text -> text.setMessage(0, Component.literal("edit")), true);
        require(helper, sign.setWaxed(true), "not waxed");
        level.setBlock(
                absolute,
                level.getBlockState(absolute).setValue(BlockStateProperties.ROTATION_16, 5),
                Block.UPDATE_ALL);
        require(helper, expected.equals(read(helper, AT)), "lost by edit, wax or rotation");

        // A cancelled place or break restores the snapshot.
        BlockSnapshot snapshot = BlockSnapshot.create(level.dimension(), level, absolute);
        level.setBlock(absolute, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        require(helper, snapshot.restore(), "not restored");
        require(helper, expected.equals(read(helper, AT)), "lost by a restored snapshot");

        BlockPos copy = new BlockPos(3, 2, 3);
        helper.setBlock(copy.below(), Blocks.STONE);
        BlockPos to = helper.absolutePos(copy);
        level.getServer()
                .getCommands()
                .performPrefixedCommand(
                        level.getServer()
                                .createCommandSourceStack()
                                .withLevel(level)
                                .withSuppressedOutput(),
                        "clone "
                                + coordinates(absolute)
                                + " "
                                + coordinates(absolute)
                                + " "
                                + coordinates(to));
        require(helper, expected.equals(read(helper, copy)), "lost by /clone");

        level.setBlock(absolute, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        require(
                helper,
                world(helper)
                        .blockPersistentData(absolute.getX(), absolute.getY(), absolute.getZ())
                        .isEmpty(),
                "data without a block entity");
        require(
                helper,
                !world(helper)
                        .setBlockPersistentData(
                                absolute.getX(), absolute.getY(), absolute.getZ(), new byte[0]),
                "wrote without a block entity");
        place(helper, AT, Blocks.OAK_SIGN);
        require(helper, read(helper, AT).isEmpty(), "a new block has the old data");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void blockDataRefusesBadBytesAndOtherThreads(GameTestHelper helper) {
        place(helper, AT, Blocks.CHEST);
        set(helper, AT, bytes(one("a:b", 1)));
        WorldBridge world = world(helper);
        BlockPos at = helper.absolutePos(AT);
        byte[] good = bytes(one("a:b", 2));
        byte[][] bad = {
            null,
            {1, 2, 3},
            {8, 0, 0, 0, 1, 'x'},
            {0},
            Arrays.copyOf(good, good.length - 1),
            Arrays.copyOf(good, good.length + 1),
            {10, 0, 0, 7, 0, 1, 'a', 127, -1, -1, -1, 0},
        };
        for (byte[] nbt : bad) {
            try {
                world.setBlockPersistentData(at.getX(), at.getY(), at.getZ(), nbt);
                helper.fail("accepted " + Arrays.toString(nbt));
            } catch (IllegalArgumentException expected) {
                require(helper, one("a:b", 1).equals(read(helper, AT)), "changed by bad bytes");
            }
        }

        byte[] off =
                CompletableFuture.supplyAsync(
                                () -> world.blockPersistentData(at.getX(), at.getY(), at.getZ()))
                        .join()
                        .orElseThrow();
        require(helper, one("a:b", 1).equals(parse(off)), "read off the server thread");
        String refusal =
                CompletableFuture.supplyAsync(
                                () -> {
                                    try {
                                        world.setBlockPersistentData(
                                                at.getX(), at.getY(), at.getZ(), good);
                                        return "accepted";
                                    } catch (IllegalStateException e) {
                                        return e.getMessage();
                                    }
                                })
                        .join();
        require(helper, "Asynchronous block entity persistent data!".equals(refusal), refusal);
        require(helper, one("a:b", 1).equals(read(helper, AT)), "written off the server thread");
        helper.succeed();
    }

    // --- support -----------------------------------------------------------------------------

    /** A new block of the kind on a stone support, with a block entity of its own. */
    private static BlockEntity place(GameTestHelper helper, BlockPos pos, Block block) {
        return place(helper, pos, Blocks.AIR, block);
    }

    private static BlockEntity place(
            GameTestHelper helper, BlockPos pos, Block clear, Block block) {
        helper.setBlock(pos.below(), Blocks.STONE);
        helper.setBlock(pos, clear);
        helper.setBlock(pos, block);
        return helper.getBlockEntity(pos);
    }

    private static SignBlockEntity sign(GameTestHelper helper, BlockPos pos) {
        if (!(helper.getLevel().getBlockEntity(helper.absolutePos(pos))
                instanceof SignBlockEntity)) {
            place(helper, pos, Blocks.OAK_SIGN);
        }
        return helper.getBlockEntity(pos);
    }

    private static BlockEntity load(GameTestHelper helper, BlockEntity like, CompoundTag tag) {
        return BlockEntity.loadStatic(
                like.getBlockPos(), like.getBlockState(), tag, helper.getLevel().registryAccess());
    }

    private static CompoundTag chunkPacketTag(GameTestHelper helper, BlockPos pos) {
        BlockPos absolute = helper.absolutePos(pos);
        LevelChunk chunk = helper.getLevel().getChunkAt(absolute);
        List<CompoundTag> found = new ArrayList<>();
        new ClientboundLevelChunkPacketData(chunk)
                .getBlockEntitiesTagsConsumer(chunk.getPos().x, chunk.getPos().z)
                .accept((at, type, tag) -> {
                    if (at.equals(absolute)) {
                        found.add(tag);
                    }
                });
        require(helper, found.size() == 1, "not in the chunk packet");
        return found.get(0);
    }

    private static String coordinates(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static WorldBridge world(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.worlds()
                .byKey(helper.getLevel().dimension().location().toString())
                .orElseThrow();
    }

    private static void set(GameTestHelper helper, BlockPos pos, byte[] nbt) {
        BlockPos at = helper.absolutePos(pos);
        require(
                helper,
                world(helper).setBlockPersistentData(at.getX(), at.getY(), at.getZ(), nbt),
                "refused at " + at);
    }

    /** The data through the bridge, parsed. */
    private static CompoundTag read(GameTestHelper helper, BlockPos pos) {
        BlockPos at = helper.absolutePos(pos);
        return parse(
                world(helper).blockPersistentData(at.getX(), at.getY(), at.getZ()).orElseThrow());
    }

    private static CompoundTag data(BlockEntity entity) {
        return parse(BlockEntityPluginData.read(entity));
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
