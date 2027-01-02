# 📊 Eris compatibility progress

![Updated](https://img.shields.io/badge/updated-2027--01--02-blue) ![Source](https://img.shields.io/badge/numbers-paperCoverageReport-informational)

Where Eris stands against each target. Numbers come from a test or a generated report, never from an estimate.
Coverage and events: `paperCoverageReport` with the block entity data states. Test results are carried over from the runs that recorded them.

<a id="numbers"></a>

## 🎯 The numbers

| What | Progress | % | ✅ Done | 🎯 Total | ⏳ Left |
|---|---|---:|---:|---:|---:|
| 🧩 API methods | `███████░░░░░░░░░░░░░` | **36.2%** | 1702 | 4696 | 2994 |
| ⚡ Events | `███████████████░░░░░` | **76.9%** | 310 | 403 | 93 |
| 📦 API types with any implementation | `██░░░░░░░░░░░░░░░░░░` | **12.3%** | 89 | 721 | 632 |
| 🔭 API types a plugin can reach today | `████████░░░░░░░░░░░░` | **39.8%** | 287 | 721 | 434 |
| 🎯 Target plugins matching Paper | `████░░░░░░░░░░░░░░░░` | **22.2%** | 2 | 9 | 7 |
| 🔧 CraftBukkit classes present by name | `███░░░░░░░░░░░░░░░░░` | **13.8%** | 108 | 784 | 676 |

<a id="goals"></a>

## 🧭 Goals

| Goal | Status | Where it stands |
|---|:---:|---|
| 🧱 NeoForge mods behave as on official NeoForge | 🟡 | Verified up to the 468-mod ATM10 pack; heavy load and long runs open |
| 🪣 Bukkit API | 🟡 | 34.5% of the methods |
| 📜 Paper API | 🟡 | 36.2% of the whole API, 76.9% of the events |
| 🚰 Spigot API | 🟡 | 37 of 37 methods; `PlayerSpawnLocationEvent` fires |
| 🔧 CraftBukkit layer | 🟡 | 108 of 784 class names |
| 🧬 NMS (`net.minecraft`) access | 🟡 | Per-plugin grant done; Paper-only members in progress. Spigot remapper: done, nightly gate open |
| 📡 Packets (ProtocolLib) | 🟡 | Works in tests; no real NeoForge client yet |
| 📚 Plugin libraries and JDBC drivers | ✅ | Same as Paper in differential tests |
| 🔐 Permissions across plugins and mods | 🟡 | Works; Maven release and provider order open |
| 📈 spark profiler | ✅ | Bundled |
| 🚀 Minecraft 26.1 | ⬜ | Not started |

✅ done · 🟡 in progress · ⬜ not started

<a id="api-layers"></a>

## 🧅 Bukkit, Paper and Spigot

| API layer | Methods | Events |
|---|---|---|
| 🪣 **Bukkit** (`org.bukkit`)¹ | `████████░░░░░░░░░░░░` 1651 / 4315 (38.3%) | 222 / 261 |
| 📜 **Paper** (`io.papermc.paper`) | `██░░░░░░░░░░░░░░░░░░` 30 / 276 (10.9%) | 47 / 68 |
| 🧨 **Destroystokyo** (`com.destroystokyo.paper`) | `████░░░░░░░░░░░░░░░░` 21 / 105 (20.0%) | 40 / 73 |
| 🚰 **Spigot** (`org.spigotmc`, `spigot()`)² | `████████████████████` 37 / 37 (100%) | 1 / 1 |

¹ Includes the members Paper added to Bukkit interfaces. These rows also credit members implemented through a subtype, so they add up to the total; the higher Bukkit and Paper figures than before come from that change of counting.

² `*.Spigot` class members and the `spigot()` accessors; the 7 accessors also count in the Bukkit total.

<a id="milestones"></a>

## 🏁 Milestones

| | Milestone | Scope | Methods at the end |
|:---:|---|---|---:|
| ✅ | **M0** | Coverage metric, stubs, guard-rails | 93 (2.0%) |
| ✅ | **M1** | Service plugins: permissions, profiles, services, schedulers, login events | 200 (4.3%) |
| ✅ | **M2** | Worlds, chunks, entities, locations, teleport | 310 (6.6%) |
| ✅ | **M3** | Blocks, items, inventories, item meta | 724 (15.4%) |
| 🟡 | **M4** | Block and entity events with cancellation | in progress |
| 🟡 | **M5** | Scoreboards, boss bars, persistent data, skins | in progress |
| ⬜ | **M6** | Remaining events, recipes, loot, world generation | |

Details: [Paper API](compatibility/paper-api.md) · [Plugin roadmap](PLUGIN-ROADMAP.md)

<a id="paper-api"></a>

## 🧩 API methods by area

| Area | Progress | % | Done / Total |
|---|---|---:|---:|
| 🐾 Entities | `██████░░░░░░░░░░░░░░` | 31.9% | 492 / 1542 |
| 🌍 Core (`Server`, `World`, `Bukkit`) | `██████████░░░░░░░░░░` | 51.9% | 387 / 745 |
| 🎒 Inventories and items | `███████░░░░░░░░░░░░░` | 32.8% | 209 / 637 |
| 🧊 Blocks | `█████░░░░░░░░░░░░░░░` | 26.8% | 157 / 585 |
| 🏆 Scoreboards | `████████████████████` | 100.0% | 113 / 113 |
| ⚙️ Configuration | `░░░░░░░░░░░░░░░░░░░░` | 0.0% | 0 / 80 |
| 🔌 Plugins | `████████░░░░░░░░░░░░` | 38.0% | 27 / 71 |
| 🏔️ World generation | `░░░░░░░░░░░░░░░░░░░░` | 0.0% | 0 / 60 |
| 🗂️ Registries | `█░░░░░░░░░░░░░░░░░░░` | 4.4% | 2 / 45 |
| ⏱️ Scheduler | `██████████████░░░░░░` | 72.1% | 31 / 43 |
| 👤 Profiles | `███████████░░░░░░░░░` | 52.8% | 19 / 36 |
| 🐉 Boss bars | `███████████░░░░░░░░░` | 54.3% | 19 / 35 |
| ⌨️ Commands | `██░░░░░░░░░░░░░░░░░░` | 8.0% | 2 / 25 |
| ✉️ Plugin messaging¹ | `░░░░░░░░░░░░░░░░░░░░` | 0.0% | 0 / 22 |
| 📁 Other packages | `█░░░░░░░░░░░░░░░░░░░` | 3.0% | 20 / 657 |

The rows add up to 1478, not 1702: methods implemented only through a subtype are not credited to their area.

¹ `sendPluginMessage` and `PluginMessageListener` work; the report does not credit them to these interfaces.

<a id="paper-events"></a>

## ⚡ Events by family

| Area | Progress | % | Done / Total |
|---|---|---:|---:|
| 🐾 Entity | `███████████░░░░░░░░░` | 54.8% | 68 / 124 |
| 🧑 Player | `█████████████████░░░` | 83.9% | 99 / 118 |
| 🧊 Block | `█████████████████░░░` | 86.9% | 53 / 61 |
| 🎒 Inventory | `██████████████████░░` | 92.0% | 23 / 25 |
| 🌍 World and border | `████████████████░░░░` | 81.8% | 18 / 22 |
| 🖥️ Server | `██████████████████░░` | 90.0% | 18 / 20 |
| 🚤 Vehicle | `████████████████████` | 100.0% | 9 / 9 |
| 👤 Profile | `████████████████████` | 100.0% | 5 / 5 |
| ⚔️ Raid | `████████████████████` | 100.0% | 4 / 4 |
| 🖼️ Hanging | `████████████████████` | 100.0% | 3 / 3 |
| 🌦️ Weather | `████████████████████` | 100.0% | 3 / 3 |
| 🧭 Brigadier | `█████████████░░░░░░░` | 66.7% | 2 / 3 |
| 📡 Packet | `████████████████████` | 100.0% | 2 / 2 |
| ✨ Enchantment | `████████████████████` | 100.0% | 2 / 2 |
| ⌨️ Command | `████████████████████` | 100.0% | 1 / 1 |
| 📁 Other | `░░░░░░░░░░░░░░░░░░░░` | 0.0% | 0 / 1 |

<a id="target-plugins"></a>

## 🔌 Plugins

| Plugin | Status | In one line |
|---|:---:|---|
| Vault 1.7.3 | ✅ | Matches Paper |
| PlaceholderAPI 2.11.7 | ✅ | Matches Paper |
| EssentialsX + Spawn | 🟡 | The M3 command list, `/tpa`, `/nick`, `/balance`, `/pay`, `/invsee` and six sign types match; `/recipe` not run yet, offline statistics and some events missing |
| GriefPrevention 16.18.5 | 🟡 | Protection scenario matches |
| ChestShop 3.12.2 | 🟡 | Shop scenario with real trades matches |
| WorldGuard 7.0.12 | 🟡 | Scripted region run matches |
| WorldEdit 7.3.9 | 🟡 | Vanilla blocks match, `//regen` too (up to 400 chunks); not tried with a real client |
| FastAsyncWorldEdit 2.16.3 ➕ | ⬜ | Refused cleanly; needs the NMS adapter |
| SkinsRestorer 15.12.7 | 🟡 | Applies skins, 2 documented differences (offline) |
| ProtocolLib 5.3.0 | 🟡 | Listeners and rewrites match; no real NeoForge client yet |
| LuckPerms 5.5.106 ➕ | ✅ | 0 differences in the scripted run |
| Multiverse-Core 5.9.0 ➕ | 🟡 | Loads and lists worlds; cannot create or import them |

➕ not one of the nine target plugins.

<a id="next"></a>

## 🛠️ What is next

- [x] Portal and block growth events (ADR-064); a Multiverse portal comparison with Paper is still open
- [x] Projectile hit, bow and potion events (ADR-065)
- [x] 158 `Entity`, `LivingEntity`, `World` and particle methods (ADR-066)
- [x] Block entity data: spawners, skulls, banners, signs (ADR-063 Amendment A); command blocks, beacons, lecterns and jukeboxes are still open
- [ ] NMS: Paper-only members, packets and profiles
- [ ] Several players at once, long runs and heavy load on modpacks

<a id="known-differences"></a>

## ⚠️ Known differences

Every place where Eris knowingly behaves differently from Paper is written down:
[known differences](compatibility/known-differences.md), and per event and plugin in the pages below.
The most visible ones: legacy `Material` conversion is by name only, entities in a just force-loaded chunk appear a few ticks later (as on NeoForge), and `op` before a first join in offline mode keeps NeoForge behaviour.

<a id="details"></a>

## 📚 Details

| Page | What is inside |
|---|---|
| [🧱 Platform](compatibility/platform.md) | NeoForge mods, libraries, permissions, spark, infrastructure |
| [🧩 Paper API](compatibility/paper-api.md) | What works, history, milestones |
| [⚡ Events](compatibility/events.md) | Every fired event, hooks and differences |
| [🔌 Plugins](compatibility/plugins.md) | What was tested for each plugin |
| [🔩 Internals](compatibility/internals.md) | CraftBukkit, NMS, packets, plugin messaging, 26.1 |
| [⚠️ Known differences](compatibility/known-differences.md) | Where Eris differs from Paper, and open items |

## ✏️ Updating this file

Update it in the change that lands a milestone, a plugin or a compatibility check.

- **Here:** numbers, bars and **one short line per row**. No paragraphs.
- **In `docs/compatibility/`:** the long story (hooks, tests, differences).
- Numbers come from `./gradlew :versions:mc-1.21.1:paper:paperCoverageReport` (`api-coverage.txt`, `api-coverage-events.tsv`, `api-coverage-types.tsv`).
