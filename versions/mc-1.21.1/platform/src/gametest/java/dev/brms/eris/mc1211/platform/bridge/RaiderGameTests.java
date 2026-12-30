// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.RaiderBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModEntities;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The members of {@code Raider} over the bridge (ADR-070 Amendment A). */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RaiderGameTests {

    private RaiderGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static Raider spawn(GameTestHelper helper, EntityType<? extends Raider> type) {
        ServerLevel level = helper.getLevel();
        Raider raider = type.create(level);
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        raider.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        raider.setNoAi(true);
        level.addFreshEntity(raider);
        return raider;
    }

    /** Each member written through the bridge and read back from the game object. */
    private static void members(GameTestHelper helper, Raider raider) {
        RaiderBridge view = bridge(helper).entity(raider).raider().orElseThrow();
        require(helper, view.raid().isEmpty(), "a raid out of nowhere");

        view.setWave(3);
        require(helper, raider.getWave() == 3 && view.wave() == 3, "wave " + raider.getWave());

        view.setPatrolTarget(new BlockCoord(7, 70, -3));
        require(helper, new BlockPos(7, 70, -3).equals(raider.getPatrolTarget()), "target");
        require(
                helper,
                view.patrolTarget().equals(java.util.Optional.of(new BlockCoord(7, 70, -3))),
                "target read");
        view.setPatrolTarget(null);
        require(helper, raider.getPatrolTarget() == null && view.patrolTarget().isEmpty(), "none");

        for (boolean on : new boolean[] {true, false}) {
            view.setPatrolLeader(on);
            require(
                    helper,
                    raider.isPatrolLeader() == on && view.isPatrolLeader() == on,
                    "leader " + on);
            view.setCanJoinRaid(on);
            require(helper, raider.canJoinRaid() == on && view.canJoinRaid() == on, "join " + on);
            view.setCelebrating(on);
            require(
                    helper,
                    raider.isCelebrating() == on && view.isCelebrating() == on,
                    "celebrating " + on);
        }
        view.setTicksOutsideRaid(12);
        require(
                helper,
                raider.getTicksOutsideRaid() == 12 && view.ticksOutsideRaid() == 12,
                "ticks outside");
        require(
                helper,
                view.celebrationSoundKey()
                        .orElse("")
                        .equals(raider.getCelebrateSound().getLocation().toString()),
                "sound " + view.celebrationSoundKey());
    }

    @GameTest(template = "empty")
    public static void everyMemberOfAVanillaRaider(GameTestHelper helper) {
        Raider raider = spawn(helper, EntityType.PILLAGER);
        try {
            members(helper, raider);
        } finally {
            raider.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void everyMemberOfAModsRaider(GameTestHelper helper) {
        Raider raider = spawn(helper, TestModEntities.MARAUDER);
        try {
            members(helper, raider);
        } finally {
            raider.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aGoneRaiderReadsEmptyAndTakesNoWrite(GameTestHelper helper) {
        Raider raider = spawn(helper, EntityType.PILLAGER);
        var entity = bridge(helper).entity(raider);
        raider.setWave(2);
        raider.discard();
        RaiderBridge view = entity.raider().orElseThrow();
        view.setWave(5);
        require(helper, raider.getWave() == 2, "written after it was gone");
        require(helper, view.wave() == 0 && !view.canJoinRaid(), "reads");
        require(helper, view.raid().isEmpty() && view.patrolTarget().isEmpty(), "empty reads");
        require(helper, view.celebrationSoundKey().isEmpty(), "sound");
        Raider other = spawn(helper, EntityType.PILLAGER);
        other.discard();
        require(helper, bridge(helper).entity(other).raider().isPresent(), "present when gone");
        var sheep = EntityType.SHEEP.create(helper.getLevel());
        require(helper, bridge(helper).entity(sheep).raider().isEmpty(), "a sheep");
        helper.succeed();
    }

    /** As on Paper the raid's own lists are left alone, and the raid still comes to its end. */
    @GameTest(template = "empty", batch = "eris_raids", skyAccess = true)
    public static void aRaiderTakenOutOfItsRaidLeavesTheRaidRunningToItsEnd(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1));
        RaidGameTests.village(helper, level, bed);
        CompoundTag tag = RaidGameTests.state(bed);
        tag.putInt("PreRaidTicks", 0);
        tag.putInt("NumGroups", 1);
        Raid raid = new Raid(level, tag);
        List<Raider> wave = new ArrayList<>();
        try {
            raid.tick();
            wave.addAll(raid.getAllRaiders());
            require(helper, wave.size() > 1, "raiders " + wave.size());
            Raider taken = wave.get(0);
            RaiderBridge view = bridge(helper).entity(taken).raider().orElseThrow();
            require(helper, view.raid().orElseThrow().id() == raid.getId(), "the raid");
            view.setRaid(null);
            require(helper, taken.getCurrentRaid() == null && view.raid().isEmpty(), "set");
            require(helper, raid.getAllRaiders().contains(taken), "the raid's list was touched");
            view.setRaid(new McRaid(bridge(helper), raid));
            require(helper, taken.getCurrentRaid() == raid, "set back");
            view.setRaid(null);
            wave.forEach(Raider::discard);
            for (int i = 0; i < 400 && !raid.isVictory() && !raid.isStopped(); i++) {
                raid.tick();
            }
            require(helper, raid.isVictory() || raid.isStopped(), "the raid did not end");
        } finally {
            wave.forEach(Raider::discard);
            raid.stop();
            RaidGameTests.removeVillage(level, bed);
        }
        helper.succeed();
    }
}
