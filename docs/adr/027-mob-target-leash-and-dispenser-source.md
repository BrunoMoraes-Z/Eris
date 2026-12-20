# ADR-027: Mob target, leash and the dispenser block source

- Status: Accepted (owner answers folded in 2026-12-20)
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

13. `CraftMob#setTarget` has **no liveness, removal or world check**: after the `generation` check it passes the handle of any `CraftLivingEntity` straight to `Mob#setTarget(handle, null, false)` (a dead, removed or other-world entity is stored as is; vanilla goals drop it on a later tick). A non-`CraftLivingEntity` argument is ignored. The patched `Mob#setTarget` returns early when `getTarget() == target`, before the `fireEvent` test (offsets 0 to 9). A `Mob` handle is not required to be alive for the call.
14. `CraftLivingEntity#setAI(b)` is `if (handle instanceof Mob) mob.setNoAi(!b)`; `hasAI()` is `handle instanceof Mob && !mob.isNoAi()` (false for every non-`Mob`, an armor stand included). Neither is guarded against other threads. `CraftEntity#isDead` is `!handle.isAlive()`; `CraftLivingEntity` does not override it.
15. `BlockDispenseEvent` on build 133 is fired from **three families**, not one site (scan of every class under `net/minecraft`: only these reference it or `CraftEventFactory#handleBlockDispenseEvent`):
    - `ProjectileDispenseBehavior#execute`: item `copyWithCount(1)`, velocity = the facing step vector. Cancelled: returns the stack unchanged. Item changed (`!getItem().equals(original clone)`): the behaviour of the new item is looked up in `DISPENSER_REGISTRY` and, when it is neither `NOOP` nor this one, it dispenses the new stack and `execute` returns. Otherwise the projectile is built from the event's item and `shoot` takes the event's velocity (power and uncertainty stay from the config).
    - `DefaultDispenseItemBehavior#spawnItem` (the item-entity path of every default drop): velocity = the item entity's random delta. Cancelled: `false` (nothing spawned). Item type changed: re-dispatch as above, unless the new behaviour is `DefaultDispenseItemBehavior` itself or `NOOP`; otherwise the event's item and velocity are written to the `ItemEntity`.
    - `CraftEventFactory#handleBlockDispenseEvent` (helper used by `DispenseItemBehavior$15/$17/$18`) and inline copies in `DispenseItemBehavior$1,$2,$6-$10,$12-$14,$16`, `BoatDispenseItemBehavior`, `ShearsDispenseItemBehavior`, `ShulkerBoxDispenseBehavior` (armor, boats, buckets, shears, shulker boxes, ...; the mapping of each anonymous class to its item is to be read at implementation): velocity = the **block position** as a vector, which is meaningless. Cancelled: the original stack is returned. Item changed: re-dispatch to the new item's behaviour; the helper returns `null` to mean "proceed", and the event's item edits are otherwise ignored.
    In all three, `dispense` still runs `playSound` and `playAnimation` after a cancelled `execute`, so a cancelled dispense keeps the click and the particles. A static `DispenserBlock.eventFired` (reset in `dispenseFrom`) stops a re-dispatched behaviour from firing the event twice. A behaviour that is not in these classes (a mod's own `DispenseItemBehavior`) fires nothing on Paper. Paper also fires `BlockPreDispenseEvent` and `BlockFailedDispenseEvent` from `DispenserBlock#dispenseFrom` (Paper API events, out of scope here).
16. NeoForge's `LivingChangeTargetEvent` is the only veto a mod has over a target write (fact 1); there is no equivalent for `setNoAi`, block writes or particles, so a plugin's `setAI`, `setType`/`setBlockData`, `spawnParticle` and similar calls need no mod-facing reconciliation beyond the game methods they already use.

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

### 0. Mods keep priority, plugins keep full power (owner principle)

A mod's explicit veto through its own NeoForge event is respected (`LivingChangeTargetEvent` on a plugin's `setTarget`, a cancelled break or interact event, a cancelled `EntityTeleportEvent`, ...): mod stability comes first, and that veto is a documented known difference from Paper. But Eris **never refuses a plugin write merely because the target is modded**. Through the Paper API a plugin may set targets, switch AI off and on (`setAI`), move and replace blocks, spawn particles, teleport and edit modded entities exactly as it would vanilla ones (the owner's example: an animation plugin that freezes a mod entity's AI, then moves blocks and entities around). Rules that follow:

