# Eris compatibility progress

Where Eris stands against each compatibility target, and what is left to reach it. This file is updated whenever a milestone lands; the numbers come from the tests and reports named in each section, never from estimates.

Last update: 2026-12-19, `main`. Detailed plans: [PLUGIN-ROADMAP](PLUGIN-ROADMAP.md) (Paper, CraftBukkit, NMS) and [ARCHITECTURE §16](ARCHITECTURE.md) (phases).

## Summary

| Target | Status | Progress |
|---|---|---|
| NeoForge mods (stability, parity with official NeoForge) | Verified on the real ATM10 pack; long-load and multi-player runs not yet covered | `[########--]` |
| Paper API (abstract methods implemented) | 2.0% on `main` (4.3% in review with M1) | `[----------]` |
| Target plugins (9) | 0 on `main`; Vault and PlaceholderAPI match Paper in review (M1) | `[----------]` |
| Permissions (plugins and mods manage each other) | Bridge, mod API and plugin side done or in review; per-command nodes in progress | `[#####-----]` |
| CraftBukkit layer | Designed (ADR-012), guard-rails in place, no classes yet | `[#---------]` |
| NMS access | Designed (ADR-013), class-loader seam in place, no grant yet | `[#---------]` |
| Packets (ProtocolLib-style) | Not started (track N3) | `[----------]` |
| Spigot-mapped / obfuscated plugins | Deprioritised, optional (track L1) | `[----------]` |
| Second game version (26.1) | Not started (phase F7) | `[----------]` |

Legend: one `#` is about 10%. For the Paper API the bar follows the measured coverage; for the other rows it follows the checklist items below.

## NeoForge mods

**Not 100% guaranteed yet.** Eris loads official NeoForge 21.1.268 unmodified, in the same JVM, and adds its own platform mod. Without plugins Eris must behave like official NeoForge: same game behaviour, no new warnings or errors, same tick cost. Eris's injections stay installed (one code path) but must not change anything when no plugin or permission provider is present.

Verified:

- [x] Log parity with official NeoForge on a clean server (`ParityTest`, Windows and Linux nightly).
- [x] 23 popular mods (Create, Mekanism, AE2, Ars Nouveau and others): same boot, no Mixin conflicts (`StressTest`, `MixinAuditTest`).
- [x] Real ATM10 pack (468 mods): boot parity, 10 minute soak, plus a plugin (`Atm10Test`, opt-in).
- [x] ATM10 performance: boot +0.8 s (budget +2 s), idle MSPT within noise (`Atm10PerfTest`, `docs/BASELINE.md`).
- [x] A real player with the ATM10 client joined, played, used mod machines; 20 TPS (manual test, 2026-12-19).
- [x] A vanilla client joins a mods-only server (`ClientJoinTest`).
- [x] Zero allocation on idle Eris paths, gated in every build and nightly (`benchmarks`).

Not yet covered:

- [ ] Several players at once and heavy load (chunk generation, many entities, automation).
- [ ] Long runs (hours) on a modpack.
- [ ] Other modpacks besides ATM10 and the 23-mod set.
- [ ] Per-command permission nodes (ADR-014 A.8) on ATM10: conversion census and no regression in mod commands.
- [ ] A modded NeoForge client joining in an automated test (only manual so far).

## Paper API

Measured by `./gradlew :versions:mc-1.21.1:paper:paperCoverageReport` (part of `check`; reports in `versions/mc-1.21.1/paper/build/reports/paper-binding/`).

| Measure | `main` | In review (M1) |
|---|---|---|
| Abstract methods implemented | 93 / 4696 (2.0%) | 200 / 4696 (4.3%) |
| Types with an implementation | 6 / 721 | 8 / 721 |
| Types a plugin can reach through implemented calls | 16 / 721 | 25 / 721 |
| Event classes fired | 3 / 402 | 8 / 402 |

Milestones (details in PLUGIN-ROADMAP §3):

