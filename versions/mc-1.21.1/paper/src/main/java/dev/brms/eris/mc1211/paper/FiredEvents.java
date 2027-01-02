// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.List;
import org.bukkit.event.Event;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.server.ServiceRegisterEvent;
import org.bukkit.event.server.ServiceUnregisterEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

/**
 * The one authoritative list of Bukkit events Eris dispatches. the hooks of {@code PaperBinding}
 * dispatch exactly these types, a test asserts that every member is really dispatched, and the
 * coverage report (G9) marks exactly these events as "fired", so the metric cannot drift from the
 * code.
 */
@SuppressWarnings({
    "deprecation",
    "removal"
}) // AsyncPlayerChatEvent is the legacy chat event implemented in F4a
public final class FiredEvents {

    private static final List<Class<? extends Event>> TYPES =
            List.of(
                    AsyncPlayerPreLoginEvent.class,
                    PlayerLoginEvent.class,
                    PlayerJoinEvent.class,
                    PlayerKickEvent.class,
                    PlayerQuitEvent.class,
                    AsyncPlayerChatEvent.class,
                    // Client settings and completion packets.
                    org.bukkit.event.player.PlayerLocaleChangeEvent.class,
                    com.destroystokyo.paper.event.server.AsyncTabCompleteEvent.class,
                    PluginEnableEvent.class,
                    PluginDisableEvent.class,
                    ServerLoadEvent.class,
                    // Fired by the API's own services manager, which Eris uses unchanged.
                    ServiceRegisterEvent.class,
                    ServiceUnregisterEvent.class,
                    // ADR-070: unknown commands and suggestions
                    org.bukkit.event.command.UnknownCommandEvent.class,
                    com.destroystokyo.paper.event.brigadier.AsyncPlayerSendSuggestionsEvent.class,
                    // ADR-070: the server and the whitelist
                    com.destroystokyo.paper.event.server.ServerTickStartEvent.class,
                    com.destroystokyo.paper.event.server.ServerTickEndEvent.class,
                    io.papermc.paper.event.server.ServerResourcesReloadedEvent.class,
                    com.destroystokyo.paper.event.server.WhitelistToggleEvent.class,
                    io.papermc.paper.event.server.WhitelistStateUpdateEvent.class,
                    com.destroystokyo.paper.event.profile.ProfileWhitelistVerifyEvent.class,
                    com.destroystokyo.paper.event.server.ServerExceptionEvent.class,
                    org.bukkit.event.server.BroadcastMessageEvent.class,
                    // ADR-069 track 4: the server list; the two share a handler list.
                    com.destroystokyo.paper.event.server.PaperServerListPingEvent.class,
                    org.bukkit.event.server.ServerListPingEvent.class,
                    // M2: worlds, entities, teleports
                    org.bukkit.event.world.WorldInitEvent.class,
                    WorldLoadEvent.class,
                    WorldUnloadEvent.class,
                    EntitySpawnEvent.class,
                    org.bukkit.event.entity.ProjectileLaunchEvent.class,
                    org.bukkit.event.player.PlayerEggThrowEvent.class,
                    com.destroystokyo.paper.event.entity.ThrownEggHatchEvent.class,
                    CreatureSpawnEvent.class,
                    EntityDeathEvent.class,
                    PlayerDeathEvent.class,
                    EntityTeleportEvent.class,
                    PlayerTeleportEvent.class,
                    PlayerChangedWorldEvent.class,
                    PlayerRespawnEvent.class,
                    org.spigotmc.event.player.PlayerSpawnLocationEvent.class,
                    // ADR-044: item entities
                    org.bukkit.event.entity.ItemSpawnEvent.class,
                    org.bukkit.event.entity.ItemMergeEvent.class,
                    org.bukkit.event.entity.ItemDespawnEvent.class,
                    // ADR-030: player movement
                    org.bukkit.event.player.PlayerMoveEvent.class,
                    // M3: items and inventories
                    org.bukkit.event.inventory.InventoryOpenEvent.class,
                    org.bukkit.event.inventory.InventoryCloseEvent.class,
                    org.bukkit.event.inventory.InventoryClickEvent.class,
                    org.bukkit.event.inventory.InventoryDragEvent.class,
                    org.bukkit.event.inventory.InventoryCreativeEvent.class,
                    org.bukkit.event.player.PlayerDropItemEvent.class,
                    org.bukkit.event.entity.EntityPickupItemEvent.class,
                    org.bukkit.event.player.PlayerAttemptPickupItemEvent.class,
                    org.bukkit.event.player.PlayerPickupItemEvent.class,
                    org.bukkit.event.player.PlayerPickupArrowEvent.class,
                    org.bukkit.event.player.PlayerItemHeldEvent.class,
                    // ADR-039: hoppers
                    org.bukkit.event.inventory.InventoryMoveItemEvent.class,
                    // ADR-070: station results
                    org.bukkit.event.inventory.PrepareAnvilEvent.class,
                    org.bukkit.event.inventory.PrepareSmithingEvent.class,
                    org.bukkit.event.inventory.PrepareGrindstoneEvent.class,
                    com.destroystokyo.paper.event.inventory.PrepareResultEvent.class,
                    // Parents of the two above, which Paper never creates by themselves (ADR-071
                    // choice 1): their listeners are reached through the subclass.
                    com.destroystokyo.paper.event.inventory.PrepareGrindstoneEvent.class,
                    org.bukkit.event.inventory.PrepareInventoryResultEvent.class,
                    org.bukkit.event.inventory.SmithItemEvent.class,
                    // ADR-070 track X: crafting.
                    org.bukkit.event.inventory.PrepareItemCraftEvent.class,
                    org.bukkit.event.inventory.CraftItemEvent.class,
                    // ADR-071 track A0.
                    io.papermc.paper.event.player.CartographyItemEvent.class,
                    // Heard through FurnaceStartSmeltEvent, which shares its handler list.
                    org.bukkit.event.block.InventoryBlockStartEvent.class,
                    org.bukkit.event.player.PlayerRegisterChannelEvent.class,
                    org.bukkit.event.player.PlayerUnregisterChannelEvent.class,
                    org.bukkit.event.player.PlayerHideEntityEvent.class,
                    org.bukkit.event.player.PlayerShowEntityEvent.class,
                    // ADR-070: the enchanting table
                    org.bukkit.event.enchantment.PrepareItemEnchantEvent.class,
                    org.bukkit.event.enchantment.EnchantItemEvent.class,
                    // ADR-070: a trade selection
                    org.bukkit.event.inventory.TradeSelectEvent.class,
                    // ADR-071 track I6: trades and stations
                    io.papermc.paper.event.player.PlayerPurchaseEvent.class,
                    io.papermc.paper.event.player.PlayerTradeEvent.class,
                    com.destroystokyo.paper.event.block.AnvilDamagedEvent.class,
                    io.papermc.paper.event.player.PlayerStonecutterRecipeSelectEvent.class,
                    io.papermc.paper.event.player.PlayerLoomPatternSelectEvent.class,
                    io.papermc.paper.event.player.PlayerChangeBeaconEffectEvent.class,
                    // ADR-070: furnaces and brewing stands
                    org.bukkit.event.inventory.FurnaceBurnEvent.class,
                    org.bukkit.event.inventory.FurnaceStartSmeltEvent.class,
                    org.bukkit.event.inventory.FurnaceSmeltEvent.class,
                    org.bukkit.event.inventory.FurnaceExtractEvent.class,
                    // ADR-071 track I1: hands, armour, stands, frames, pots, lecterns and books.
                    org.bukkit.event.player.PlayerSwapHandItemsEvent.class,
                    io.papermc.paper.event.player.PlayerPickItemEvent.class,
                    com.destroystokyo.paper.event.player.PlayerArmorChangeEvent.class,
                    org.bukkit.event.player.PlayerArmorStandManipulateEvent.class,
                    io.papermc.paper.event.player.PlayerItemFrameChangeEvent.class,
                    io.papermc.paper.event.player.PlayerFlowerPotManipulateEvent.class,
                    io.papermc.paper.event.player.PlayerInsertLecternBookEvent.class,
                    io.papermc.paper.event.player.PlayerLecternPageChangeEvent.class,
                    org.bukkit.event.player.PlayerEditBookEvent.class,
                    // ADR-071 track I2: wear and totems.
                    org.bukkit.event.player.PlayerItemDamageEvent.class,
                    io.papermc.paper.event.entity.EntityDamageItemEvent.class,
                    org.bukkit.event.player.PlayerItemBreakEvent.class,
                    io.papermc.paper.event.player.PlayerItemCooldownEvent.class,
                    io.papermc.paper.event.player.PlayerShieldDisableEvent.class,
                    org.bukkit.event.entity.EntityResurrectEvent.class,
                    org.bukkit.event.player.PlayerRiptideEvent.class,
                    // ADR-071 track X1.
                    com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent.class,
                    org.bukkit.event.player.PlayerExpChangeEvent.class,
                    org.bukkit.event.player.PlayerLevelChangeEvent.class,
                    org.bukkit.event.player.PlayerExpCooldownChangeEvent.class,
                    org.bukkit.event.player.PlayerItemMendEvent.class,
                    com.destroystokyo.paper.event.entity.ExperienceOrbMergeEvent.class,
                    org.bukkit.event.block.BlockExpEvent.class,
                    org.bukkit.event.inventory.BrewingStandFuelEvent.class,
                    org.bukkit.event.inventory.BrewEvent.class,
                    // ADR-071 track I7
                    org.bukkit.event.block.BrewingStartEvent.class,
                    io.papermc.paper.event.block.CompostItemEvent.class,
                    io.papermc.paper.event.entity.EntityCompostItemEvent.class,
                    org.bukkit.event.block.CampfireStartEvent.class,
                    org.bukkit.event.block.BlockCookEvent.class,
                    org.bukkit.event.block.CrafterCraftEvent.class,
                    org.bukkit.event.inventory.InventoryPickupItemEvent.class,
                    // M3 blocks half
                    org.bukkit.event.block.BlockBreakEvent.class,
                    org.bukkit.event.block.BlockPlaceEvent.class,
                    // Shares the handler list of BlockPlaceEvent (ADR-022 Amendment I).
                    org.bukkit.event.block.BlockMultiPlaceEvent.class,
                    org.bukkit.event.block.BlockDispenseEvent.class,
                    // ADR-071 track I5: dispensers, vaults and blocks broken by blocks
                    org.bukkit.event.block.BlockDispenseArmorEvent.class,
                    io.papermc.paper.event.block.BlockPreDispenseEvent.class,
                    io.papermc.paper.event.block.BlockFailedDispenseEvent.class,
                    org.bukkit.event.block.BlockDispenseLootEvent.class,
                    org.bukkit.event.block.VaultDisplayItemEvent.class,
                    io.papermc.paper.event.block.BlockBreakBlockEvent.class,
                    org.bukkit.event.block.BlockDropItemEvent.class,
                    // ADR-039: fire
                    org.bukkit.event.block.BlockIgniteEvent.class,
                    org.bukkit.event.block.BlockBurnEvent.class,
                    org.bukkit.event.block.BlockSpreadEvent.class,
                    // ADR-039: fluids and buckets
                    org.bukkit.event.block.BlockFromToEvent.class,
                    org.bukkit.event.block.BlockFormEvent.class,
                    // ADR-067: destroying and mining
                    com.destroystokyo.paper.event.block.BlockDestroyEvent.class,
                    org.bukkit.event.block.BlockDamageEvent.class,
                    org.bukkit.event.player.PlayerBucketEmptyEvent.class,
                    org.bukkit.event.player.PlayerBucketFillEvent.class,
                    // M4 gameplay
                    org.bukkit.event.player.PlayerInteractEvent.class,
                    org.bukkit.event.player.PlayerInteractEntityEvent.class,
                    org.bukkit.event.player.PlayerInteractAtEntityEvent.class,
                    org.bukkit.event.entity.EntityDamageEvent.class,
                    org.bukkit.event.entity.EntityDamageByEntityEvent.class,
                    org.bukkit.event.entity.EntityExplodeEvent.class,
                    org.bukkit.event.block.BlockExplodeEvent.class,
                    org.bukkit.event.block.BlockPistonExtendEvent.class,
                    org.bukkit.event.block.BlockPistonRetractEvent.class,
                    org.bukkit.event.block.SignChangeEvent.class,
                    // ADR-039 T5: commands
                    org.bukkit.event.player.PlayerCommandPreprocessEvent.class,
                    // ADR-067: console, RCON and command blocks
                    org.bukkit.event.server.ServerCommandEvent.class,
                    org.bukkit.event.server.RemoteServerCommandEvent.class,
                    // ADR-041: completion of plugin commands
                    org.bukkit.event.server.TabCompleteEvent.class,
                    // ADR-039: hangings and object damage
                    org.bukkit.event.hanging.HangingPlaceEvent.class,
                    org.bukkit.event.hanging.HangingBreakEvent.class,
                    org.bukkit.event.hanging.HangingBreakByEntityEvent.class,
                    org.bukkit.event.entity.EntityDamageByBlockEvent.class,
                    // ADR-043: game mode, food and health
                    org.bukkit.event.player.PlayerGameModeChangeEvent.class,
                    org.bukkit.event.entity.FoodLevelChangeEvent.class,
                    org.bukkit.event.entity.EntityRegainHealthEvent.class,
                    // ADR-043: consume and beds
                    org.bukkit.event.player.PlayerItemConsumeEvent.class,
                    org.bukkit.event.player.PlayerBedEnterEvent.class,
                    org.bukkit.event.player.PlayerBedLeaveEvent.class,
                    // ADR-043: shearing and fishing
                    org.bukkit.event.player.PlayerShearEntityEvent.class,
                    org.bukkit.event.block.BlockShearEntityEvent.class,
                    org.bukkit.event.player.PlayerFishEvent.class,
                    // ADR-050: weather and lightning
                    org.bukkit.event.weather.WeatherChangeEvent.class,
                    org.bukkit.event.weather.ThunderChangeEvent.class,
                    org.bukkit.event.weather.LightningStrikeEvent.class,
                    // ADR-070: profile lookups and fills
                    com.destroystokyo.paper.event.profile.PreLookupProfileEvent.class,
                    com.destroystokyo.paper.event.profile.LookupProfileEvent.class,
                    com.destroystokyo.paper.event.profile.PreFillProfileEvent.class,
                    com.destroystokyo.paper.event.profile.FillProfileEvent.class,
                    // ADR-071 track I4: entities and blocks turned into items.
                    org.bukkit.event.player.PlayerBucketEntityEvent.class,
                    org.bukkit.event.player.PlayerBucketFishEvent.class,
                    org.bukkit.event.player.PlayerHarvestBlockEvent.class,
                    io.papermc.paper.event.block.PlayerShearBlockEvent.class,
                    io.papermc.paper.event.player.PlayerNameEntityEvent.class,
                    org.bukkit.event.entity.EntityPlaceEvent.class,
                    org.bukkit.event.entity.EntityDropItemEvent.class,
                    // ADR-071 track B1: signs and leashes.
                    io.papermc.paper.event.player.PlayerOpenSignEvent.class,
                    org.bukkit.event.player.PlayerSignOpenEvent.class,
                    io.papermc.paper.event.player.PlayerSignCommandPreprocessEvent.class,
                    org.bukkit.event.entity.PlayerLeashEntityEvent.class,
                    org.bukkit.event.entity.EntityUnleashEvent.class,
                    org.bukkit.event.player.PlayerUnleashEntityEvent.class,
                    // ADR-071 track B2: potion effects and clouds
                    org.bukkit.event.entity.EntityPotionEffectEvent.class,
                    org.bukkit.event.entity.AreaEffectCloudApplyEvent.class,
                    // ADR-069 track 2: the command list
                    org.bukkit.event.player.PlayerCommandSendEvent.class,
                    com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent.class,
                    // ADR-071 track B5: player state
                    org.bukkit.event.player.PlayerSpawnChangeEvent.class,
                    com.destroystokyo.paper.event.player.PlayerSetSpawnEvent.class,
                    io.papermc.paper.event.player.PrePlayerAttackEntityEvent.class,
                    io.papermc.paper.event.player.PlayerStopUsingItemEvent.class,
                    io.papermc.paper.event.player.PlayerBedFailEnterEvent.class,
                    io.papermc.paper.event.player.PlayerDeepSleepEvent.class,
                    com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent.class,
                    com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent.class,
                    com.destroystokyo.paper.event.player.PlayerAttackEntityCooldownResetEvent.class,
                    com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent.class,
                    org.bukkit.event.player.PlayerRecipeDiscoverEvent.class,
                    // ADR-071 E1: animals
                    org.bukkit.event.entity.EntityBreedEvent.class,
                    org.bukkit.event.entity.EntityEnterLoveModeEvent.class,
                    io.papermc.paper.event.entity.EntityFertilizeEggEvent.class,
                    io.papermc.paper.event.entity.EntityDyeEvent.class,
                    org.bukkit.event.entity.SheepDyeWoolEvent.class,
                    org.bukkit.event.entity.SheepRegrowWoolEvent.class,
                    io.papermc.paper.event.entity.EntityToggleSitEvent.class,
                    io.papermc.paper.event.entity.TameableDeathMessageEvent.class,
                    org.bukkit.event.entity.EntityEnterBlockEvent.class,
                    // ADR-070: raids
                    org.bukkit.event.raid.RaidTriggerEvent.class,
                    org.bukkit.event.raid.RaidSpawnWaveEvent.class,
                    org.bukkit.event.raid.RaidFinishEvent.class,
                    org.bukkit.event.raid.RaidStopEvent.class,
                    // ADR-071 track A1: player input.
                    com.destroystokyo.paper.event.player.PlayerClientOptionsChangeEvent.class,
                    org.bukkit.event.player.PlayerChangedMainHandEvent.class,
                    org.bukkit.event.block.BlockDamageAbortEvent.class,
                    org.bukkit.event.player.PlayerToggleSneakEvent.class,
                    org.bukkit.event.player.PlayerToggleSprintEvent.class,
                    org.bukkit.event.player.PlayerToggleFlightEvent.class,
                    io.papermc.paper.event.player.PlayerArmSwingEvent.class,
                    org.bukkit.event.player.PlayerAnimationEvent.class,
                    org.bukkit.event.player.PlayerResourcePackStatusEvent.class,
                    org.bukkit.event.player.PlayerRecipeBookSettingsChangeEvent.class,
                    com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent.class,
                    // ADR-070: world state and border
                    org.bukkit.event.world.WorldSaveEvent.class,
                    org.bukkit.event.world.TimeSkipEvent.class,
                    org.bukkit.event.world.SpawnChangeEvent.class,
                    io.papermc.paper.event.world.WorldGameRuleChangeEvent.class,
                    org.bukkit.event.world.LootGenerateEvent.class,
                    io.papermc.paper.event.world.border.WorldBorderCenterChangeEvent.class,
                    io.papermc.paper.event.world.border.WorldBorderBoundsChangeEvent.class,
                    io.papermc.paper.event.world.border.WorldBorderBoundsChangeFinishEvent.class,
                    // ADR-050: entity state
                    org.bukkit.event.entity.EntityCombustEvent.class,
                    org.bukkit.event.entity.EntityCombustByBlockEvent.class,
                    org.bukkit.event.entity.EntityCombustByEntityEvent.class,
                    org.bukkit.event.entity.EntityTameEvent.class,
                    org.bukkit.event.entity.EntityTransformEvent.class,
                    com.destroystokyo.paper.event.entity.EntityZapEvent.class,
                    org.bukkit.event.entity.PigZapEvent.class,
                    org.bukkit.event.entity.CreeperPowerEvent.class,
                    // ADR-052: mob targets. Eris builds the subclass only, so the plain class is
                    // heard through it (both share one handler list).
                    org.bukkit.event.entity.EntityTargetEvent.class,
                    org.bukkit.event.entity.EntityTargetLivingEntityEvent.class,
                    // ADR-045: entities changing blocks
                    org.bukkit.event.entity.EntityChangeBlockEvent.class,
                    org.bukkit.event.entity.EntityBreakDoorEvent.class,
                    org.bukkit.event.entity.EntityInteractEvent.class,
                    org.bukkit.event.block.EntityBlockFormEvent.class,
                    // ADR-062: vehicles
                    org.bukkit.event.vehicle.VehicleDamageEvent.class,
                    org.bukkit.event.vehicle.VehicleDestroyEvent.class,
                    org.bukkit.event.player.PlayerTakeLecternBookEvent.class,
                    org.bukkit.event.vehicle.VehicleEnterEvent.class,
                    org.bukkit.event.vehicle.VehicleExitEvent.class,
                    org.bukkit.event.vehicle.VehicleMoveEvent.class,
                    // ADR-070: the two collisions share VehicleCollisionEvent's list.
                    org.bukkit.event.vehicle.VehicleCreateEvent.class,
                    org.bukkit.event.vehicle.VehicleUpdateEvent.class,
                    org.bukkit.event.vehicle.VehicleEntityCollisionEvent.class,
                    org.bukkit.event.vehicle.VehicleBlockCollisionEvent.class,
                    org.bukkit.event.entity.EntityMountEvent.class,
                    org.bukkit.event.entity.EntityDismountEvent.class,
                    // ADR-064: growth
                    org.bukkit.event.block.BlockGrowEvent.class,
                    org.bukkit.event.block.BlockFadeEvent.class,
                    org.bukkit.event.block.LeavesDecayEvent.class,
                    org.bukkit.event.world.StructureGrowEvent.class,
                    org.bukkit.event.block.BlockFertilizeEvent.class,
                    // ADR-065: projectiles. ProjectileCollideEvent is deprecated but fired, as on
                    // Paper.
                    org.bukkit.event.entity.ProjectileHitEvent.class,
                    com.destroystokyo.paper.event.entity.ProjectileCollideEvent.class,
                    org.bukkit.event.entity.EntityShootBowEvent.class,
                    org.bukkit.event.entity.PotionSplashEvent.class,
                    org.bukkit.event.entity.LingeringPotionSplashEvent.class,
                    // ADR-064: portals
                    org.bukkit.event.player.PlayerPortalEvent.class,
                    org.bukkit.event.entity.EntityPortalEvent.class,
                    org.bukkit.event.world.PortalCreateEvent.class,
                    // ADR-071 track A2: hits and portals. The gateway and water events share the
                    // handler list of their parent.
                    io.papermc.paper.event.block.TargetHitEvent.class,
                    org.bukkit.event.entity.ExpBottleEvent.class,
                    io.papermc.paper.event.entity.WaterBottleSplashEvent.class,
                    org.bukkit.event.entity.EntityPortalEnterEvent.class,
                    io.papermc.paper.event.entity.EntityPortalReadyEvent.class,
                    org.bukkit.event.entity.EntityPortalExitEvent.class,
                    com.destroystokyo.paper.event.entity.EntityTeleportEndGatewayEvent.class,
                    com.destroystokyo.paper.event.player.PlayerTeleportEndGatewayEvent.class,
                    // ADR-070: chunks, the entities of chunks and the chunks of a player
                    org.bukkit.event.world.ChunkLoadEvent.class,
                    org.bukkit.event.world.ChunkPopulateEvent.class,
                    org.bukkit.event.world.ChunkUnloadEvent.class,
                    org.bukkit.event.world.EntitiesLoadEvent.class,
                    org.bukkit.event.world.EntitiesUnloadEvent.class,
                    io.papermc.paper.event.packet.PlayerChunkLoadEvent.class,
                    io.papermc.paper.event.packet.PlayerChunkUnloadEvent.class,
                    // ADR-071 track B4: levels that change
                    org.bukkit.event.block.CauldronLevelChangeEvent.class,
                    org.bukkit.event.block.MoistureChangeEvent.class,
                    org.bukkit.event.block.FluidLevelChangeEvent.class,
                    org.bukkit.event.block.SpongeAbsorbEvent.class,
                    org.bukkit.event.block.SculkBloomEvent.class,
                    // ADR-071 track B3: explosions, fireworks, knockback and velocity
                    org.bukkit.event.entity.ExplosionPrimeEvent.class,
                    org.bukkit.event.entity.FireworkExplodeEvent.class,
                    org.bukkit.event.entity.EntityKnockbackEvent.class,
                    org.bukkit.event.entity.EntityKnockbackByEntityEvent.class,
                    io.papermc.paper.event.entity.EntityKnockbackEvent.class,
                    io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent.class,
                    com.destroystokyo.paper.event.entity.EntityKnockbackByEntityEvent.class,
                    org.bukkit.event.player.PlayerVelocityEvent.class,
                    // ADR-071 track B6: TNT, bells and other blocks
                    org.bukkit.event.block.TNTPrimeEvent.class,
                    com.destroystokyo.paper.event.block.TNTPrimeEvent.class,
                    org.bukkit.event.block.BellRingEvent.class,
                    io.papermc.paper.event.block.BellRingEvent.class,
                    org.bukkit.event.block.BellResonateEvent.class,
                    io.papermc.paper.event.block.BellRevealRaiderEvent.class,
                    org.bukkit.event.block.NotePlayEvent.class,
                    org.bukkit.event.block.BlockCanBuildEvent.class,
                    io.papermc.paper.event.block.BlockBreakProgressUpdateEvent.class,
                    // ADR-071 track A3: spawn, tracking and respawn
                    org.bukkit.event.entity.SpawnerSpawnEvent.class,
                    org.bukkit.event.entity.TrialSpawnerSpawnEvent.class,
                    com.destroystokyo.paper.event.entity.EntityAddToWorldEvent.class,
                    com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent.class,
                    removeEvent(),
                    io.papermc.paper.event.player.PlayerTrackEntityEvent.class,
                    io.papermc.paper.event.player.PlayerUntrackEntityEvent.class,
                    com.destroystokyo.paper.event.player.PlayerPostRespawnEvent.class,
                    // ADR-071 track I3: shots
                    com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent.class,
                    com.destroystokyo.paper.event.player.PlayerElytraBoostEvent.class,
                    com.destroystokyo.paper.event.player.PlayerReadyArrowEvent.class,
                    io.papermc.paper.event.entity.EntityLoadCrossbowEvent.class,
                    org.bukkit.event.entity.ArrowBodyCountChangeEvent.class,
                    // ADR-071 track E2: movement states of mobs
                    org.bukkit.event.entity.EntityToggleGlideEvent.class,
                    org.bukkit.event.entity.EntityToggleSwimEvent.class,
                    org.bukkit.event.entity.EntityPoseChangeEvent.class,
                    org.bukkit.event.entity.HorseJumpEvent.class,
                    com.destroystokyo.paper.event.entity.CreeperIgniteEvent.class,
                    org.bukkit.event.entity.PigZombieAngerEvent.class,
                    com.destroystokyo.paper.event.entity.EndermanAttackPlayerEvent.class,
                    com.destroystokyo.paper.event.entity.EndermanEscapeEvent.class);

    private FiredEvents() {}

    /** Every event class Eris fires today. */
    public static List<Class<? extends Event>> types() {
        return TYPES;
    }

    @SuppressWarnings("removal") // Paper marks it for removal and still fires it
    private static Class<? extends Event> removeEvent() {
        return org.bukkit.event.entity.EntityRemoveEvent.class;
    }
}
