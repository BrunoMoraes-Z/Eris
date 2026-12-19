# Eris compatibility progress

Where Eris stands against each compatibility target, and what is left to reach it. Every number below comes from a test or a generated report named next to it, never from an estimate. When a value is not measured yet, the table says so.

Last update: 2026-12-19, `main`. "In review" means implemented and tested on a branch that has not been merged yet; "after M0" columns keep the previous milestone for comparison. Detailed plans: [PLUGIN-ROADMAP](PLUGIN-ROADMAP.md) (Paper, CraftBukkit, NMS) and [ARCHITECTURE §16](ARCHITECTURE.md) (phases).

## Summary

| Target | Goal | Current stage | Progress |
|---|---|---|---|
| [NeoForge mods](#neoforge-mods) | Any NeoForge 1.21.1 mod or modpack runs exactly as on official NeoForge | Stage 1 done; parity verified up to the 468-mod ATM10 pack | `[########--]` |
| [Paper API](#paper-api) | The whole public Paper 1.21.1 API behaves as on Paper | M0 and M1 of M0–M6 done (M1 without login/kick events) | `[----------]` 4.3% |
| [Paper events](#paper-events) | Every Paper event fires when the game does the matching action | 8 of 402 fire | `[----------]` 2.0% |
| [Target plugins](#target-plugins) | 9 real plugins match Paper in a differential test | 2 of 9 match Paper (Vault, PlaceholderAPI) | `[##--------]` |
| [Permissions](#permissions) | Plugins and any mod manage each other's permissions, commands included | Bridge, mod API, Bukkit side and per-command nodes done; ATM10 census pending | `[########--]` |
| [CraftBukkit](#craftbukkit-layer) | Plugins that cast to `Craft*` classes work | Designed; guard-rails only | `[#---------]` |
| [NMS](#nms) | Plugins that use `net.minecraft` directly work | Designed; class-loader seams only | `[#---------]` |
| [Packets](#packets) | ProtocolLib-style packet access without breaking mod networking | Not started | `[----------]` |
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
| Eris Mixins installed / verified applied | 1 / 1 (`MinecraftServerMixin`) | `MixinAudit` GameTest |
| Boot time vs official, ATM10, 5 rounds | +0.8 s (budget +2 s) | `Atm10PerfTest` |
| Idle MSPT vs official, ATM10 | +0.006 ms, within noise | `Atm10PerfTest` |
| Allocation on idle Eris paths | 0 B/op | `benchmarks` (every build and nightly) |
| Real players tested | 1 (manual, ATM10 client, 20 TPS) | manual test 2026-12-19 |
| Operating systems in CI | Windows, Linux | `ci.yml`, `nightly.yml` |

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
- [ ] Per-command permission nodes (ADR-014 A.8) verified on ATM10: census foreign count, FTB Ranks node count, login `sendCommands` cost with FTB active.

---

## Paper API

**Goal:** the public Paper 1.21.1 API (`org.bukkit`, `io.papermc.paper`, `com.destroystokyo.paper`) behaves as on Paper.

**Current stage:** M0 and M1 done (M1 still lacks the login, pre-login and kick events), M2–M6 to do. Measured by `./gradlew :versions:mc-1.21.1:paper:paperCoverageReport` (reports in `versions/mc-1.21.1/paper/build/reports/paper-binding/`).

| Measure | After M0 | `main` (after M1) |
|---|---|---|
| Abstract methods implemented | 93 / 4696 (2.0%) | 200 / 4696 (4.3%) |
| API types with any implementation | 6 / 721 | 8 / 721 |
| API types a plugin can reach through implemented calls | 16 / 721 | 25 / 721 |

By area, abstract methods declared there and implemented (after M0 → `main`):

| Area | Types | Methods | Implemented |
|---|---|---|---|
| Entities (`entity`) | 198 | 1597 | 1 → 2 |
| Core (`Server`, `World`, `Bukkit`, `OfflinePlayer`, ...) | 33 | 765 | 20 → 71 |
| Inventories and items (`inventory`) | 90 | 651 | 0 |
| Blocks (`block`) | 169 | 603 | 0 |
| Plugins (`plugin`) | 34 | 164 | 17 → 27 |
| Scoreboards | 8 | 115 | 0 |
| Configuration | 6 | 80 | 0 |
| World generation (`generator`) | 10 | 60 | 0 |
| Commands | 31 | 47 | 0 |
| Registries | 16 | 45 | 0 |
| Scheduler | 4 | 43 | 31 |
| Profiles | 3 | 36 | 0 → 17 |
| Boss bars | 3 | 35 | 0 |
| Others (maps, advancements, structures, potions, persistent data, metadata, ...) | 116 | 455 | 24 → 52 |

Milestones (details in PLUGIN-ROADMAP §3):
- [x] **M0** Full-API coverage metric, `Unsupported*` stubs, guard-rails.
- [x] **M1** Service plugins: permissions, offline players, profiles, server info, services, messaging, metadata, Paper schedulers. Missing: `PlayerLoginEvent`, `AsyncPlayerPreLoginEvent`, `PlayerKickEvent` (need new platform hooks).
- [ ] **M2** Worlds, chunks, entities, locations, teleport. Platform side done (2026-12-19, branch `worktree-agent-a5e8f22c1c22d572f`): `WorldDirectory`/`WorldBridge`, `ChunkBridge`, `EntityBridge`/`LivingEntityBridge`, the `PlayerBridge` additions, async chunk loading with the `generate=false` disk check, teleport (same and cross dimension, async), the off-thread snapshot mirror, and the hooks `world.load/unload`, `entity.spawn/death/teleport`, `player.changedWorld/respawn` (every hook from a NeoForge event, no Mixin; 13 new GameTests, 52 of 52 pass). Open: the Paper `World`/`Chunk`/`Entity` classes and events (paper track) and the EssentialsX differential; the implemented-method count above does not move until the Paper side lands.
- [ ] **M3** Blocks, items, inventories, item meta.
- [ ] **M4** Block and entity events with cancellation.
- [ ] **M5** Scoreboards, boss bars, persistent data, skins.
- [ ] **M6** Remaining event families, recipes, loot, world generation hooks.

Known gaps already measured: outgoing plugin messages are dropped; region and entity schedulers run on the main thread or are missing; `World`, `Block`, `Entity`, `Inventory` objects do not exist yet, so any plugin touching them fails with an "unsupported" error naming the method.

## Paper events

**Goal:** every concrete Paper event fires at the moment Paper fires it, with the same cancellation effect.

**Current stage:** lifecycle and player join/quit/chat fire; everything that depends on worlds, blocks and entities waits for M2–M4. A fired event is counted only when a test dispatches it (`FiredEventsTest`) and a system or differential test observes it.

| Family | Concrete events | Fired after M0 | Fired on `main` |
|---|---|---|---|
| Entity | 124 | 0 | 0 |
| Player | 117 | 3 (join, quit, chat) | 3 |
| Block | 61 | 0 | 0 |
| Inventory | 25 | 0 | 0 |
| Server | 20 | 0 | 5 (plugin enable/disable, server load, service register/unregister) |
| World | 19 | 0 | 0 |
| Vehicle | 9 | 0 | 0 |
| Profile | 5 | 0 | 0 |
| Raid | 4 | 0 | 0 |
| Weather, hanging, border, Brigadier | 3 each | 0 | 0 |
| Packet, enchantment | 2 each | 0 | 0 |
| Loot table, command | 1 each | 0 | 0 |
| **Total** | **402** | **3 (0.7%)** | **8 (2.0%)** |

---

## Target plugins

**Goal:** each plugin behaves exactly as on Paper. A plugin counts as done when a differential test (pinned Paper 1.21.1 build 133 vs Eris, same jars) shows no difference.

**Current stage:** 2 of 9 match Paper.

| Plugin | Needs | Status |
|---|---|---|
| Vault 1.7.3 | M1 | Done: 0 differences in 33 steps (`ServicesDifferentialTest`) |
| PlaceholderAPI 2.11.7 | M1 | Done: 0 differences in 33 steps (`ServicesDifferentialTest`) |
| EssentialsX + Spawn | M3 | Not started |
| GriefPrevention | M4 | Not started |
| ChestShop | M4 | Not started |
| WorldEdit | M4 (generic path), N2 (fast adapter) | Not started |
| WorldGuard | M4 | Not started |
| SkinsRestorer | M5 (API path), N3 (packets) | Not started |
| ProtocolLib | N3 | Not started |

LuckPerms (not in the list, but common) replaces the player's `Permissible` through `CraftHumanEntity`, so it needs the CraftBukkit layer (N1).

---

## Permissions

**Goal:** plugins (LuckPerms, Vault-style) and any mod (FTB Ranks, a custom permission mod) manage the permissions of plugins, mods and every command (ADR-014).

**Current stage:** bridge, public mod API, NeoForge route, Bukkit side and per-command nodes merged; the ATM10 census run is pending.

Done:
- [x] One permission bridge with plugin, mod and default providers; explicit deny wins; ops never locked out by missing answers.
- [x] Public API for permission mods (`eris-permission-api`, [PERMISSION-MODS](PERMISSION-MODS.md)).
- [x] NeoForge `PermissionAPI` route: plugin nodes registered as NeoForge nodes.
- [x] FTB Ranks as an optional adapter; nothing depends on it.
- [x] Thread-safe checks from any thread.

- [x] Bukkit permissions, attachments, `plugin.yml` nodes and Vault-style providers (M1).
- [x] A `command.<path>` node for every vanilla, mod and plugin command, with grant and deny: dispatcher substitution and conversion on every insertion into the command tree (ADR-014 A.8), client tree resend, census in `/eris status`; 39 GameTests. A `PermissionAPI` handler can grant commands but not deny them (use the Eris provider API to deny).

Missing:
- [ ] Release Maven repository for `eris-permission-api` (local publishing only today).
- [ ] `eris.toml` settings for provider order (a system property is the stopgap).
- [ ] Residual command gaps, counted by the census: nodes inserted by reflection, third-party node classes, permission checks inside command bodies.

---

## CraftBukkit layer

**Goal:** plugins that cast to or reflect on CraftBukkit classes work (ADR-012). Eris re-implements the signatures plugins call; it never copies CraftBukkit code that touches Minecraft (ADR-011).

**Current stage:** designed, guard-rails in place, no `Craft*` class yet.

| Measure | Value | Source |
|---|---|---|
| CraftBukkit top-level classes in Paper 1.21.1 | 784 (block 305, entity 174, inventory 106, util 41, root 29, legacy 27, others 102) | pinned Paper build 133 jar |
| Implemented in Eris | 0 | |
| Classes plugins actually need | not measured; first list comes from target-plugin call sites (N1/N2) | PLUGIN-ROADMAP §4.1 |

Done:
- [x] Single object factory, opaque `nativeHandle()` on bridge objects, `CB_BINDING` architecture profile.

Missing:
- [ ] **N1** Module `versions/mc-1.21.1/craftbukkit`: public `CraftServer`, `CraftPlayer`, `CraftWorld` with `getHandle()`, `CraftHumanEntity.perm` for LuckPerms.
- [ ] **N2** `CraftItemStack`, `CraftMagicNumbers`, `CraftBlockData`, `CraftBlockState`, `CraftChunk`, driven by WorldEdit, SkinsRestorer and EssentialsX call sites.
- [ ] Call-site report of which `Craft*` members the target plugins use, to turn the 784 into a measurable target.

---

## NMS

**Goal:** plugins that use Minecraft classes directly (Mojang-mapped, like Paper 1.20.5+) work (ADR-013).

**Current stage:** designed, class-loader seams in place, no plugin can see `net.minecraft` yet.

| Measure | Value | Source |
|---|---|---|
| Minecraft classes in Paper 1.21.1 (with inner classes) | 6184 | pinned Paper build 133 jar |
| Same classes available under the same names on NeoForge 1.21.1 | yes, NeoForge runs Mojang-mapped | ADR-013 |
| Paper-only members added to Minecraft classes (for example `getBukkitEntity`) | not measured | to measure from target-plugin call sites |
| Plugins granted NMS access | 0 | |

Done:
- [x] Per-plugin parent-policy overlay and class-transformer seam in the plugin class loader (identity today).

Missing:
- [ ] **N1** Per-plugin NMS grant; `getHandle()` returns real Minecraft objects.
- [ ] Guava and Gson version duplication between plugins and the game layer (spike).
- [ ] Paper-only members on Minecraft classes that target plugins call.
- [ ] **L1** Optional remapper for Spigot-mapped or obfuscated plugins (deprioritised, following Paper).

---

## Packets

**Goal:** ProtocolLib-style plugins read and write packets without breaking NeoForge's network negotiation with modded clients.

**Current stage:** not started (track N3, after M5).

Missing:
- [ ] ADR-018 for packet access.
- [ ] Netty pipeline access for NMS-granted plugins, with NeoForge handler names verified first.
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
- [ ] `eris.toml` configuration loader.
- [x] Shutdown with plugins that leave threads running: Eris ends the JVM after `/stop` as Paper does (`PluginShutdownTest`).

## Updating this file

Update it in the same change that lands a milestone, a target plugin or a compatibility check: tick the item, refresh the numbers from the coverage report (`api-coverage.txt`, `api-coverage-events.tsv`, `api-coverage-types.tsv`) and the tests, move rows from "in review" to `main`, adjust the progress bars, and set the date at the top.
