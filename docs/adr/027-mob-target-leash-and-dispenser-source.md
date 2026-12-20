# ADR-027: Mob target, leash and the dispenser block source

- Status: Proposed
- Date: 2026-12-20
- Relates to: ADR-008 (hybrid events), ADR-009 (threading), ADR-022 (any-thread reads, zero-cost rule), ADR-025 (decisions 5 and 6, which this ADR settles), roadmap M4

## Context

ADR-025 left two items out: decision 5 (`Mob#getTarget`/`setTarget` and the leash members) and decision 6 (`BlockProjectileSource` for a projectile fired by a dispenser). Today `ErisMob` answers "no target, not leashed" and `ErisProjectile#getShooter` answers `null` for a dispenser's arrow.

Those answers are not neutral for protection plugins. Found with `javap -c -p` on GriefPrevention 16.18.5 (`local/cache/service-plugins`):

- `BlockEventHandler#onBlockIgnite`: when the igniting entity is a `Fireball` and `getShooter()` is a `BlockProjectileSource`, it compares the claim of the ignited block with the claim of the dispenser block and cancels a cross-claim ignition. With a `null` shooter the whole branch is skipped, so Eris is **more permissive than Paper**: a dispenser outside a claim can burn the inside of one with fire charges. `EntityEventHandler#isBlockSourceInClaim(ProjectileSource, Claim)` has the same `instanceof BlockProjectileSource` shape (its polarity was not traced).
- `Mob#getTarget` is called in `EntityDamageHandler#isHostile` and in `EntityEventHandler#handleEntityMeltPowderedSnow`. `isHostile` reads "a mob with a target is hostile" (offsets 124 to 166); with a constant `null` a hostile-acting neutral mob is treated as protected livestock, so Eris is **less permissive** than Paper there.
- GriefPrevention also listens to `EntityTargetEvent` and checks the reason `TEMPT` (`EntityEventHandler#onEntityTarget`) and `BlockDispenseEvent` (`BlockEventHandler#onDispense`, water and lava buckets). Eris fires neither; they are follow-ups (see "Not in this ADR").
- EssentialsX and EssentialsXSpawn 2.21.0 have **no** call site for `getTarget`, `setTarget`, `isLeashed`, `getLeashHolder`, `setLeashHolder`, `BlockProjectileSource`, `EntityTargetEvent`, `EntityUnleashEvent` or `BlockDispenseEvent` (same scan over every class of both jars). They need nothing here.
- WorldGuard is not in the local cache. [inferred, not read] Its `EventAbstractionListener` resolves a projectile's `BlockProjectileSource` for dispenser-originated events and it handles `EntityTargetEvent`; the first task of the M4 WorldGuard owner is to replace this tag with a read of the source, as the roadmap requires.

## Facts verified for this ADR

Sources: NeoForge 21.1.268 decompiled sources (`sourcesAndCompiledWithNeoForge` in the Gradle cache, Mojang names) and Paper 1.21.1 build 133 (`paper-1.21.1.jar`, `javap -c -p`).

**Vanilla and NeoForge**

