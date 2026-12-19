# Baseline

Measured by `./gradlew :testkit:perfTest -Deris.perf.runs=5` (`PerfBaselineTest`). Re-measure on the same machine before comparing any later number; a number without its baseline means nothing.

## Setup

| Item | Value |
|---|---|
| Date | 2026-12-19 |
| Machine | AMD Ryzen 7 7800X3D (8 cores, 16 threads), 31 GB RAM, Windows 11 Pro |
| JDK | Oracle HotSpot 21.0.5+9-LTS, `-Xms3G -Xmx3G` for every boot |
| Server | NeoForge 21.1.268, Minecraft 1.21.1, `online-mode=false`, `view-distance=6`, `simulation-distance=4`, seed `eris-test` |
| Mods | the 23 jars of `testkit/src/main/resources/fixtures/stress-mods.tsv` (16 mods plus 7 required libraries; list below) |
| Eris | `0.1.0-SNAPSHOT`, platform loaded, no plugins (none exist yet) |
| Official | `java @user_jvm_args.txt @libraries/.../win_args.txt nogui` from the same installed runtime |
| Runs | 5 per mode, interleaved (the order alternates each round), same directory, one warm-up boot before measuring |
| Boot time | process start to the `Done (...)! For help` line, wall clock (includes JVM start and the Eris bootstrap) |
| Idle MSPT | after 20 s settle, 5 samples 4 s apart of the overall `ms/tick` of `neoforge tps`, averaged per run |

## Result

Mean +/- sample standard deviation over the 5 runs (min, max).

| Metric | Official NeoForge | Eris | Difference |
|---|---|---|---|
| Boot (s) | 22.606 +/- 0.334 (22.233 - 22.904) | 22.457 +/- 0.275 (22.021 - 22.762) | -0.15 s (budget: at most +2 s) |
| Idle MSPT (ms) | 0.190 +/- 0.038 (0.122 - 0.213) | 0.206 +/- 0.006 (0.198 - 0.213) | +0.016 ms (within noise; budget: noise or 1 %) |

Raw per-run values (boot s, MSPT ms):

- Official: (22.780, 0.213) (22.857, 0.204) (22.904, 0.122) (22.254, 0.206) (22.233, 0.203)
- Eris: (22.412, 0.205) (22.021, 0.198) (22.576, 0.210) (22.516, 0.205) (22.762, 0.213)

Reading the numbers:

- Boot: Eris is not slower; the difference is smaller than one standard deviation. The in-process launch adds no measurable cost on top of the official launch.
- MSPT: the server is idle, so the value is about 0.2 ms and dominated by the mods' own ticking. One official run (0.122 ms) is an outlier that widens its spread; without it both modes agree to 0.01 ms. This test cannot see a per-tick cost that appears only with players or plugins; those need their own scenarios (JMH `-prof gc` for hot paths, a bot-driven load run) in later phases.
- The directory was warmed up in Eris mode, so the official runs load a world that remembers the `eris` mod and log one extra NeoForge WARN about it. This does not affect timing.

## Gate

`PerfBaselineTest` asserts the coarse budget of ARCHITECTURE section 10 only: boot difference at most +2 s, and Eris MSPT at most official MSPT plus the larger of two standard errors of the difference and 1 %. Tighter gates wait for JMH and loaded-server scenarios.

## Stress set

Mods (Modrinth, NeoForge 1.21.1, latest release at pin time): Mekanism, Applied Energistics 2, Create, Farmer's Delight, Biomes O' Plenty, Waystones, Sophisticated Backpacks, Ars Nouveau, Terralith, Tectonic, Architectury API, Cloth Config, Curios, GeckoLib, Supplementaries, Refined Storage.

Libraries they require, pinned so the set resolves: GuideME, GlitchCore, TerraBlender, Balm, Sophisticated Core, Lithostitched, Moonlight Lib.

Botania has no NeoForge 1.21.1 file on Modrinth and the Immersive Engineering slug did not resolve there, so neither is in the set. File URLs and SHA-512 are pinned in the fixture file; jars are downloaded into `local/systemtest/cache/mods` and never committed.
