// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static dev.brms.eris.mc1211.platform.bridge.EntityDataGameTests.bytes;
import static dev.brms.eris.mc1211.platform.bridge.EntityDataGameTests.one;
import static dev.brms.eris.mc1211.platform.bridge.EntityDataGameTests.parse;

import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModBlocks;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The typed block entity data of the Paper states: only vanilla spawners, skulls, banners and
 * signs, only their own keys, and nothing a mod keeps on them is lost or replaced.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BlockEntityTypedDataGameTests {

    private static final String BATCH = "block_entity_typed_data";
    private static final BlockPos AT = new BlockPos(1, 2, 1);

    private BlockEntityTypedDataGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void aSpawnerWriteKeepsWhatModsAndPluginsKeepOnIt(GameTestHelper helper) {
        BlockEntity spawner = place(helper, Blocks.SPAWNER);
        WorldBridge world = world(helper);
        BlockPos at = helper.absolutePos(AT);

        CompoundTag custom = new CompoundTag();
        CompoundTag spawned = one("modded", 7);
        spawned.putString("id", "minecraft:pig");
        CompoundTag spawnData = new CompoundTag();
        spawnData.put("entity", spawned);
        custom.put("SpawnData", spawnData);
        custom.put("SpawnPotentials", new ListTag());
        require(helper, write(world, at, "minecraft:mob_spawner", custom), "refused");

        spawner.getPersistentData().putString("mod", "kept");
        CompoundTag persistent = spawner.getPersistentData();
        var attached = spawner.getData(TestModBlocks.ATTACHMENT);
        attached.setStackInSlot(0, new ItemStack(Items.DIAMOND, 3));
        world.setBlockPersistentData(at.getX(), at.getY(), at.getZ(), bytes(one("a:b", 1)));

        CompoundTag read = read(helper, world, at);
        require(
                helper,
                read.getAllKeys()
                        .equals(
                                Set.of(
                                        "Delay",
                                        "MinSpawnDelay",
                                        "MaxSpawnDelay",
                                        "SpawnCount",
                                        "MaxNearbyEntities",
                                        "RequiredPlayerRange",
                                        "SpawnRange",
                                        "SpawnData",
                                        "SpawnPotentials")),
                "read " + read);

        CompoundTag delay = new CompoundTag();
        delay.putShort("Delay", (short) 1234);
        // Keys outside the type's list are ignored.
        delay.putString("NeoForgeData", "no");
        delay.putString("PublicBukkitValues", "no");
        require(helper, write(world, at, "minecraft:mob_spawner", delay), "refused");

        read = read(helper, world, at);
        require(helper, read.getShort("Delay") == 1234, "delay " + read);
        require(helper, read.getCompound("SpawnData").equals(spawnData), "data " + read);
        require(helper, spawner.getPersistentData() == persistent, "NeoForgeData replaced");
        require(helper, persistent.getString("mod").equals("kept"), "NeoForgeData lost");
        require(
                helper,
                spawner.getData(TestModBlocks.ATTACHMENT) == attached
                        && attached.getStackInSlot(0).getCount() == 3,
                "attachment replaced");
        require(
                helper,
                parse(world.blockPersistentData(at.getX(), at.getY(), at.getZ()).orElseThrow())
                        .equals(one("a:b", 1)),
                "plugin data lost");

        CompoundTag cleared = new CompoundTag();
        CompoundTag empty = new CompoundTag();
        empty.put("entity", new CompoundTag());
        cleared.put("SpawnData", empty);
        cleared.put("SpawnPotentials", new ListTag());
        require(helper, write(world, at, "minecraft:mob_spawner", cleared), "refused");
        require(
                helper,
                read(helper, world, at).getCompound("SpawnData").getCompound("entity").isEmpty(),
                "not cleared");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void signSkullAndBannerKeysAreWritten(GameTestHelper helper) {
        WorldBridge world = world(helper);
        BlockPos at = helper.absolutePos(AT);

        place(helper, Blocks.OAK_SIGN);
        CompoundTag sign = new CompoundTag();
        CompoundTag front = new CompoundTag();
        ListTag messages = new ListTag();
        for (int i = 0; i < 4; i++) {
            messages.add(StringTag.valueOf("\"line" + i + "\""));
        }
        front.put("messages", messages);
        front.putString("color", "red");
        front.putBoolean("has_glowing_text", true);
        sign.put("front_text", front);
        sign.putBoolean("is_waxed", true);
        require(helper, write(world, at, "minecraft:sign", sign), "sign refused");
        CompoundTag read = read(helper, world, at);
        require(helper, read.getBoolean("is_waxed"), "waxed " + read);
        require(helper, read.getCompound("front_text").getString("color").equals("red"), "" + read);
        // A waxed sign is written too.
        sign.putBoolean("is_waxed", false);
        require(helper, write(world, at, "minecraft:sign", sign), "sign refused");
        require(helper, !read(helper, world, at).getBoolean("is_waxed"), "still waxed");
        require(helper, !write(world, at, "minecraft:skull", sign), "wrong type accepted");

        place(helper, Blocks.PLAYER_HEAD);
        CompoundTag skull = new CompoundTag();
        CompoundTag profile = new CompoundTag();
        profile.putString("name", "Notch");
        skull.put("profile", profile);
        skull.putString("note_block_sound", "minecraft:entity.pig.ambient");
        require(helper, write(world, at, "minecraft:skull", skull), "skull refused");
        read = read(helper, world, at);
        require(helper, read.getCompound("profile").getString("name").equals("Notch"), "" + read);
        require(helper, read.contains("note_block_sound"), "" + read);
        CompoundTag nobody = new CompoundTag();
        nobody.putString("profile", "");
        require(helper, write(world, at, "minecraft:skull", nobody), "clear refused");
        read = read(helper, world, at);
        require(helper, !read.contains("profile"), "owner kept " + read);
        require(helper, read.contains("note_block_sound"), "sound lost " + read);

        place(helper, Blocks.WHITE_BANNER);
        CompoundTag banner = new CompoundTag();
        ListTag patterns = new ListTag();
        CompoundTag pattern = new CompoundTag();
        pattern.putString("color", "red");
        pattern.putString("pattern", "minecraft:stripe_top");
        patterns.add(pattern);
        banner.put("patterns", patterns);
        require(helper, write(world, at, "minecraft:banner", banner), "banner refused");
        require(helper, read(helper, world, at).getList("patterns", 10).size() == 1, "pattern");
        banner.put("patterns", new ListTag());
        require(helper, write(world, at, "minecraft:banner", banner), "banner refused");
        require(helper, !read(helper, world, at).contains("patterns"), "pattern not cleared");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void otherBlockEntitiesAreNeitherReadNorWritten(GameTestHelper helper) {
        WorldBridge world = world(helper);
        BlockPos at = helper.absolutePos(AT);
        var registries = helper.getLevel().registryAccess();
        for (Block block : new Block[] {TestModBlocks.MACHINE, TestModBlocks.BOX, Blocks.CHEST}) {
            BlockEntity entity = place(helper, block);
            CompoundTag before = entity.saveWithFullMetadata(registries);
            require(
                    helper,
                    world.blockEntityData(at.getX(), at.getY(), at.getZ()).isEmpty(),
                    block + " read");
            CompoundTag values = new CompoundTag();
            values.putShort("Delay", (short) 1);
            require(helper, !write(world, at, "minecraft:mob_spawner", values), block + " written");
            require(
                    helper,
                    entity.saveWithFullMetadata(registries).equals(before),
                    block + " changed");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void typedDataRefusesBadBytesAndOtherThreads(GameTestHelper helper) {
        BlockEntity spawner = place(helper, Blocks.SPAWNER);
        WorldBridge world = world(helper);
        BlockPos at = helper.absolutePos(AT);
        var registries = helper.getLevel().registryAccess();
        CompoundTag before = spawner.saveWithFullMetadata(registries);

        for (byte[] bad : new byte[][] {null, {1, 2, 3}, {0}}) {
            try {
                world.setBlockEntityData(
                        at.getX(), at.getY(), at.getZ(), "minecraft:mob_spawner", bad);
                helper.fail("accepted " + Arrays.toString(bad));
            } catch (IllegalArgumentException expected) {
                require(
                        helper,
                        spawner.saveWithFullMetadata(registries).equals(before),
                        "changed by bad bytes");
            }
        }

        // The server thread is joining the task: a read that waited for it would hang here.
        String refusal =
                CompletableFuture.supplyAsync(
                                () -> {
                                    try {
                                        world.blockEntityData(at.getX(), at.getY(), at.getZ());
                                        return "read";
                                    } catch (IllegalStateException e) {
                                        return e.getMessage();
                                    }
                                })
                        .orTimeout(5, TimeUnit.SECONDS)
                        .join();
        require(helper, "Asynchronous block entity data!".equals(refusal), refusal);
        helper.succeed();
    }

    private static BlockEntity place(GameTestHelper helper, Block block) {
        helper.setBlock(AT.below(), Blocks.STONE);
        helper.setBlock(AT, Blocks.AIR);
        helper.setBlock(AT, block);
        return helper.getBlockEntity(AT);
    }

    private static boolean write(WorldBridge world, BlockPos at, String type, CompoundTag tag) {
        return world.setBlockEntityData(at.getX(), at.getY(), at.getZ(), type, bytes(tag));
    }

    private static CompoundTag read(GameTestHelper helper, WorldBridge world, BlockPos at) {
        return parse(world.blockEntityData(at.getX(), at.getY(), at.getZ()).orElseThrow());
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

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