1. Every plugin write goes through the game's public methods, so the mod sees the change through its normal events and callbacks. No access transformer writes a field behind a mod's back (this is why `Mob.target` stays private).
2. No `typeKey`, namespace or class based deny-list. The bridge treats a mod entity as an `Entity`/`Mob`/`LivingEntity` by its game class, nothing else.
3. A veto is a result, not an error: a vetoed `setTarget` returns normally and `getTarget` shows the mod's answer. The platform logs nothing and throws nothing.
4. Everything above stays on the server thread (ADR-009); this rule says who wins, not where it runs.

`ARCHITECTURE.md` section 9.4 carries a short note of this principle.

### 1. ADR-025 decisions 5 and 6 are replaced by this ADR

The target, leash and dispenser members are specified below. The premise that `setTarget` and leash writes fire events is withdrawn (facts 6 and 9): the **API write side is event-free on Paper**, so it needs no hook and no suppression state. ADR-025 gets a one-line pointer.

### 2. Target and AI (`LivingEntityBridge`)

The target is passed as an **entity reference**, not a UUID. Paper stores whatever live or dead handle it is given (fact 13) and answers the stored handle, so a UUID lookup (which misses removed entities and depends on which level is searched) cannot express it. `LivingEntityBridge` objects are the platform's own wrappers around the game handle (`McLivingEntity`), which the Paper binding already holds for every wrapper it builds.

