# 🧩 Paper API: details

[⬅ Progress dashboard](../PROGRESS.md)

## What works today

- **Items and blocks:** M0 to M3 done (items, inventories, blocks, block data, Player basics). Typed block states for containers, furnaces, brewing stands and beds; every block entity is a `TileState` (ADR-063).
- **Persistent data:** signs, chests and hoppers (ADR-019 Amendment A).
- **Entities:** every minecart, a mod's included, is a `Minecart` with its members (ADR-057). Boats, chest boats and other vehicles, mod ones included, have their types, and `leaveVehicle` works (ADR-062).
- **Mod content:** mod entity types and biomes have their own `EntityType` and `Biome` constants (ADR-057; not yet proven with real plugins and mods). Mod items and blocks have their own `Material` constants, such as `FARMERSDELIGHT_WILD_POTATOES` (ADR-029; not yet tried with real mods and plugins).
- **World:** biome, game rule and experience writes, redstone power queries (ADR-055). `Server#getTags` for blocks and items and the watchdog class WorldEdit reads (ADR-059).
- **Entity and world batch (ADR-066):** bounding boxes, state flags, scoreboard tags, health, attributes, damage and sight on entities; ray traces, particles, block writes, trees, forced chunks, dimension facts and spawn settings on worlds. Gaps are listed in [ADR-066](../adr/066-entity-and-world-method-batch.md).
- **Players:** scoreboards (ADR-058); boss bars (Bukkit, keyed, Adventure; not yet wither, dragon and raid bars); action bar, titles, sounds and tab list texts (ADR-056).
- **Server:** the settings of `server.properties` that plugins read, tick times, the whitelist switches, message of the day, player limit, default game mode, `savePlayers`, `shutdown`, `createCommandSender` and both data pack managers, read only (ADR-072, piece C2).
- **Player actions (ADR-072, B1):** `breakBlock`, `dropItem(boolean)`, `sleep`/`wakeup`, item cooldowns, attack strength, sprinting, experience levels, spectator target, idle time, last death point, `lookAt`, respawn location and `saveData`.
- **Spigot layer:** `CommandSender`, `Entity`, `Player`, `Server`, `World`, `LightningStrike` and `BookMeta` `spigot()` members, and `org.spigotmc.CustomTimingsHandler`. `Player.Spigot#respawn` and `#getPing` and `org.spigotmc.event.player.PlayerSpawnLocationEvent` are implemented (ADR-067). The report has a Spigot table (`api-coverage-spigot.tsv`).
- **Commands:** `Bukkit.dispatchCommand` runs vanilla and mod commands; RCON, command-block and entity senders reach plugins (ADR-034).
- **In progress (M4):** interaction, damage, explosion, piston and sign events, `Sign` and `Chest` states.

> [!IMPORTANT]
> A config that lists `STRUCTURE_VOID` for "any mod item" no longer matches mod items. Back up `plugins/` and `.eris/material-names.tsv` before updating.

## Stage, history and milestones

**Goal:** the public Paper 1.21.1 API (`org.bukkit`, `io.papermc.paper`, `com.destroystokyo.paper`) behaves as on Paper.

**Current stage:**

- M0 to M3 done (items, inventories, registries, `Block`, `BlockState`, `BlockData`, world block functions, border, Player basics, block break/place events); M4 in progress, M5 started, M6 to do.
- Measured by `./gradlew :versions:mc-1.21.1:paper:paperCoverageReport` (reports in `versions/mc-1.21.1/paper/build/reports/paper-binding/`).

| Measure | After M0 | after M1 | after M2 | M3 items | M3 blocks | 1418ca33 | 6a4fbf99 | 77c40b84 | 0c6e590b | 687d63c5 | ADR-052/053/054 | ADR-055 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Abstract methods implemented | 93 / 4696 (2.0%) | 200 / 4696 (4.3%) | 310 / 4696 (6.6%) | 475 / 4696 (10.1%) | 724 / 4696 (15.4%) | 864 / 4696 (18.4%) | 884 / 4696 (18.8%) | 899 / 4696 (19.1%) | 907 / 4696 (19.3%) | 916 / 4696 (19.5%) | 955 / 4696 (20.3%) | 970 / 4696 (20.7%) |
| API types with any implementation | 6 / 721 | 8 / 721 | 12 / 721 | 22 / 721 | 27 / 721 | 40 / 721 | 43 / 721 | 43 / 721 | 43 / 721 | 42 / 721 | 43 / 721 | 43 / 721 |
| API types a plugin can reach through implemented calls | 16 / 721 | 25 / 721 | 171 / 721 | 194 / 721 | 199 / 721 | 206 / 721 | 227 / 721 | 230 / 721 | 230 / 721 | 236 / 721 | 238 / 721 | 238 / 721 |

