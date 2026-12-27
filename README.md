<div align="center">

# 🌌 Eris

**One server jar. NeoForge mods and Paper plugins, together.**

![Java](https://img.shields.io/badge/Java-21-f89820?style=for-the-badge&logo=openjdk&logoColor=white)
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-3c8527?style=for-the-badge)
![NeoForge](https://img.shields.io/badge/NeoForge-21.1.268-e04e14?style=for-the-badge)
![Paper API](https://img.shields.io/badge/Paper_API-1.21.1-2f6fd6?style=for-the-badge)
![version](https://img.shields.io/badge/version-0.1.0--SNAPSHOT-7b42bc?style=for-the-badge)
![status](https://img.shields.io/badge/status-pre--alpha-d9534f?style=for-the-badge)
![license](https://img.shields.io/badge/license-GPL--3.0-lightgrey?style=for-the-badge)
[![CI](https://img.shields.io/github/actions/workflow/status/BrunoMoraes-Z/Eris/ci.yml?branch=main&style=for-the-badge&label=CI&logo=githubactions&logoColor=white)](https://github.com/BrunoMoraes-Z/Eris/actions/workflows/ci.yml)

[📊 Progress](docs/PROGRESS.md) · [🗺️ Roadmap](docs/PLUGIN-ROADMAP.md) · [🏛️ Architecture](docs/ARCHITECTURE.md) · [📚 Decisions](docs/adr/README.md)

</div>

Eris is a **hybrid Minecraft server distribution**, in the lineage of MCPC+, Thermos, Crucible, Magma, Mohist, Youer and Arclight.

> [!WARNING]
> Pre-alpha. Not production-ready.

## ✨ Priorities

| | Priority | What it means |
|:---:|---|---|
| 🛡️ | **Mod stability** | Without plugins, Eris behaves like official NeoForge: same behaviour, no new warnings, same tick cost |
| ⚡ | **Performance** | Zero-cost hooks when no plugin listens; budgets enforced by tests |
| 🔌 | **Plugin compatibility** | The public Paper API first, then CraftBukkit and NMS for the plugins that need them |
| 🚀 | **Fast ports** | Everything version-specific lives in `versions/mc-<version>/` |

## 📊 Where we are

| What | Progress | % | ✅ Done | 🎯 Total | ⏳ Left |
|---|---|---:|---:|---:|---:|
| 🧩 API methods | `██████░░░░░░░░░░░░░░` | **29.8%** | 1401 | 4696 | 3295 |
| ⚡ Events | `██████░░░░░░░░░░░░░░` | **28.8%** | 116 | 403 | 287 |
| 📦 API types with any implementation | `██░░░░░░░░░░░░░░░░░░` | **10.0%** | 72 | 721 | 649 |
| 🔭 API types a plugin can reach today | `███████░░░░░░░░░░░░░` | **35.1%** | 253 | 721 | 468 |
| 🎯 Target plugins matching Paper | `████░░░░░░░░░░░░░░░░` | **22.2%** | 2 | 9 | 7 |
| 🔧 CraftBukkit classes present by name | `█░░░░░░░░░░░░░░░░░░░` | **3.8%** | 30 | 784 | 754 |

## 🧭 Where we are going

| Goal | Status | Where it stands |
|---|:---:|---|
| 🧱 NeoForge mods behave as on official NeoForge | 🟡 | Verified up to the 468-mod ATM10 pack; heavy load and long runs open |
| 🪣 Bukkit API | 🟡 | 31.4% of the methods |
| 📜 Paper API | 🟡 | 29.8% of the whole API, 28.8% of the events |
| 🚰 Spigot API | 🟡 | 35 of 37 methods; `getPing`, `respawn` and `PlayerSpawnLocationEvent` open |
| 🔧 CraftBukkit layer | 🟡 | 30 of 784 class names |
| 🧬 NMS (`net.minecraft`) access | 🟡 | Per-plugin grant done; Paper-only members and the Spigot remapper in progress |
| 📡 Packets (ProtocolLib) | 🟡 | Works in tests; no real NeoForge client yet |
| 📚 Plugin libraries and JDBC drivers | ✅ | Same as Paper in differential tests |
| 🔐 Permissions across plugins and mods | 🟡 | Works; Maven release and provider order open |
| 📈 spark profiler | ✅ | Bundled |
| 🚀 Minecraft 26.1 | ⬜ | Not started |

✅ done · 🟡 in progress · ⬜ not started

Areas, event families and plugins: **[progress dashboard](docs/PROGRESS.md)**.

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

## 🚀 Quick start

```bash
./gradlew build                        # needs JDK 21
mkdir server && cp distribution/build/libs/eris-1.21.1-*.jar server/ && cd server
java -jar eris-1.21.1-*.jar nogui      # first run downloads, installs and stops at the EULA
# read and accept the Minecraft EULA in eula.txt, then:
java -Xmx8G -jar eris-1.21.1-*.jar nogui
```

| Do this | How |
|---|---|
| 🔌 Add Paper plugins | Drop them into `plugins/` |
| 🧱 Add NeoForge mods | Drop them into `mods/` |
| ⌨️ Check the server | `eris version`, `eris status`, `eris plugins` |

> [!IMPORTANT]
> Updating a server? Back up `plugins/` and `.eris/material-names.tsv` first. Mod items now have their own `Material` constants, so a config that lists `STRUCTURE_VOID` for "any mod item" no longer matches them.

## 🎯 Target versions

| | |
|---|---|
| Minecraft | 1.21.1 (next: 26.1) |
| Loader | NeoForge 21.1.x, pinned per release |
| Plugins | Paper API 1.21.1 |
| Java | 21 |

## 📚 Documentation

| Document | For |
|---|---|
| [📊 Compatibility progress](docs/PROGRESS.md) | What works today and what is left |
| [🗺️ Plugin roadmap](docs/PLUGIN-ROADMAP.md) | Paper API, CraftBukkit and NMS plans |
| [🔐 Writing a permission mod](docs/PERMISSION-MODS.md) | Mod authors |
| [🏛️ Architecture](docs/ARCHITECTURE.md) | The source of truth |
| [📝 Decision records](docs/adr/README.md) | Why things are the way they are |
| [🔁 Porting guide](docs/PORTING.md) | New game versions |
| [🤖 Contributor and agent rules](CLAUDE.md) | Working on Eris |

## ⚖️ Legal

Eris is licensed under the [GNU General Public License v3.0](LICENSE).

Eris does not contain or redistribute Minecraft. The server jar downloads the official Minecraft server and NeoForge from their official sources on first start, and you must accept the [Minecraft EULA](https://aka.ms/MinecraftEULA) yourself. Eris is not affiliated with Mojang, Microsoft, NeoForged or PaperMC.

## 🗃️ Server files Eris owns

- `eris.toml`: every Eris setting, written with a comment above each key on the first start (ADR-032).
- `eris.toml.lock`: an empty file Eris locks while it edits `eris.toml`, so two writers never lose each other's change. Leave it in place; it is safe to ignore in version control.
