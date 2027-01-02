# Eris

A **hybrid** Minecraft server distribution: a single server jar that runs NeoForge 1.21.1 mods and Paper plugins together, in the lineage of MCPC+, Thermos, Crucible, Magma, Mohist, Youer and Arclight. It is neither a launcher nor an ordinary mod. Source of truth: `docs/ARCHITECTURE.md`; read it before any structural change.

## Priorities
Mod stability > performance > plugin compatibility. Without plugins, Eris behaves like official NeoForge: same game behaviour, no new warnings or errors, same tick cost. The bundled spark profiler (ADR-021) is the one exception: with `[spark] enabled = false` Eris matches official NeoForge exactly, and with it on Eris matches official NeoForge running the same pinned spark jar in `mods/`. Eris's own injections (Mixins, access transformers, listeners) stay installed with or without plugins, so there is one code path, but with no plugins they must not change behaviour and must exit early.

## Quick rules
- Everything written into the project is in English: code comments, Javadoc, README, docs, ADRs, commit messages, PR descriptions, log and error messages.
- NeoForge only, exact version pinned per release. Plugins: public Paper API, implemented from scratch (no NMS/CraftBukkit).
- Injection through Mixin; no source patches and no Mojang code in the jar.
- NeoForge runs in the bootstrap's JVM and process; only the installer runs once in a short-lived child process (ADR-002). Licence GPL-3.0 (ADR-001).
- No reflection or `Unsafe` on ModLauncher, FML, Mixin, Brigadier or `JarContents` internals. The boot-layer graft is the only internal access and lives in one class in `versions/*/boot`. Calling the public `BootstrapLauncher.main` through a public `MethodHandle` (it is not on the compile path) is allowed.
- groupId `dev.brms`, package `dev.brms.eris.*`. Java 21, no preview features. No Lombok.
- Minecraft only in `versions/*/platform`; NeoForge boot mechanism only in `versions/*/boot`; Paper API only in `versions/*/paper` and `test-plugins`. `bootstrap*`, `bridge-api`, `plugin-runtime` and `eris-meta` import none of them.
- Mixins: NeoForge event first, then MixinExtras; never `@Overwrite`/`@Redirect`; explicit `priority`; every hook exits early when there are no plugins.
- Third-party behaviour (flags, endpoints, signatures) is verified at the source, never from memory.
- Changes to `bridge-api`, bootstrap ports or `ReleaseManifest` go through the `eris-architect` agent.

## Agents (`.claude/agents/`)
- `eris-architect`: phases, ADRs, contracts, dependency rules.
- `server-loader-engineer`: `bootstrap-core`, `bootstrap`, `versions/*/boot`, `distribution`, `eris-meta`.
- `neoforge-platform-engineer`: `versions/*/platform` (Mixins, events, mod compatibility).
- `paper-plugin-engineer`: `plugin-runtime`, `versions/*/paper`, `test-plugins`.
- `mc-internals-investigator`: read-only research on MC/NeoForge/Paper and the reference projects.
- `stability-perf-engineer`: `testkit`, `benchmarks`, parity, stress, crash reports.
- `eris-compat-tester`: tries a build as a server owner and a player would, against Paper or official NeoForge; reports, does not fix.
- `eris-reviewer`: independent validation of finished work before it is committed.

Model policy: engineers (`*-engineer`) and `eris-compat-tester` run on **Sonnet**; `eris-architect`, `mc-internals-investigator` and `eris-reviewer` run on **Opus** for design, research, validation and complex debugging.

## Workflow
1. The coordinator splits a phase into tracks (with `eris-architect` when contracts are involved).
2. Each track goes to its engineer agent; independent tracks run in parallel.
3. `eris-reviewer` validates each track: build, tests, rules. Findings go back to the engineer until approved.
4. Commit per approved track. Commit messages in English, imperative mood, without any session links.

## Test scope
Run what the change can break, not everything (areas and commands: `docs/TESTING.md`). Tests are grouped by area; a scope is the changed area plus the areas around it (item spawning means items, entities and whatever consumes them, such as inventories and hoppers).
- While developing and fixing review findings: the GameTests of the changed area and only the system tests that exercise the change (`-Peris.differentials`). After a failure, rerun only the failing class.
- At most two Gradle test runs at a time per machine, the second only with about 11 GB of memory free and never in the same worktree; queue the others. Measurements (MSPT, time) run alone.
- Review: read the diff and attack it with targeted probes; do not repeat a run that already passed on the same commit.
- Before main, once, on the final commit: build, then the GameTests of the scope and the Paper differentials that exercise the change (never a whole area of system tests); `MixinAuditTest` only when hooks or Mixins change. No `*ParityTest` and no test pack per delivery.
- Full regression (every GameTest, system test, the parity tests and the test pack): once a day, at the end of the day (around midnight), on main. Failures are recorded and queued for a fix; changes are not reverted.
- Only item or data loss, crashes, hangs and broken mods block a merge in review; other findings become tasks. Keep tracks small.

## Test modpack
Every test with real mods runs on the pack of `testkit/testpack` (76 mods); the full ATM10 comes back at a much later stage.

## Definition of done
Unit and contract tests green, architecture rules green, the phase's system test green, performance budget met, docs/ADRs updated.
