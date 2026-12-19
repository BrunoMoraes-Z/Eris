# Eris

Eris is a **hybrid Minecraft server distribution**: one server jar that runs **NeoForge mods** and **Paper plugins** together, in the lineage of MCPC+, Thermos, Crucible, Magma, Mohist, Youer and Arclight.

```
java -Xmx8G -jar eris-1.21.1-<version>.jar nogui
```

> **Status:** pre-alpha. Stage 1 (phases F0–F4) is implemented: the single jar prepares and starts NeoForge 1.21.1 in-process with the Eris platform, and loads basic Paper plugins. Parity with official NeoForge is verified by `:testkit:systemTest`, including an opt-in run on the real ATM10 server pack (boot and idle MSPT within the budget, 10 minute soak, plus a plugin; see `docs/BASELINE.md`). Performance budgets (zero allocation on idle hot paths, boot and idle MSPT against official NeoForge) are gated nightly (`.github/workflows/nightly.yml`, `:benchmarks:allocationGate`, `:testkit:perfTest`). Not production-ready.

## Try it (development)

```
./gradlew build
mkdir server && cp distribution/build/libs/eris-1.21.1-*.jar server/ && cd server
java -jar eris-1.21.1-*.jar nogui      # first start downloads, installs and stops at the EULA
# read and accept the Minecraft EULA in eula.txt, then start again
java -jar eris-1.21.1-*.jar nogui
```

Drop Paper plugins (public API only) into `plugins/`. Console commands: `eris version`, `eris status`, `eris plugins`.

## Goals

- **Mod stability first.** Without plugins, an Eris server behaves like official NeoForge, in logs and in tick cost.
- **Performance.** Zero-cost hooks when no plugin is listening; budgets enforced by tests.
- **Paper plugins** through a from-scratch implementation of the public Paper API (no CraftBukkit, no NMS).
- **Fast ports** to new game versions: everything version-specific lives in `versions/mc-<version>/`.

## Target

| | |
|---|---|
| Minecraft | 1.21.1 (next: 26.1) |
| Loader | NeoForge 21.1.x, pinned per release |
| Plugins | Paper API 1.21.1 |
| Java | 21 |

## Documentation

- [Architecture](docs/ARCHITECTURE.md): the source of truth.
- [Architecture decision records](docs/adr/README.md).
- [Porting guide](docs/PORTING.md).
- [Contributor and agent rules](CLAUDE.md).

## Building

Requires JDK 21 (the Gradle wrapper downloads Gradle itself):

```
./gradlew build
```

## Legal

Eris is licensed under the [GNU General Public License v3.0](LICENSE).

Eris does not contain or redistribute Minecraft. The server jar downloads the official Minecraft server and NeoForge from their official sources on first start, and you must accept the [Minecraft EULA](https://aka.ms/MinecraftEULA) yourself. Eris is not affiliated with Mojang, Microsoft, NeoForged or PaperMC.