**Today (62c4e536):** 1384 / 4696 methods (29.5%), 69 / 721 types with any implementation, 252 / 721 types reachable; current areas are on the [dashboard](../PROGRESS.md#paper-api).

**Old snapshot, kept as history.** By area at 1418ca33, grouped by package from `api-coverage-types.tsv`: abstract methods declared there, and how many of them a class of the same type implements. This column sums to 737, not 864, because it does not credit a supertype's declaration that is implemented only through a subtype (so `HumanEntity` and `RegionAccessor` show nothing of their own).

| Area | Types | Methods | Implemented |
|---|---|---|---|
| Entities (`org.bukkit.entity`) | 186 | 1542 | 159 |
| Core (`org.bukkit`: `Server`, `World`, `Bukkit`, `OfflinePlayer`, ...) | 30 | 745 | 245 |
| Inventories and items (`org.bukkit.inventory`) | 88 | 637 | 158 |
| Blocks (`org.bukkit.block`) | 162 | 585 | 96 |
| Scoreboards | 6 | 113 | 0 |
| Configuration | 6 | 80 | 0 |
| Plugins (`org.bukkit.plugin`) | 6 | 71 | 27 |
| World generation (`org.bukkit.generator`) | 10 | 60 | 0 |
| Registries | 16 | 45 | 2 |
| Scheduler | 4 | 43 | 31 |
| Profiles | 3 | 36 | 17 |
| Boss bars | 3 | 35 | 0 |
| Commands (`org.bukkit.command`) | 13 | 25 | 2 |
| Plugin messaging | 3 | 22 | 0 |
| All other packages | 185 | 657 | 0 |

Milestones (details in PLUGIN-ROADMAP §3):
- [x] **M0** Full-API coverage metric, `Unsupported*` stubs, guard-rails.
- [x] **M1** Service plugins: permissions, offline players, profiles, server info, services, messaging, metadata, Paper schedulers.
  - Closing items done: `AsyncPlayerPreLoginEvent` (off the server thread, on a platform login pool), `PlayerLoginEvent` (main thread, with the game's ban/whitelist/full verdict pre-set and overridable) and `PlayerKickEvent` (cancellable, reason and leave message editable), each with a Mixin audited by a GameTest and a 0-difference differential against Paper build 133 (`LoginDifferentialTest`, 30 steps).
  - Open items of the three events: see "Login events" in [events](events.md).
- [x] **M2** Worlds, chunks, entities, locations, teleport (merged 2026-12-19).
  - Paper side: `World`, `Chunk`, `Entity`, `LivingEntity`, `Player` members, `Server#getWorld(s)` in Paper's order (overworld, nether, end, then mod dimensions), locations, teleport (sync and async) with `PlayerTeleportEvent`/`EntityTeleportEvent`, the thread rules of ADR-009, `getFullTime` as the unbounded day counter, and ten events; `WorldsDifferentialTest` matches Paper with 0 differences.
  - Platform side: `WorldDirectory`/`WorldBridge`, `ChunkBridge`, `EntityBridge`/`LivingEntityBridge`, async chunk loading with the `generate=false` disk check, cross-dimension teleport, the off-thread snapshot mirror, hooks from NeoForge events (subscribed only while a plugin listens).
  - A vanilla stop-loop spin seen only with plugins is bounded by `ServerStopMixin` (active only while plugins run).
  - Open: EssentialsX differential (needs M3 `Material`/`ItemStack`), cancellable death and unload, spawn reasons, death drops and experience (`TimeSkipEvent` on `setFullTime` fires since ADR-070).
- [x] **M3** Blocks, items, inventories, item meta (merged; items and blocks halves, 2026-12-20, ADR-020 and ADR-022): materials with the placeholder policy for modded items, `ItemStack`/`ItemMeta`/`ItemFactory`, registries and tags, `PlayerInventory`/`Inventory`/`InventoryView`/`Bukkit.createInventory`, six events, `CraftItemStack` and friends, a lossless round trip of mod components, 0-difference differentials for a vanilla items scenario (37 steps) and for EssentialsX enabling (4 steps, no NMS grant).
  - Blocks half: `Block`, `BlockState` (block data only), `BlockData` by key and string state, `Material#isBlock/isSolid/isOccluding`, `World#getBlockAt/getHighestBlockYAt/getSeaLevel/getWorldBorder/isChunkGenerated/spawnEntity/strikeLightning/createExplosion`, the Player basics of the call-site report (title, sound, tab list, effects, equipment, speeds, exp, fire/freeze, hide/show, chat, `spigot()`, statistics, client time and weather, workstation menus), cancellable `BlockBreakEvent` and `BlockPlaceEvent`, the `co.aikar.timings` classes (already in the API jar, harmless), `CraftBlock`/`CraftBlockState`/`CraftBlockData`; 0-difference differentials for a 33-step blocks scenario and 22 EssentialsX commands.
  - Details: PLUGIN-ROADMAP "M3 blocks half, status", ADR-020, ADR-022.
  - M3 follow-up (ADR-048, proposed, owner review): the `ItemMeta` subtypes plugins cast to (books, potion, fireworks, skull, enchanted book, leather, banner, shield, block state), the item persistent data container in Paper's layout, `PlayerTextures` and the effects of a `PotionType` (Amendment A); differential `ItemMetaDifferentialTest`.
  - Item data moved from Paper (ADR-020, "Paper's item data"): the `ItemMeta` map Paper writes and `serializeAsBytes` of data version 3955 load, vanilla items are saved in Paper's form, old material names follow the saved data version; differential `PaperSavedItemsDifferentialTest`. Bytes of older data versions are refused (they need the game's data fixers).
  - `Entity#getPersistentDataContainer`, players included (ADR-019): saved as `BukkitValues` as on Paper; GriefPrevention 16.18.5 is no longer disabled when a panda, hoglin or polar bear is damaged (`EntityDataProtectionDifferentialTest`).
  - `TileState#getPersistentDataContainer` of signs, chests and hoppers (ADR-019 Amendment A): saved as `PublicBukkitValues` as on Paper, written by `update()`, live through `getState(false)`; unit and platform GameTests; differentials with Paper and with an EssentialsX trade sign, and world moves between Paper, Eris and official NeoForge (which drops the data of the chunks it loads), pass (test pack not run). Paper API coverage 957 / 4696 (20.4%).
  - Container and tile states (ADR-063, 2026-12-26): `Barrel`, `ShulkerBox`, `Dispenser`, `Dropper`, `Crafter`, `Furnace`, `BlastFurnace`, `Smoker`, `BrewingStand` and `Bed` states, typed furnace and brewing inventories, every block with a block entity (mods included) is a `TileState`, and `getSnapshotInventory` is a detached copy (it answered the live inventory). Compared with Paper build 133 by `BlockStateDifferentialTest`. Command blocks and the other block entity data are still not carried.
  - Spawners, skulls, banners and signs (ADR-063 Amendment A, 2026-12-28): `CreatureSpawner`, `Skull`, `Banner` states, sign colour, glow and waxed, `BlockStateMeta` for spawners, signs and shields, `ShieldMeta`. Only their own keys are written; mod data on the block entity stays. Compared with Paper build 133 by `BlockStateDifferentialTest`.
- [ ] **M4** Block and entity events with cancellation (in progress, 2026-12-20): ten events fire (`PlayerInteractEvent` for block clicks and air clicks, `PlayerInteractEntityEvent`, `PlayerInteractAtEntityEvent`, `EntityDamageEvent`, `EntityDamageByEntityEvent`, `EntityExplodeEvent`, `BlockExplodeEvent`, `BlockPistonExtendEvent`, `BlockPistonRetractEvent`, `SignChangeEvent`), `Sign` and `Chest` states, `BlockData` for signs, `Player#sendBlockChange`/`performCommand`, plugins enabled after the worlds; second slice: the `InventoryView` class-to-interface rewrite for plugins built before 1.21 (ADR-024), `Block#breakNaturally` (all overloads, the block's own drop logic once), `Chunk#getTileEntities`, the entity sub-interfaces, the SQLite driver in the plugin layer, default-permission children.
  - Details and open gaps: PLUGIN-ROADMAP "M4 status".
- [ ] **M5** Scoreboards, boss bars, persistent data, skins.
  - ADR-034 track 3 (Paper side) done: `Bukkit.dispatchCommand` runs vanilla and mod commands (ADR-034): `tp`, `give`, `minecraft:*` and mod labels reach the game, a plugin command keeps its real sender, an unknown label is false, the async call throws as on Paper; the game's commands show in `getCommand` and `getKnownCommands` as read-only wrappers (permission `minecraft.command.<root>`, `tell` gives `msg`); RCON, command-block and `/execute as` entity senders reach `onCommand` as Paper's types; `commands.yml` aliases may point at vanilla commands.
  - Differences: the wrappers skip Paper's own permission test and let the game refuse, no "Unknown command" line is printed for an unknown label, RCON `getAddress()` is null, off the main thread the wrapper view shows only labels a main-thread call saw, `/execute as` entities do not receive messages (as on Paper), `FeedbackForwardingSender` is not exposed. 
- [ ] **M6** Remaining event families, recipes, loot, world generation hooks.

Known gaps already measured: Paper's region and entity schedulers run on the main thread and ignore regions (there are none); a method Eris does not implement fails with an "unsupported" error naming it (`unsupported.txt` of the report lists them).