- [x] **M0** Full-API coverage metric, stubs and guard-rails.
- [ ] **M1** Service plugins: permissions, offline players, profiles, server info, services, messaging (in review; Vault and PlaceholderAPI match Paper in a differential test). Missing: login, pre-login and kick events.
- [ ] **M2** Worlds, chunks, entities, locations, teleport.
- [ ] **M3** Blocks, items, inventories, item meta (EssentialsX).
- [ ] **M4** Block and entity events with cancellation (GriefPrevention, ChestShop, WorldGuard, WorldEdit generic path).
- [ ] **M5** Scoreboards, boss bars, persistent data, skins (SkinsRestorer API path).
- [ ] **M6** Remaining event families, recipes, loot, world generation hooks.

## Target plugins

Each plugin counts as done when a differential test (pinned Paper 1.21.1 vs Eris, same jars) shows no difference.

| Plugin | Needs | Status |
|---|---|---|
| Vault | M1 | Matches Paper (in review) |
| PlaceholderAPI | M1 | Matches Paper (in review) |
| EssentialsX + EssentialsX Spawn | M3 | Not started |
| GriefPrevention | M4 | Not started |
| ChestShop | M4 | Not started |
| WorldEdit | M4 (generic), N2 (fast adapter) | Not started |
| WorldGuard | M4 | Not started |
| SkinsRestorer | M5 (API path), N3 (packets) | Not started |
| ProtocolLib | N3 | Not started |

Known blocker for LuckPerms (not in the list but common): it replaces the player's `Permissible` through `CraftHumanEntity`, so it needs the CraftBukkit layer (N1).

## Permissions

Plugins and mods manage each other's permissions (ADR-014).

- [x] Permission bridge with plugin, mod and default providers; ops never locked out by missing answers; explicit deny wins.
- [x] Public API for permission mods (`eris-permission-api`, [PERMISSION-MODS](PERMISSION-MODS.md)); any mod can register a provider.
- [x] NeoForge `PermissionAPI` route: plugin nodes registered as NeoForge nodes.
- [x] FTB Ranks as an optional adapter.
- [ ] Bukkit permissions, attachments and Vault-style providers on the plugin side (in review, M1).
- [ ] A permission node for every command, vanilla, mod and plugin (`command.<path>`), with grant and deny (in progress, ADR-014 A.8).

## CraftBukkit layer

Needed by plugins that cast to `CraftPlayer`, `CraftServer`, `CraftWorld`, `CraftItemStack` (ADR-012).

- [x] Guard-rails: single object factory, opaque `nativeHandle()` on bridge objects, `CB_BINDING` architecture profile.
- [ ] **N1** `versions/mc-1.21.1/craftbukkit` facade: `CraftServer`, `CraftPlayer`, `CraftWorld` with `getHandle()`.
- [ ] **N2** `CraftItemStack`, `CraftMagicNumbers`, `CraftBlockData`, `CraftBlockState`, `CraftChunk`.

## NMS

Mojang-mapped access to `net.minecraft` classes by plugins (ADR-013). NeoForge 1.21.1 runs Mojang-mapped, like Paper 1.20.5+, so modern plugins need no remapping.

- [x] Class-loader seams: per-plugin parent overlay and class transformer (identity today).
- [ ] **N1** Per-plugin NMS grant; `getHandle()` returns real Minecraft objects.
- [ ] Paper-only members that plugins call on Minecraft classes (for example `getBukkitEntity`).
- [ ] **N3** Packet access (Netty pipeline) for ProtocolLib-style plugins, without breaking NeoForge's network negotiation.
- [ ] **L1** Optional remapper for Spigot-mapped or obfuscated plugins (deprioritised, following Paper).

## Infrastructure

- [x] CI on Windows and Linux; nightly system tests, performance budget and allocation gate.
- [x] Paper-vs-Eris differential test harness with a pinned Paper build.
- [ ] `eris.toml` configuration loader.
- [ ] Release Maven repository for `eris-permission-api`.

## Updating this file

Update it in the same change that lands a milestone, a target plugin or a compatibility check: tick the item, refresh the numbers from the coverage report and the tests, adjust the progress bars, and set the date at the top.
