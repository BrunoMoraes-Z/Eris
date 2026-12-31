// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.RaidBridge;
import dev.brms.eris.bridge.RaidFinish;
import dev.brms.eris.bridge.RaidHooks;
import dev.brms.eris.bridge.RaidStop;
import dev.brms.eris.bridge.RaidTrigger;
import dev.brms.eris.bridge.RaidWave;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.RaidMixinSupport;
import dev.brms.eris.mc1211.platform.TestModEntities;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the raid hooks of ADR-070 track R. A raid of a test is made from its saved form
 * and ticked by hand, outside the world's map, so it never outlives its test. The difficulty is
 * global and is restored before the test body ends.
 *
 * <p>Tests that need a wave to spawn set {@code skyAccess}: without it the framework covers the
 * structure with barriers, the game's spawn search reads them as the surface at the raid's center
 * and refuses every position there, and a wave then spawns only if a random far position happens to
 * be in a ticking chunk.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class RaidGameTests {

    private static final String BATCH = "eris_raids";

    private RaidGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static RaidHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.worldHooks().raids();
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-r-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(
                connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.CREATIVE);
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return player;
    }

    private static void leave(ServerPlayer player) {
        player.getServer().getPlayerList().remove(player);
    }

    /** A bed with a taken ticket makes the section a village. */
    static void village(GameTestHelper helper, ServerLevel level, BlockPos foot) {
        BlockPos head = foot.relative(Direction.EAST);
        level.setBlock(foot.below(), Blocks.STONE.defaultBlockState(), 2 | 16);
        level.setBlock(head.below(), Blocks.STONE.defaultBlockState(), 2 | 16);
        level.setBlock(foot, bed(BedPart.FOOT), 2 | 16);
        level.setBlock(head, bed(BedPart.HEAD), 2 | 16);
        level.getPoiManager()
                .take(type -> true, (type, pos) -> pos.equals(head), head, 1)
                .orElseThrow(() -> new IllegalStateException("no bed to take at " + head));
        require(helper, level.isVillage(head), "no village at " + head);
    }

    private static net.minecraft.world.level.block.state.BlockState bed(BedPart part) {
        return Blocks.RED_BED
                .defaultBlockState()
                .setValue(BedBlock.FACING, Direction.EAST)
                .setValue(BedBlock.PART, part);
    }

    static void removeVillage(ServerLevel level, BlockPos foot) {
        level.setBlock(foot, Blocks.AIR.defaultBlockState(), 2 | 16);
        level.setBlock(foot.relative(Direction.EAST), Blocks.AIR.defaultBlockState(), 2 | 16);
    }

    /** The saved form of a running raid of five waves at {@code center}. */
    static CompoundTag state(BlockPos center) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Id", 9000);
        tag.putBoolean("Started", false);
        tag.putBoolean("Active", true);
        tag.putInt("NumGroups", 5);
        tag.putString("Status", "ongoing");
        tag.putInt("PreRaidTicks", 300);
        tag.putInt("CX", center.getX());
        tag.putInt("CY", center.getY());
        tag.putInt("CZ", center.getZ());
        return tag;
    }

    /** Raiders a test spawned do not stay for the next one. */
    private static void discard(Raid raid) {
        for (Raider raider : new ArrayList<>(raid.getAllRaiders())) {
            raid.removeFromRaid(raider, true);
            raider.discard();
        }
    }

    // --- trigger ------------------------------------------------------------------------------

    private static ListTag savedRaids(ServerLevel level) {
        return level.getRaids()
                .save(new CompoundTag(), level.registryAccess())
                .getList("Raids", 10);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedTriggerLeavesNoRaidAndNoOmen(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        village(helper, level, bed);
        ServerPlayer player = player(helper);
        List<RaidTrigger> seen = new ArrayList<>();
        Raid raid = null;
        // Other tests of the batch may leave stopped raids that no raid tick has swept yet.
        ListTag before = savedRaids(level);
        try (Subscription trigger =
                hooks(helper)
                        .trigger()
                        .subscribe((RaidTrigger e) -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            player.addEffect(new MobEffectInstance(MobEffects.RAID_OMEN, 600, 0));
            raid = level.getRaids().createOrExtendRaid(player, bed);
            require(helper, raid == null, "a refused raid was returned");
            require(helper, seen.size() == 1, "asked " + seen.size() + " times");
            require(helper, seen.get(0).player().uuid().equals(player.getUUID()), "player");
            require(helper, !player.hasEffect(MobEffects.RAID_OMEN), "the omen stayed");
            ListTag saved = savedRaids(level);
            require(helper, saved.equals(before), "saved raids: " + saved);
            require(helper, level.getRaidAt(bed) == null, "a raid at the village");
        } finally {
            if (raid != null) {
                raid.stop();
            }
            leave(player);
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAllowedTriggerSeesTheRaidBeforeItIsKept(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        village(helper, level, bed);
        ServerPlayer player = player(helper);
        List<String> seen = new ArrayList<>();
        Raid[] raid = new Raid[1];
        try (Subscription trigger =
                hooks(helper)
                        .trigger()
                        .subscribe((RaidTrigger e) -> {
                            RaidBridge view = e.raid();
                            seen.add(
                                    view.badOmenLevel()
                                            + " "
                                            + view.status()
                                            + " "
                                            + view.started()
                                            + " "
                                            + (level.getRaidAt(bed) == null));
                            // Asking again from inside the event asks nobody.
                            level.getRaids().createOrExtendRaid(player, bed).stop();
                        })) {
            player.addEffect(new MobEffectInstance(MobEffects.RAID_OMEN, 600, 1));
            raid[0] = level.getRaids().createOrExtendRaid(player, bed);
            require(helper, raid[0] != null, "no raid");
            require(helper, seen.equals(List.of("0 ONGOING false true")), "asked: " + seen);
            require(helper, raid[0].getRaidOmenLevel() == 2, "omen " + raid[0].getRaidOmenLevel());
        } finally {
            if (raid[0] != null) {
                raid[0].stop();
            }
            leave(player);
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerMovedByTheTriggerHandlerDoesNotBreakTheRaid(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerLevel nether = level.getServer().getLevel(Level.NETHER);
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        village(helper, level, bed);
        ServerPlayer player = player(helper);
        Raid raid = null;
        try (Subscription trigger =
                hooks(helper)
                        .trigger()
                        .subscribe((RaidTrigger e) ->
                                player.teleportTo(nether, 0.5, 120, 0.5, 0, 0))) {
            player.addEffect(new MobEffectInstance(MobEffects.RAID_OMEN, 600, 0));
            raid = level.getRaids().createOrExtendRaid(player, bed);
            require(helper, raid != null && player.serverLevel() == nether, "moved: " + raid);
        } finally {
            if (raid != null) {
                raid.stop();
            }
            leave(player);
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    // --- waves --------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH, skyAccess = true)
    public static void aWaveListsItsRaidersAndLeader(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        village(helper, level, bed);
        CompoundTag tag = state(bed);
        tag.putInt("PreRaidTicks", 0);
        Raid raid = new Raid(level, tag);
        List<RaidWave> seen = new ArrayList<>();
        try (Subscription wave = hooks(helper).wave().subscribe(seen::add)) {
            raid.tick();
            require(helper, seen.size() == 1, "waves: " + seen.size());
            RaidWave first = seen.get(0);
            require(helper, first.raiders().size() == raid.getTotalRaidersAlive(), "raiders");
            require(helper, first.raiders().size() > 1, "raiders: " + first.raiders().size());
            require(
                    helper,
                    first.leader().isPresent()
                            && first.leader().get().uuid().equals(raid.getLeader(1).getUUID()),
                    "leader");
            require(helper, first.raid().spawnedGroups() == 1, "groups");
            require(helper, first.raid().totalHealth() > 0, "health");
            // A mod's raider that joins is one of the raid's.
            Raider marauder = TestModEntities.MARAUDER.create(level);
            raid.joinRaid(1, marauder, bed, false);
            require(
                    helper,
                    first.raid().raiders().stream()
                            .map(EntityBridge::uuid)
                            .anyMatch(marauder.getUUID()::equals),
                    "the mod's raider is missing");
        } finally {
            discard(raid);
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH, skyAccess = true)
    public static void killingAWaveInItsEventSpawnsTheNextOnesAndEnds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        village(helper, level, bed);
        CompoundTag tag = state(bed);
        tag.putInt("PreRaidTicks", 0);
        tag.putInt("NumGroups", 3);
        Raid raid = new Raid(level, tag);
        List<Raider> killed = new ArrayList<>();
        int[] waves = new int[1];
        try (Subscription wave =
                hooks(helper)
                        .wave()
                        .subscribe((RaidWave e) -> {
                            waves[0]++;
                            for (Raider raider : new ArrayList<>(raid.getAllRaiders())) {
                                killed.add(raider);
                                raider.kill();
                            }
                        })) {
            raid.tick();
            require(helper, waves[0] == 3 && raid.getGroupsSpawned() == 3, "waves " + waves[0]);
            require(helper, raid.getTotalRaidersAlive() == 0, "alive");
        } finally {
            discard(raid);
            killed.forEach(Raider::discard);
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH, skyAccess = true)
    public static void removingAWaveInItsEventDoesNotSpawnAnother(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        village(helper, level, bed);
        CompoundTag tag = state(bed);
        tag.putInt("PreRaidTicks", 0);
        Raid raid = new Raid(level, tag);
        int[] waves = new int[1];
        try (Subscription wave =
                hooks(helper)
                        .wave()
                        .subscribe((RaidWave e) -> {
                            waves[0]++;
                            e.raiders().forEach(EntityBridge::remove);
                        })) {
            raid.tick();
            // A removed raider still counts until the raid's next look at them, unlike a killed
            // one.
            require(helper, waves[0] == 1, "waves " + waves[0]);
            // Then the raid drops them and goes on with its waves, as the game does.
            for (int i = 0; i < 40; i++) {
                raid.tick();
            }
            require(helper, waves[0] <= 5, "waves " + waves[0]);
        } finally {
            discard(raid);
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    // --- finish -------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aVictoryNamesTheHeroes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        village(helper, level, bed);
        ServerPlayer player = player(helper);
        CompoundTag tag = state(bed);
        tag.putBoolean("Started", true);
        tag.putInt("GroupsSpawned", 5);
        tag.putInt("PostRaidTicks", 40);
        ListTag heroes = new ListTag();
        heroes.add(net.minecraft.nbt.NbtUtils.createUUID(player.getUUID()));
        heroes.add(new net.minecraft.nbt.IntArrayTag(UUIDUtil.uuidToIntArray(UUID.randomUUID())));
        tag.put("HeroesOfTheVillage", heroes);
        Raid raid = new Raid(level, tag);
        List<RaidFinish> seen = new ArrayList<>();
        try (Subscription finish = hooks(helper).finish().subscribe(seen::add)) {
            raid.tick();
            raid.tick();
            require(helper, seen.size() == 1, "finishes: " + seen.size());
            RaidFinish done = seen.get(0);
            require(helper, done.raid().status() == RaidBridge.Status.VICTORY, "status");
            require(
                    helper,
                    done.winners().size() == 1
                            && done.winners().get(0).uuid().equals(player.getUUID()),
                    "winners: " + done.winners().size());
            require(helper, player.hasEffect(MobEffects.HERO_OF_THE_VILLAGE), "no hero effect");
        } finally {
            leave(player);
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aLostVillageIsADefeatWithoutWinners(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos nowhere = helper.absolutePos(new BlockPos(1, 2, 1));
        CompoundTag tag = state(nowhere);
        tag.putBoolean("Started", true);
        tag.putInt("GroupsSpawned", 1);
        Raid raid = new Raid(level, tag);
        List<RaidFinish> seen = new ArrayList<>();
        try (Subscription finish = hooks(helper).finish().subscribe(seen::add)) {
            // The pause between waves returns early from the same tick.
            raid.tick();
            raid.tick();
            require(helper, seen.size() == 1, "finishes: " + seen.size());
            require(helper, seen.get(0).raid().status() == RaidBridge.Status.LOSS, "status");
            require(helper, seen.get(0).winners().isEmpty(), "winners");
        }
        helper.succeed();
    }

    // --- stop ---------------------------------------------------------------------------------

    /** Ticks a raid until it stops and answers the reasons given. */
    private static List<RaidStop.Reason> stops(GameTestHelper helper, Raid raid, int ticks) {
        List<RaidStop.Reason> seen = new ArrayList<>();
        try (Subscription stop =
                hooks(helper)
                        .stop()
                        .subscribe((RaidStop e) -> {
                            require(
                                    helper,
                                    e.raid().status() != RaidBridge.Status.STOPPED,
                                    "the event comes before the stop");
                            seen.add(e.reason());
                        })) {
            for (int i = 0; i < ticks && !raid.isStopped(); i++) {
                raid.tick();
            }
        }
        return seen;
    }

    private static void expect(
            GameTestHelper helper, List<RaidStop.Reason> seen, RaidStop.Reason reason) {
        require(helper, seen.equals(List.of(reason)), "expected " + reason + ", was " + seen);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void stopForPeaceAndAWriteAfterTheStopDoesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Difficulty before = level.getDifficulty();
        Raid raid = new Raid(level, state(helper.absolutePos(new BlockPos(1, 2, 1))));
        List<RaidBridge> views = new ArrayList<>();
        List<RaidStop.Reason> seen;
        try (Subscription stop = hooks(helper).stop().subscribe(e -> views.add(e.raid()))) {
            level.getServer().setDifficulty(Difficulty.PEACEFUL, true);
            seen = stops(helper, raid, 2);
        } finally {
            level.getServer().setDifficulty(before, true);
        }
        expect(helper, seen, RaidStop.Reason.PEACE);
        RaidBridge view = views.get(0);
        view.badOmenLevel(3);
        require(helper, view.badOmenLevel() == 0, "a stopped raid was written");
        require(helper, view.status() == RaidBridge.Status.STOPPED, "status");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void stopForTimeout(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        village(helper, level, bed);
        CompoundTag tag = state(bed);
        tag.putLong("TicksActive", 47999);
        try {
            expect(helper, stops(helper, new Raid(level, tag), 2), RaidStop.Reason.TIMEOUT);
        } finally {
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void stopForNoVillage(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Raid raid = new Raid(level, state(helper.absolutePos(new BlockPos(1, 2, 1))));
        expect(helper, stops(helper, raid, 2), RaidStop.Reason.NOT_IN_VILLAGE);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void stopAfterTheCelebrationEvenInPeace(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Difficulty before = level.getDifficulty();
        CompoundTag tag = state(helper.absolutePos(new BlockPos(1, 2, 1)));
        tag.putString("Status", "victory");
        List<RaidStop.Reason> seen;
        try {
            level.getServer().setDifficulty(Difficulty.PEACEFUL, true);
            seen = stops(helper, new Raid(level, tag), 700);
        } finally {
            level.getServer().setDifficulty(before, true);
        }
        expect(helper, seen, RaidStop.Reason.FINISHED);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void stopWhenNoWaveCanSpawn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // Far from everything, so only the chunk of the center is there; glass spawns nothing.
        BlockPos bed = new BlockPos(96000, 200, 96000);
        level.getChunk(bed);
        village(helper, level, bed);
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                level.setBlock(bed.offset(x, 3, z), Blocks.GLASS.defaultBlockState(), 2 | 16);
            }
        }
        CompoundTag tag = state(bed);
        tag.putInt("PreRaidTicks", 0);
        try {
            expect(helper, stops(helper, new Raid(level, tag), 1), RaidStop.Reason.UNSPAWNABLE);
        } finally {
            for (int x = 0; x < 8; x++) {
                for (int z = 0; z < 8; z++) {
                    level.setBlock(bed.offset(x, 3, z), Blocks.AIR.defaultBlockState(), 2 | 16);
                }
            }
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    // --- handlers that change the raid --------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH, skyAccess = true)
    public static void raidersMovedAwayByTheWaveHandlerLeaveTheRaid(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerLevel nether = level.getServer().getLevel(Level.NETHER);
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        village(helper, level, bed);
        CompoundTag tag = state(bed);
        tag.putInt("PreRaidTicks", 0);
        Raid raid = new Raid(level, tag);
        List<UUID> moved = new ArrayList<>();
        try (Subscription wave =
                hooks(helper)
                        .wave()
                        .subscribe((RaidWave e) -> {
                            if (!moved.isEmpty()) {
                                return;
                            }
                            for (Raider raider : new ArrayList<>(raid.getAllRaiders())) {
                                moved.add(raider.getUUID());
                                raider.teleportTo(nether, 0.5, 120, 0.5, java.util.Set.of(), 0, 0);
                            }
                        })) {
            for (int i = 0; i < 41; i++) {
                raid.tick();
            }
            require(helper, !moved.isEmpty(), "nobody moved");
            require(
                    helper,
                    raid.getAllRaiders().stream().noneMatch(r -> moved.contains(r.getUUID())),
                    "a raider in another dimension stayed in the raid");
        } finally {
            discard(raid);
            for (UUID id : moved) {
                var there = nether.getEntity(id);
                if (there != null) {
                    there.discard();
                }
            }
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH, skyAccess = true)
    public static void aWaveHandlerThatTurnsPeacefulStopsTheRaidCleanly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Difficulty before = level.getDifficulty();
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        village(helper, level, bed);
        CompoundTag tag = state(bed);
        tag.putInt("PreRaidTicks", 0);
        Raid raid = new Raid(level, tag);
        List<RaidStop.Reason> seen = new ArrayList<>();
        try (Subscription wave =
                        hooks(helper)
                                .wave()
                                .subscribe(e ->
                                        level.getServer()
                                                .setDifficulty(Difficulty.PEACEFUL, true));
                Subscription stop = hooks(helper).stop().subscribe(e -> seen.add(e.reason()))) {
            raid.tick();
            raid.tick();
            require(helper, raid.isStopped(), "still running");
            expect(helper, seen, RaidStop.Reason.PEACE);
        } finally {
            level.getServer().setDifficulty(before, true);
            discard(raid);
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH, skyAccess = true)
    public static void aWaveHandlerThatDisablesRaidsStopsThemWithoutAStopEvent(
            GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var disable =
                level.getGameRules()
                        .getRule(net.minecraft.world.level.GameRules.RULE_DISABLE_RAIDS);
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        village(helper, level, bed);
        ServerPlayer player = player(helper);
        List<RaidStop.Reason> seen = new ArrayList<>();
        int[] waves = new int[1];
        Raid raid = null;
        try (Subscription wave =
                        hooks(helper)
                                .wave()
                                .subscribe(e -> {
                                    waves[0]++;
                                    disable.set(true, level.getServer());
                                });
                Subscription stop = hooks(helper).stop().subscribe(e -> seen.add(e.reason()))) {
            raid = level.getRaids().createOrExtendRaid(player, bed);
            // The raid is in the world's map: its own tick loop, past the first pause.
            for (int i = 0; i < 400 && !raid.isStopped(); i++) {
                level.getRaids().tick();
            }
            require(helper, waves[0] == 1 && raid.isStopped(), "waves " + waves[0]);
            require(helper, seen.isEmpty(), "stop events: " + seen);
            require(helper, level.getRaids().get(raid.getId()) == null, "still in the map");
        } finally {
            disable.set(false, level.getServer());
            if (raid != null) {
                raid.stop();
                discard(raid);
            }
            leave(player);
            removeVillage(level, bed);
        }
        helper.succeed();
    }

    // --- idle and Mixins ----------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void noRaidHandlerWithoutSubscribers(GameTestHelper helper) {
        try (Subscription wave = hooks(helper).wave().subscribe(e -> {})) {
            require(helper, RaidMixinSupport.handler() != null, "no handler while subscribed");
        }
        require(helper, RaidMixinSupport.handler() == null, "a handler without subscribers");
        helper.succeed();
    }

    private static void applied(GameTestHelper helper, String mixin) {
        require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void raidMixinApplied(GameTestHelper helper) {
        applied(helper, "RaidMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void raidsMixinApplied(GameTestHelper helper) {
        applied(helper, "RaidsMixin");
    }
}