| Member | Meaning |
|---|---|
| `@AnyThread Optional<LivingEntityBridge> target()` | the virtual `Mob#getTarget()` as the bridge of that handle (dead, removed or in another level included, as Paper); empty when none or the entity is not a `Mob`. Racy plain-field read (ADR-009 rule 1) |
| `@MainThread void setTarget(LivingEntityBridge target)` | `null` clears. A no-op for a non-`Mob`. When `getTarget()` is already `target` (reference equality) it returns without calling the game (Paper's early exit, fact 13). Otherwise calls the public `Mob#setTarget(LivingEntity)` with the handle, whatever its state or level: no liveness, removal or world check, like Paper. A `target` that is not a platform wrapper throws `IllegalArgumentException` (cannot happen from the binding) |
| `@AnyThread boolean hasAi()` | `handle instanceof Mob && !isNoAi()`; `false` for every non-`Mob` (fact 14) |
| `@MainThread void setAi(boolean ai)` | `Mob#setNoAi(!ai)`; a no-op for a non-`Mob`. Public vanilla API: no AT. It also works on a mod `Mob` (principle 0); a mod that reads `isNoAi` sees it through its own code |

The Paper binding (`ErisMob`, `ErisLivingEntity`) keeps Paper's shape: `setTarget(LivingEntity)` ignores an argument that is not an Eris living wrapper (`CraftMob` ignores a non-`CraftLivingEntity`), passes `null` as clear, and resolves `getTarget` through `target()`; `setAI`/`hasAI` live on `LivingEntity`. "Unknown target" therefore does not exist as a state: every `LivingEntity` the plugin can hold has a handle (owner decision: follow Paper).

Off the server thread the two `void` writes are queued to the next tick with one WARN per plugin and method (ADR-009 decision 2, class 3); the queued closure keeps the bridge reference, so the semantics of a stale target are the same as on the server thread. A mod veto (`LivingChangeTargetEvent` cancelled, or `getNewAboutToBeSetTarget` replaced) is accepted and makes `setTarget` a silent no-op or a redirect (principle 0). Verified for the no-veto case: `Mob#setTarget` is public and virtual, so a mod `Mob` subclass takes the plugin's target exactly as a vanilla one; a brain-driven mob that ignores the field ignores it as on Paper (fact 2); no mod-specific code path exists.

Known differences from Paper: a mod may veto or redirect a plugin's `setTarget` (fact 1); no "Cannot set target during world generation" check (the `generation` flag is a Paper patch).

### 3. Leash (`EntityBridge`, because `Boat` is `Leashable`)

Holder references are entity bridges for the same reason as the target.

| Member | Meaning |
|---|---|
| `@AnyThread boolean leashed()` | `Leashable#isLeashed`; `false` when the entity is not `Leashable` (a mod entity that implements the vanilla interface is covered by `instanceof Leashable`) |
| `@AnyThread Optional<EntityBridge> leashHolder()` | the bridge of `Leashable#getLeashHolder()`; for a fence the bridge of its `LeashFenceKnotEntity` (a plain entity wrapper now, owner decision; `LeashHitch` is a later slice). Empty when not leashed or not `Leashable` |
| `@MainThread boolean setLeashHolder(EntityBridge holder)` | exactly `PaperLeashable#setLeashHolder` (fact 9): not `Leashable` -> `false`; `null` -> `dropLeash(true, false)` when leashed, result = was leashed; holder with `!isAlive()` (Paper's `isDead`, fact 14) -> `false`; otherwise unleash silently, then `setLeashedTo(holder, true)` and `true`. No `canBeLeashed`, type, world or distance check, as Paper |

The Paper binding mirrors the API shape of fact 8: `Mob` (and `Boat`, when its wrapper exists) read from the bridge; every other `LivingEntity` keeps `false` / `IllegalStateException("Entity not leashed")` / `false`. `getLeashHolder` is `checkState(leashed)` then the holder wrapper. Off the server thread the reads are racy snapshots; `setLeashHolder` returns a value and is **never queued**: it throws with the platform's `Asynchronous <operation>!` form (ADR-009 decision 2, class 3).

### 4. Events

Nothing in sections 2 and 3 posts a Bukkit event, as on Paper. The game-originated events are separate hook tracks, not part of this contract: `EntityTargetEvent` (reasons come from the AI goals, fact 12; NeoForge's `LivingChangeTargetEvent` carries only `MOB_TARGET`, so it cannot supply `TEMPT`, `CLOSEST_PLAYER`, ... by itself), `EntityUnleashEvent`, `PlayerLeashEntityEvent`, `PlayerUnleashEntityEvent`. **Forward rule:** whichever hook later maps `LivingChangeTargetEvent` to `EntityTargetEvent` must be suppressed while the bridge's `setTarget` runs (a main-thread flag around the call, the pattern of ADR-009 decision 6), or a plugin's own `setTarget` would fire an event Paper does not fire.

### 5. Dispenser block source (option A, accepted)

- **Contract.** `EntityBridge#shooterBlock()` returns `Optional<BlockRef>`, `@AnyThread`, racy snapshot; empty for a non-projectile and for a projectile whose owner is an entity. New record in `bridge-api`: `BlockRef(String worldKey, BlockCoord pos)` (no Minecraft types; `BlockCoord` already exists). `setShooter(UUID)` (ADR-025) also clears the block entry, as Paper's `setOwner` clears `projectileSource` (fact 11).
- **Binding.** `ErisProjectile#getShooter` order: an explicit `source` set by a plugin, then the entity of `shooterUuid`, then a new `ErisBlockProjectileSource` built from `shooterBlock()`. Its `getBlock()` is `world.getBlockAt(pos)` (Paper's answer is the block at the dispenser position even if it was broken since). `launchProjectile` throws `UnsupportedOperationException` with a clear message in this slice (GriefPrevention calls only `getBlock`); `ProjectileSource` identity is not promised across wrapper lifetimes.
- **Platform.** One Mixin class on the projectile path, `ProjectileDispenseBehaviorMixin`, which is the **only** touch of `ProjectileDispenseBehavior#execute` (owner decision 1, also carrying section 6): `@WrapOperation` on the `Level#addFreshEntity` call (records the dispenser position and level key for the projectile in `DispenserSources`, then `original.call(...)` unchanged), plus the two wraps of section 6. All MixinExtras (`@WrapOperation`, never `@Redirect`/`@Overwrite`), explicit `priority`, `require = 1`, `MixinAudit` entry and a GameTest (ARCHITECTURE 8.3). It reads the `BlockSource` with `@Local(argsOnly = true)`. The store is a synchronized `WeakHashMap<Entity, BlockRef>`: no field is added to `Projectile`, nothing is persisted (fact 11), the entry dies with the entity. The handler (`DispenserMixinSupport.handler()`) is installed when the first plugin is enabled and removed at stop (the `PlatformHooks.STOP_LOOP` pattern of ADR-008 section 8.3); it is not an event subscription because `getShooter` has no subscriber to count.
- **Mods.** A mod's `DispenseItemBehavior` that is not a `ProjectileDispenseBehavior`, or that overrides `execute` without calling `super`, gets no block source, as on Paper. A subclass that calls `super.execute` is covered.
- Owner decision 1 accepts this first Mixin on a vanilla projectile path (option D, which avoids it at a mod-stability cost, and option C stay rejected).

### 6. `BlockDispenseEvent`, scheduled in the same slice (owner decision 1)

**Hook.** `BlockHooks#dispense()` returns `HookPoint<BlockDispense>` (ADR-022 shape: subscribed only while a plugin listens to `BlockDispenseEvent`, main thread). `BlockDispense` is a mutable class like `BlockBreak`: `worldKey`, `BlockCoord pos` (the dispenser), `ItemSnapshot item` (a count-1 copy of the item about to be dispensed, replaceable), `Vec3d velocity` (replaceable), `boolean cancelled`. No Minecraft types.

**Where it fires.** Paper fires from three families (fact 15); Eris fires it from **one central site plus the projectile path**, which covers the same behaviours and also mod behaviours:

- `DispenserMixin` (`DispenserBlock#dispenseFrom`): `@WrapOperation` on the `DispenseItemBehavior#dispense` call. With no listener it calls the original unchanged. Otherwise it builds the event for the selected slot's item before the behaviour runs, posts it, and:
  - **cancelled**: the behaviour is not run, the stack is left untouched, and the default click and animation level events (1000 and 2000 with the facing data) are still sent, as Paper's cancelled `execute` still goes through `playSound`/`playAnimation` (fact 15). Per-behaviour sound variants (the projectile config's `overrideDispenseEvent`, the optional-behaviour failure sound 1001) are checked by GameTest at implementation and follow Paper where they differ.
  - **item type changed**: the behaviour of the new item is looked up in `DISPENSER_REGISTRY`; when it is neither `NOOP` nor the current behaviour, it dispenses the new stack and the original stack is the result; otherwise the original behaviour runs (Paper's helper and `spawnItem` paths).
  - **plain item drop** (the behaviour's class is exactly `DefaultDispenseItemBehavior`, which includes every dropper): Paper's `spawnItem` family (javap of build 133, `DefaultDispenseItemBehavior#execute`/`spawnItem`). An item whose new behaviour is not a plain drop is re-dispatched and the original stack stays whole (`split(1)` then `grow(1)`). Any other edit, including a new type without a behaviour of its own, consumes one original and drops the **event's item** instead. Velocity writes are ignored.
  - **helper family** (buckets, armor, shears, ...; `CraftEventFactory#handleBlockDispenseEvent`): a changed item whose behaviour is neither `NOOP` nor the current one dispenses the new stack and the original is returned untouched; otherwise the original behaviour runs on the original stack and the edit is ignored.
  - **same type, edited item** (name, components, count): honoured for **projectile** behaviours only (the projectile is built from the event's item, through a main-thread scope read by the Mixin of section 5); ignored for the other behaviours, which is what Paper's helper does.
  - **velocity**: honoured for projectile behaviours (the scope overrides the `ProjectileItem#shoot` direction arguments with `@WrapOperation`, power and uncertainty unchanged). For every other behaviour the event carries the facing step vector and **writes are ignored**; Paper's own values there are the item entity's random delta (default drops) or the block position (the helper family), neither useful, so they are not reproduced.
  - **re-entrancy**: a main-thread depth flag (Paper's `DispenserBlock.eventFired`) stops the nested dispatch of a changed item from firing the event again.
- `ProjectileDispenseBehaviorMixin` fires nothing itself; it only consumes the scope (item override, velocity) and records the source (section 5). This keeps `execute` touched once.
- Mods: a `DispenseItemBehavior` registered by a mod fires the event too (Paper fires nothing for a behaviour outside its classes). This is intentional and favours the plugin side of principle 0: a claim plugin cancelling a modded bucket or an item shooter acts through the normal vanilla slot, with no special case.
- Out of scope: `BlockPreDispenseEvent` and `BlockFailedDispenseEvent` (Paper API events at the same `dispenseFrom`; they reuse this Mixin target later).

**Neutral with no plugins.** Both Mixins start with `if (handler == null) return original.call(...)`, one volatile read and no allocation; the scope, the `BlockRef` and the event object are built only with a plugin or a listener present. A dispense is once per redstone pulse, not per tick.

### 7. No-plugin parity and cost

- Target, AI and leash: no Mixin, no AT, no listener. The members run only when a plugin calls them (ADR-022 zero-cost rule); with no plugin nothing changes.
- Dispenser Mixins: see section 6. With plugins: one `BlockRef` and one synchronized map put per dispensed projectile; one `BlockDispense` allocation per dispense only while a plugin listens.
- Budget and proof. `benchmarks` is profile `CORE` (`bridge-api` and `plugin-runtime` only) and cannot host a Mixin on vanilla code, so no JMH number is promised. Acceptance is: the no-handler path allocates nothing and reads one volatile (code review); a GameTest asserts `MixinAudit.isApplied("ProjectileDispenseBehaviorMixin")` and `isApplied("DispenserMixin")`; a GameTest dispenses an arrow, a fire charge, a bucket and a plain item with and without a handler and checks the result is identical apart from the recorded entry; further GameTests cover cancel, item replacement (re-dispatch and no double event) and a velocity edit.

## Consequences

- `bridge-api` (architect-reviewed here, per CLAUDE.md): `LivingEntityBridge` gains `target()`, `setTarget(LivingEntityBridge)`, `hasAi()`, `setAi(boolean)`; `EntityBridge` gains `leashed()`, `leashHolder()`, `setLeashHolder(EntityBridge)`, `shooterBlock()`; `BlockHooks` gains `dispense()`; new `BlockRef` and `BlockDispense`. `ThreadContractTest` discovers them (rules: `set*` is `@MainThread`, reads are `@AnyThread`).
- `versions/mc-1.21.1/platform`: `McEntity`/`McLivingEntity` members (public vanilla API only), `DispenserMixinSupport`, `DispenserSources`, `DispenseScope`, `ProjectileDispenseBehaviorMixin`, `DispenserMixin`, `eris.mixins.json` and `MixinAudit` entries, the `BlockHooks#dispense` wiring.
- `versions/mc-1.21.1/paper`: `ErisMob` (target, leash), `ErisLivingEntity` (`setAI`/`hasAI`), `ErisProjectile` (block source), `ErisBlockProjectileSource`, the `BlockDispenseEvent` mapping; `ErisObjects` keeps the Paper `Boat`/`LeashHitch` choices for later.
- `ARCHITECTURE.md`: section 8.3 lists both Mixins; section 9.4 carries the mods-versus-plugins principle. `PROGRESS.md` and the roadmap lose the "answered none" and "deferred" notes; ADR-025 points here.
- Tests: `ProtectionDifferentialTest` steps for a mob with a target (GriefPrevention `isHostile`), a dispenser-fired fire charge across a claim border and a dispenser water bucket (GriefPrevention `onDispense`), all compared with Paper build 133; a unit test for `PaperLeashable` parity over a fake bridge (null holder, dead holder, non-leashable); a GameTest for a mod-style `Mob` (a plain `Mob` subclass with a veto subscriber) proving `setTarget` works without a veto and is vetoed with one, and `setAI(false)` on it.
- Known differences from Paper once implemented: a mod can veto or redirect a plugin's `setTarget`; no worldgen guard; `launchProjectile` of the block source is unsupported; `BlockDispenseEvent` also fires for mod behaviours, ignores velocity writes for non-projectile behaviours and edits to non-projectile items; a projectile that changes dimension loses its block source [inferred; Paper's field is also per object].

## Not in this ADR

- `EntityTargetEvent` and its reasons (GriefPrevention's `TEMPT` rule; `TemptGoal` is a per-tick goal, so a hook there needs its own cost analysis), `EntityUnleashEvent`, `PlayerLeashEntityEvent`.
- `BlockPreDispenseEvent`, `BlockFailedDispenseEvent`.
- The `LeashHitch` wrapper and the `minecraft:leash_knot` key mapping (owner decision 4: later); an `ErisBoat`.

## Owner decisions (2026-12-20)

1. First Mixin on the vanilla projectile path: accepted; `BlockDispenseEvent` scheduled in the same slice (sections 5 and 6).
2. Mods versus plugins: mod veto respected, plugins keep full power (section 0); `setTarget` on a mod mob verified as working without a veto (section 2); `setAI`/`hasAI` added.
3. Unknown or unresolvable target: follow Paper exactly (fact 13). The contract changed from UUID to entity reference (sections 2 and 3).
4. Fence-knot holder: plain entity wrapper now, `LeashHitch` later.
5. A mod veto of a plugin's `setTarget`: accepted.

## To verify at implementation

- Scan the target pack (ATM10, 468 mods, as ADR-022 did for `TrackedEntity`) for Mixins that target `ProjectileDispenseBehavior#execute` or its `addFreshEntity` call; chaining is expected with `@WrapOperation` but is not proven.
- Map each `DispenseItemBehavior$N` to its item and confirm which sounds and level events a cancelled dispense must keep (fact 15); read the `ItemSnapshot` round trip used by the existing item hooks for the item replacement.
- Whether a Mixin of the pack targets `DispenserBlock#dispenseFrom` (same scan as above).
- Whether `Level#addFreshEntity` (in `ProjectileDispenseBehavior#execute`) and `DispenseItemBehavior#dispense` (in `DispenserBlock#dispenseFrom`) are still reached through the `Level` owner after NeoForge's runtime remapping (the Mixin refmap is generated as for the existing Mixins).
- The `GameTest` for off-thread `setTarget` queuing and `setLeashHolder` throwing.
