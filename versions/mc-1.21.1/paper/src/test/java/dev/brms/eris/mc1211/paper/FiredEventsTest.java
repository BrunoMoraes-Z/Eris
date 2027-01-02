// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.KickCause;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.LoginResult;
import dev.brms.eris.bridge.PlayerChangedWorld;
import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.PlayerKick;
import dev.brms.eris.bridge.PlayerLogin;
import dev.brms.eris.bridge.PlayerPreLogin;
import dev.brms.eris.bridge.PlayerQuit;
import dev.brms.eris.bridge.PlayerRespawn;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.RespawnCause;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.WorldLoad;
import dev.brms.eris.bridge.WorldUnload;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.ServicePriority;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The "fired" flag of the coverage report is derived from {@link FiredEvents}: prove it is true.
 */
@SuppressWarnings("deprecation") // broadcastMessage, among the paths that fire an event
class FiredEventsTest {

    @Test
    void everyListedEventIsReallyDispatched(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        for (String fixture : java.util.List.of("hello", "perms")) {
            Files.copy(
                    PaperBindingEndToEndTest.fixtureJar(fixture),
                    plugins.resolve(fixture + ".jar"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            var plugin = Bukkit.getPluginManager().getPlugin("Hello");
            Set<Class<?>> seen = ConcurrentHashMap.newKeySet();
            Listener marker = new Listener() {};
            for (var type : FiredEvents.types()) {
                Bukkit.getPluginManager()
                        .registerEvent(
                                type,
                                marker,
                                EventPriority.MONITOR,
                                (listener, event) -> {
                                    // Events that share a handler list are told apart.
                                    if (type.isInstance(event)) {
                                        seen.add(type);
                                    }
                                },
                                plugin);
            }

            FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Probe");
            // The pre-login hook fires off the main thread, the others on it.
            java.util.concurrent.CompletableFuture.runAsync(() ->
                            bridge.preLogin.fire(
                                    new PlayerPreLogin(
                                            "Probe",
                                            player.uuid(),
                                            InetAddress.getLoopbackAddress(),
                                            false,
                                            "",
                                            new ProfileData(
                                                    player.uuid(), "Probe", java.util.List.of()))))
                    .get();
            bridge.login.fire(
                    new PlayerLogin(
                            player, InetAddress.getLoopbackAddress(), "", LoginResult.ALLOWED, ""));
            bridge.online.add(player);
            bridge.join.fire(new dev.brms.eris.bridge.PlayerJoin(player));
            bridge.kick.fire(
                    new PlayerKick(
                            player, KickCause.PLUGIN, "{\"text\":\"bye\"}", "{\"text\":\"gone\"}"));
            bridge.chat.fire(new PlayerChat(player, "hi"));

            // M2: every hook the platform fires, each reaching its Bukkit event.
            var overworld = bridge.worlds.world("minecraft:overworld");
            bridge.worldLoad.fire(new WorldLoad(overworld));
            bridge.worldUnload.fire(new WorldUnload(overworld));
            for (var kind : dev.brms.eris.bridge.WeatherChange.Kind.values()) {
                bridge.weather.fire(
                        new dev.brms.eris.bridge.WeatherChange(
                                overworld.key(),
                                kind,
                                true,
                                dev.brms.eris.bridge.WeatherChange.Cause.COMMAND));
            }
            // ADR-070: world state and border.
            var worldBridge = overworld;
            bridge.worldSave.fire(new dev.brms.eris.bridge.WorldSaving(worldBridge));
            bridge.timeSkip.fire(
                    new dev.brms.eris.bridge.TimeSkip(
                            worldBridge, dev.brms.eris.bridge.TimeSkip.Cause.CUSTOM, 1));
            bridge.spawnChange.fire(
                    new dev.brms.eris.bridge.SpawnChanged(
                            worldBridge, new LocationRecord(overworld.key(), 0, 64, 0, 0, 0)));
            bridge.gameRule.fire(
                    new dev.brms.eris.bridge.GameRuleChange(
                            worldBridge, Optional.empty(), "doDaylightCycle", "false"));
            bridge.bordersHooks.center.fire(
                    new dev.brms.eris.bridge.BorderCenter(worldBridge, 0, 0, 1, 1));
            bridge.bordersHooks.size.fire(
                    new dev.brms.eris.bridge.BorderSize(worldBridge, false, 100, 50, 0));
            bridge.bordersHooks.finish.fire(
                    new dev.brms.eris.bridge.BorderFinish(worldBridge, 100, 50, 1000));
            // ADR-069 track 4: the server list, which fires off the main thread.
            java.util.concurrent.CompletableFuture.runAsync(() ->
                            bridge.serverPing.fire(
                                    new dev.brms.eris.bridge.ServerPing(
                                            null,
                                            "localhost",
                                            25565,
                                            767,
                                            new dev.brms.eris.bridge.ServerPing.Answer(
                                                    "\"motd\"",
                                                    1,
                                                    20,
                                                    false,
                                                    java.util.List.of(),
                                                    "1.21.1",
                                                    767,
                                                    null))))
                    .get();
            // ADR-070: profile lookups and fills.
            var named =
                    new dev.brms.eris.bridge.ProfileData(
                            java.util.UUID.randomUUID(), "Fired", java.util.List.of());
            for (var phase : dev.brms.eris.bridge.Phase.values()) {
                bridge.profilesHooks.lookup.fire(
                        new dev.brms.eris.bridge.ProfileLookup(phase, "Fired", Optional.of(named)));
                bridge.profilesHooks.fill.fire(new dev.brms.eris.bridge.ProfileFill(phase, named));
            }
            // ADR-070: the loot of a container.
            bridge.loot.fire(
                    new dev.brms.eris.bridge.LootFill(
                            overworld,
                            "minecraft:chests/simple_dungeon",
                            java.util.Optional.empty(),
                            java.util.Optional.empty(),
                            java.util.Optional.empty(),
                            new LocationRecord("minecraft:overworld", 0, 64, 0, 0, 0),
                            0,
                            java.util.List.of(),
                            false));
            // ADR-071 track B1: signs and leashes.
            overworld.setBlockState(9, 64, 9, "minecraft:oak_sign", false);
            var signAt =
                    new dev.brms.eris.bridge.BlockRef(
                            overworld.key(), new dev.brms.eris.bridge.BlockCoord(9, 64, 9));
            var leashed =
                    new FakeWorlds.FakeLiving(
                            bridge,
                            "minecraft:cow",
                            new LocationRecord(overworld.key(), 1, 65, 1, 0, 0));
            bridge.blocks.adr071.blockSignOpen.fire(
                    new dev.brms.eris.bridge.SignOpen(
                            player, signAt, true, dev.brms.eris.bridge.SignOpen.Cause.INTERACT));
            bridge.command.fire(
                    new dev.brms.eris.bridge.PlayerCommand(player, "/list", signAt, true));
            bridge.blocks.adr071.entityLeash.fire(
                    new dev.brms.eris.bridge.EntityLeash(leashed, player, player, false));
            bridge.blocks.adr071.entityUnleash.fire(
                    new dev.brms.eris.bridge.EntityUnleash(
                            leashed,
                            dev.brms.eris.bridge.EntityUnleash.Reason.PLAYER_UNLEASH,
                            Optional.of(player),
                            false,
                            true));
            bridge.blocks.adr071.entityUnleash.fire(
                    new dev.brms.eris.bridge.EntityUnleash(
                            leashed,
                            dev.brms.eris.bridge.EntityUnleash.Reason.DISTANCE,
                            Optional.empty(),
                            false,
                            true));
            // ADR-071 track I5: dispensers, vaults and blocks broken by blocks.
            var machine =
                    new dev.brms.eris.bridge.BlockRef(
                            overworld.key(), new dev.brms.eris.bridge.BlockCoord(9, 64, 9));
            var piece = dev.brms.eris.bridge.ItemSnapshot.of("minecraft:iron_chestplate", 1);
            var machines = bridge.blocks.adr071;
            machines.machinesPreDispense.fire(
                    new dev.brms.eris.bridge.PreDispense(machine, piece, 0));
            machines.machinesFailedDispense.fire(
                    new dev.brms.eris.bridge.FailedDispense(machine, true));
            machines.machinesDispenseArmor.fire(
                    new dev.brms.eris.bridge.DispenseArmor(machine, piece, leashed));
            machines.machinesDispenseLoot.fire(
                    new dev.brms.eris.bridge.DispenseLoot(
                            machine, Optional.of(player), java.util.List.of(piece)));
            machines.machinesVaultDisplay.fire(
                    new dev.brms.eris.bridge.VaultDisplay(machine, piece));
            machines.blockBreakByBlock.fire(
                    new dev.brms.eris.bridge.BlockBreakBlock(
                            machine, machine, java.util.List.of(piece), 0));
            // ADR-071 track I7: composters, brewing starts, campfires and crafters.
            var bread = dev.brms.eris.bridge.ItemSnapshot.of("minecraft:bread", 1);
            var campfireRecipe =
                    new dev.brms.eris.bridge.RecipeInfo.Cooking(
                            "minecraft:cooked_beef_from_campfire_cooking",
                            "",
                            "FOOD",
                            dev.brms.eris.bridge.ItemSnapshot.of("minecraft:cooked_beef", 1),
                            dev.brms.eris.bridge.CookingKind.CAMPFIRE,
                            new dev.brms.eris.bridge.RecipeInfo.Ingredient(
                                    java.util.List.of(bread), false),
                            0.1f,
                            600);
            machines.machinesCompost.fire(
                    new dev.brms.eris.bridge.Compost(machine, bread, Optional.of(leashed), true));
            machines.machinesCompost.fire(
                    new dev.brms.eris.bridge.Compost(machine, bread, Optional.empty(), true));
            machines.machinesCookStart.fire(
                    new dev.brms.eris.bridge.CookStart(
                            machine,
                            dev.brms.eris.bridge.CookStart.Kind.BREWING,
                            bread,
                            Optional.empty(),
                            400,
                            400));
            machines.machinesCookStart.fire(
                    new dev.brms.eris.bridge.CookStart(
                            machine,
                            dev.brms.eris.bridge.CookStart.Kind.CAMPFIRE,
                            bread,
                            Optional.of(campfireRecipe),
                            600,
                            600));
            machines.machinesCampfireCook.fire(
                    new dev.brms.eris.bridge.CampfireCook(
                            machine, bread, campfireRecipe, campfireRecipe.result()));
            machines.machinesCrafter.fire(
                    new dev.brms.eris.bridge.CrafterCraft(machine, "minecraft:bread", bread));
            // ADR-071 track I1: hands, armour, stands, frames, pots, lecterns and books.
            var hands = bridge.blocks.adr071;
            var stone = dev.brms.eris.bridge.ItemSnapshot.of("minecraft:stone", 1);
            var writable = dev.brms.eris.bridge.ItemSnapshot.of("minecraft:writable_book", 1);
            var where = new LocationRecord(overworld.key(), 1, 65, 1, 0, 0);
            overworld.setBlockState(10, 64, 9, "minecraft:lectern", false);
            var handLectern =
                    new dev.brms.eris.bridge.BlockRef(
                            overworld.key(), new dev.brms.eris.bridge.BlockCoord(10, 64, 9));
            hands.itemsSwapHands.fire(new dev.brms.eris.bridge.SwapHands(player, stone, stone));
            hands.itemsPickItem.fire(new dev.brms.eris.bridge.PickItem(player, 0, 20));
            hands.itemsArmorChange.fire(
                    new dev.brms.eris.bridge.ArmorChange(
                            player, dev.brms.eris.bridge.EquipmentSlotKind.HEAD, stone, stone));
            hands.itemsArmorStand.fire(
                    new dev.brms.eris.bridge.ArmorStandManipulate(
                            player,
                            new FakeWorlds.FakeLiving(bridge, "minecraft:armor_stand", where),
                            stone,
                            stone,
                            dev.brms.eris.bridge.EquipmentSlotKind.HEAD,
                            false));
            hands.itemsFrame.fire(
                    new dev.brms.eris.bridge.ItemFrameChange(
                            player,
                            new FakeWorlds.FakeEntity(bridge, "minecraft:item_frame", where),
                            dev.brms.eris.bridge.ItemFrameChange.Action.PLACE,
                            stone));
            hands.itemsFlowerPot.fire(
                    new dev.brms.eris.bridge.FlowerPot(player, handLectern, stone, true));
            hands.itemsLecternInsert.fire(
                    new dev.brms.eris.bridge.LecternInsert(player, handLectern, writable));
            hands.itemsLecternPage.fire(
                    new dev.brms.eris.bridge.LecternPage(player, handLectern, writable, 0, 1));
            hands.itemsEditBook.fire(
                    new dev.brms.eris.bridge.BookEdit(player, 0, writable, writable, false));
            // ADR-071 track X1: experience.
            var experience = bridge.blocks.adr071;
            var orb =
                    new FakeWorlds.FakeEntity(
                            bridge,
                            "minecraft:experience_orb",
                            new LocationRecord(overworld.key(), 1, 65, 1, 0, 0));
            experience.experiencePickup.fire(
                    new dev.brms.eris.bridge.ExperiencePickup(player, orb));
            experience.experienceGain.fire(new dev.brms.eris.bridge.ExperienceGain(player, orb, 3));
            experience.experienceLevel.fire(new dev.brms.eris.bridge.LevelChange(player, 0, 1));
            experience.experienceCooldown.fire(
                    new dev.brms.eris.bridge.ExperienceCooldown(
                            player, dev.brms.eris.bridge.ExperienceCooldown.Reason.PICKUP_ORB, 2));
            experience.experienceMend.fire(
                    new dev.brms.eris.bridge.ItemMend(
                            player,
                            orb,
                            new FakeLiveStack(
                                    bridge,
                                    null,
                                    0,
                                    new FakeStack(
                                            dev.brms.eris.bridge.ItemSnapshot.of(
                                                    "minecraft:iron_pickaxe", 1))),
                            dev.brms.eris.bridge.EquipmentSlotKind.MAIN_HAND,
                            2,
                            1));
            experience.experienceOrbMerge.fire(new dev.brms.eris.bridge.OrbMerge(orb, orb));
            experience.blockExperience.fire(new dev.brms.eris.bridge.BlockExperience(machine, 4));
            // ADR-071 track I2: wear and totems.
            var worn =
                    new FakeWorlds.FakeLiving(
                            bridge,
                            "minecraft:zombie",
                            new LocationRecord(overworld.key(), 1, 65, 1, 0, 0));
            var tool =
                    new FakeLiveStack(
                            bridge,
                            null,
                            0,
                            new FakeStack(
                                    dev.brms.eris.bridge.ItemSnapshot.of("minecraft:shears", 1)));
            var shears = dev.brms.eris.bridge.ItemSnapshot.of("minecraft:shears", 1);
            var wear = bridge.blocks.adr071;
            wear.itemsItemDamage.fire(new dev.brms.eris.bridge.ItemDamage(player, tool, 1, 1));
            wear.itemsItemDamage.fire(new dev.brms.eris.bridge.ItemDamage(worn, tool, 1, 1));
            wear.itemsItemBreak.fire(new dev.brms.eris.bridge.ItemBreak(player, shears));
            wear.itemsCooldown.fire(
                    new dev.brms.eris.bridge.ItemCooldown(player, "minecraft:shield", 100));
            wear.itemsShieldDisable.fire(new dev.brms.eris.bridge.ShieldDisable(player, worn, 100));
            wear.itemsRiptide.fire(
                    new dev.brms.eris.bridge.Riptide(
                            player, shears, dev.brms.eris.bridge.Vec3d.ZERO));
            wear.combatResurrect.fire(
                    new dev.brms.eris.bridge.Resurrect(worn, java.util.Optional.empty(), true));
            // ADR-071 track I4: entities and blocks to items.
            var itemUse = bridge.blocks.adr071;
            var cod =
                    new FakeWorlds.FakeLiving(
                            bridge,
                            "minecraft:cod",
                            new LocationRecord(overworld.key(), 1, 65, 1, 0, 0));
            var bucket = dev.brms.eris.bridge.ItemSnapshot.of("minecraft:water_bucket", 1);
            itemUse.itemsBucketEntity.fire(
                    new dev.brms.eris.bridge.BucketEntity(
                            player,
                            cod,
                            bucket,
                            dev.brms.eris.bridge.ItemSnapshot.of("minecraft:cod_bucket", 1),
                            false));
            var berries =
                    java.util.List.of(
                            dev.brms.eris.bridge.ItemSnapshot.of("minecraft:sweet_berries", 2));
            itemUse.itemsHarvest.fire(
                    new dev.brms.eris.bridge.BlockHarvest(player, machine, false, berries));
            itemUse.itemsShearBlock.fire(
                    new dev.brms.eris.bridge.BlockShear(
                            player,
                            machine,
                            new FakeLiveStack(
                                    bridge,
                                    null,
                                    0,
                                    new FakeStack(
                                            dev.brms.eris.bridge.ItemSnapshot.of(
                                                    "minecraft:shears", 1))),
                            false,
                            berries));
            itemUse.itemsNameEntity.fire(
                    new dev.brms.eris.bridge.EntityNaming(player, cod, Optional.empty(), true));
            itemUse.itemsPlaceEntity.fire(
                    new dev.brms.eris.bridge.EntityPlacement(
                            player, cod, machine, dev.brms.eris.bridge.BlockSide.UP, false));
            itemUse.entityDropItem.fire(
                    new dev.brms.eris.bridge.EntityDropItem(
                            cod,
                            new FakeItems.FakeItemEntity(
                                    bridge,
                                    dev.brms.eris.bridge.ItemSnapshot.of("minecraft:diamond", 1))));
            // ADR-071 track B2 and ADR-069 track 2.
            var speed =
                    new dev.brms.eris.bridge.EffectInfo(
                            "minecraft:speed", 200, 0, false, true, true);
            bridge.blocks.adr071.combatEffect.fire(
                    new dev.brms.eris.bridge.PotionEffectChange(
                            player,
                            Optional.empty(),
                            Optional.of(speed),
                            dev.brms.eris.bridge.PotionEffectChange.Cause.COMMAND,
                            dev.brms.eris.bridge.PotionEffectChange.Action.ADDED,
                            false));
            bridge.blocks.adr071.combatCloudApply.fire(
                    new dev.brms.eris.bridge.CloudApply(player, java.util.List.of(player)));
            bridge.blocks.adr071.playerCommandList.fire(
                    new dev.brms.eris.bridge.PlayerCommandList(player, java.util.List.of("help")));
            // ADR-071 track A3: spawn, tracking and respawn.
            var seenAt = new LocationRecord(overworld.key(), 1, 65, 1, 0, 0);
            var shown = new FakeWorlds.FakeLiving(bridge, "minecraft:pig", seenAt);
            bridge.blocks.adr071.entityAdded.fire(
                    new dev.brms.eris.bridge.EntityAdded(shown, overworld));
            bridge.blocks.adr071.entityRemoved.fire(
                    new dev.brms.eris.bridge.EntityRemovedFromWorld(shown, overworld));
            bridge.blocks.adr071.entityDiscarded.fire(
                    new dev.brms.eris.bridge.EntityDiscard(
                            shown, dev.brms.eris.bridge.EntityDiscard.Cause.DEATH));
            bridge.blocks.adr071.playerTrack.fire(
                    new dev.brms.eris.bridge.PlayerTrack(player, shown));
            bridge.blocks.adr071.playerUntrack.fire(
                    new dev.brms.eris.bridge.PlayerUntrack(player, shown));
            bridge.blocks.adr071.playerRespawned.fire(
                    new dev.brms.eris.bridge.PlayerRespawned(player, seenAt, false));
            for (String reason : new String[] {"spawner", "trial_spawner"}) {
                var origin =
                        new dev.brms.eris.bridge.SpawnSource(
                                reason,
                                Optional.of(
                                        new dev.brms.eris.bridge.BlockRef(
                                                overworld.key(),
                                                new dev.brms.eris.bridge.BlockCoord(1, 64, 1))));
                bridge.entitySpawn.fire(new EntitySpawn(shown, false, false, false, origin));
            }
            // ADR-071 track B5: player state.
            var moments = bridge.blocks.adr071;
            var home = new LocationRecord(overworld.key(), 1, 65, 1, 0, 0);
            var watched = new FakeWorlds.FakeEntity(bridge, "minecraft:pig", home);
            moments.playerSpawnPoint.fire(
                    new dev.brms.eris.bridge.SpawnPointSet(
                            player,
                            dev.brms.eris.bridge.SpawnPointSet.Cause.PLAYER_RESPAWN,
                            Optional.of(home),
                            false,
                            false,
                            Optional.empty()));
            moments.playerAttack.fire(new dev.brms.eris.bridge.PlayerAttack(player, watched, true));
            moments.playerStopUsing.fire(
                    new dev.brms.eris.bridge.StopUsing(
                            player, dev.brms.eris.bridge.ItemSnapshot.of("minecraft:bow", 1), 5));
            moments.playerBedFail.fire(
                    new dev.brms.eris.bridge.BedFail(
                            player,
                            dev.brms.eris.bridge.BedFail.Reason.NOT_SAFE,
                            new dev.brms.eris.bridge.BlockRef(
                                    overworld.key(), new dev.brms.eris.bridge.BlockCoord(1, 64, 1)),
                            false,
                            Optional.empty()));
            moments.playerDeepSleep.fire(new dev.brms.eris.bridge.DeepSleep(player));
            moments.playerSpectate.fire(
                    new dev.brms.eris.bridge.Spectate(
                            player, Optional.empty(), Optional.of(watched)));
            moments.playerSpectate.fire(
                    new dev.brms.eris.bridge.Spectate(
                            player, Optional.of(watched), Optional.empty()));
            moments.playerAttackCooldown.fire(
                    new dev.brms.eris.bridge.AttackCooldownReset(player, watched, 1f));
            moments.playerDisconnected.fire(
                    new dev.brms.eris.bridge.ConnectionClosed(
                            java.util.UUID.randomUUID(),
                            "gone",
                            java.net.InetAddress.getLoopbackAddress()));
            moments.playerRecipeDiscover.fire(
                    new dev.brms.eris.bridge.RecipeDiscover(player, "minecraft:bread"));
            // ADR-071 E1: animals.
            var farm = new LocationRecord(overworld.key(), 1, 65, 1, 0, 0);
            var cow = new FakeWorlds.FakeLiving(bridge, "minecraft:cow", farm);
            var sheep = new FakeWorlds.FakeLiving(bridge, "minecraft:sheep", farm);
            var wolf = new FakeWorlds.FakeLiving(bridge, "minecraft:wolf", farm);
            bridge.blocks.adr071.animalsBreed.fire(
                    new dev.brms.eris.bridge.EntityBreed(
                            cow,
                            cow,
                            cow,
                            java.util.Optional.of(player),
                            java.util.Optional.empty(),
                            1));
            bridge.blocks.adr071.animalsLove.fire(
                    new dev.brms.eris.bridge.EnterLove(cow, java.util.Optional.empty(), 600));
            bridge.blocks.adr071.animalsFertilize.fire(
                    new dev.brms.eris.bridge.FertilizeEgg(
                            cow, cow, java.util.Optional.empty(), java.util.Optional.empty(), 1));
            bridge.blocks.adr071.animalsDye.fire(
                    new dev.brms.eris.bridge.EntityDye(wolf, "red", java.util.Optional.empty()));
            bridge.blocks.adr071.animalsDye.fire(
                    new dev.brms.eris.bridge.EntityDye(sheep, "red", java.util.Optional.empty()));
            bridge.blocks.adr071.animalsRegrow.fire(new dev.brms.eris.bridge.SheepRegrow(sheep));
            bridge.blocks.adr071.animalsSit.fire(new dev.brms.eris.bridge.EntitySit(wolf, true));
            bridge.blocks.adr071.animalsPetDeath.fire(
                    new dev.brms.eris.bridge.PetDeathMessage(wolf, "{\"text\":\"x\"}"));
            bridge.blocks.adr071.animalsEnterBlock.fire(
                    new dev.brms.eris.bridge.EnterBlock(
                            cow,
                            new dev.brms.eris.bridge.BlockRef(
                                    "minecraft:overworld",
                                    new dev.brms.eris.bridge.BlockCoord(1, 64, 1))));
            // ADR-070: raids.
            var raid = new FakeEventContracts.FakeRaid();
            bridge.raidsHooks.trigger.fire(new dev.brms.eris.bridge.RaidTrigger(raid, player));
            bridge.raidsHooks.wave.fire(
                    new dev.brms.eris.bridge.RaidWave(raid, Optional.empty(), java.util.List.of()));
            bridge.raidsHooks.finish.fire(
                    new dev.brms.eris.bridge.RaidFinish(raid, java.util.List.of(player)));
            bridge.raidsHooks.stop.fire(
                    new dev.brms.eris.bridge.RaidStop(
                            raid, dev.brms.eris.bridge.RaidStop.Reason.PEACE));
            // ADR-071 track I3: shots.
            var shots = bridge.blocks.adr071;
            var bow = dev.brms.eris.bridge.ItemSnapshot.of("minecraft:bow", 1);
            for (String[] launched :
                    new String[][] {
                        {"minecraft:snowball", ""}, {"minecraft:firework_rocket", "x"}
                    }) {
                shots.itemsLaunch.fire(
                        new dev.brms.eris.bridge.ProjectileLaunch(
                                player,
                                new FakeWorlds.FakeEntity(
                                        bridge,
                                        launched[0],
                                        new LocationRecord(overworld.key(), 1, 65, 1, 0, 0)),
                                new FakeLiveStack(bridge, null, 0, new FakeStack(bow)),
                                true,
                                !launched[1].isEmpty(),
                                false));
            }
            shots.itemsReadyArrow.fire(new dev.brms.eris.bridge.ReadyArrow(player, bow, bow));
            shots.itemsLoadCrossbow.fire(
                    new dev.brms.eris.bridge.CrossbowLoad(player, bow, false, true));
            shots.combatBodyArrows.fire(new dev.brms.eris.bridge.BodyArrows(player, 0, 1, false));
            // ADR-071 track E2: movement states of mobs.
            var moving = bridge.blocks.adr071;
            var movedAt = new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0);
            moving.mobsGlide.fire(new dev.brms.eris.bridge.EntityToggle(player, true));
            moving.mobsSwim.fire(new dev.brms.eris.bridge.EntityToggle(player, true));
            moving.mobsPose.fire(new dev.brms.eris.bridge.PoseChange(player, "SWIMMING"));
            moving.mobsHorseJump.fire(
                    new dev.brms.eris.bridge.HorseJump(
                            new FakeWorlds.FakeLiving(bridge, "minecraft:horse", movedAt), 1));
            moving.mobsIgnite.fire(
                    new dev.brms.eris.bridge.CreeperIgnite(
                            new FakeWorlds.FakeLiving(bridge, "minecraft:creeper", movedAt), true));
            moving.mobsAnger.fire(
                    new dev.brms.eris.bridge.MobAnger(
                            new FakeWorlds.FakeLiving(
                                    bridge, "minecraft:zombified_piglin", movedAt),
                            dev.brms.eris.bridge.MobAnger.Kind.ZOMBIFIED_PIGLIN,
                            Optional.of(player),
                            0,
                            400));
            var enderman = new FakeWorlds.FakeLiving(bridge, "minecraft:enderman", movedAt);
            moving.mobsStare.fire(new dev.brms.eris.bridge.EndermanStare(enderman, player, false));
            moving.mobsEscape.fire(
                    new dev.brms.eris.bridge.EndermanEscape(
                            enderman, dev.brms.eris.bridge.EndermanEscape.Reason.STARE));
            bridge.lightning.fire(
                    new dev.brms.eris.bridge.LightningStrike(
                            new FakeWorlds.FakeBolt(
                                    bridge,
                                    new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0),
                                    false),
                            dev.brms.eris.bridge.LightningStrike.Cause.WEATHER,
                            false));
            var at = new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0);
            var zombie = new FakeWorlds.FakeLiving(bridge, "minecraft:zombie", at);
            var item = new FakeWorlds.FakeEntity(bridge, "minecraft:item", at);
            bridge.entitySpawn.fire(new EntitySpawn(zombie, false));
            bridge.entitySpawn.fire(new EntitySpawn(item, false));
            var droppedItem =
                    new FakeItems.FakeItemEntity(
                            bridge, dev.brms.eris.bridge.ItemSnapshot.of("minecraft:diamond", 1));
            bridge.entitySpawn.fire(new EntitySpawn(droppedItem, false, false, true));
            bridge.itemMerge.fire(new dev.brms.eris.bridge.ItemMerge(droppedItem, droppedItem));
            bridge.itemDespawn.fire(new dev.brms.eris.bridge.ItemDespawn(droppedItem));
            bridge.entityDeath.fire(new EntityDeath(zombie, "minecraft:fall", Optional.empty()));
            player.game = bridge;
            bridge.playerDeath.fire(
                    new dev.brms.eris.bridge.PlayerDeath(
                            player,
                            "minecraft:fall",
                            Optional.empty(),
                            dev.brms.eris.bridge.DeathDrops.none(),
                            false));
            bridge.entityTeleport.fire(new EntityTeleport(item, at, at, TeleportReason.COMMAND));
            bridge.entityTeleport.fire(new EntityTeleport(player, at, at, TeleportReason.COMMAND));
            bridge.move.fire(
                    new dev.brms.eris.bridge.PlayerMove(
                            player, at, new LocationRecord("minecraft:overworld", 2, 65, 1, 0, 0)));
            bridge.changedWorld.fire(new PlayerChangedWorld(player, "minecraft:the_nether"));
            bridge.respawn.fire(new PlayerRespawn(player, at, RespawnCause.DEATH, false, false));
            bridge.spawnLocation.fire(new dev.brms.eris.bridge.PlayerSpawnLocation(player, at));

            // M3: the item and inventory hooks.
            player.game = bridge;
            var gui = bridge.items.createContainer(9);
            var none =
                    dev.brms.eris.bridge.ItemSnapshot.of(
                            dev.brms.eris.bridge.ItemSnapshot.EMPTY_KEY, 0);
            var dropped =
                    new FakeItems.FakeItemEntity(
                            bridge, dev.brms.eris.bridge.ItemSnapshot.of("minecraft:diamond", 1));
            bridge.inventoryHooks.open.fire(
                    new dev.brms.eris.bridge.InventoryOpen(player, gui, "T"));
            bridge.inventoryHooks.close.fire(
                    new dev.brms.eris.bridge.InventoryClose(player, Optional.of(gui)));
            bridge.inventoryHooks.click.fire(
                    new dev.brms.eris.bridge.InventoryClick(
                            player, gui, 0, dev.brms.eris.bridge.ClickKind.LEFT, -1, none, none));
            bridge.inventoryHooks.drag.fire(
                    new dev.brms.eris.bridge.InventoryDrag(
                            player,
                            gui,
                            java.util.List.of(0, 1),
                            java.util.List.of(none, none),
                            dropped.stack,
                            0));
            bridge.inventoryHooks.creative.fire(
                    new dev.brms.eris.bridge.InventoryCreative(player, 36, dropped.stack));
            bridge.inventoryHooks.drop.fire(
                    new dev.brms.eris.bridge.ItemDrop(player, dropped, dropped.stack));
            bridge.inventoryHooks.pickup.fire(
                    new dev.brms.eris.bridge.ItemPickup(player, dropped, dropped.stack));
            var stuck = new FakeItems.FakeItemEntity(bridge, dropped.stack);
            bridge.inventoryHooks.arrowPickup.fire(
                    new dev.brms.eris.bridge.ArrowPickup(player, stuck, dropped));
            bridge.inventoryHooks.held.fire(new dev.brms.eris.bridge.HeldSlotChange(player, 0, 1));

            // M3 blocks half: the block hooks.
            bridge.blocks.breakHook.fire(
                    new dev.brms.eris.bridge.BlockBreak(
                            player, "minecraft:overworld", 0, 62, 0, "minecraft:stone", 0));
            bridge.blocks.placeHook.fire(
                    new dev.brms.eris.bridge.BlockPlace(
                            player,
                            "minecraft:overworld",
                            0,
                            63,
                            0,
                            "minecraft:stone",
                            "minecraft:air",
                            0,
                            62,
                            0,
                            dropped.stack,
                            false));

            bridge.blocks.placeHook.fire(
                    new dev.brms.eris.bridge.BlockPlace(
                            player,
                            "minecraft:overworld",
                            java.util.List.of(
                                    new dev.brms.eris.bridge.BlockPlace.ReplacedBlock(
                                            new dev.brms.eris.bridge.BlockCoord(0, 63, 0),
                                            "minecraft:air"),
                                    new dev.brms.eris.bridge.BlockPlace.ReplacedBlock(
                                            new dev.brms.eris.bridge.BlockCoord(1, 63, 0),
                                            "minecraft:air")),
                            "minecraft:stone",
                            0,
                            62,
                            0,
                            dropped.stack,
                            false,
                            false));

            bridge.blocks.dispenseHook.fire(
                    new dev.brms.eris.bridge.BlockDispense(
                            "minecraft:overworld",
                            new dev.brms.eris.bridge.BlockCoord(0, 62, 0),
                            dropped.stack,
                            new dev.brms.eris.bridge.Vec3d(0, 0, 1)));
            bridge.blocks.dropItemsHook.fire(
                    new dev.brms.eris.bridge.BlockDropItems(
                            player,
                            "minecraft:overworld",
                            0,
                            62,
                            0,
                            "minecraft:stone",
                            java.util.List.of(dropped.stack),
                            false));

            // ADR-039: the fire hooks.
            var fireAt = new dev.brms.eris.bridge.BlockCoord(0, 63, 0);
            var fireFrom = new dev.brms.eris.bridge.BlockCoord(1, 63, 0);
            bridge.blocks.igniteHook.fire(
                    new dev.brms.eris.bridge.BlockIgnite(
                            "minecraft:overworld",
                            fireAt,
                            dev.brms.eris.bridge.BlockIgnite.Cause.SPREAD,
                            Optional.of(fireFrom),
                            Optional.empty()));
            bridge.blocks.burnHook.fire(
                    new dev.brms.eris.bridge.BlockBurn("minecraft:overworld", fireAt, fireFrom));
            bridge.blocks.spreadHook.fire(
                    new dev.brms.eris.bridge.BlockSpread(
                            "minecraft:overworld",
                            fireAt,
                            fireFrom,
                            () -> "minecraft:fire[age=0]"));

            // ADR-039: the fluid and bucket hooks.
            bridge.blocks.flowHook.fire(
                    new dev.brms.eris.bridge.BlockFlow(
                            "minecraft:overworld", fireAt, dev.brms.eris.bridge.BlockSide.DOWN));
            bridge.blocks.formHook.fire(
                    new dev.brms.eris.bridge.BlockForm(
                            "minecraft:overworld", fireAt, () -> "minecraft:stone"));
            bridge.serverCommandHook.fire(
                    new dev.brms.eris.bridge.ServerCommand(bridge.console(), "list"));
            bridge.serverCommandHook.fire(
                    new dev.brms.eris.bridge.ServerCommand(
                            new FakeBridge.FakeSender("Rcon") {
                                @Override
                                public dev.brms.eris.bridge.SenderKind kind() {
                                    return dev.brms.eris.bridge.SenderKind.RCON;
                                }
                            },
                            "list"));
            bridge.blocks.destroyHook.fire(
                    new dev.brms.eris.bridge.BlockDestroy(
                            new dev.brms.eris.bridge.BlockRef("minecraft:overworld", fireAt),
                            "minecraft:stone",
                            "minecraft:air",
                            true,
                            () -> 0));
            bridge.blocks.miningHook.fire(
                    new dev.brms.eris.bridge.BlockDamage(
                            player,
                            new dev.brms.eris.bridge.BlockRef("minecraft:overworld", fireAt),
                            "minecraft:stone",
                            dev.brms.eris.bridge.BlockSide.UP,
                            new FakeLiveStack(bridge, null, 0, new FakeStack(dropped.stack)),
                            false));
            // ADR-071 track A1: player input.
            var input = bridge.blocks.adr071;
            for (var kind : dev.brms.eris.bridge.InputToggle.Kind.values()) {
                input.inputToggle.fire(new dev.brms.eris.bridge.InputToggle(player, kind, true));
            }
            input.inputSwing.fire(new dev.brms.eris.bridge.ArmSwing(player, false));
            input.inputOptions.fire(
                    new dev.brms.eris.bridge.ClientOptionsChange(
                            player, clientOptions(false), clientOptions(true)));
            input.inputPackStatus.fire(
                    new dev.brms.eris.bridge.ResourcePackStatus(
                            player,
                            java.util.UUID.randomUUID(),
                            dev.brms.eris.bridge.ResourcePackStatus.Status.ACCEPTED));
            input.inputRecipeBook.fire(
                    new dev.brms.eris.bridge.RecipeBookSettings(
                            player,
                            dev.brms.eris.bridge.RecipeBookSettings.Book.CRAFTING,
                            true,
                            false));
            input.inputUnknownEntity.fire(
                    new dev.brms.eris.bridge.UnknownEntityUse(
                            player, 1, true, false, Optional.empty()));
            input.blockDamageAbort.fire(
                    new dev.brms.eris.bridge.BlockDamageAbort(
                            player,
                            new dev.brms.eris.bridge.BlockRef("minecraft:overworld", fireAt),
                            new FakeLiveStack(bridge, null, 0, new FakeStack(dropped.stack))));
            for (var kind : dev.brms.eris.bridge.PlayerBucket.Kind.values()) {
                bridge.bucket.fire(
                        new dev.brms.eris.bridge.PlayerBucket(
                                player,
                                kind,
                                "minecraft:overworld",
                                fireAt,
                                fireFrom,
                                dev.brms.eris.bridge.BlockSide.UP,
                                "minecraft:diamond",
                                "minecraft:diamond",
                                false));
            }

            // ADR-039: the hopper hooks.
            var end =
                    new dev.brms.eris.bridge.ItemEndpoint.Block(
                            new dev.brms.eris.bridge.BlockRef("minecraft:overworld", fireAt),
                            Optional.empty());
            bridge.inventoryHooks.move.fire(
                    new dev.brms.eris.bridge.InventoryMove(end, end, true, () -> dropped.stack));
            bridge.inventoryHooks.pickupItem.fire(
                    new dev.brms.eris.bridge.InventoryPickup(end, dropped));

            // ADR-070: furnaces and brewing stands.
            var furnaceAt = new dev.brms.eris.bridge.BlockCoord(3, 63, 0);
            var standAt = new dev.brms.eris.bridge.BlockCoord(4, 63, 0);
            overworld.setBlockState(3, 63, 0, "minecraft:furnace", false);
            overworld.setBlockState(4, 63, 0, "minecraft:brewing_stand", false);
            var furnaceRef = new dev.brms.eris.bridge.BlockRef("minecraft:overworld", furnaceAt);
            var standRef = new dev.brms.eris.bridge.BlockRef("minecraft:overworld", standAt);
            var fuel = new FakeLiveStack(bridge, null, 0, new FakeStack(dropped.stack));
            bridge.inventoryHooks.furnaces.burn.fire(
                    new dev.brms.eris.bridge.FurnaceBurn(furnaceRef, fuel, 1600, true, true));
            var cooking =
                    new dev.brms.eris.bridge.RecipeInfo.Cooking(
                            "minecraft:stone_from_cobblestone",
                            "",
                            "BLOCKS",
                            dev.brms.eris.bridge.ItemSnapshot.of("minecraft:stone", 1),
                            dev.brms.eris.bridge.CookingKind.FURNACE,
                            new dev.brms.eris.bridge.RecipeInfo.Ingredient(
                                    java.util.List.of(
                                            dev.brms.eris.bridge.ItemSnapshot.of(
                                                    "minecraft:cobblestone", 1)),
                                    false),
                            0.1f,
                            200);
            bridge.inventoryHooks.furnaces.startSmelt.fire(
                    new dev.brms.eris.bridge.FurnaceStart(furnaceRef, fuel, cooking, 200));
            bridge.inventoryHooks.furnaces.smelt.fire(
                    new dev.brms.eris.bridge.FurnaceSmelt(
                            furnaceRef, fuel, cooking, cooking.result()));
            bridge.inventoryHooks.furnaces.extract.fire(
                    new dev.brms.eris.bridge.FurnaceExtract(
                            furnaceRef, player, dropped.stack, 1, 1));
            bridge.inventoryHooks.furnaces.brewFuel.fire(
                    new dev.brms.eris.bridge.BrewFuel(standRef, fuel, 20, true));
            var air = dev.brms.eris.bridge.ItemSnapshot.of("minecraft:air", 0);
            bridge.inventoryHooks.furnaces.brew.fire(
                    new dev.brms.eris.bridge.Brew(
                            standRef,
                            bridge.items().createContainer("minecraft:hopper").orElseThrow(),
                            20,
                            java.util.List.of(air, air, air)));

            // ADR-070: the two events of the enchanting table.
            var table = new FakeItems.FakeInventory(bridge, 2, "minecraft:enchantment");
            table.enchanting = new FakeEventContracts.FakeEnchantState();
            var tableView =
                    new dev.brms.eris.bridge.OpenView(
                            Optional.of(table), "Enchant", "minecraft:enchantment");
            var tableRef = new dev.brms.eris.bridge.BlockRef("minecraft:overworld", furnaceAt);
            var enchanted = new FakeLiveStack(bridge, null, 0, new FakeStack(dropped.stack));
            player.view = tableView;
            bridge.inventoryHooks.menus.enchantOffers.fire(
                    new dev.brms.eris.bridge.EnchantOffers(
                            player,
                            tableView,
                            tableRef,
                            enchanted,
                            15,
                            java.util.Arrays.asList(null, null, null)));
            bridge.inventoryHooks.menus.enchant.fire(
                    new dev.brms.eris.bridge.Enchanting(
                            player,
                            tableView,
                            tableRef,
                            enchanted,
                            0,
                            java.util.Map.of(),
                            1,
                            Optional.empty(),
                            0));

            // ADR-070: a trade selection.
            var trading = new FakeItems.FakeInventory(bridge, 3, "minecraft:merchant");
            trading.merchant = new FakeEventContracts.FakeMerchant();
            var tradingView =
                    new dev.brms.eris.bridge.OpenView(
                            Optional.of(trading), "Trade", "minecraft:merchant");
            player.view = tradingView;
            bridge.inventoryHooks.menus.tradeSelect.fire(
                    new dev.brms.eris.bridge.TradeSelect(player, tradingView, 0));

            // ADR-071 track I6: a trade and a purchase, the anvil, the stonecutter, the loom and
            // the beacon.
            var bought =
                    new dev.brms.eris.bridge.MerchantTrade(
                            dev.brms.eris.bridge.ItemSnapshot.of("minecraft:diamond", 1),
                            java.util.List.of(
                                    dev.brms.eris.bridge.ItemSnapshot.of("minecraft:stick", 2)),
                            0,
                            4,
                            true,
                            1,
                            0,
                            0,
                            0);
            for (Optional<dev.brms.eris.bridge.EntityBridge> merchant :
                    java.util.List.of(
                            Optional.<dev.brms.eris.bridge.EntityBridge>empty(),
                            Optional.<dev.brms.eris.bridge.EntityBridge>of(
                                    new FakeWorlds.FakeLiving(
                                            bridge,
                                            "minecraft:villager",
                                            new LocationRecord(
                                                    "minecraft:overworld", 0, 64, 0, 0, 0))))) {
                bridge.inventoryHooks.menus.menuTrade.fire(
                        new dev.brms.eris.bridge.MerchantPurchase(
                                player, tradingView, bought, merchant, true, true));
            }
            var anvilWindow = new FakeItems.FakeInventory(bridge, 3, "minecraft:anvil");
            anvilWindow.anvil = new FakeEventContracts.FakeAnvilState();
            var anvilView =
                    new dev.brms.eris.bridge.OpenView(
                            Optional.of(anvilWindow), "Anvil", "minecraft:anvil");
            bridge.inventoryHooks.menus.menuAnvilDamage.fire(
                    new dev.brms.eris.bridge.AnvilDamage(
                            player, anvilView, dev.brms.eris.bridge.AnvilDamage.State.CHIPPED));
            bridge.recipes.recipes.add(
                    new dev.brms.eris.bridge.RecipeInfo.Stonecutting(
                            "minecraft:slab",
                            "",
                            dev.brms.eris.bridge.ItemSnapshot.of("minecraft:diamond", 1),
                            new dev.brms.eris.bridge.RecipeInfo.Ingredient(
                                    java.util.List.of(
                                            dev.brms.eris.bridge.ItemSnapshot.of(
                                                    "minecraft:stick", 1)),
                                    false)));
            for (var station :
                    java.util.Map.of(
                                    dev.brms.eris.bridge.RecipePick.Kind.STONECUTTER,
                                    "minecraft:stonecutter",
                                    dev.brms.eris.bridge.RecipePick.Kind.LOOM,
                                    "minecraft:loom")
                            .entrySet()) {
                boolean loom = station.getKey() == dev.brms.eris.bridge.RecipePick.Kind.LOOM;
                var window = new FakeItems.FakeInventory(bridge, loom ? 4 : 2, station.getValue());
                var stationView =
                        new dev.brms.eris.bridge.OpenView(
                                Optional.of(window), "Station", station.getValue());
                bridge.inventoryHooks.menus.menuPickRecipe.fire(
                        new dev.brms.eris.bridge.RecipePick(
                                player,
                                stationView,
                                station.getKey(),
                                loom ? "minecraft:cross" : "minecraft:slab"));
            }
            bridge.inventoryHooks.menus.menuBeaconChoice.fire(
                    new dev.brms.eris.bridge.BeaconChoice(
                            player,
                            new dev.brms.eris.bridge.BlockRef("minecraft:overworld", furnaceAt),
                            Optional.of("minecraft:speed"),
                            Optional.empty(),
                            true));

            // ADR-070: the station results, and the click that makes a SmithItemEvent.
            for (var kind :
                    new dev.brms.eris.bridge.MenuResult.Kind[] {
                        dev.brms.eris.bridge.MenuResult.Kind.ANVIL,
                        dev.brms.eris.bridge.MenuResult.Kind.SMITHING,
                        dev.brms.eris.bridge.MenuResult.Kind.GRINDSTONE,
                        dev.brms.eris.bridge.MenuResult.Kind.LOOM,
                        dev.brms.eris.bridge.MenuResult.Kind.CARTOGRAPHY
                    }) {
                boolean smithing = kind == dev.brms.eris.bridge.MenuResult.Kind.SMITHING;
                boolean cartography = kind == dev.brms.eris.bridge.MenuResult.Kind.CARTOGRAPHY;
                String menu =
                        "minecraft:"
                                + kind.name().toLowerCase(java.util.Locale.ROOT)
                                + (cartography ? "_table" : "");
                var station = new FakeItems.FakeInventory(bridge, smithing ? 4 : 3, menu);
                if (kind == dev.brms.eris.bridge.MenuResult.Kind.ANVIL) {
                    station.anvil = new FakeEventContracts.FakeAnvilState();
                }
                station.slots()
                        .set(
                                station.size() - 1,
                                dev.brms.eris.bridge.ItemSnapshot.of("minecraft:diamond", 1));
                var open = new dev.brms.eris.bridge.OpenView(Optional.of(station), "Station", menu);
                player.view = open;
                bridge.inventoryHooks.menus.prepare.fire(
                        new dev.brms.eris.bridge.MenuResult(
                                player,
                                open,
                                station,
                                kind,
                                station.size() - 1,
                                Optional.empty(),
                                false));
                if (smithing || cartography) {
                    bridge.inventoryHooks.click.fire(
                            new dev.brms.eris.bridge.InventoryClick(
                                    player,
                                    station,
                                    station.size() - 1,
                                    dev.brms.eris.bridge.ClickKind.LEFT,
                                    -1,
                                    dev.brms.eris.bridge.ItemSnapshot.of("minecraft:air", 0),
                                    station.slots().get(station.size() - 1),
                                    false));
                }
            }

            // ADR-070 track X: a crafting table's result, and the click that crafts it.
            bridge.recipes.recipes.add(
                    new dev.brms.eris.bridge.RecipeInfo.Shapeless(
                            "minecraft:oak_planks",
                            "planks",
                            "BUILDING",
                            dev.brms.eris.bridge.ItemSnapshot.of("minecraft:oak_planks", 4),
                            java.util.List.of()));
            var workbench = new FakeItems.FakeInventory(bridge, 10, "minecraft:crafting");
            workbench.recipeKey = "minecraft:oak_planks";
            workbench
                    .slots()
                    .set(0, dev.brms.eris.bridge.ItemSnapshot.of("minecraft:oak_planks", 4));
            var crafting =
                    new dev.brms.eris.bridge.OpenView(
                            Optional.of(workbench), "Crafting", "minecraft:crafting");
            player.view = crafting;
            bridge.inventoryHooks.menus.prepare.fire(
                    new dev.brms.eris.bridge.MenuResult(
                            player,
                            crafting,
                            workbench,
                            dev.brms.eris.bridge.MenuResult.Kind.CRAFTING,
                            0,
                            Optional.of("minecraft:oak_planks"),
                            false));
            bridge.inventoryHooks.click.fire(
                    new dev.brms.eris.bridge.InventoryClick(
                            player,
                            workbench,
                            0,
                            dev.brms.eris.bridge.ClickKind.LEFT,
                            -1,
                            dev.brms.eris.bridge.ItemSnapshot.of("minecraft:air", 0),
                            workbench.slots().get(0),
                            false));

            // ADR-071 track A0: plugin channels, and a player hidden and shown.
            for (boolean registered : new boolean[] {true, false}) {
                bridge.pluginMessaging.change.fire(
                        new dev.brms.eris.bridge.PluginChannelChange(
                                player, "minecraft:probe", registered));
            }
            var viewer = Bukkit.getPlayerExact("Probe");
            FakeBridge.FakePlayer hidden = new FakeBridge.FakePlayer("Hidden");
            bridge.online.add(hidden);
            bridge.join.fire(new dev.brms.eris.bridge.PlayerJoin(hidden));
            viewer.hidePlayer(plugin, Bukkit.getPlayerExact("Hidden"));
            viewer.showPlayer(plugin, Bukkit.getPlayerExact("Hidden"));

            // ADR-039: hangings and object damage.
            var frame =
                    new FakeWorlds.FakeEntity(
                            bridge,
                            "minecraft:item_frame",
                            new LocationRecord("minecraft:overworld", 0, 62, 0, 0, 0));
            bridge.hangingPlace.fire(
                    new dev.brms.eris.bridge.HangingPlace(
                            player,
                            frame,
                            "minecraft:overworld",
                            fireAt,
                            dev.brms.eris.bridge.BlockSide.UP,
                            false));
            bridge.hangingBreak.fire(
                    new dev.brms.eris.bridge.HangingBreak(
                            frame,
                            dev.brms.eris.bridge.HangingBreak.Cause.PHYSICS,
                            Optional.empty()));
            bridge.hangingBreak.fire(
                    new dev.brms.eris.bridge.HangingBreak(
                            frame,
                            dev.brms.eris.bridge.HangingBreak.Cause.ENTITY,
                            Optional.of(player)));
            bridge.objectDamage.fire(
                    new dev.brms.eris.bridge.ObjectDamage(
                            frame, "minecraft:explosion", Optional.empty(), Optional.empty(), 1));

            // ADR-062: vehicles.
            var cart =
                    new FakeWorlds.FakeEntity(
                            bridge,
                            "minecraft:minecart",
                            new LocationRecord("minecraft:overworld", 0, 62, 0, 0, 0));
            cart.kind = dev.brms.eris.bridge.EntityKind.MINECART;
            bridge.vehicleDamage.fire(
                    new dev.brms.eris.bridge.VehicleDamage(cart, Optional.empty(), 1));
            bridge.vehicleDestroy.fire(
                    new dev.brms.eris.bridge.VehicleDestroy(cart, Optional.of(player)));
            bridge.vehicleMove.fire(
                    new dev.brms.eris.bridge.VehicleMove(cart, cart.location(), cart.location()));
            // ADR-070: vehicles.
            bridge.entitySpawn.fire(new dev.brms.eris.bridge.EntitySpawn(cart, false));
            bridge.vehicleTick.fire(new dev.brms.eris.bridge.VehicleTick(cart));
            bridge.vehicleHitEntity.fire(new dev.brms.eris.bridge.VehicleHitEntity(cart, player));
            bridge.vehicleHitBlock.fire(
                    new dev.brms.eris.bridge.VehicleHitBlock(
                            cart,
                            new dev.brms.eris.bridge.BlockRef(
                                    "minecraft:overworld",
                                    new dev.brms.eris.bridge.BlockCoord(1, 63, 0)),
                            dev.brms.eris.bridge.Vec3d.ZERO));

            // ADR-062: the lectern.
            bridge.lecternTake.fire(
                    new dev.brms.eris.bridge.LecternTake(
                            player,
                            new dev.brms.eris.bridge.BlockRef(
                                    "minecraft:overworld",
                                    new dev.brms.eris.bridge.BlockCoord(0, 63, 0)),
                            dev.brms.eris.bridge.ItemSnapshot.of("minecraft:air", 0)));

            // ADR-062: riding. A boat is a Vehicle, so both events of each pair run.
            var ridden = new FakeWorlds.FakeEntity(bridge, "minecraft:boat", at);
            ridden.kind = dev.brms.eris.bridge.EntityKind.BOAT;
            var rider = new FakeWorlds.FakeLiving(bridge, "minecraft:pig", at);
            bridge.entityMount.fire(new dev.brms.eris.bridge.EntityMount(rider, ridden));
            bridge.entityDismount.fire(
                    new dev.brms.eris.bridge.EntityDismount(rider, ridden, true));

            // ADR-064: growth, trees, bone meal and portals.
            var coord = new dev.brms.eris.bridge.BlockCoord(0, 63, 0);
            bridge.blocks.growHook.fire(
                    new dev.brms.eris.bridge.BlockGrow(
                            "minecraft:overworld", coord, () -> "minecraft:wheat[age=1]"));
            bridge.blocks.fadeHook.fire(
                    new dev.brms.eris.bridge.BlockFade(
                            "minecraft:overworld", coord, () -> "minecraft:water"));
            bridge.blocks.decayHook.fire(
                    new dev.brms.eris.bridge.LeavesDecay("minecraft:overworld", coord));
            var changes =
                    new dev.brms.eris.bridge.BlockChanges(
                            java.util.List.of(coord), i -> "minecraft:oak_log");
            bridge.blocks.structureHook.fire(
                    new dev.brms.eris.bridge.StructureGrow(
                            "minecraft:overworld",
                            coord,
                            Optional.of("minecraft:oak"),
                            true,
                            Optional.of(player),
                            changes));
            bridge.blocks.fertilizeHook.fire(
                    new dev.brms.eris.bridge.BlockFertilize(
                            "minecraft:overworld", coord, Optional.of(player), changes, false));
            // ADR-071 track B4: cauldrons, farmland, fluid levels, sponges and sculk.
            var levelAt = new dev.brms.eris.bridge.BlockRef("minecraft:overworld", coord);
            var adr071 = bridge.blocks.adr071;
            adr071.blockCauldron.fire(
                    new dev.brms.eris.bridge.CauldronChange(
                            levelAt,
                            3,
                            "minecraft:cauldron",
                            Optional.of(player),
                            dev.brms.eris.bridge.CauldronChange.Reason.BUCKET_FILL));
            adr071.blockMoisture.fire(
                    new dev.brms.eris.bridge.MoistureChange(
                            levelAt, "minecraft:farmland[moisture=7]"));
            adr071.blockFluidLevel.fire(
                    new dev.brms.eris.bridge.FluidLevelChange(levelAt, "minecraft:air"));
            adr071.blockSponge.fire(new dev.brms.eris.bridge.SpongeAbsorb(levelAt, changes));
            adr071.blockSculkBloom.fire(new dev.brms.eris.bridge.SculkBloom(levelAt, 5));
            // ADR-071 track B3: explosions, fireworks, knockback and velocity.
            var rocket = new FakeWorlds.FakeEntity(bridge, "minecraft:firework_rocket", at);
            var pushed = new FakeWorlds.FakeLiving(bridge, "minecraft:pig", at);
            var push = new dev.brms.eris.bridge.Vec3d(0.1, 0.2, 0.3);
            adr071.combatExplosionPrime.fire(
                    new dev.brms.eris.bridge.ExplosionPrime(rocket, 4f, false));
            adr071.combatFireworkExplode.fire(new dev.brms.eris.bridge.FireworkExplode(rocket));
            for (var cause :
                    java.util.List.of(
                            dev.brms.eris.bridge.Knockback.Cause.ENTITY_ATTACK,
                            dev.brms.eris.bridge.Knockback.Cause.PUSH)) {
                adr071.combatKnockback.fire(
                        new dev.brms.eris.bridge.Knockback(
                                pushed, Optional.of(player), Optional.of(player), cause, 1, push));
            }
            adr071.combatVelocity.fire(new dev.brms.eris.bridge.PlayerVelocity(player, push));
            // ADR-071 track B6: TNT, bells, note blocks, placement checks and break progress.
            adr071.blockTntPrime.fire(
                    new dev.brms.eris.bridge.TntPrime(
                            levelAt,
                            Optional.of(dev.brms.eris.bridge.TntPrime.Cause.REDSTONE),
                            Optional.of(dev.brms.eris.bridge.TntPrime.Reason.REDSTONE),
                            Optional.empty(),
                            Optional.of(levelAt)));
            var pillager = new FakeWorlds.FakeLiving(bridge, "minecraft:pillager", at);
            for (var kind : dev.brms.eris.bridge.BellAction.Kind.values()) {
                adr071.blockBell.fire(
                        new dev.brms.eris.bridge.BellAction(
                                levelAt,
                                kind,
                                Optional.of(dev.brms.eris.bridge.BlockSide.NORTH),
                                Optional.of(pillager),
                                java.util.List.of(pillager)));
            }
            adr071.blockNote.fire(new dev.brms.eris.bridge.NotePlay(levelAt, "harp", 5));
            adr071.blockCanBuild.fire(
                    new dev.brms.eris.bridge.BlockCanBuild(
                            Optional.of(player), levelAt, "minecraft:torch", false, true));
            adr071.blockBreakProgress.fire(
                    new dev.brms.eris.bridge.BreakProgress(levelAt, Optional.of(player), 0.5f));
            var nether = new LocationRecord("minecraft:the_nether", 1, 65, 1, 0, 0);
            bridge.portalTravel.fire(
                    new dev.brms.eris.bridge.PortalTravel(
                            player, at, nether, TeleportReason.NETHER_PORTAL, 128, 16));
            bridge.portalTravel.fire(
                    dev.brms.eris.bridge.PortalTravel.throughModPortal(item, at, nether));
            bridge.portalCreate.fire(
                    new dev.brms.eris.bridge.PortalCreate(
                            dev.brms.eris.bridge.PortalCreate.Reason.FIRE,
                            "minecraft:overworld",
                            Optional.empty(),
                            changes));

            // ADR-065: projectiles.
            var shot = new FakeWorlds.FakeEntity(bridge, "minecraft:arrow", at);
            var thrown = new FakeWorlds.FakeEntity(bridge, "minecraft:potion", at);
            var impact = dev.brms.eris.bridge.ProjectileImpact.onEntity(zombie);
            bridge.projectileHit.fire(new dev.brms.eris.bridge.ProjectileHit(shot, impact));
            var bows = bridge.items.createContainer(9);
            bows.set(0, dev.brms.eris.bridge.ItemSnapshot.of("minecraft:bow", 1));
            bridge.shootBow.fire(
                    new dev.brms.eris.bridge.EntityShootBow(
                            zombie,
                            bows.live(0),
                            dev.brms.eris.bridge.ItemSnapshot.of("minecraft:arrow", 1),
                            shot,
                            false,
                            0.8f));
            bridge.potionSplash.fire(
                    new dev.brms.eris.bridge.PotionSplash(thrown, impact, java.util.List.of()));
            bridge.lingeringSplash.fire(
                    new dev.brms.eris.bridge.LingeringSplash(
                            thrown, impact, new FakeWorlds.FakeCloud(bridge, at)));

            // ADR-071 track A2: hits and portals.
            var spot =
                    new dev.brms.eris.bridge.BlockRef(
                            "minecraft:overworld", new dev.brms.eris.bridge.BlockCoord(4, 70, 4));
            var face =
                    dev.brms.eris.bridge.ProjectileImpact.onBlock(
                            spot, dev.brms.eris.bridge.BlockSide.UP);
            adr071.projectileTargetHit.fire(new dev.brms.eris.bridge.TargetHit(shot, face, 7));
            var bottle = new FakeWorlds.FakeEntity(bridge, "minecraft:experience_bottle", at);
            adr071.projectileExpBottle.fire(
                    new dev.brms.eris.bridge.ExpBottle(bottle, face, 5, true));
            adr071.projectileWaterSplash.fire(
                    new dev.brms.eris.bridge.WaterSplash(
                            thrown,
                            face,
                            java.util.List.of(),
                            java.util.List.of(),
                            java.util.List.of(),
                            java.util.List.of()));
            adr071.portalEnter.fire(
                    new dev.brms.eris.bridge.PortalEnter(
                            item, spot, dev.brms.eris.bridge.PortalEnter.Type.NETHER));
            adr071.portalReady.fire(
                    new dev.brms.eris.bridge.PortalReady(
                            item, Optional.empty(), dev.brms.eris.bridge.PortalEnter.Type.NETHER));
            var still = new dev.brms.eris.bridge.Vec3d(0, 0, 0);
            adr071.portalExit.fire(
                    new dev.brms.eris.bridge.PortalExit(item, at, nether, still, still));
            overworld.setBlockState(4, 70, 4, "minecraft:end_gateway", false);
            bridge.entityTeleport.fire(
                    new EntityTeleport(item, at, at, TeleportReason.END_GATEWAY, false, spot));
            bridge.entityTeleport.fire(
                    new EntityTeleport(player, at, at, TeleportReason.END_GATEWAY, false, spot));

            // Projectiles and eggs.
            var arrow =
                    new FakeWorlds.FakeEntity(
                            bridge,
                            "minecraft:arrow",
                            new LocationRecord("minecraft:overworld", 0, 62, 0, 0, 0));
            bridge.entitySpawn.fire(new EntitySpawn(arrow, false));
            var thrownEgg =
                    new FakeWorlds.FakeEntity(
                            bridge,
                            "minecraft:egg",
                            new LocationRecord("minecraft:overworld", 0, 62, 0, 0, 0));
            bridge.eggThrow.fire(
                    new dev.brms.eris.bridge.EggThrow(
                            player, thrownEgg, false, 0, "minecraft:chicken"));

            // ADR-045: entities changing blocks.
            var trampled = new dev.brms.eris.bridge.BlockCoord(0, 62, 0);
            var walker =
                    new FakeWorlds.FakeLiving(
                            bridge,
                            "minecraft:zombie",
                            new LocationRecord("minecraft:overworld", 0, 63, 0, 0, 0));
            for (var kind : dev.brms.eris.bridge.EntityBlockChange.Kind.values()) {
                bridge.changeBlock.fire(
                        new dev.brms.eris.bridge.EntityBlockChange(
                                kind,
                                walker,
                                "minecraft:overworld",
                                trampled,
                                () -> "minecraft:air"));
            }
            bridge.useBlock.fire(
                    new dev.brms.eris.bridge.EntityBlockUse(
                            walker, "minecraft:overworld", trampled));
            bridge.formBlock.fire(
                    new dev.brms.eris.bridge.EntityBlockForm(
                            walker, "minecraft:overworld", trampled, () -> "minecraft:stone"));

            // M4: the gameplay hooks.
            var world = "minecraft:overworld";
            bridge.blocks.interactHook.fire(
                    new dev.brms.eris.bridge.PlayerInteract(
                            player,
                            dev.brms.eris.bridge.PlayerInteract.Kind.RIGHT_CLICK_BLOCK,
                            world,
                            Optional.of(new dev.brms.eris.bridge.BlockCoord(0, 62, 0)),
                            Optional.of(dev.brms.eris.bridge.BlockSide.UP),
                            false,
                            dropped.stack));
            bridge.blocks.interactEntityHook.fire(
                    new dev.brms.eris.bridge.EntityInteract(
                            player, zombie, false, Optional.empty(), dropped.stack));
            bridge.blocks.interactEntityHook.fire(
                    new dev.brms.eris.bridge.EntityInteract(
                            player,
                            zombie,
                            false,
                            Optional.of(new dev.brms.eris.bridge.Vec3d(0, 1, 0)),
                            dropped.stack));
            bridge.blocks.damageHook.fire(
                    new dev.brms.eris.bridge.EntityDamage(
                            zombie, "minecraft:fall", Optional.empty(), Optional.empty(), 3.0));
            bridge.blocks.damageHook.fire(
                    new dev.brms.eris.bridge.EntityDamage(
                            zombie,
                            "minecraft:player_attack",
                            Optional.of(player),
                            Optional.of(player),
                            3.0));
            bridge.blocks.explosionHook.fire(
                    new dev.brms.eris.bridge.ExplosionBlocks(
                            world,
                            0,
                            63,
                            0,
                            Optional.of(zombie),
                            new java.util.ArrayList<>(
                                    java.util.List.of(
                                            new dev.brms.eris.bridge.BlockCoord(0, 62, 0))),
                            1.0F));
            bridge.blocks.explosionHook.fire(
                    new dev.brms.eris.bridge.ExplosionBlocks(
                            world,
                            0,
                            63,
                            0,
                            Optional.empty(),
                            new java.util.ArrayList<>(
                                    java.util.List.of(
                                            new dev.brms.eris.bridge.BlockCoord(0, 62, 0))),
                            1.0F));
            for (boolean extending : new boolean[] {true, false}) {
                bridge.blocks.pistonHook.fire(
                        new dev.brms.eris.bridge.PistonMove(
                                world,
                                new dev.brms.eris.bridge.BlockCoord(0, 62, 0),
                                dev.brms.eris.bridge.BlockSide.UP,
                                extending,
                                java.util.List.of()));
            }
            bridge.blocks.signHook.fire(
                    new dev.brms.eris.bridge.SignEdit(
                            player,
                            world,
                            new dev.brms.eris.bridge.BlockCoord(0, 62, 0),
                            true,
                            java.util.List.of("a", "b", "c", "d")));

            // ADR-043
            bridge.gameModeChange.fire(
                    new dev.brms.eris.bridge.GameModeChange(
                            player,
                            dev.brms.eris.bridge.GameModeKind.CREATIVE,
                            dev.brms.eris.bridge.GameModeChange.Cause.COMMAND));
            bridge.foodChange.fire(new dev.brms.eris.bridge.FoodChange(player, 10, null));
            bridge.regainHealth.fire(
                    new dev.brms.eris.bridge.HealthRegain(
                            zombie, 1, dev.brms.eris.bridge.HealthRegain.Cause.MAGIC, false));

            bridge.consume.fire(
                    new dev.brms.eris.bridge.ItemConsume(
                            player,
                            false,
                            () -> dev.brms.eris.bridge.ItemSnapshot.of("minecraft:bread", 1)));
            var bedAt =
                    new dev.brms.eris.bridge.BlockRef(
                            "minecraft:overworld", new dev.brms.eris.bridge.BlockCoord(0, 62, 0));
            bridge.bedEnter.fire(
                    new dev.brms.eris.bridge.BedEnter(
                            player, bedAt, dev.brms.eris.bridge.BedEnter.Result.OK));
            bridge.bedLeave.fire(new dev.brms.eris.bridge.BedLeave(player, bedAt));
            bridge.shear.fire(
                    dev.brms.eris.bridge.EntityShear.byPlayer(
                            player,
                            zombie,
                            false,
                            () -> dev.brms.eris.bridge.ItemSnapshot.of("minecraft:shears", 1),
                            java.util.List::of));
            bridge.shear.fire(
                    dev.brms.eris.bridge.EntityShear.byDispenser(
                            bedAt,
                            zombie,
                            () -> dev.brms.eris.bridge.ItemSnapshot.of("minecraft:shears", 1),
                            java.util.List::of));
            bridge.fish.fire(
                    new dev.brms.eris.bridge.PlayerFish(
                            player,
                            dev.brms.eris.bridge.PlayerFish.State.FISHING,
                            new FakeWorlds.FakeBobber(bridge, at),
                            java.util.Optional.empty(),
                            java.util.Optional.of(dev.brms.eris.bridge.EquipmentSlotKind.MAIN_HAND),
                            0));

            // ADR-050: entity state.
            var mob = new FakeWorlds.FakeLiving(bridge, "minecraft:cow", at);
            var bolt = new FakeWorlds.FakeBolt(bridge, at, false);
            bridge.combust.fire(dev.brms.eris.bridge.EntityCombust.plain(mob, 1));
            bridge.combust.fire(
                    dev.brms.eris.bridge.EntityCombust.byBlock(mob, java.util.Optional.empty(), 1));
            bridge.combust.fire(dev.brms.eris.bridge.EntityCombust.byEntity(mob, mob, 1));
            bridge.tame.fire(new dev.brms.eris.bridge.EntityTame(mob, player));
            bridge.target.fire(
                    new dev.brms.eris.bridge.EntityTarget(
                            mob,
                            java.util.Optional.of(player),
                            dev.brms.eris.bridge.EntityTarget.Reason.TEMPT));
            for (String[] kinds :
                    new String[][] {
                        {"minecraft:pig", "minecraft:zombified_piglin"},
                        {"minecraft:villager", "minecraft:witch"}
                    }) {
                bridge.convert.fire(
                        new dev.brms.eris.bridge.EntityConversion(
                                new FakeWorlds.FakeLiving(bridge, kinds[0], at),
                                new FakeWorlds.FakeLiving(bridge, kinds[1], at),
                                dev.brms.eris.bridge.EntityConversion.Reason.LIGHTNING,
                                java.util.Optional.of(bolt)));
            }
            bridge.creeperPower.fire(
                    new dev.brms.eris.bridge.CreeperPower(
                            new FakeWorlds.FakeLiving(bridge, "minecraft:creeper", at), bolt));

            // ADR-039 T5
            bridge.command.fire(new dev.brms.eris.bridge.PlayerCommand(player, "/hello"));

            bridge.localeChange.fire(new dev.brms.eris.bridge.PlayerLocaleChange(player, "pt_br"));
            var typed = new dev.brms.eris.bridge.PlayerTabComplete(player, "/hel");
            java.util.concurrent.CompletableFuture.runAsync(() -> bridge.tabComplete.fire(typed))
                    .get();

            // ADR-041: completion of a plugin command.
            bridge.commands
                    .get("hello")
                    .complete(
                            player,
                            new dev.brms.eris.bridge.CommandCompletionRequest(
                                    "hello", "", "/hello ", player.location()));

            // ADR-070: chunks. A new chunk also fires the populate event.
            var chunk = overworld.chunk(0, 0, true).orElseThrow();
            var chunkHooks = bridge.worldHooks().chunks();
            var chunksHooks = (FakeEventContracts.FakeChunkHooks) chunkHooks;
            chunksHooks.load.fire(new dev.brms.eris.bridge.ChunkLoaded(chunk, true));
            chunksHooks.unload.fire(new dev.brms.eris.bridge.ChunkUnloading(chunk));
            var inChunk = new dev.brms.eris.bridge.ChunkEntities(chunk, java.util.List.of(zombie));
            chunksHooks.entitiesLoad.fire(inChunk);
            chunksHooks.entitiesUnload.fire(inChunk);
            chunksHooks.playerChunk.fire(new dev.brms.eris.bridge.PlayerChunk(player, chunk, true));
            chunksHooks.playerChunk.fire(
                    new dev.brms.eris.bridge.PlayerChunk(player, chunk, false));
            // ADR-070: the server and the whitelist.
            var serverHooks = bridge.serverHooks;
            // ADR-070: unknown commands and offered suggestions.
            bridge.unknownCommand.fire(
                    new dev.brms.eris.bridge.UnknownCommand(player, "nothing", "{\"text\":\"x\"}"));
            bridge.suggestions.fire(
                    new dev.brms.eris.bridge.Suggestions(
                            player, "/nothing", 0, 0, java.util.List.of()));
            serverHooks.tickStart.fire(new dev.brms.eris.bridge.TickStart(1));
            serverHooks.tickEnd.fire(new dev.brms.eris.bridge.TickEnd(1, 2.0, 3));
            serverHooks.reloaded.fire(new dev.brms.eris.bridge.Reloaded(true));
            serverHooks.whitelistToggle.fire(new dev.brms.eris.bridge.WhitelistToggle(true));
            var listed = new ProfileData(player.uuid(), "Probe", java.util.List.of());
            serverHooks.whitelistEntry.fire(new dev.brms.eris.bridge.WhitelistEntry(listed, true));
            serverHooks.whitelistCheck.fire(
                    new dev.brms.eris.bridge.WhitelistCheck(
                            listed, true, false, false, "{\"text\":\"no\"}"));
            Bukkit.broadcastMessage("all");
            Bukkit.getScheduler()
                    .runTask(
                            plugin,
                            () -> {
                                throw new IllegalStateException("expected by this test");
                            });

            bridge.quit.fire(new PlayerQuit(player));
            bridge.tick(1);
            Bukkit.getServicesManager().register(String.class, "x", plugin, ServicePriority.Normal);
            Bukkit.getServicesManager().unregister(String.class, "x");
            // Enabling happened before any test listener could exist: the Perms fixture, which
            // loads first, saw Hello being enabled and says so on the console.
            if (bridge.console.messages.contains("perms: PluginEnableEvent Hello")) {
                seen.add(PluginEnableEvent.class);
            }
            Bukkit.getPluginManager().disablePlugin(plugin);
            assertThat(seen).containsExactlyInAnyOrderElementsOf(FiredEvents.types());
        }
    }

    private static dev.brms.eris.bridge.ClientOptions clientOptions(boolean leftHanded) {
        return new dev.brms.eris.bridge.ClientOptions(
                "en_us",
                8,
                dev.brms.eris.bridge.ClientOptions.ChatMode.FULL,
                true,
                0,
                leftHanded,
                true,
                false);
    }
}
