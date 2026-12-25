# Eris compatibility progress

Where Eris stands against each compatibility target, and what is left to reach it. Every number below comes from a test or a generated report named next to it, never from an estimate. When a value is not measured yet, the table says so.

Last update: 2026-12-25 (ADR-055); before that 2026-12-23, `main` at 1418ca33. Coverage and event figures come from `paperCoverageReport` run on that commit. Results of differential tests, GameTests and ATM10 runs were carried over from the runs that recorded them and were not re-run for this update; "after M0" and "after M1" columns keep earlier milestones for comparison. Detailed plans: [PLUGIN-ROADMAP](PLUGIN-ROADMAP.md) (Paper, CraftBukkit, NMS) and [ARCHITECTURE §16](ARCHITECTURE.md) (phases).

## Summary

| Target | Goal | Current stage | Progress |
|---|---|---|---|
| [NeoForge mods](#neoforge-mods) | Any NeoForge 1.21.1 mod or modpack runs exactly as on official NeoForge | Stage 1 done; parity verified up to the 468-mod ATM10 pack | `[########--]` |
| [Paper API](#paper-api) | The whole public Paper 1.21.1 API behaves as on Paper | M0 to M3 done; M4 in progress; M5 started (`dispatchCommand`); world writes, redstone power and experience (ADR-055) | `[##--------]` 20.7% |
| [Paper events](#paper-events) | Every Paper event fires when the game does the matching action | 78 of 402 fire (ADR-050: combust in its three forms, tame, transform, zap, pig zap and creeper power; weather, thunder and lightning strike; game mode, food level and health regain, ADR-043; item spawn, merge and despawn and the death drops, ADR-044; command preprocess, ADR-039; `TabCompleteEvent`, ADR-041; ADR-039: hanging place and break, damage to frames, stands and crystals, hopper moves and pickups, fire ignite, burn and spread, fluid flow and formation, both bucket events; ADR-030: player move, cancel and `to` rewrite; inventory open/close/click/drag/creative, item drop/pickup, held slot; block break and block place, cancellable) | `[##--------]` 18.9% |
| [Target plugins](#target-plugins) | 9 real plugins match Paper in a differential test | 2 of 9 match Paper (Vault, PlaceholderAPI); EssentialsX matches for the M3 command list (22 scripted commands, 0 differences; `/tpa`, `/nick`, `/balance`, `/pay` and the userdata comparison not yet) | `[##--------]` |
| [Plugin libraries](#plugin-libraries-and-jdbc-drivers) | Plugins' own libraries and the JDBC drivers resolve as on Paper | `libraries:`, `paper-plugin.yml` `loader:` (`MavenLibraryResolver`, `JarLibrary`), MySQL 8.4.0 and SQLite drivers done (ADR-026, accepted; differential 0 differences) | `[########--]` |
| [Permissions](#permissions) | Plugins and any mod manage each other's permissions, commands included | Bridge, mod API, Bukkit side and per-command nodes done; ATM10 census taken | `[########--]` |
| [CraftBukkit](#craftbukkit-layer) | Plugins that cast to `Craft*` classes work | N1 done for servers, players, worlds, chunks and entities; N2 started: `CraftItemStack`, `CraftInventory`, `CraftInventoryPlayer`, `CraftItem`, `CraftMagicNumbers`, `CraftBlock`, `CraftBlockState`, `CraftBlockData` | `[#---------]` |
| [NMS](#nms) | Plugins that use `net.minecraft` directly work | N1 done: per-plugin grant, decided automatically (ADR-036), `getHandle()` returns `ServerPlayer`; Guava/Gson spike done | `[##--------]` |
| [Packets](#packets) | ProtocolLib-style packet access without breaking mod networking | In progress (track N3): ProtocolLib 5.3.0 enables, listeners and rewrites match Paper in the tests; a real NeoForge client behind it is not tested | `[#####-----]` |
| [Minecraft 26.1](#minecraft-261) | Same feature set on 26.1 | Not started (phase F7) | `[----------]` |

Legend: one `#` is about 10%. For the Paper API and events the bar is the measured share; for the other rows it is the share of checklist items done.

---

## NeoForge mods

**Goal:** an Eris server without plugins behaves like official NeoForge (same game behaviour, no new warnings or errors, same tick cost), and with plugins mods keep working unchanged.

**Current stage:** Stage 1 (phases F0–F4) complete. NeoForge 21.1.268 runs unmodified in the same JVM; Eris adds one platform mod. Eris's injections stay installed with or without plugins (one code path) and exit early when nothing uses them.

| Measure | Value | Source |
|---|---|---|
| Mods in the largest pack verified | 468 (ATM10 server files 8.8) | `Atm10Test` (opt-in) |
| Popular mods in the automated set | 23 (Create, Mekanism, AE2, Ars Nouveau, ...) | `StressTest`, `stress-mods.tsv` |
| New WARN/ERROR lines vs official NeoForge, ATM10 boot | 0 (official logs about 707 on its own) | `Atm10Test` |
| Mixin conflicts | 0 | `MixinAuditTest`, `StressTest` |
| Eris Mixins declared / verified applied | 46 declared for production in `eris.mixins.json` (39 Mixins and 7 accessors; 18 more `OrderProbe*` entries exist only for GameTests). Verified applied: not re-measured here; the last recorded figure, 15 / 15, predates the later Mixins. Recorded gaps: the dispenser, inventory and `destroyBlock` Mixins had not been run on ATM10 (a static scan of the 468 jars found only Forbidden Arcanus with an `@Inject` into `destroyBlock`) | `eris.mixins.json`; `MixinAudit` GameTests, `Atm10Test`, `LoginPackConflictTest` |
| Boot time vs official, ATM10, 5 rounds | +0.8 s (budget +2 s) | `Atm10PerfTest` |
| Idle MSPT vs official, ATM10 | +0.006 ms, within noise | `Atm10PerfTest` |
| ATM10 boot gate noise guard | boot FAILS on `delta - noise > 2 s`, `delta > 4 s` or a minimum-to-minimum gap above 2 s, and is skipped only when the interval straddles the budget (ARCHITECTURE section 10); shared-machine run 2026-12-20: delta -0.9 s, noise +/-16.5 s, not judged, idle MSPT +0.034 ms (allowed 0.166 ms). **Owed: a quiet-machine ATM10 run that reaches a conclusive boot verdict** | `Atm10PerfTest`, `PerfBudgetTest` |
| ATM10 parity flakes | none left: patreon line masked; Iron's Lib timeouts masked on its own thread and logger; Twilight Forest game-rule race tolerated in `TestPackTest` and `TestPackPluginsTest` only in its exact forms: the two FTB Ranks nodes when the run's debug list lacks both names, and the `TreeMap` rotation `NullPointerException` from `TFGameRules`; an OutOfMemoryError at boot still fails, and names the race only when the output shows it (`Atm10Test` and `Atm10PluginsTest` green 2026-12-20; the current matching is unit-tested, not yet run on the pack) | `LogNormalizerTest`, `FtbRanksNodesTest`, `TwilightRuleRaceTest` |
| Test pack and GameTest flakes | fixed (2026-12-23): NeoForge version-check lines (per-mod start, status and failure) not compared in the modpack profile, as they depend on the network; a killed pack test is undone by the next `TestPack.prepare`, which takes back only what was recorded (a jar already there is never overwritten, a file changed since is moved aside); the profile-refresh GameTest counts tracking events per tracker. Unchanged: `sendsOfSeveralThreadsKeepTheirOrderBeforeTwoKicks` (its only saved failure is reproduced exactly by removing the server-thread drain of `ConfigSendQueue.disconnect`, so it is taken for a deliberate mutation run; 9000 rounds pass, 5000 of them under CPU load). Not reproduced, unchanged: JustDireThings listener order (the 76-mod pack does not log that error) | `LogNormalizerTest`, `PackFixtureStateTest`, `ProfileRefreshGameTests` |
| Allocation on idle Eris paths | 0 B/op | `benchmarks` (every build and nightly) |
| Real players tested | 1 (manual, ATM10 client, 20 TPS) | manual test 2026-12-19 |
| Operating systems in CI | Windows, Linux | `ci.yml`, `nightly.yml` |

The ATM10 figures above are full-pack measurements made with the tests named `Atm10*` at the time. Those tests are now `TestPackTest`, `TestPackPerfTest` and `TestPackPluginsTest` (`-Deris.test.pack`) and run on the 76-mod pack of `testkit/testpack`, which has no recorded baseline yet ([BASELINE](BASELINE.md)). The full ATM10 returns at a later stage.

Done:
- [x] Single jar downloads, verifies and installs NeoForge, then boots it in-process.
- [x] Log parity with official NeoForge (`ParityTest`), Windows and Linux.
- [x] 23-mod set and the 468-mod ATM10 pack boot like official NeoForge; 10 minute soak, also with a plugin.
- [x] Boot and idle MSPT budgets gated nightly.
- [x] A vanilla client joins a mods-only server; a real ATM10 client joined and played.

Missing:
- [ ] Several players at once and heavy load (chunk generation, many entities, automation).
- [ ] Long runs (hours) on a modpack.
- [ ] Other modpacks besides ATM10 and the 23-mod set.
- [ ] A modded NeoForge client joining in an automated test.
- [x] Command census on the GameTest server (all nodes are Eris nodes, `/eris status` prints it).
- [x] Per-command permission nodes (ADR-014 A.8) verified on ATM10 (2026-12-20); see the census in the Permissions section.

---

## Paper API

**Goal:** the public Paper 1.21.1 API (`org.bukkit`, `io.papermc.paper`, `com.destroystokyo.paper`) behaves as on Paper.

**Current stage:** M0 to M3 done (items, inventories, registries, `Block`, `BlockState`, `BlockData`, world block functions, border, Player basics, block break/place events); M4 in progress, M5 started, M6 to do. Measured by `./gradlew :versions:mc-1.21.1:paper:paperCoverageReport` (reports in `versions/mc-1.21.1/paper/build/reports/paper-binding/`).

| Measure | After M0 | after M1 | after M2 | M3 items | M3 blocks | 1418ca33 | 6a4fbf99 | 77c40b84 | 0c6e590b | 687d63c5 | ADR-052/053/054 | ADR-055 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Abstract methods implemented | 93 / 4696 (2.0%) | 200 / 4696 (4.3%) | 310 / 4696 (6.6%) | 475 / 4696 (10.1%) | 724 / 4696 (15.4%) | 864 / 4696 (18.4%) | 884 / 4696 (18.8%) | 899 / 4696 (19.1%) | 907 / 4696 (19.3%) | 916 / 4696 (19.5%) | 955 / 4696 (20.3%) | 970 / 4696 (20.7%) |
| API types with any implementation | 6 / 721 | 8 / 721 | 12 / 721 | 22 / 721 | 27 / 721 | 40 / 721 | 43 / 721 | 43 / 721 | 43 / 721 | 42 / 721 | 43 / 721 | 43 / 721 |
| API types a plugin can reach through implemented calls | 16 / 721 | 25 / 721 | 171 / 721 | 194 / 721 | 199 / 721 | 206 / 721 | 227 / 721 | 230 / 721 | 230 / 721 | 236 / 721 | 238 / 721 | 238 / 721 |

By area at 1418ca33, grouped by package from `api-coverage-types.tsv`: abstract methods declared there, and how many of them a class of the same type implements. This column sums to 737, not 864, because it does not credit a supertype's declaration that is implemented only through a subtype (so `HumanEntity` and `RegionAccessor` show nothing of their own).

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
- [x] **M1** Service plugins: permissions, offline players, profiles, server info, services, messaging, metadata, Paper schedulers. Closing items done: `AsyncPlayerPreLoginEvent` (off the server thread, on a platform login pool), `PlayerLoginEvent` (main thread, with the game's ban/whitelist/full verdict pre-set and overridable) and `PlayerKickEvent` (cancellable, reason and leave message editable), each with a Mixin audited by a GameTest and a 0-difference differential against Paper build 133 (`LoginDifferentialTest`, 30 steps). Open items of the three events: see "Login events" below.
- [x] **M2** Worlds, chunks, entities, locations, teleport (merged 2026-12-19). Paper side: `World`, `Chunk`, `Entity`, `LivingEntity`, `Player` members, `Server#getWorld(s)` in Paper's order (overworld, nether, end, then mod dimensions), locations, teleport (sync and async) with `PlayerTeleportEvent`/`EntityTeleportEvent`, the thread rules of ADR-009, `getFullTime` as the unbounded day counter, and the ten events below; `WorldsDifferentialTest` matches Paper with 0 differences. Platform side: `WorldDirectory`/`WorldBridge`, `ChunkBridge`, `EntityBridge`/`LivingEntityBridge`, async chunk loading with the `generate=false` disk check, cross-dimension teleport, the off-thread snapshot mirror, hooks from NeoForge events (subscribed only while a plugin listens). A vanilla stop-loop spin seen only with plugins is bounded by `ServerStopMixin` (active only while plugins run). Open: EssentialsX differential (needs M3 `Material`/`ItemStack`), cancellable death and unload, spawn reasons, death drops and experience, `TimeSkipEvent` on `setFullTime`.
- [x] **M3** Blocks, items, inventories, item meta (merged; items and blocks halves, 2026-12-20, ADR-020 and ADR-022): materials with the placeholder policy for modded items, `ItemStack`/`ItemMeta`/`ItemFactory`, registries and tags, `PlayerInventory`/`Inventory`/`InventoryView`/`Bukkit.createInventory`, six events, `CraftItemStack` and friends, a lossless round trip of mod components, 0-difference differentials for a vanilla items scenario (37 steps) and for EssentialsX enabling (4 steps, no NMS grant). Blocks half: `Block`, `BlockState` (block data only), `BlockData` by key and string state, `Material#isBlock/isSolid/isOccluding`, `World#getBlockAt/getHighestBlockYAt/getSeaLevel/getWorldBorder/isChunkGenerated/spawnEntity/strikeLightning/createExplosion`, the Player basics of the call-site report (title, sound, tab list, effects, equipment, speeds, exp, fire/freeze, hide/show, chat, `spigot()`, statistics, client time and weather, workstation menus), cancellable `BlockBreakEvent` and `BlockPlaceEvent`, the `co.aikar.timings` classes (already in the API jar, harmless), `CraftBlock`/`CraftBlockState`/`CraftBlockData`; 0-difference differentials for a 33-step blocks scenario and 22 EssentialsX commands. Details: PLUGIN-ROADMAP "M3 blocks half, status", ADR-020, ADR-022.
  - M3 follow-up (ADR-048, proposed, owner review): the `ItemMeta` subtypes plugins cast to (books, potion, fireworks, skull, enchanted book, leather, banner, shield, block state), the item persistent data container in Paper's layout, `PlayerTextures` and the effects of a `PotionType` (Amendment A); differential `ItemMetaDifferentialTest`.
  - `Entity#getPersistentDataContainer`, players included (ADR-019): saved as `BukkitValues` as on Paper; GriefPrevention 16.18.5 is no longer disabled when a panda, hoglin or polar bear is damaged (`EntityDataProtectionDifferentialTest`).
  - `TileState#getPersistentDataContainer` of signs, chests and hoppers (ADR-019 Amendment A): saved as `PublicBukkitValues` as on Paper, written by `update()`, live through `getState(false)`; unit and platform GameTests, no differential with Paper or EssentialsX run yet. Paper API coverage 957 / 4696 (20.4%).
- [ ] **M4** Block and entity events with cancellation (in progress, 2026-12-20): ten events fire (`PlayerInteractEvent` for block clicks and air clicks, `PlayerInteractEntityEvent`, `PlayerInteractAtEntityEvent`, `EntityDamageEvent`, `EntityDamageByEntityEvent`, `EntityExplodeEvent`, `BlockExplodeEvent`, `BlockPistonExtendEvent`, `BlockPistonRetractEvent`, `SignChangeEvent`), `Sign` and `Chest` states, `BlockData` for signs, `Player#sendBlockChange`/`performCommand`, plugins enabled after the worlds; second slice: the `InventoryView` class-to-interface rewrite for plugins built before 1.21 (ADR-024), `Block#breakNaturally` (all overloads, the block's own drop logic once), `Chunk#getTileEntities`, the entity sub-interfaces, the SQLite driver in the plugin layer, default-permission children. Details and open gaps: PLUGIN-ROADMAP "M4 status".
- [ ] **M5** Scoreboards, boss bars, persistent data, skins. ADR-034 track 3 (Paper side) done: `Bukkit.dispatchCommand` runs vanilla and mod commands (ADR-034): `tp`, `give`, `minecraft:*` and mod labels reach the game, a plugin command keeps its real sender, an unknown label is false, the async call throws as on Paper; the game's commands show in `getCommand` and `getKnownCommands` as read-only wrappers (permission `minecraft.command.<root>`, `tell` gives `msg`); RCON, command-block and `/execute as` entity senders reach `onCommand` as Paper's types; `commands.yml` aliases may point at vanilla commands. Differences: the wrappers skip Paper's own permission test and let the game refuse, no "Unknown command" line is printed for an unknown label, RCON `getAddress()` is null, off the main thread the wrapper view shows only labels a main-thread call saw, `/execute as` entities do not receive messages (as on Paper), `FeedbackForwardingSender` is not exposed. 
- [ ] **M6** Remaining event families, recipes, loot, world generation hooks.

Known gaps already measured: Paper's region and entity schedulers run on the main thread and ignore regions (there are none); a method Eris does not implement fails with an "unsupported" error naming it (`unsupported.txt` of the report lists them).

## Paper events

**Goal:** every concrete Paper event fires at the moment Paper fires it, with the same cancellation effect.

**Current stage:** 78 of 402 fire. Mob targets (ADR-052: `EntityTargetEvent`, `EntityTargetLivingEntityEvent`) are compared with Paper, GriefPrevention's lure mark included, by `EntityStateDifferentialTest`; the brain mobs' give-up reasons, the experience orb, the wither's side heads and the allay's item target do not fire yet. Boss bars (ADR-053) match Paper in `BossBarDifferentialTest`; the server-wide Adventure audience and wither, dragon and raid bars are open. Entity state (ADR-050: `EntityCombustEvent`, `EntityCombustByBlockEvent`, `EntityCombustByEntityEvent`, `EntityTameEvent`, `EntityTransformEvent`, `EntityZapEvent`, `PigZapEvent`, `CreeperPowerEvent`) is compared with Paper build 133 and WorldGuard by `EntityStateDifferentialTest`. Known differences: the replacement of a refused or running conversion has no equipment during the event; a refused mob keeps its equipment (Paper loses it); `Creeper#isPowered` and the members of `Pig`, `PigZombie` and `Creeper` are not implemented. A flame arrow lighting itself when shot fires a plain `EntityCombustEvent` (Paper: by-entity with the shooter), as the game sets the owner after the enchantment runs. Weather and lightning (ADR-050, `WeatherChangeEvent`, `ThunderChangeEvent`, `LightningStrikeEvent`) are compared with Paper build 133 and WorldGuard by `WeatherDifferentialTest`; `World#strikeLightning` returns a refused bolt with `isValid()` false. Known differences: a mod's own bolt fires with cause `UNKNOWN` (Paper stays silent), a spawner's bolt is `UNKNOWN`, a bolt that only a mod refused still answers `isValid()` true when no plugin listens to such cancels, and after a refused sleep reset the weather duration is drawn again. Player state (ADR-043, P1: `PlayerGameModeChangeEvent`, `FoodLevelChangeEvent`, `EntityRegainHealthEvent`) is compared with Paper build 133 by `PlayerStateDifferentialTest`, WorldGuard `natural-hunger-drain`, `natural-health-regen` and `game-mode` included. Item entities and death drops (ADR-044): `ItemSpawnEvent`, `ItemMergeEvent`, `ItemDespawnEvent`, and `EntityDeathEvent`/`PlayerDeathEvent` carry the items that are about to fall, editable; `ItemProtectionDifferentialTest` compares them with Paper build 133. Stacks read from an inventory hold the game's stack object, as on Paper (ADR-049), so saving, clearing and restoring an inventory without cloning keeps the items (unit and GameTests; a differential of its own and a run on the test pack are open). Known differences: `PlayerDeathEvent` fires with the inventory still full, so grave plugins work (`ItemProtectionDifferentialTest`, grave rows); items that mods add to a player's drops (Curios) are not in the list and not locked by GriefPrevention; the death message and experience cannot be changed; `keepInventory` against the game's rule, `getItemsToKeep()` and cancelling a death are not supported (the items fall, with one warning); no `EntityDeathEvent` for an armor stand; a list kept after the event and first read later is empty; a free item stack larger than a locked one beside it stays separate (Paper merges it into the locked one, a vanilla-against-Paper difference in the game). Commands: `PlayerCommandPreprocessEvent` (typed commands and `Player#chat`, cancel and rewrite, `CommandProtectionDifferentialTest` with WorldGuard `blocked-cmds`) and `TabCompleteEvent` with argument completion of plugin commands (`TabCompleteDifferentialTest`). Hangings and object damage (ADR-039, `HangingPlaceEvent`, `HangingBreakEvent`, `HangingBreakByEntityEvent`, `EntityDamageByBlockEvent` for explosions on objects, plus `EntityDamageEvent` and its by-entity form for frames, stands and crystals) are compared with Paper build 133 by `HangingProtectionDifferentialTest`; `ItemFrame#getItem` is read, the other members of the hanging wrappers throw. Hoppers (ADR-039, `InventoryMoveItemEvent`, `InventoryPickupItemEvent`): moves by hoppers, hopper minecarts and droppers and a hopper's pickup are compared with Paper build 133 by `HopperProtectionDifferentialTest`; crafters use the same platform hook and are covered by GameTests only; mod pipes and machines that call item handlers directly fire nothing. Fluids and buckets (ADR-039, `BlockFromToEvent`, `BlockFormEvent`, `PlayerBucketEmptyEvent`, `PlayerBucketFillEvent`) are compared with Paper build 133 by `FluidProtectionDifferentialTest`. Fire (ADR-039, `BlockIgniteEvent`, `BlockBurnEvent`, `BlockSpreadEvent`) is compared with Paper build 133 by `FireProtectionDifferentialTest`; `BlockDispenseEvent` and `BlockDropItemEvent` are now listed. Before that: lifecycle, player pre-login/login/join/quit/chat/kick, world load/unload, entity spawn/death/teleport, player teleport/changed-world/respawn, inventory open/close/click/drag/creative, item drop/pickup, held-slot change and block break/place fire; craft events do not fire. A fired event is counted only when a test dispatches it (`FiredEventsTest`) and a system or differential test observes it (`WorldsDifferentialTest` observes teleport, changed-world, creature spawn, entity death and player death; world load/unload, respawn and non-player teleport are covered by `WorldEntityTest` and the platform GameTests only). Known differences: `EntityDeathEvent`, `PlayerDeathEvent`, `WorldUnloadEvent` and the spawn events are cancellable in Bukkit but the bridge hooks are not, so a plugin cancel is not honoured for death and unload (spawn cancel is); creature spawns carry `SpawnReason.DEFAULT`; death events carry no experience. **Player movement (ADR-030), platform side done (track 2):** the `player.move` hook with Paper's threshold, plugin authority over every teleport and dimension change of a player (gates on `ServerGamePacketListenerImpl#teleport` and `ServerPlayer#changeDimension`, outermost among mod wrappers), exemptions for vanilla corrections, join, respawn, fake players and bridge teleports, 19 GameTests; the Paper `PlayerMoveEvent` mapping (track 3) is done; the WorldGuard differential now drives real movement (track 4, `WorldGuardDifferentialTest`: walk across region borders, entry/exit deny, greeting/farewell, plugin and console `/tp` into a denied region, all equal to Paper) and `MoveHookBenchmark` meets the ADR-030 budget (inactive +0.4 ns, 0 B/op; below threshold +3.9 ns, 0 B/op; above threshold 23 ns, 128 B/op; teleport gate 0 ns). The stack of `PlayerInteractEvent` and `BlockPlaceEvent` is the live stack of the hand, and a player is never given more than 99 in one stack, which the game cannot save (ADR-049, `HeldItemDifferentialTest`).

| Family | Concrete events | Fired after M0 | Fired after M1 | Fired now |
|---|---|---|---|
| Entity | 124 | 0 | 0 | 23 (food level, health regain, item spawn, item merge, item despawn, spawn, creature spawn, death, player death, teleport, pickup item, damage, damage by entity, damage by block, explode, combust, combust by block, combust by entity, tame, transform, zap, pig zap, creeper power) |
| Player | 117 | 3 (join, quit, chat) | 6 (+ async pre-login, login, kick) | 19 (game mode, command preprocess, + teleport, changed world, respawn, drop item, held item, move, interact, interact entity, interact at entity, bucket empty and fill) |
| Block | 61 | 0 | 0 | 13 (break, place, explode, piston extend and retract, sign change, dispense, drop item, ignite, burn, spread, from-to, form) |
| Inventory | 25 | 0 | 0 | 7 (open, close, click, drag, creative, move item, pickup item) |
| Server | 20 | 0 | 5 (plugin enable/disable, server load, service register/unregister) | 6 (+ tab complete) |
| World | 19 | 0 | 0 | 2 (load, unload) |
| Vehicle | 9 | 0 | 0 | 0 |
| Profile | 5 | 0 | 0 | 0 |
| Raid | 4 | 0 | 0 | 0 |
| Hanging | 3 | 0 | 0 | 3 (place, break, break by entity) |
| Weather | 3 | 0 | 0 | 3 (weather change, thunder change, lightning strike) |
| Border, Brigadier | 3 each | 0 | 0 | 0 |
| Packet, enchantment | 2 each | 0 | 0 | 0 |
| Loot table, command | 1 each | 0 | 0 | 0 |
| **Total** | **402** | **3 (0.7%)** | **11 (2.7%)** | **76 (18.9%)** |

The last column is `api-coverage-events.tsv` at 1418ca33 plus the eight entity state events (ADR-050), the two hopper events and the two command events (`PlayerCommandPreprocessEvent`, `TabCompleteEvent`) and the hanging ones (2026-12-23); the other two are the state at each milestone.

### Login events (pre-login, login, kick)

Where they fire (NeoForge has no event for any of them, so each is a MixinExtras wrap with `priority = 1000`, `require = 1`, an early exit when no plugin runs, and a `MixinAudit` check in `LoginGameTests`):
- `AsyncPlayerPreLoginEvent`: `ServerLoginPacketListenerImpl#startClientVerification` (`@WrapMethod`), the funnel of both the offline path (network thread) and the online path (the game's authenticator thread). With a subscriber the continuation moves to a daemon pool (`Eris pre-login #n`, created on first use), so neither the network thread nor the server thread waits for a plugin; the game's 600-tick login timer keeps running and a client that left is skipped. Paper runs the same event on its authenticator thread, so the observable thread contract matches (`main=false`).
- `PlayerLoginEvent`: `ServerConfigurationPacketListenerImpl#handleConfigurationFinished`, wrapping `canPlayerLogin` (the game's verdict becomes the event's initial result, so `allow()` can let a whitelisted-out or full-server VIP in, as on Paper), `getPlayerForLogin` (the player the plugins saw is the player placed) and `placeNewPlayer` (forget the wrapper if placing throws). While a login subscriber exists, the earlier `canPlayerLogin` call of the login phase is skipped, so the verdict is decided once, here.
- `PlayerKickEvent`: `ServerCommonPacketListenerImpl#disconnect(DisconnectionDetails)` (`@WrapMethod`, play phase only, main thread only, once per connection, never for server shutdown, cancellation ignored for a duplicate login) and the "left the game" broadcast in `ServerGamePacketListenerImpl#removePlayerFromWorld` (`@WrapOperation`) for the edited leave message. The cause comes from the game's translation key; `Player#kick` reports `PLUGIN`.

Known differences and open items:
- A refused login is refused in the configuration phase (after the mod handshake) when a plugin listens to `PlayerLoginEvent`, instead of in the login phase; the client sees the same message. With any plugin loaded, a refused player now also gets a `ServerPlayer` constructed (mods see its construction events) so that `PlayerLoginEvent` has a player.
- The login-phase check is postponed only while a plugin listens to `PlayerLoginEvent` (hooks are subscribed lazily; with no listener the vanilla flow is untouched). Vanilla's order is kept: a connection the game would have refused never disconnects an online session of the same profile.
- Not verified on the full ATM10 pack (the four new Mixins need an `Atm10Test` run with the 1 GB heap lifted). Static scan of the 468 jars: no mod's Mixin targets `startClientVerification`, `verifyLoginAndFinishConnectionSetup`, `handleConfigurationFinished` or `removePlayerFromWorld`, none uses `@Overwrite` on these classes, and the one overlap is Connectivity's `@Inject` into `ServerCommonPacketListenerImpl#disconnect`, which `LoginPackConflictTest` runs next to the kick wrap (opt-in, `-Deris.test.pack`).
- The online-mode authenticator-thread path is covered by the same funnel but untested: every test server runs offline.
- The handshake host name is not captured: `getHostname()` returns an empty string.
- `PlayerQuitEvent#quitMessage` is applied to the broadcast (ADR-034).
- Eris's `PlainTextComponentSerializer` prints translation keys where Paper prints English (Paper ships its own serializer provider); the differential fixture flattens components itself.
- While a login is between the login event and the join, `Bukkit.getOnlinePlayers()` on the main thread does not list the player (as on Paper), but off-thread `isOnline`/`getPlayer` may see the wrapper.
- `PlayerPreLoginEvent` (the synchronous deprecated pre-login) is not fired.

---

## Target plugins

**Goal:** each plugin behaves exactly as on Paper. A plugin counts as done when a differential test (pinned Paper 1.21.1 build 133 vs Eris, same jars) shows no difference.

**Current stage:** 2 of 9 match Paper (Vault, PlaceholderAPI); the nine are the list of PLUGIN-ROADMAP section 2 without FastAsyncWorldEdit, and LuckPerms is extra. WorldGuard matches in its scripted run, movement included, apart from one documented difference; SkinsRestorer applies skins with 2 documented differences; WorldEdit's generic path matches Paper for the scripted edit run (the adapter-only features differ as documented, `WorldEditDifferentialTest`) and FastAsyncWorldEdit is refused cleanly (it needs the NMS adapter, track N2); EssentialsX matches for the M3 command list; GriefPrevention and ChestShop match Paper in the M4 protection scenario (`ProtectionDifferentialTest`, claims and their extension to buried buildings, the livestock, pet and arrow rules, admin and chest shops with real trades) with and without an NMS grant (facade entities keep the shape interfaces, ADR-036 Amendment B); both stay below "done" until their wider command and event surface is driven.

| Plugin | Needs | Status |
|---|---|---|
| Vault 1.7.3 | M1 | Done: 0 differences in 33 steps (`ServicesDifferentialTest`) |
| PlaceholderAPI 2.11.7 | M1 | Done: 0 differences in 33 steps (`ServicesDifferentialTest`) |
| EssentialsX + Spawn | M3 | Done for the M3 list: enables with 0 differences (4 steps) and the bot runs `/sethome`, `/home`, `/tppos`, `/tp x y z`, `/back`, `/setspawn`, `/spawn`, `/heal`, `/feed`, `/fly`, `/gamemode`, `/time`, `/weather`, `/kit`, `/msg` with 0 differences against Paper build 133 (`EssentialsDifferentialTest`, 29 steps, no grant needed). The call-site report shows 13 unsupported calls left on implemented types (95 before this branch; list in PLUGIN-ROADMAP). A plugin command takes a vanilla name, as on Paper (ADR-023). Not driven yet: `/tpa`, `/nick`, `/balance`, `/pay`, `/invsee`, signs. A client-typed `/gamemode creative` reaches EssentialsX and `/minecraft:gamemode survival` reaches vanilla on both servers with 0 differences (`aClientTypedGamemodeReachesEssentialsOnPaperAndOnEris`, 5 steps; ADR-023). |
| GriefPrevention 16.18.5 | M4 | Enables and a player joins with 0 differences (`ProtectionDifferentialTest`, 6 steps with Vault, EssentialsX and ChestShop). The scenario run matches Paper with 0 differences, with and without an NMS grant, and logs no exception: a new claim is extended down to planks, a chest or a barrel buried deep under it, to the same Y as on Paper (-60, -62 and -61 in the run), and a claim with nothing buried gets the same bottom from the terrain (-45) (ADR-022 Amendment E). A build made only of modded blocks does not extend a claim (they are the placeholder material until ADR-029). The steps also cover an administrative claim and a private claim made with the golden shovel (the plugin's own messages are compared), a non-owner refused to break, place and open a container, a trusted owner allowed, `/trust` run. The driver calls the Bukkit events itself; the game-side firing is covered by GameTests. The livestock rule matches since the entity sub-interfaces (`Animals`, `Monster`, `Creature`, `Mob`), and since ADR-025 the pet and arrow rules too: `Tameable` (owner, tamed state; wolf, cat, parrot, horses, modded animals) and `Projectile` (shooter) are offered, a tamed wolf of a stranger, the bot's own wolf, a player-shot arrow and an arrow without a shooter match Paper (`ProtectionDifferentialTest`). Fire spreading, burning and lightning fire are refused in a claim as on Paper (lava still lights fire in a claim on both servers, and the wool survives) (`FireProtectionDifferentialTest`, ADR-039, with `FireSpreads` and `FireDestroys` on; a stranger's fire charge is refused after the ignite event, which GriefPrevention does not cancel). Modded entity keys take their interfaces from the bridge's category and tameable flag. The pet step found that `hasPlayedBefore` of a brand-new online player was `true` (Paper decides it at join; GriefPrevention's fresh-spawn PvP protection depends on it); fixed. ADR-027 (Paper binding, track 1): `Mob#getTarget`/`setTarget`, `setAI`/`hasAI`, the leash members (`PaperLeashable` shapes), a dispenser-fired projectile's `BlockProjectileSource` and `BlockDispenseEvent` (cancel, item, velocity) are bound over the bridge and unit-tested against a fake bridge (`MobAiLeashDispenseTest`); the platform side exists (dispenser Mixins, `DispenserAndTargetGameTests`), the differential steps are pending. `Chunk#getChunkSnapshot`, `World#getBiome`/`Block#getBiome` and the pending loot of containers (`Lootable`) are bound over the bridge and unit-tested (`ChunkSnapshotTest`). Fluids and buckets (2026-12-22, `FluidProtectionDifferentialTest`): the scripted stages end as on Paper. This needed two fixes without which the plugin let a stranger through: `Waterlogged` block data and `BlockType#getItemType`. Hoppers (2026-12-23, `HopperProtectionDifferentialTest`): a hopper leaves an item alone that carries the lock GriefPrevention puts on death drops, as on Paper. A real death locks its drops (ADR-044, `ItemProtectionDifferentialTest`: merges, hoppers, a stranger and the owner behave as on Paper). |
| ChestShop 3.12.2 | M4 | Enables with 0 differences (log4j from the game layer, static handlers, Vault resolves the EssentialsX economy). The shop scenario matches Paper with 0 differences (24 steps in `ProtectionDifferentialTest`): an admin shop and a player's shop on a chest are created through `SignChangeEvent`, then bought from and sold to by the bot through Vault and the EssentialsX economy; the stack, the chest stock, both balances and ChestShop's own pre-transaction outcomes are compared. It needed the `InventoryView` class-to-interface rewrite (ADR-024), `Block#breakNaturally`, the SQLite driver in the plugin layer (Paper ships sqlite-jdbc) and the children of default permissions expanded into node defaults |
| WorldEdit 7.3.9 | M4 (generic path), N2 (fast adapter) | Generic path runs on Eris (`WorldEditDifferentialTest`, 3 tests): enables with 0 differences (the adapter fallback warning aside) and the bot's scripted run over empty air matches Paper build 133 with 0 differences in 16 steps (`//pos1`, `//pos2`, `//size`, `//set stone`, `//count`, `//undo`, `//redo`, `//copy`, `//paste`, `//replace`, `//set oak_stairs`, `//distr`, `//undo`): WorldEdit's own messages, block counts and block states in both regions are compared. Without a Bukkit adapter WorldEdit refuses to edit unless `allow-editing-on-unsupported-versions` is set (the test seeds it on both servers), and the steps that need the adapter differ in a documented, asserted way: block properties (`//set oak_stairs[facing=east]` is "Unknown property"), `//schem save` (refused: no data version, so no schematic is written), and a one-time notice to operators. Needed `Server#getHelpMap`, a `commandMap` field on the plugin manager (the Spigot field WorldEdit reads because PaperLib reports "not Paper"), and Paper's `Enabling <plugin>` log line. Open: the fast adapter (track N2), schematics, `//wand` and the click-driven tools, entities, `//regen`, `PaperLib.isPaper()` is `false` on Eris |
| FastAsyncWorldEdit 2.16.3 | N2 | Does not run without NMS, and Eris refuses it cleanly (`FastAsyncWorldEditDifferentialTest`): its Paper-mapped jar stops in `onLoad` with its own message ("You are attempting to run the Paper FAWE jar on a Spigot server") because `PaperSupport.isPaper()` is false, Eris isolates it (`Eris enabled 1 of 2 plugin(s)`), the other plugin enables, a player joins and the server stops with exit code 0. Even past that check FAWE has no generic path: its edit queue reads chunks through the NMS adapter. The adapter's call sites are listed in `docs/PLUGIN-ROADMAP.md` as input for N2 |
| WorldGuard 7.0.12 | M4 | Enables with the same log lines as Paper and no extra error, and the scripted region run matches Paper build 133 with one documented difference (the adapter notice counter; `WorldGuardDifferentialTest`, 59 lines: two regions defined with WorldEdit selections, flags `build`, `use`, `pvp`, `entry`, `exit`, `mob-spawning`, `chest-access`, `greeting`, `farewell`, then a non-member breaks, places, opens a chest, uses a door, button and lever, hits a cow, spawns mobs, enters and leaves (PvP is not proven: the hit on a player agrees vacuously), and the normalised `regions.yml` is compared). The driver fires most Bukkit events itself, but movement is real since ADR-030: the bot client walks with position packets across the region borders, and entry deny, exit deny, greeting, farewell and a refused plugin or console `/tp` into the region equal Paper. Needed: `Server#getSpawnRadius` (interim, from server.properties), `playEffect` (no-op), `isGliding`/`isSwimming` (interim false), the `CUSTOM` spawn reason of `World#spawnEntity` and an invalid entity for a cancelled spawn, and the JUL root logger routed to the server log. Bridge proposals P1-P3 in the roadmap. Fire in a region: `FireProtectionDifferentialTest` (ADR-039). Hoppers (2026-12-23, `HopperProtectionDifferentialTest`): a protected chest, a double chest with one half in a region, a hopper minecart and a dropper keep their items as on Paper, and a denied hopper is broken as on Paper with the default configuration. Chest boats and mod vehicles have no holder, so they are not judged. Fluids and buckets (2026-12-22, `FluidProtectionDifferentialTest`, `water-flow` and `lava-flow` deny): the scripted stages end as on Paper; the known differences are in PLUGIN-ROADMAP. |
| SkinsRestorer 15.12.7 | M5 (API path), N2 (NMS path, done) | Runs on Eris through its NMS path and applies skins offline (`SkinsRestorerDifferentialTest`, 2 tests, the plugin holds the NMS grant, no network: skins seeded into its file storage). Enabling matches Paper with 0 differences; a join with a stored skin and `/skin set` compare the textures property the server reads (value and signature hashes), the `Player Info Update` and `Player Info Remove` a second client receives, what the player is sent itself (remove, add, respawn, position, health) and the success message, with 2 documented differences, each pinned in the test, both from one thing that does not depend on the plugin: a stationary second client is paired with the entity only after a section change on Eris. The compatibility database gives SkinsRestorer the Paper identity (ADR-036), so it picks `ModernPaperSkinRefresher` on both servers. It needed `SimplePluginManager` as the server's plugin manager, run-time commands bridged to the dispatcher (`ErisCommandMap`), `Entity#getScheduler`, seeded `playSound`, `getMappingsVersion`, `hidePlayer`/`showPlayer` for the facade player, `VanillaCommandWrapper#getListener` and an NMS shim for the CraftBukkit-added `teleport(Location)`. `Player#setPlayerProfile` is implemented for profile properties (ADR-035; a change of name or UUID is refused); the differential drives the NMS path only |
| ProtocolLib 5.3.0 | N3 | Enables and a client joins (`ProtocolLibEnableTest`). Pipeline (T0), chat and player-info listeners with rewrites (T1, T2, differential against Paper build 133), an off-thread chunk lookup in a listener (T5) and the detect-and-warn `NegotiationGuard` (D2) are tested. Fixed: G1 (`ApiHolders`, `ProtocolLibFirstJoinTest`), G2 (`org.spigotmc.SpigotConfig` served to ProtocolLib only, ADR-035 Amendment E), G5 (plugin messaging, ADR-037), and the send half of G3, the configuration packet order and kicks (ADR-018 Amendments C.2 and E: `ModMismatchDisconnectTest`, `ProtocolLibConfigOrderTest`, `ConfigSendOrderNoGrantTest`, GameTests). Not proven: the inbound half of G3 (the pong hold, GameTests only) until a real NeoForge client runs behind ProtocolLib (T4). Known and not worked around: G4, a ProtocolLib defect that types NeoForge's `auxiliary_light_data` play payload as a configuration packet (ADR-018 C.3; `ProtocolLibPayloadPhasesTest` keeps that case disabled). Not tested: a modded client (T4), ATM10. A newer Java (checked on 25) needs no action from the server owner: Eris sets the ByteBuddy opt-in property before ProtocolLib loads (`ProtocolLibStatusPingTest`, run with `-Deris.test.java` for the newer JDK). Its world converter and world-key reads work: ProtocolLib's reflective lookups of `Level#world` and `Level#getWorld()` are answered by the facade (ADR-012; `ProtocolLibWorldsDifferentialTest`). Writing a world key stores the overworld whatever world is given, as on Paper. |
| Multiverse-Core 5.9.0 | ADR-058 T1 (loading), T2 to T4 (scoreboards) | Loads (not one of the nine, no Paper differential): with the real jar it enables, imports the three vanilla dimensions, lists them with `/mv list` and keeps them over a second boot, without a stack trace or ERROR line, and leaves difficulty, `spawnChunkRadius` and the world spawn as they were (`MultiverseLoadTest`, Eris only). Not tested: mod dimensions (test pack), the commands beyond `/mv list`, teleporting with players. Not working: `/mv create`, `import`, `clone` and `unload` (no `Server#createWorld`), portal and advancement settings (events not fired), scoreboards |
| LuckPerms 5.5.96 | N1 (facade-only tier, ADR-036 item 5) | Matches Paper build 133 with 0 differences in 25 compared steps, with no configuration (`LuckPermsDifferentialTest`): enable (H2 storage, its libraries downloaded or seeded from `local/cache/luckperms-libs-5.5.96`), then, with `ErisBot` online, `/lp user ... permission set` and `unset`, a denial, a wildcard, a group chain with inheritance (`staff`, `admin`, `parent add` and `remove`), `/lp sync` and the H2 file, each followed by `Player#hasPermission` and `isPermissionSet`; no ERROR line on either server. The compatibility database gives LuckPerms the facade-only tier: it sees the CraftBukkit facade (it reflects on `CraftHumanEntity#perm`, the only CraftBukkit name in the jar) but not Minecraft, gets no NMS shim and no remap, so no mappings download; identity off. A second test (Eris only) checks ADR-014 with the real plugin: a `command.gamemode` node granted by `/lp` while the player stays online lets the player's own vanilla `/gamemode` run, and the revoke takes it back without a rejoin. Found by this test: the bridge looked up the owner of a replaced permissible through the class's own loader, but LuckPerms defines its classes in a jar-in-jar child loader, so the bridge never asked it and mod-side checks saw nothing; the lookup now walks up the parent chain to the plugin loader (`ErisPermissions#owningLoader`). Known differences: Paper registers LuckPerms' Brigadier tab-completion data through `CommandRegisteredEvent`, which Eris does not fire; the facade is on server-wide while LuckPerms is installed (one WARN names it). A third test compares `plugin.yml` defaults with Paper (ADR-014 Amendment D): 18 nodes (`true`, `false`, `op`, `not op`, true, false, undeclared and nested children, nodes added in `onEnable` and after the injection, `setDefault`, `removePermission`, an undeclared name) in six operator phases, each with `hasPermission` (both overloads), `isPermissionSet` and the subscriptions, all equal. `LuckPermsMessagesTest` compares with Paper what the players are told and what is kept: with an operator online, four `/lp` changes from the console, a `/lp` change typed by the operator and one typed after the client changed its language are all read back after a server restart, the operator's and a non-operator's (with `luckperms.user.info`) replies arrive in the client, and `Player#locale()`/`getLocale()` follow the client settings (`en_us`, `pt_br`, `x_y_z_w`). Before `Player#locale()` existed, every LuckPerms message to a player threw. `/lp` argument tab completion matches Paper build 133 for `/lp `, `/lp us`, `/lp user ErisOp ` and `/lp user ErisOp permission ` typed by an operator (`lpCompletesItsArgumentsOnPaperAndOnEris`; `AsyncTabCompleteEvent` is not fired). Known gaps on LuckPerms' paths (their consequences are read from the 5.5.96 bytecode, not run): `PlayerLocaleChangeEvent`, `ServerCommandEvent`, `RemoteServerCommandEvent` and `PlayerGameModeChangeEvent` are not fired (so LuckPerms' `commands-allow-op: false` blocks `/op` and `/deop` typed by a player, through `PlayerCommandPreprocessEvent`, but not from the console or RCON, which it handles in the two server command events (read from the bytecode, not run); its context-change signal on a game mode change does not happen); `Server#selectEntities` is missing, which only matters with `resolve-command-selectors: true`; entities other than players now answer `hasPermission` (never as operator), so the earlier gap for `/execute as` on a mob is closed in the code, not re-tested with LuckPerms; the web editor was not tested. `LuckPermsNoticeTest` checks the one start-up line about `PermissionAPI` mods. A fourth (Eris only) sets a mod provider against the real LuckPerms on a mod node, a command node and a plugin node: an explicit grant or denial, `*` included, wins; with no LuckPerms entry the mod decides, for operators too (owner decision of 2026-12-22). `FacadeTierBootTest` boots facade-only, full and mixed sets: the negotiation guard and the remap stage exist only with a full grant (ADR-036 Amendment C.6). |

LuckPerms (not in the list, but common; one of the five essential plugins) replaces the player's `Permissible` through `CraftHumanEntity`, so it needs the CraftBukkit facade (N1); it runs on the facade-only tier (row above).

---

## Plugin libraries and JDBC drivers

**Goal:** a Paper plugin that declares libraries, or brings its own `PluginLoader`, and one that expects the drivers Paper ships on its class path, work on Eris as on Paper 1.21.1 build 133 (ADR-026).

**Current stage (2026-12-20):** done and compared with Paper; ADR-026 is accepted after the architect review of the implementation.

- [x] `plugin.yml` `libraries:` (and `paper-skip-libraries`), `paper-plugin-loader:`, `paper-plugin.yml` `loader:` with `PluginClasspathBuilder`, `JarLibrary` and `MavenLibraryResolver`, Paper's log lines and lookup order (`PluginLibrariesDifferentialTest`: the same fixture plugins on Paper and Eris, 0 differences, including the failing library that leaves the other plugin enabled).
- [x] Downloads go to `<server>/.eris/plugin-libraries/`, never `libraries/`; the `[libraries]` table of `eris.toml` (an old `config/eris/libraries.toml` is migrated into it, ADR-032; mirror, `connect-timeout-seconds` 10, `request-timeout-seconds` 180, `offline`, `allow-insecure` true by default) holds the settings.
- [x] mysql-connector-j 8.4.0 (unmodified) and protobuf-java 3.25.1 next to sqlite-jdbc 3.46.0.0, same SHA-256 as Paper's `libraries.list`; registered with `DriverManager` through lazy shims before the first plugin loads (`DriverManagerGameTests`, `PluginLibrariesDifferentialTest`). Postgres is not shipped, as on Paper.
- Cost, measured 2026-12-20: layer +5.3 MB (mysql 2.5, protobuf 1.9, httpclient 0.8, the rest 0.1). A server whose plugins declare no libraries is unchanged: 4 alternating boots of the hello plugin on the commit before this work and after it gave the same thread names (84 to 86 threads, the only difference is the JIT compiler thread count), 164.4 to 165.1 MB of heap after GC, 24 797 to 24 957 loaded classes and a `Done` time of 0.7 to 1.2 s on both; no `org.eclipse.aether`, `org.apache.http`, `com.mysql`, `org.sqlite` or protobuf class is loaded, `.eris/plugin-libraries` is not created and no slf4j notice is printed (`PluginLibrariesBootTest`). A plugin with libraries served from the cache loads about 460 more classes (the resolver); the layer has a no-op slf4j provider (`slf4j-nop` 2.0.9), so no "no provider" notice is printed.
- Plugins load before the vanilla watchdog thread starts, so a download slower than `max-tick-time` does not trip it (a 70 s download with the default 60 s boots normally); a stalled repository fails only its plugin after `request-timeout-seconds`.
- Accepted differences from Paper (architect, 2026-12-20): each plugin's loader class runs in load order at plugin load, and a failing one shows as FAILED in `/eris plugins` with its dependents skipped (Paper runs all loaders at provider creation and drops the plugin); library visibility through direct dependencies only, not transitive ones; no bytecode-modifying library loader (the legacy API rewrite does not run over library jars); the `checkLibraries` flags of `loadClass` are ignored (one lookup path, same observable order).
- Hardening beyond Paper: a coordinate whose groupId, artifactId, version, classifier or extension contains `..`, `/`, `\`, `:` or a control character is refused, for `libraries:`, loader dependencies and POM-derived artifacts alike, and every resolved file must be inside `.eris/plugin-libraries`; only the plugin that asked fails.

---

## Permissions

**Goal:** plugins (LuckPerms, Vault-style) and any mod (FTB Ranks, a custom permission mod) manage the permissions of plugins, mods and every command (ADR-014).

**Current stage:** bridge, public mod API, NeoForge route, Bukkit side and per-command nodes merged and verified on the 468-mod ATM10 pack.

ATM10 command-node census (2026-12-20, `Atm10Test`, `Atm10PluginsTest`):

| Measure | Eris, no plugins | Eris, 3 fixture plugins + NMS grant |
|---|---|---|
| Nodes in the dispatcher | 4816, all Eris nodes | 4824, all Eris nodes (8 plugin command nodes) |
| Non-Eris (foreign) nodes by class | 0 | 0 |
| Kept stock redirects, desyncs | 1, 0 | 1, 0 |
| FTB Ranks `Loaded N command nodes` | 4939 (official 4935, plus the 4 `/eris` nodes) | 4939 (FTB Ranks builds its table before plugins enable) |
| `sendCommands` for a non-op, median of 200 (FTB Ranks active) | 1.5 ms | 1.3 to 1.6 ms (stock dispatcher: 1.8 ms; one boot per setting, p95 about 2 ms everywhere: no measurable cost) |

The first census run found a real bug: Occultism hangs the node `register` returned for a merged `debug` under its own command, and Eris returned the merge survivor, so `/occultism debug` gained vanilla's `start`, `stop` and `function` (FTB Ranks counted 4943). Fixed in `ErisCommandDispatcher#register` and `OriginRegistry` (ADR-014 A.8.7.2a). The `sendCommands` timing is a one-off measurement with a fake non-op player on the server thread after start-up (a temporary hook, not committed), because a vanilla-protocol client cannot join ATM10.

Done:
- [x] One permission bridge with plugin, mod and default providers; explicit deny wins; ops never locked out by missing answers.
- [x] Public API for permission mods (`eris-permission-api`, [PERMISSION-MODS](PERMISSION-MODS.md)).
- [x] NeoForge `PermissionAPI` route: plugin nodes registered as NeoForge nodes.
- [x] FTB Ranks as an optional adapter; nothing depends on it.
- [x] Thread-safe checks from any thread.

- [x] Bukkit permissions, attachments, `plugin.yml` nodes and Vault-style providers (M1).
- [x] Same-name command policy (ADR-023): a plugin command takes a vanilla name as on Paper (`/gamemode` reaches EssentialsX, `/minecraft:gamemode` stays vanilla, vanilla comes back untouched when the plugin is disabled), a mod command keeps its name, both switchable in `[commands]` of `eris.toml`; 9 unit tests, 3 policy tests, 8 GameTests, one differential against Paper.
- [x] A `command.<path>` node for every vanilla, mod and plugin command, with grant and deny: dispatcher substitution and conversion on every insertion into the command tree (ADR-014 A.8), client tree resend, census in `/eris status`; 39 GameTests. A `PermissionAPI` handler can grant commands but not deny them (use the Eris provider API to deny).

Missing:
- [ ] Release Maven repository for `eris-permission-api` (local publishing only today).
- [ ] `eris.toml` settings for provider order (a system property is the stopgap).
- [x] Vanilla commands follow Paper's permission defaults while plugins are present (ADR-014 Amendment F): a non-operator loses `/list` and `/random`, every operator gets every vanilla command whatever the operator level (one INFO line says so); compared with Paper build 133 by `VanillaPermissionDifferentialTest` and, with the real LuckPerms, `LuckPermsDifferentialTest`. The one known difference: an explicit denial also binds an operator.
- [ ] Residual command gaps, counted by the census: nodes inserted by reflection, third-party node classes, permission checks inside command bodies.

---

## CraftBukkit layer

**Goal:** plugins that cast to or reflect on CraftBukkit classes work (ADR-012). Eris re-implements the signatures plugins call; it never copies CraftBukkit code that touches Minecraft (ADR-011).

**Current stage:** N1 done for the M2 object model: module `versions/mc-1.21.1/craftbukkit`, built only into the platform as a data jar and loaded only when at least one plugin is granted it (ADR-036 decides grants automatically). The entity chain now stands on the M2 entity base (non-player entities get a `CraftEntity` or `CraftLivingEntity`), and `CraftWorld` and `CraftChunk` exist. Item, inventory and block classes of N2 are partly in place (see Missing).

| Measure | Value | Source |
|---|---|---|
| CraftBukkit top-level classes in Paper 1.21.1 | 784 (block 305, entity 174, inventory 106, util 41, root 29, legacy 27, others 102) | pinned Paper build 133 jar |
| Present in Eris | 30 top-level class names of Paper's 784 (compared by name: source files of the `craftbukkit` module against the pinned jar). How many are functional was not re-measured. Eris also has helper classes that are not Paper's | pinned Paper build 133 jar; `FacadeShapeTest`, `NmsGameTests`, `NmsFacadeTest` |
| Members implemented | `CraftServer#getServer/getHandle`, `CraftWorld#getHandle` (`ServerLevel`), `CraftChunk#getHandle(ChunkStatus)`, `CraftEntity#getHandle/getHandleRaw`, the covariant `getHandle()` chain down to `CraftPlayer#getHandle` (`ServerPlayer`), `CraftHumanEntity#perm`, and every `LivingEntity` and `Player` member of the binding by forwarding | same, plus `NmsGameTests.craftEntitiesOfMobsAndWorlds` |
| Classes plugins actually need | not measured; first list comes from target-plugin call sites (N1/N2) | PLUGIN-ROADMAP §4.1 |
| Cost with no granted plugin | 0: no facade loader, no extraction (`.eris/runtime/craftbukkit` absent), no log line; `PluginService` checks one optional file | `PluginAcceptanceTest` |

Done:
- [x] Single object factory, opaque `nativeHandle()` on bridge objects, `CB_BINDING` architecture profile.
- [x] **N1** public `CraftServer` (`getServer()` returns `DedicatedServer`, `getHandle()` returns `DedicatedPlayerList`, verified against Paper 1.21.1 with `javap`), `CraftPlayer#getHandle()` returning the live `ServerPlayer`, one wrapper per live player (`instanceof CraftPlayer` holds). Tested on the in-game test server and on a real dedicated server.
- [x] **N1** `CraftHumanEntity#perm` (`protected volatile PermissibleBase`, same class and name LuckPerms reflects on). Replacing it by reflection (what LuckPerms' `PermissibleInjector` does, simulated by the fixture) is honoured by `hasPermission`, `isPermissionSet`, attachments and by the permission bridge (inside the owning plugin's failure boundary), so mod-side checks see it. LuckPerms loads data on `AsyncPlayerPreLoginEvent` and injects on `PlayerLoginEvent`; both now fire with Paper's semantics, and the NMS fixture runs that exact flow on a real client (`NmsFacadeTest`: data loaded off the main thread, permissible injected at login, same `Player` object and the grant visible at join) and through the permission bridge (`LoginGameTests`).

Missing:
- [x] **N1** `CraftWorld`, `CraftChunk`, and the `CraftEntity` chain rebuilt on the M2 entity base (2026-12-19): a mob's `CraftLivingEntity#getHandle()` is the live `LivingEntity`; one wrapper per entity (weak) and per world. A `CraftPlayer` is no longer an `ErisPlayer` (single inheritance): it owns one and forwards to it through a generated base class (ADR-012 note).
- [x] **N1** Real LuckPerms jar differential (2026-12-21): LuckPerms 5.5.96 runs on the facade-only tier given by the compatibility database, `LuckPermsDifferentialTest` (0 differences against Paper build 133, plus the ADR-014 grant-and-revoke test); see the plugin table. Mod commands see LuckPerms answers through the permission bridge, asked on every check.
- [ ] `CraftPlayer#getHandle()` off the main thread returns the last handle seen on the main thread (Paper returns the current one); stale after a respawn until the next main-thread call.
- [ ] **N1** acceptance item not run: `MixinAuditTest` on ATM10 with a grant (N1 added no Mixin; ATM10 does not fit the 1 GB test heap).
- [ ] **N2** `CraftItemStack`, `CraftMagicNumbers`, `CraftBlockData`, `CraftBlockState`, `CraftBlock` done for the members of `getNMS/getPosition/getHandle`, `getState/fromData/createData/newData` (checked with a granted plugin in `NmsGameTests`); `CraftChunk` block members, tile-entity states (`CraftSign`, `CraftChest`, ...) and the rest of the 784 not started. Round 2 added the members the WorldEdit and FastAsyncWorldEdit adapters touch at construction: `CraftServer.worlds` (live map), `CraftNamespacedKey`, `BlockStateListPopulator` over `DummyGeneratorAccess`, `CraftBlockStates`, `CraftBlock(LevelAccessor, BlockPos)`, `CraftBlockState#setData/getFlag/setFlag`, `CraftBlockData.newData(BlockType, String)` (unit tests plus the granted `blocks` probe in `NmsGameTests`). Driven by WorldEdit, SkinsRestorer and EssentialsX call sites.
- [ ] Call-site report of which `Craft*` members the target plugins use, to turn the 784 into a measurable target.

---

## NMS

**Goal:** plugins that use Minecraft classes directly (Mojang-mapped, like Paper 1.20.5+) work (ADR-013).

**Current stage:** N1 done (library sharing on any grant and public `ErisServer`/`ErisPlayer` accepted at review): a granted plugin sees `net.minecraft.*`, `com.mojang.*`, `io.netty.*` and the facade; every other plugin gets a clear `ClassNotFoundException` naming the allow-list. Grants are decided automatically (ADR-036: a curated list of tested plugins, then a scan of the jar); in `[plugins]` of `eris.toml`, `nms-plugins` forces a grant, `nms-deny` blocks one and `nms-auto = false` turns the automatism off. One fixture plugin proves both on the in-game test server and on a real dedicated server.

| Measure | Value | Source |
|---|---|---|
| Minecraft classes in Paper 1.21.1 (with inner classes) | 6184 | pinned Paper build 133 jar |
| Same classes available under the same names on NeoForge 1.21.1 | yes, NeoForge runs Mojang-mapped | ADR-013 |
| Paper-only members added to Minecraft classes (for example `getBukkitEntity`) | not measured | to measure from target-plugin call sites |
| Plugins granted NMS access | decided per plugin (ADR-036); not counted here | `eris.toml` `[plugins]` |
| NMS call patterns verified from a granted plugin | 5: `ServerPlayer` public fields and methods, `GameProfile` properties as Guava `Multimap`, Brigadier dispatcher, dedicated server and player list, `perm` injection | `NmsGameTests`, `NmsFacadeTest` |
| Library duplication between plugin layer and game layer | spiked and resolved: while the facade is active Guava, Gson, fastutil, Brigadier and JOML come from the game layer (ADR-013 notes) | `NmsGameTests` |

Done:
- [x] Per-plugin parent-policy overlay and class-transformer seam in the plugin class loader (identity today).
- [x] **N1** Per-plugin NMS grant by admin allow-list (automatic since ADR-036); `getHandle()` returns real Minecraft objects; ungranted plugin fails with a message naming the allow-list and nothing else breaks.
- [x] Guava and Gson version duplication between plugins and the game layer (spike): without sharing, `IncompatibleClassChangeError` (Multimap) and `LinkageError` (Brigadier) reproduce; with sharing they pass.

Missing:
- [x] The allow-list lives in `[plugins] nms-plugins` of `eris.toml` (ADR-032); an old `nms-plugins.txt` is migrated.
- [ ] Paper-only members on Minecraft classes that target plugins call.
- [ ] Mixin audit on ATM10 with the facade active (no Mixin was added by N1; run `MixinAuditTest` with a grant before merging).
- [ ] **L1** Optional remapper for Spigot-mapped or obfuscated plugins (ADR-017). Done: the per-jar stage, and (Amendment C, C1 to C3) the run-time reflection proxy for everything Paper build 133 rewrites: `Class.forName`, `getField`, `getDeclaredField`, `getMethod`, `getDeclaredMethod`, the `MethodHandles.Lookup` family (`findStatic`, `findVirtual`, `findSpecial`, `findClass`, `findGetter`, `findSetter`, `findStaticGetter`, `findStaticSetter`, `findVarHandle`, `findStaticVarHandle`, `bind`), `LambdaMetafactory` and `ConstantBootstraps` called directly, `MethodType.fromMethodDescriptorString`, method references to those methods (Paper rewrites the `invokedynamic` implementation handle, so Eris does), and the class bytes given to `ClassLoader#defineClass`; plus the labelled supersets (3-argument `forName`, `ClassLoader.loadClass`). Names built at run time and receivers known only at run time follow Paper. Switch `[plugins] reflection-remap` (default true) and `-Dpaper.disablePluginRemapping`. The differential against Paper (`ReflectionDifferentialTest`, 54 probes, strict) prints identical lines on both servers apart from the two labelled supersets. Not covered, as on Paper: `Lookup#defineClass(byte[])` (Paper builds that rewrite and drops it), `findConstructor`, condy bootstrap arguments, names read back from reflection, `getClass().getName()` parsing, JDK-internal reflection. Not yet: the nightly gate update (C4).

---

## Packets

**Goal:** ProtocolLib-style plugins read and write packets without breaking NeoForge's network negotiation with modded clients.

**Current stage:** in progress (track N3): ProtocolLib enables and the tests of the ProtocolLib row above pass as recorded there; T4 (a real NeoForge client behind ProtocolLib) has not run.

Missing:
- [x] ADR-018 for packet access written (proposed 2026-12-21; owner question Q1 gates only Phase B).
- [x] Netty pipeline access for NMS-granted plugins, with the PLAY handler names recorded (T0).
- [x] `NegotiationGuard` (D2): one WARN for a connection stuck in CONFIGURATION.
- [ ] All gaps of `docs/PLUGIN-ROADMAP.md` 5.3b closed. G1, G2, G5 and the send half of G3 are fixed; the inbound half of G3 waits for T4. G4 is a ProtocolLib defect, documented and not worked around (ADR-018 C.3).
- [ ] Still open for plugin messaging (ADR-037): the mod-channel differential step D2 (a GameTest covers its core), a real Velocity (D5) and a run with the real Forgified Fabric API.
- [ ] ProtocolLib listener on chat and player-info packets on ATM10 with a modded client.

---

## Minecraft 26.1

**Goal:** the same suite green on Minecraft 26.1 (`versions/mc-26.1`).

**Current stage:** not started (phase F7). Everything version-specific already lives in `versions/mc-1.21.1/`, so the port is limited to the `boot`, `platform` and `paper` modules of the new version.

---

## Infrastructure

- [x] CI on Windows and Linux; nightly system tests, performance budget and allocation gate.
- [x] Paper-vs-Eris differential test harness with a pinned Paper build.
- [x] Coverage report generated in every build.
- [x] `eris.toml` (ADR-032): created with comments on the first start; the old `commands.toml`, `libraries.toml` and `nms-plugins.txt` are migrated into it. Which of its keys are read was not audited for this update.
- [x] Bundled spark profiler (ADR-021): embedded and hash-pinned, steps aside for a spark mod in `mods/`, plugin API gate, `depend: [spark]`, permissions through `eris:bridge` (`SparkBundledTest`, `ParityTest`, bridge GameTest).
- [x] Shutdown with plugins that leave threads running: Eris ends the JVM after `/stop` as Paper does (`PluginShutdownTest`).

## Pending: Material enum extension (stage 2)

- [ ] ADR-029 (proposed, 2026-12-20): stage 2 of modded content is mandatory, not opt-in; load-time rewrite of `Material` in the plugin layer, `MaterialTags` isolated from modded constants, persisted name table. Not implemented; awaiting user and architect sign-off.

## Known differences and open items (recorded 2026-12-23)

**Entity visibility in a chunk that was just force-loaded (2026-12-24).** NeoForge, and so Eris, promotes such a chunk a few ticks later, so a selector run at once does not find an entity summoned into it; Paper finds it immediately. Official NeoForge behaves like Eris. Kept: changing it would change behaviour against NeoForge.

**Flaky GameTest (2026-12-24).** `ChunkCaptureGameTests.aSavedChunkIsLoadedForACapture` can stop the whole GameTest server with "Asynchronous block read timed out" (5 s limit) on a loaded machine. The cause is not established.

**Kept by owner decision: `op` and `whitelist add` before a first join, offline mode.** In offline mode, `op` or `whitelist add` for a player who has never joined keeps NeoForge behaviour, which lowercases the name (and asks Mojang for premium names). For names with capitals or premium names the entry therefore does not match the joining player, as it would on Paper. Workarounds:
- `op`: run it again after the player's first join (manual run on 2026-12-23; no automated test).
- `whitelist add`: let the player join once with the whitelist off, then add them (inferred, not tested).

**Listener registry (ADR-042).** Listeners live in Bukkit's `HandlerList` (ADR-042), so `unregisterAll`, `getRegisteredListeners` and hand-made registrations work (`HandlerListDifferentialTest` against Paper). Known differences: a `RegisteredListener` a plugin registers by hand for a game event starts that event's platform hook within one second, not at once, and a hook whose last listener was removed through `HandlerList` switches off within one second (nothing is delivered in between). As on Paper, `registerEvent` hands an executor every event of the handler list, sibling classes included, so an executor that casts blindly to its class throws.

**World writes, redstone power and experience (ADR-055, 2026-12-25).** Biome writes (`World#setBiome`, `Block#setBiome`), `World#refreshChunk`, the block power queries, game rule writes with `WorldGameRuleChangeEvent`, `giveExp` with `applyMending`, the live world folder, and components (hex colours, hover, click) through every `sendMessage` overload. Covered by GameTests and binding tests; no differential against Paper. Known differences: game rules are one set for all dimensions; an integer rule outside its range or text that does not parse is refused; `/gamerule` does not fire the event; `PlayerItemMendEvent` does not fire; the `ChatType.Bound` overloads send the bare component; nether and end folders are inside the level folder, and `Server#getWorldContainer` is not the parent of a world folder with a nested `level-name` or `--universe`. Still lost silently: `sendActionBar(Component)`, `showTitle`, `sendTitlePart`, Adventure `playSound`/`stopSound` and the component tab list.

**Action bar, titles, sounds and tab list texts (ADR-056, 2026-12-25).** Adventure's `sendActionBar`, `showTitle`, `sendTitlePart`, `clearTitle`, `playSound`, `stopSound` and the tab list header and footer now reach the client, with the BungeeCord and missing Bukkit forms, all of `World#playSound` and `Bukkit.getServer()` as an audience. Unit tests of the binding and the facade, the players and blocks GameTests and `spotlessCheck build` pass; coverage 1009 of 4696. No differential against Paper.

**Open items:**
- Argument completion of plugin commands (ADR-041) works; `AsyncTabCompleteEvent`, `AsyncPlayerSendSuggestionsEvent` and the console `TabCompleteEvent` are not fired, so a plugin that offers completions only there gets none.
- ProtocolLib on a user's Java 25: no action needed, fixed (see the ProtocolLib row).

**Modded entity types and biomes (ADR-057 track 1, 2026-12-25).** A mod's entity type and a mod's or datapack's biome have their own `EntityType` and `Biome` constants with the real key, in `values()`, `valueOf` and `Registry`. `EntityTags`, which Paper fills by constant name (`HORSES`, `MINECARTS`), stays as on Paper: a mod's name never puts its entity there (track 2 adds mod horses and carts by their game class, below). Today a mod horse is `Tameable` but not `AbstractHorse`, and a mod cart is a plain `Entity`; vanilla horses, and vanilla carts other than chest and hopper, have the same gap (track 5). This is meant to stop WorldGuard throwing on the spawn of a mod's mob and `//setbiome` failing over a mod biome; **not yet proven with real plugins** (track 3). Covered by unit and binding tests, one GameTest for the key lists, and the WorldEdit and WorldGuard differentials as regressions with no mod entries. Differences from Paper: datapack biomes get constants instead of `CUSTOM`; Gson writes `null` for an added constant; the class and flags of an added entity type are those of track 2, below.

**Facts and kinds of modded entity types (ADR-057 track 2, 2026-12-25).** `isAlive()` and `isSpawnable()` of a mod's constant are the game's answers, entity types have translation keys (vanilla ones too), and `getEntityClass()` is `LivingEntity` or `Entity` until a first entity of the type is seen, then that entity's interface. A mod's horse or minecart is in `EntityTags.HORSES` or `MINECARTS` from that moment, told by its game class (`EntityBridge#entityKind()`), never by its name; before it, the tags are Paper's. No entity is created to find out. `instanceof AbstractHorse` and `Minecart` are still track 5. Covered by GameTests on the platform and tests over a fake bridge; not run with real plugins or mods.

---

## Updating this file

Update it in the same change that lands a milestone, a target plugin or a compatibility check: tick the item, refresh the numbers from the coverage report (`./gradlew :versions:mc-1.21.1:paper:paperCoverageReport`: `api-coverage.txt`, `api-coverage-events.tsv`, `api-coverage-types.tsv`) and the tests, adjust the progress bars, and set the date at the top.
