// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.Boots.Boot;
import dev.brms.eris.testkit.Boots.Command;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Boots with Mixin's strict verification on and checks that the platform's Mixin applied. */
class MixinAuditTest {

    static final List<String> VERIFY = List.of("-Dmixin.debug.verify=true");

    @Test
    void theMixinAppliesCleanlyUnderVerification() throws Exception {
        Map<LaunchMode, Boot> boots =
                Boots.threeWay(
                        "mixin-audit",
                        false,
                        VERIFY,
                        List.of(
                                new Command(
                                        "eris status",
                                        line -> line.contains("Eris platform | plugins active")),
                                new Command(
                                        "eris version",
                                        line ->
                                                line.contains("Eris ")
                                                        && line.contains("Minecraft"))));
        Boot official = boots.get(LaunchMode.OFFICIAL);
        Boot eris = boots.get(LaunchMode.ERIS);

        assertThat(eris.exitCode()).isZero();
        assertThat(eris.answers().get(0))
                .as("/eris status")
                .contains("MinecraftServerMixin -> net.minecraft.server.MinecraftServer")
                // ADR-058: the scoreboard sends and the criteria updates.
                .contains("ServerScoreboardViewersMixin -> net.minecraft.server.ServerScoreboard")
                .contains("ScoreboardCriteriaMixin -> net.minecraft.world.scores.Scoreboard")
                .contains("CommandsMixin -> net.minecraft.commands.Commands")
                // ADR-070 track L: the loot of a container.
                .contains("LootTableMixin -> net.minecraft.world.level.storage.loot.LootTable")
                .contains(
                        "AbstractMinecartMixin ->"
                                + " net.minecraft.world.entity.vehicle.AbstractMinecart")
                .contains("ServerStopMixin -> net.minecraft.server.MinecraftServer")
                // ADR-018: the public static MinecraftServer#getServer accessor.
                .contains("MinecraftServerAccessorMixin -> net.minecraft.server.MinecraftServer")
                // ADR-037: plugin messaging, on NeoForge's payload registry. The Mixins on the
                // payload codec and listener load at the first login: see LoginParityTest.
                .contains(
                        "NetworkRegistryMixin ->"
                                + " net.neoforged.neoforge.network.registration.NetworkRegistry")
                // ADR-030: the player movement gates. ServerGamePacketListenerImplMoveMixin targets
                // a
                // class that loads at the first join, so only the platform GameTests see it.
                .contains("ServerPlayerMoveMixin -> net.minecraft.server.level.ServerPlayer")
                .contains("PlayerListMoveMixin -> net.minecraft.server.players.PlayerList")
                // ADR-034: the join line wrap (require = 0).
                .contains("PlayerListJoinMixin -> net.minecraft.server.players.PlayerList")
                .contains("LivingEntityAccess -> net.minecraft.world.entity.LivingEntity")
                // ADR-022 Amendment E: the invoker behind the snapshot's biome temperature.
                .contains("BiomeAccess -> net.minecraft.world.level.biome.Biome")
                .contains("BoatAccess -> net.minecraft.world.entity.vehicle.Boat")
                .contains(
                        "ThrowableItemProjectileAccess ->"
                                + " net.minecraft.world.entity.projectile.ThrowableItemProjectile")
                // ADR-035: the accessor that replaces the live game profile.
                .contains("PlayerAccess -> net.minecraft.world.entity.player.Player")
                // ADR-068: a created world's own seed and structures flag.
                .contains(
                        "RuntimeLevelWorldOptionsMixin ->"
                                + " net.minecraft.server.level.ServerLevel")
                .contains(
                        "RuntimeLevelStructureStartsMixin ->"
                                + " net.minecraft.world.level.chunk.status.ChunkStatusTasks")
                // ADR-071 track I5: the numbered behaviour classes, as the production jar names
                // them.
                .contains("DispenserMachineMixin -> net.minecraft.world.level.block.DispenserBlock")
                .contains("DropperMachineMixin -> net.minecraft.world.level.block.DropperBlock")
                .contains("ArmorItemDispenseMixin -> net.minecraft.world.item.ArmorItem")
                .contains("WornBehaviourMixin -> net.minecraft.world.item.ArmorItem$1")
                .contains(
                        "WornBehaviourMixin -> net.minecraft.core.dispenser.DispenseItemBehavior$11")
                .contains(
                        "SaddleDispenseMixin -> net.minecraft.core.dispenser.DispenseItemBehavior$3")
                .contains(
                        "HorseArmorDispenseMixin -> net.minecraft.core.dispenser.DispenseItemBehavior$4")
                .contains(
                        "HorseChestDispenseMixin -> net.minecraft.core.dispenser.DispenseItemBehavior$5")
                .contains(
                        "WitherSkullBehaviourMixin -> net.minecraft.core.dispenser.DispenseItemBehavior$12")
                .contains(
                        "PumpkinBehaviourMixin -> net.minecraft.core.dispenser.DispenseItemBehavior$13")
                .contains(
                        "ArmadilloBrushDispenseMixin -> net.minecraft.core.dispenser.DispenseItemBehavior$16")
                .contains(
                        "PistonBreakBlockMixin -> net.minecraft.world.level.block.piston.PistonBaseBlock")
                .contains("WaterFluidBreakMixin -> net.minecraft.world.level.material.WaterFluid")
                .contains(
                        "FlowingFluidSourceMixin -> net.minecraft.world.level.material.FlowingFluid")
                // ADR-031: the plugin-cancel-is-final wraps. CommonHooks and EventHooks are
                // NeoForge
                // classes in the game layer; this is the proof Mixin can transform them there.
                .contains("FinalVetoCommonHooksMixin -> net.neoforged.neoforge.common.CommonHooks")
                .contains("FinalVetoEventHooksMixin -> net.neoforged.neoforge.event.EventHooks")
                .contains(
                        "FinalVetoEntitySectionMixin ->"
                                + " net.minecraft.world.level.entity.PersistentEntitySectionManager")
                // The Mixin really substituted the dispatcher, and no node stayed a stock node.
                .containsPattern("command nodes: (\\d+) of \\1 nodes are Eris nodes");

        assertThat(
                        eris.entries().stream()
                                .filter(LogEntry::isWarnOrWorse)
                                .filter(MixinAuditTest::mentionsMixin)
                                .map(LogNormalizer::key))
                .as("Mixin warnings or errors")
                .isEmpty();

        // ADR-031: the wraps are require = 0, so a wrap that did not apply is only a WARN.
        assertThat(eris.entries().stream().map(LogNormalizer::key))
                .as("a final-veto wrap that did not apply")
                .noneMatch(key -> key.contains("could not wrap"));

        ParityComparison comparison =
                ParityComparison.compare(official.entries(), eris.entries(), true);
        assertThat(comparison.newProblems()).as("new WARN/ERROR under verification").isEmpty();
    }

    static boolean mentionsMixin(LogEntry entry) {
        // The normalised key has no paths: a test directory named after Mixin must not match.
        String text = LogNormalizer.key(entry).toLowerCase(java.util.Locale.ROOT);
        return text.contains("mixin") || text.contains("dev.brms.eris");
    }
}
