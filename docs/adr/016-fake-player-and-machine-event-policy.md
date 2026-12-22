# ADR-016: Plugin control over events caused by fake players and mod machines

- Status: superseded by [ADR-040](040-mod-machines-in-protected-land.md) (owner decision 2026-12-22). The policy API below was never built
- Date: 2026-12-19
- Relates to: ADR-008 (hybrid event semantics), roadmap M4

## Context

Mods act through fake players (deployers, quarries, auto-miners) and machines. User requirement: a plugin must be able to decide whether it receives, and whether it allows, events caused by them (example: GriefPrevention deciding whether a Create deployer may break blocks in a claim). Safe default, and zero cost when no plugin listens.

NeoForge exposes a `FakePlayer` class and fake-player-aware events (**[inferred]**: `net.neoforged.neoforge.common.util.FakePlayer`; confirm at source before implementing the detector).

## Options

1. Always fire as normal player events (machines break claims or are blocked unpredictably; Paper has no such concept).
2. Never fire (protection plugins are bypassed).
3. **Fire only according to a policy plugins can set** (chosen).

## Decision

1. `bridge-api` hooks carry an `ActorInfo` record: `kind` (`PLAYER`, `FAKE_PLAYER`, `MACHINE`, `UNKNOWN`), `modId` (nullable), `ownerUuid` (nullable, the placing/owning player when the mod provides it). The platform fills it only when a hook has subscribers (zero cost otherwise).
2. **Eris API** (in the Paper binding, visible to plugins as `dev.brms.eris.api.ActorPolicies`, registered via `ServicesManager`): a plugin registers an `ActorPolicy` with `ActorDecision decide(ActorInfo, EventKind)` returning `SKIP` (do not fire Bukkit events, vanilla/NeoForge behaviour unchanged), `FIRE` (fire as an event whose actor is a marked fake `Player` wrapper), `ALLOW` (skip and mark permitted) or `DENY` (cancel the mod action without firing).
3. **Safe default** (no policy registered): `SKIP`, the machine path stays as official NeoForge (mod stability first, ADR-008 rule that Eris equals NeoForge without plugin influence). `eris.toml` may override per mod id: `[actors."create"] default = "fire" | "skip" | "deny"`.
4. Bukkit events fired for fake actors expose `Player#getUniqueId` of the fake profile and implement the marker interface `dev.brms.eris.api.FakeActor` (owner and mod id readable); plain `instanceof Player` plugins keep working.
5. Policy evaluation runs only on a detected non-`PLAYER` actor and only if the event's hook has subscribers; it is a single volatile read plus one interface call, no allocation on the default path.
6. Ordering with other mods: same bus priority as ADR-008; policies run before event creation, so a `DENY` never reaches mod listeners (documented).

## Consequences

- Protection plugins can opt in for machines through one API; unaware plugins see the default.
- Differential tests against Paper cannot cover this (Paper has no mods): tested with a fixture mod plus fixture plugin in `testkit`.
- Needs detection via the public `FakePlayer`, with unknown machines classified `UNKNOWN` and handled by the mod-id default.
