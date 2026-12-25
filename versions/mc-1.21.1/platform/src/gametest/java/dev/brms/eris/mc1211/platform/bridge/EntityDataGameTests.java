// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.platform.EntityPluginDataCarrier;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModEntities;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** ADR-019: the plugin data of entities, saved as Paper does under {@code BukkitValues}. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EntityDataGameTests {

    private static final String BATCH = "entity_data";
    private static final String KEY = "BukkitValues";

    private EntityDataGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void entityDataRoundTripsEveryTagType(GameTestHelper helper) {
        CompoundTag values = everyType();
        Pig pig = pig(helper);
        bridge(helper).entity(pig).setPersistentData(bytes(values));
        CompoundTag saved = pig.saveWithoutId(new CompoundTag());
        require(helper, same(values, saved.getCompound(KEY)), "saved: " + saved.get(KEY));

        Pig loaded = pig(helper);
        loaded.load(saved);
        require(helper, same(values, read(helper, loaded)), "loaded: " + read(helper, loaded));

        // A tag written in Paper's form, on an entity Eris never wrote to.
        Pig paper = pig(helper);
        CompoundTag paperTag = paper.saveWithoutId(new CompoundTag());
        paperTag.put(KEY, values.copy());
        Pig fromPaper = pig(helper);
        fromPaper.load(paperTag);
        require(helper, same(values, read(helper, fromPaper)), "Paper's form was not read");
        require(
                helper,
                MixinAudit.isApplied("EntityPluginDataMixin"),
                "EntityPluginDataMixin was not applied");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void entityWithoutDataHasNoKeyAndNoHolder(GameTestHelper helper) {
        Pig pig = pig(helper);
        CompoundTag saved = pig.saveWithoutId(new CompoundTag());
        require(helper, !saved.contains(KEY), "key without data");
        pig.load(saved);
        saved.put(KEY, new CompoundTag());
        pig.load(saved);
        saved.putString(KEY, "not a compound");
        pig.load(saved);
        require(helper, holder(pig) == null, "a holder without data");
        EntityBridge wrapper = bridge(helper).entity(pig);
        require(helper, wrapper.persistentData().length == 0, "bytes without data");
        wrapper.setPersistentData(new byte[0]);
        wrapper.setPersistentData(bytes(new CompoundTag()));
        require(helper, holder(pig) == null, "clearing nothing made a holder");

        wrapper.setPersistentData(bytes(one("a:b", 1)));
        wrapper.setPersistentData(new byte[0]);
        require(helper, wrapper.persistentData().length == 0, "not cleared by no bytes");
        wrapper.setPersistentData(bytes(one("a:b", 1)));
        wrapper.setPersistentData(bytes(new CompoundTag()));
        require(helper, wrapper.persistentData().length == 0, "not cleared by an empty compound");
        require(helper, !pig.saveWithoutId(new CompoundTag()).contains(KEY), "cleared but saved");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void entityDataLoadMergesAndSharesNothing(GameTestHelper helper) {
        Pig pig = pig(helper);
        CompoundTag first = new CompoundTag();
        CompoundTag nested = one("x", 1);
        first.put("a:nested", nested);
        first.putInt("a:replaced", 1);
        bridge(helper).entity(pig).setPersistentData(bytes(first));

        CompoundTag tag = pig.saveWithoutId(new CompoundTag());
        tag.getCompound(KEY).getCompound("a:nested").putInt("x", 99);
        require(helper, first.equals(read(helper, pig)), "the saved tag is shared");

        CompoundTag incoming = new CompoundTag();
        CompoundTag other = one("y", 2);
        incoming.put("b:new", other);
        incoming.putInt("a:replaced", 2);
        tag.put(KEY, incoming);
        pig.load(tag);
        other.putInt("y", 99);

        CompoundTag expected = first.copy();
        expected.putInt("a:replaced", 2);
        expected.put("b:new", one("y", 2));
        require(helper, expected.equals(read(helper, pig)), "merged: " + read(helper, pig));

        tag.putInt(KEY, 3);
        pig.load(tag);
        require(helper, expected.equals(read(helper, pig)), "a non-compound changed the data");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void entityDataAnswersForRemovedNewAndModEntities(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Pig removed = pig(helper);
        removed.setPos(spot(helper));
        helper.getLevel().addFreshEntity(removed);
        EntityBridge wrapper = bridge.entity(removed);
        wrapper.setPersistentData(bytes(one("a:b", 1)));
        removed.discard();
        require(helper, one("a:b", 1).equals(parse(wrapper.persistentData())), "removed: read");
        wrapper.setPersistentData(bytes(one("a:b", 2)));
        require(helper, one("a:b", 2).equals(read(helper, removed)), "removed: write");

        Pig fresh = pig(helper);
        fresh.setPos(spot(helper));
        bridge.entity(fresh).setPersistentData(bytes(one("a:b", 3)));
        helper.getLevel().addFreshEntity(fresh);
        CompoundTag saved = fresh.saveWithoutId(new CompoundTag());
        fresh.discard();
        require(helper, one("a:b", 3).equals(saved.getCompound(KEY)), "not added yet: not saved");

        Entity mod = TestModEntities.GRUMBLER.create(helper.getLevel());
        bridge.entity(mod).setPersistentData(bytes(one("a:b", 4)));
        Entity copy = TestModEntities.GRUMBLER.create(helper.getLevel());
        copy.load(mod.saveWithoutId(new CompoundTag()));
        require(helper, one("a:b", 4).equals(read(helper, copy)), "mod entity");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void entityDataRefusesBadBytesAndOtherThreads(GameTestHelper helper) {
        Pig pig = pig(helper);
        EntityBridge wrapper = bridge(helper).entity(pig);
        wrapper.setPersistentData(bytes(one("a:b", 1)));
        byte[] good = bytes(one("a:b", 2));
        byte[][] bad = {
            null,
            {1, 2, 3},
            // A string as the root, an end tag as the root, a truncated compound, trailing bytes.
            {8, 0, 0, 0, 1, 'x'},
            {0},
            Arrays.copyOf(good, good.length - 1),
            Arrays.copyOf(good, good.length + 1),
            // A byte array that claims 2 GiB, one with a negative length, an unknown tag type.
            {10, 0, 0, 7, 0, 1, 'a', 127, -1, -1, -1, 0},
            {10, 0, 0, 7, 0, 1, 'a', -1, -1, -1, -5, 0},
            {10, 0, 0, 99, 0, 1, 'a', 0},
        };
        for (byte[] nbt : bad) {
            try {
                wrapper.setPersistentData(nbt);
                helper.fail("accepted " + Arrays.toString(nbt));
            } catch (IllegalArgumentException expected) {
                require(helper, one("a:b", 1).equals(read(helper, pig)), "changed by bad bytes");
            }
        }

        byte[] off = CompletableFuture.supplyAsync(wrapper::persistentData).join();
        require(helper, one("a:b", 1).equals(parse(off)), "read off the server thread");
        String refusal =
                CompletableFuture.supplyAsync(
                                () -> {
                                    try {
                                        wrapper.setPersistentData(good);
                                        return "accepted";
                                    } catch (IllegalStateException e) {
                                        return e.getMessage();
                                    }
                                })
                        .join();
        require(helper, "Asynchronous entity persistent data!".equals(refusal), refusal);
        require(helper, one("a:b", 1).equals(read(helper, pig)), "written off the server thread");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH + "_travel", timeoutTicks = 1200)
    public static void entityDataFollowsADimensionChangeNotAConversion(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerLevel nether = level.getServer().getLevel(Level.NETHER);
        Vec3 there = new Vec3(40.5, 100, 40.5);
        BlockPos centre = BlockPos.containing(there);
        ChunkPos chunk = new ChunkPos(centre);
        Zombie zombie = EntityType.ZOMBIE.create(level);
        zombie.setPos(spot(helper));
        level.addFreshEntity(zombie);
        bridge(helper).entity(zombie).setPersistentData(bytes(one("a:b", 1)));
        Drowned drowned = zombie.convertTo(EntityType.DROWNED, true);
        require(helper, holder(drowned) == null, "a conversion carried the data");
        drowned.discard();

        Pig pig = pig(helper);
        pig.setPos(spot(helper));
        level.addFreshEntity(pig);
        EntityBridge wrapper = bridge(helper).entity(pig);
        wrapper.setPersistentData(bytes(one("a:b", 1)));
        nether.setChunkForced(chunk.x, chunk.z, false);
        nether.setChunkForced(chunk.x, chunk.z, true);
        nether.getChunk(chunk.x, chunk.z);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    boolean loaded =
                            nether.areEntitiesLoaded(chunk.toLong())
                                    && nether.isPositionEntityTicking(centre);
                    if (!loaded) {
                        long next = System.nanoTime() + 50_000_000L;
                        nether.getServer().managedBlock(() -> System.nanoTime() >= next);
                    }
                    helper.assertTrue(loaded, "the destination is not loaded");
                })
                .thenExecute(() -> {
                    Entity moved =
                            pig.changeDimension(
                                    new DimensionTransition(
                                            nether,
                                            there,
                                            Vec3.ZERO,
                                            0,
                                            0,
                                            DimensionTransition.DO_NOTHING));
                    require(helper, moved != null && moved != pig, "no new object");
                    require(helper, one("a:b", 1).equals(read(helper, moved)), "lost on the way");
                    wrapper.setPersistentData(bytes(one("a:b", 2)));
                    require(
                            helper,
                            one("a:b", 2).equals(read(helper, moved)),
                            "the write did not reach the new entity");
                    moved.discard();
                    nether.setChunkForced(chunk.x, chunk.z, false);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void entityDataOfAPlayerSurvivesDeathAndTheEndReturn(GameTestHelper helper) {
        require(helper, PluginService.active(), "the GameTest server runs fixture plugins");
        ServerPlayer first = mockPlayer(helper);
        EntityBridge wrapper = bridge(helper).entity(first);
        wrapper.setPersistentData(bytes(one("a:b", 1)));

        ServerPlayer second = respawn(first, false, Entity.RemovalReason.KILLED);
        require(helper, one("a:b", 1).equals(read(helper, second)), "lost by a death");
        ServerPlayer third = respawn(second, true, Entity.RemovalReason.CHANGED_DIMENSION);
        require(helper, one("a:b", 1).equals(read(helper, third)), "lost by the End return");

        // A write to the old player between Clone and PlayerRespawnEvent.
        ServerPlayer fourth = writeInClone(helper, third, one("a:b", 2));
        require(helper, one("a:b", 2).equals(read(helper, fourth)), "the late write was lost");
        remove(fourth);

        // The same for a player that had no data yet: plugins run, so a holder is shared.
        ServerPlayer empty = mockPlayer(helper);
        ServerPlayer again = writeInClone(helper, empty, one("a:b", 3));
        require(helper, one("a:b", 3).equals(read(helper, again)), "the first write was lost");
        remove(again);

        // Without plugins a player without data gets no holder.
        Pig from = pig(helper);
        Pig to = pig(helper);
        dev.brms.eris.mc1211.platform.EntityPluginData.carryOver(from, to, false);
        require(helper, holder(from) == null && holder(to) == null, "a holder without plugins");
        helper.succeed();
    }

    // --- support -----------------------------------------------------------------------------

    private static ServerPlayer writeInClone(
            GameTestHelper helper, ServerPlayer player, CompoundTag values) {
        EntityBridge wrapper = bridge(helper).entity(player);
        boolean[] ran = new boolean[1];
        Consumer<PlayerEvent.Clone> write =
                event -> {
                    if (event.getOriginal() == player) {
                        ran[0] = true;
                        // The bridge may resolve either player here: write through the old one.
                        dev.brms.eris.mc1211.platform.EntityPluginData.replace(
                                event.getOriginal(), values);
                    }
                };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, PlayerEvent.Clone.class, write);
        ServerPlayer again;
        try {
            again = respawn(player, false, Entity.RemovalReason.KILLED);
        } finally {
            NeoForge.EVENT_BUS.unregister(write);
        }
        require(helper, ran[0], "no Clone event");
        require(
                helper,
                values.equals(parse(wrapper.persistentData())),
                "the wrapper does not follow the respawn");
        return again;
    }

    private static ServerPlayer respawn(
            ServerPlayer player, boolean keepEverything, Entity.RemovalReason reason) {
        return player.server.getPlayerList().respawn(player, keepEverything, reason);
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-d-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static void remove(ServerPlayer player) {
        player.server.getPlayerList().remove(player);
    }

    private static Pig pig(GameTestHelper helper) {
        return EntityType.PIG.create(helper.getLevel());
    }

    private static Vec3 spot(GameTestHelper helper) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
    }

    private static Object holder(Entity entity) {
        return ((EntityPluginDataCarrier) entity).eris$pluginData();
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    /** The data through the bridge, parsed. */
    private static CompoundTag read(GameTestHelper helper, Entity entity) {
        return parse(bridge(helper).entity(entity).persistentData());
    }

    private static CompoundTag parse(byte[] nbt) {
        if (nbt.length == 0) {
            return new CompoundTag();
        }
        try {
            return NbtIo.read(new DataInputStream(new ByteArrayInputStream(nbt)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] bytes(CompoundTag tag) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            NbtIo.write(tag, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static CompoundTag one(String key, int value) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(key, value);
        return tag;
    }

    /** By text, which sorts the keys and keeps the types: a NaN tag is not equal to itself. */
    private static boolean same(CompoundTag expected, CompoundTag actual) {
        return expected.toString().equals(actual.toString());
    }

    private static CompoundTag everyType() {
        CompoundTag tag = new CompoundTag();
        tag.putByte("t:byte", (byte) -1);
        tag.putShort("t:short", (short) -2);
        tag.putInt("t:int", -3);
        tag.putLong("t:long", -4L);
        tag.putFloat("t:float", Float.NaN);
        tag.putDouble("t:double", Double.MIN_VALUE);
        tag.putString("t:string", "a \u0000 \u00e9 \ud83d\ude00");
        tag.putByteArray("t:bytes", new byte[] {1, -1});
        tag.putIntArray("t:ints", new int[] {1, -1});
        tag.putLongArray("t:longs", new long[] {1L, -1L});
        ListTag list = new ListTag();
        list.add(one("x", 1));
        list.add(new CompoundTag());
        ListTag lists = new ListTag();
        lists.add(list);
        tag.put("t:lists", lists);
        tag.put("t:empty_list", new ListTag());
        CompoundTag nested = new CompoundTag();
        nested.put("t:inner", one("y", 2));
        tag.put("t:compound", nested);
        return tag;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