1. `Mob` keeps `private LivingEntity target`; `getTarget()` returns it, `setTarget(LivingEntity)` is public. NeoForge patches `setTarget` to post `LivingChangeTargetEvent` (cancellable, `getNewAboutToBeSetTarget` is mutable, type `MOB_TARGET`) and to store `getNewAboutToBeSetTarget()` unless cancelled (`Mob.java` lines 242 to 247). So a mod can veto or redirect any `setTarget` call.
2. `getTarget()` is virtual: `Zoglin` overrides it (reads `getTargetFromBrain()`); `NeutralMob`, `Targeting` and `CrossbowAttackMob` declare it. A brain-driven mob that does not override it returns the `target` field, which its AI may never set. Paper calls the same method, so the answers agree.
3. `Leashable` is implemented by `Mob` and by `Boat` (grep over `net/minecraft`; `Entity#interact` and `Entity#tick` handle any `Leashable`). Public members: `isLeashed()`, `getLeashHolder()` (private static helper reads `LeashData`), `setLeashedTo(Entity, boolean broadcast)`, `dropLeash(boolean broadcast, boolean dropItem)`. A holder is any `Entity` (a player, a mob, a `LeashFenceKnotEntity`). `isLeashed` is false while `LeashData.delayedLeashInfo` is unresolved after a load (it resolves on the next `tickLeash`). No access transformer is needed.
4. `Projectile` has `ownerUUID` and `cachedOwner` (public through ADR-025's AT) and **no block or dispenser field**. In `ProjectileDispenseBehavior#execute`, the one site that spawns a dispensed projectile, `Level#addFreshEntity` is invoked with owner `net/minecraft/world/level/Level` (javap of the NeoForge-compiled class, offset 100, although `BlockSource#level()` returns `ServerLevel`). `DispenserBlock#registerProjectileBehavior` registers `ProjectileDispenseBehavior` for arrow, tipped arrow, spectral arrow, egg, snowball, experience bottle, splash and lingering potion, firework rocket, fire charge and wind charge (`DispenseItemBehavior` lines 73 to 83). `DispenserBlock.DISPENSER_REGISTRY` is a public mutable map.
5. NeoForge has **no dispenser event**: no class in `net/neoforged/neoforge/event` contains "Dispens".

**Paper 1.21.1 build 133**

6. `CraftMob#setTarget(LivingEntity)`: `checkState(!generation, "Cannot set target during world generation")`; `null` clears; an argument that is not a `CraftLivingEntity` is silently ignored; the call is `Mob.setTarget(handle, null, false)`. The `false` is `fireEvent`: in the patched `Mob#setTarget(LivingEntity, TargetReason, boolean)` the branch `iload_3; ifeq 169` jumps over the `EntityTargetLivingEntityEvent` straight to the `putfield`. **A plugin's `setTarget` fires no `EntityTargetEvent` on build 133.** ADR-025 decision 5 said it must; that premise was wrong.
7. `CraftMob#getTarget` returns the wrapper of `Mob#getTarget()` (or `null`). No guard.
8. `CraftMob` and `CraftBoat` implement `PaperLeashable`; `io.papermc.paper.entity.Leashable` is extended by Paper's `Mob` and `Boat`. For any other `LivingEntity`, `CraftLivingEntity` answers `isLeashed` false, `getLeashHolder` throws `IllegalStateException("Entity not leashed")` and `setLeashHolder` returns false.
9. `PaperLeashable#setLeashHolder(Entity)`: handle `generation` -> false; `null` -> `unleash()` (`isLeashed` false -> false, otherwise `dropLeash(true, false)` -> true); holder `isDead()` -> false; otherwise `unleash()`, then `setLeashedTo(holder, true)`, true. No check of `canBeLeashed`, holder type or distance. `getLeashHolder` is `checkState(isLeashed(), "Entity not leashed")` then the holder's wrapper. **No event fires on this path.** `EntityUnleashEvent` is posted only inside `Leashable#tickLeash` (`PLAYER_UNLEASH`/`HOLDER_GONE`) and `leashTooFarBehaviour` (`DISTANCE`).
10. `ProjectileDispenseBehavior#execute` posts `BlockDispenseEvent` (and may re-dispatch a modified item), then calls `asProjectile`, `shoot` and, **before** `addFreshEntity`, `projectile.projectileSource = new CraftBlockProjectileSource(blockSource.blockEntity())` (offsets 281 to 292). Scanning every `.class` under `net/minecraft` and `org/bukkit/craftbukkit` for `CraftBlockProjectileSource`: the only users are `ProjectileDispenseBehavior`, `CraftDispenser` (`launchProjectile`) and the class itself. So this is the only site; a modded `DispenseItemBehavior` that is not a `ProjectileDispenseBehavior` gets no block source on Paper either.
11. `Projectile#projectileSource` is written in `refreshProjectileSource` (from a living owner) and cleared in `setOwner`; it is **not** written by the save path, so a dispenser source does not survive a chunk reload. `ownerUUID` stays `null` for a dispensed projectile.
12. `TemptGoal` posts `EntityTargetLivingEntityEvent` with reason `TEMPT` directly (offsets 56 to 85): at least this `EntityTargetEvent` reason is produced inside a goal, not in `Mob#setTarget` (other goals were not scanned).

## Options

**Target and leash write side**

1. *Call the public game methods* (`Mob#setTarget`, `Leashable#setLeashedTo`/`dropLeash`), no Mixin, no AT.
2. Widen `Mob.target` with an access transformer and write the field. Rejected: it bypasses `LivingChangeTargetEvent`, so a mod that vetoes or redirects targets (and every mod that observes them) would not see a plugin's change. Mod stability comes first.

**Dispenser block source**

A. *MixinExtras `@WrapOperation` on the `Level#addFreshEntity` call inside `ProjectileDispenseBehavior#execute`.* The wrapper records the dispenser position for the entity, then calls the original with the original arguments. Never `@Redirect`/`@Overwrite`.
B. A NeoForge event. Rejected: none exists (fact 5).
C. `EntityJoinLevelEvent` heuristic: when a `Projectile` joins with no owner, reverse the dispense position to find the dispenser. Rejected: mod `PositionFunction`s vary, two adjacent dispensers are ambiguous, and other ownerless projectiles (spawned by commands or mods) would be mislabelled.
D. Replace every `DISPENSER_REGISTRY` entry with a decorator that sets a scope and tag the projectile from `EntityJoinLevelEvent`. No Mixin, but it changes the identity of about seventy behaviours that mods read and cast (`instanceof ProjectileDispenseBehavior`), any later `registerBehavior` call silently drops it, and it needs a second pass after all mods registered. Rejected on mod stability (priority 1).

## Decision

### 1. ADR-025 decisions 5 and 6 are replaced by this ADR

The target, leash and dispenser members are specified below. The premise that `setTarget` and leash writes fire events is withdrawn (facts 6 and 9): the **API write side is event-free on Paper**, so it needs no hook and no suppression state. ADR-025 gets a one-line pointer.

### 2. Target (`LivingEntityBridge`)

| Member | Meaning |
|---|---|
| `@AnyThread Optional<UUID> targetUuid()` | the virtual `Mob#getTarget()`; empty when none or the entity is not a `Mob`. Racy plain-field read (ADR-009 rule 1) |
| `@MainThread void setTarget(UUID target)` | `null` clears. Resolves the UUID to a live `LivingEntity` in any loaded level (Paper accepts any living wrapper, players included); an unresolvable UUID is a no-op. Calls `Mob#setTarget(LivingEntity)`, so `LivingChangeTargetEvent` runs and a mod may cancel or redirect. A no-op for a non-`Mob` |

The binding resolves the UUID on demand like the shooter (ADR-025 decision 1): the live wrapper on the server thread, the entity mirror off-thread, `null` when unresolvable. Off the server thread `setTarget` is a void unguarded mutation: queued to the next tick with one WARN per plugin and method (ADR-009 decision 2, class 3).  Paper's early exit for an unchanged target (`getTarget() == target`) is not needed: vanilla `Mob#setTarget` has none, and posting the mod event for an unchanged target is harmless.

Known differences from Paper: a mod may veto or redirect a plugin's `setTarget` (fact 1); Paper's "Cannot set target during world generation" check has no Eris counterpart (the `generation` flag is a Paper patch); a brain-driven mob may ignore the target field (fact 2, same as Paper).

### 3. Leash (`EntityBridge`, because `Boat` is `Leashable`)

| Member | Meaning |
|---|---|
| `@AnyThread boolean leashed()` | `Leashable#isLeashed`; `false` when the entity is not `Leashable` (so mod entities that implement the vanilla interface are covered by `instanceof Leashable`) |
| `@AnyThread Optional<UUID> leashHolderUuid()` | the UUID of `Leashable#getLeashHolder()`; for a fence the UUID of its `LeashFenceKnotEntity`. Empty when not leashed or not `Leashable` |
| `@MainThread boolean setLeashHolder(UUID holder)` | exactly `PaperLeashable#setLeashHolder` (fact 9): not `Leashable` -> `false`; `null` -> `dropLeash(true, false)` when leashed, result = was leashed; an unresolved or dead holder -> `false`; otherwise unleash silently, then `setLeashedTo(holder, true)` and `true`. No `canBeLeashed` check, as Paper |

The Paper binding mirrors the API shape of fact 8: `Mob` (and `Boat`, when its wrapper exists) read from the bridge; every other `LivingEntity` keeps `false` / `IllegalStateException("Entity not leashed")` / `false`. `getLeashHolder` is `checkState(leashed)` then the holder wrapper. Off the server thread the reads are racy snapshots; `setLeashHolder` returns a value and is **never queued**: it throws (ADR-009 decision 2, class 3), using the platform's `Asynchronous <operation>!` form (Paper has no guard here, so there is no Paper text to copy).

### 4. Events

Nothing in sections 2 and 3 posts a Bukkit event, as on Paper. The game-originated events are separate hook tracks, not part of this contract: `EntityTargetEvent` (reasons come from the AI goals, fact 12; NeoForge's `LivingChangeTargetEvent` carries only `MOB_TARGET`, so it cannot supply `TEMPT`, `CLOSEST_PLAYER`, ... by itself), `EntityUnleashEvent`, `PlayerLeashEntityEvent`, `PlayerUnleashEntityEvent`. **Forward rule:** whichever hook later maps `LivingChangeTargetEvent` to `EntityTargetEvent` must be suppressed while the bridge's `setTarget` runs (a main-thread flag around the call, the pattern of ADR-009 decision 6), or a plugin's own `setTarget` would fire an event Paper does not fire.

### 5. Dispenser block source (option A)

- **Contract.** `EntityBridge#shooterBlock()` returns `Optional<BlockRef>`, `@AnyThread`, racy snapshot; empty for a non-projectile and for a projectile whose owner is an entity. New record in `bridge-api`: `BlockRef(String worldKey, BlockCoord pos)` (no Minecraft types; `BlockCoord` already exists). `setShooter(UUID)` (ADR-025) also clears the block entry, as Paper's `setOwner` clears `projectileSource` (fact 11).
- **Binding.** `ErisProjectile#getShooter` order: an explicit `source` set by a plugin, then the entity of `shooterUuid`, then a new `ErisBlockProjectileSource` built from `shooterBlock()`. Its `getBlock()` is `world.getBlockAt(pos)` (Paper's answer is the block at the dispenser position even if it was broken since). `launchProjectile` throws `UnsupportedOperationException` with a clear message in this slice (GriefPrevention calls only `getBlock`); `ProjectileSource` identity is not promised across wrapper lifetimes.
- **Platform.** One Mixin, `ProjectileDispenseBehaviorMixin`, `@WrapOperation` on the `Level#addFreshEntity` call of `execute` (MixinExtras, explicit `priority`, `require = 1`, `MixinAudit` entry and a GameTest, ADR section 8.3). It reads the `BlockSource` argument with `@Local(argsOnly = true)`, and when `DispenserMixinSupport.handler()` is non-null records the dispenser position (`BlockSource#pos`, level key) for the projectile in `DispenserSources`, then calls `original.call(...)` unchanged and returns its result. The store is a synchronized `WeakHashMap<Entity, BlockRef>`: no field is added to `Projectile`, nothing is persisted (fact 11), the entry dies with the entity. The handler is installed when the first plugin is enabled and removed at stop (the `PlatformHooks.STOP_LOOP` pattern of ADR-008 section 8.3); it is not an event subscription because `getShooter` has no subscriber to count.
- **Mods.** A mod's `DispenseItemBehavior` that is not a `ProjectileDispenseBehavior`, or that overrides `execute` without calling `super`, gets no block source, as on Paper. A subclass that calls `super.execute` is covered.
- **Why not earlier.** Option A is the first Eris Mixin on a vanilla projectile path, which is why it needed this review instead of an amendment to ADR-025.

### 6. No-plugin parity and cost

- Target and leash: no Mixin, no AT, no listener. The members run only when a plugin calls them (ADR-022 zero-cost rule); with no plugin nothing changes.
- Dispenser Mixin: with no plugins the handler is `null` and the wrapper is one volatile read plus the original call, zero allocation. A dispense happens once per redstone pulse, not per tick, and not on the AI path. With plugins: one `BlockRef` and one synchronized map put per dispensed projectile.
- Budget and proof. `benchmarks` is profile `CORE` (`bridge-api` and `plugin-runtime` only) and cannot host a Mixin on vanilla code, so no JMH number is promised. Acceptance is: the wrapper's no-handler path allocates nothing and reads one volatile (code review), a GameTest asserts `MixinAudit.isApplied("ProjectileDispenseBehaviorMixin")`, and a GameTest dispenses an arrow and a fire charge with and without a handler and checks the projectile is identical apart from the recorded entry.

## Consequences

- `bridge-api`: `LivingEntityBridge` gains `targetUuid`, `setTarget`; `EntityBridge` gains `leashed`, `leashHolderUuid`, `setLeashHolder`, `shooterBlock`; new record `BlockRef`. `ThreadContractTest` discovers them (rules: `set*` is `@MainThread`, reads are `@AnyThread`). Per CLAUDE.md these contract changes are architect-reviewed before implementation; this ADR is that review.
- `versions/mc-1.21.1/platform`: `McEntity`/`McLivingEntity` members (public vanilla API only), `DispenserMixinSupport`, `DispenserSources`, `ProjectileDispenseBehaviorMixin` plus `eris.mixins.json` and `MixinAudit` entries.
- `versions/mc-1.21.1/paper`: `ErisMob` (target, leash), `ErisProjectile` (block source), `ErisBlockProjectileSource`; `ErisObjects` keeps the Paper `Boat`/`LeashHitch` choices for later.
- `ARCHITECTURE.md` section 8.3 lists the Mixins by name; on acceptance add the dispenser Mixin there. `PROGRESS.md` and the roadmap lose the "answered none" and "deferred" notes.
- Tests: a `ProtectionDifferentialTest` step with a mob that has a target (GriefPrevention `isHostile`) and a dispenser-fired fire charge across a claim border, both compared with Paper build 133; a unit test for `PaperLeashable` parity over a fake bridge (null holder, dead holder, non-leashable).
- Known differences from Paper once implemented: a mod can veto a plugin's `setTarget`; no worldgen guard; `launchProjectile` of the block source is unsupported; a projectile that changes dimension (new game object) loses its block source [inferred; Paper's field is also per object].

## Not in this ADR

- `EntityTargetEvent` and its reasons (GriefPrevention's `TEMPT` rule; `TemptGoal` is a per-tick goal, so a hook there needs its own cost analysis), `EntityUnleashEvent`, `PlayerLeashEntityEvent`.
- `BlockDispenseEvent` (GriefPrevention's `onDispense`, WorldGuard [inferred]): Paper fires it at the same site as the source assignment (fact 10), so the follow-up should reuse this Mixin target family and `DispenserMixinSupport`.
- The `LeashHitch` wrapper and the `minecraft:leash_knot` key mapping; an `ErisBoat`.

## Open questions for the owner

1. Is a first Mixin on a vanilla projectile path (option A) acceptable, given that option D avoids it at a mod-stability cost and option C is unreliable? Recommendation: A.
2. `setTarget` honours a mod's `LivingChangeTargetEvent` veto (recommended, mod stability) instead of forcing the field. Confirm this known difference.
3. An unresolvable target UUID is a no-op. Paper has no such state (its wrapper always holds a live handle); `setShooter` clears on an unknown UUID. Keep the difference?
4. A leash fence knot: ship the holder as a plain entity wrapper now (recommended) or add `LeashHitch` in the same slice.
5. Should `BlockDispenseEvent` be scheduled together with the dispenser Mixin to avoid touching `ProjectileDispenseBehavior#execute` twice?

## To verify at implementation

- Scan the target pack (ATM10, 468 mods, as ADR-022 did for `TrackedEntity`) for Mixins that target `ProjectileDispenseBehavior#execute` or its `addFreshEntity` call; chaining is expected with `@WrapOperation` but is not proven.
- `Bukkit#isDead` semantics for the holder check (read `CraftEntity#isDead` and `CraftLivingEntity#isDead` with `javap` on build 133 before coding; not read for this ADR).
- Whether `Level#addFreshEntity` is still reached through the `Level` owner after NeoForge's runtime remapping (the Mixin refmap is generated as for the existing Mixins).
- The `GameTest` for off-thread `setTarget` queuing and `setLeashHolder` throwing.
