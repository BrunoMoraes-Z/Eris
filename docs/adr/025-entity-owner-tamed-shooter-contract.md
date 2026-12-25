# ADR-025: Entity owner, tamed state and projectile shooter

- Status: Accepted; contract implementation reviewed (`shooterBlock` is deferred, see decision 6)
- Date: 2026-12-20
- Relates to: ADR-009 (threading), ADR-012 (facade), ADR-016 (fake players), ADR-020 (items), ADR-022 (any-thread reads), ADR-024 (why the interfaces are withheld), roadmap M4

## Context

M4 slice 2 gave entities the `Animals`, `Monster`, `Creature` and `Mob` interfaces but withheld `Tameable` and `Projectile`: a plugin that sees the interface calls its members, and the bridge carried none of them. GriefPrevention 16.18.5 calls `Tameable#isTamed`, `getOwner` and `getShooter` plus `AnimalTamer#getUniqueId` and `BlockProjectileSource#getBlock` (found with `javap`). Protection plugins also use `instanceof Animals/Monster/Creature/Mob` on modded creatures, and today `ErisObjects#livingOf` chooses the interface from the Bukkit type of the key, so a modded entity stays a plain living entity.

Facts verified for this review (paper-api 1.21.1 snapshot jar and Paper build 133 server jar with `javap`; NeoForge 21.1.268 server jar, `server-1.21.1-20240808.144430-srg`):

1. Paper API: `Tameable extends Animals` has `isTamed`, `setTamed`, `getOwnerUniqueId`, `getOwner` (returns `AnimalTamer`), `setOwner(AnimalTamer)`. `AnimalTamer` has `getName` and `getUniqueId`. `Projectile` has `getShooter`, `setShooter(ProjectileSource)`, `getOwnerUniqueId` and others. `ProjectileSource` is implemented by `LivingEntity` and `BlockProjectileSource` (`getBlock`).
2. Paper `CraftTameableAnimal`: `getOwner` returns `Server#getPlayer(uuid)` and otherwise `Server#getOfflinePlayer(uuid)`; `setTamed(b)` calls `TamableAnimal#setTame(b, true)` and, when untaming, clears the owner (`setOwnerUUID(null)`); `setOwner(tamer)` sets the owner UUID and tamed state.
3. Vanilla: `OwnableEntity` (`getOwnerUUID`, default `getOwner`) is implemented by `TamableAnimal` (wolf, cat, parrot; `isTame`, `setTame(boolean, boolean)`, `setOwnerUUID`) **and by `AbstractHorse`** (horse, donkey, mule, llama; `isTamed`, `setTamed`). Paper's `AbstractHorse` is a `Tameable` too, so "tameable" is not "extends `TamableAnimal`".
4. Vanilla `Projectile` keeps `ownerUUID` (plain field) and `getOwner()` (an `Entity`, cached). It has **no field for a dispenser or any block**: Paper's `BlockProjectileSource` comes from a CraftBukkit-added field set by the dispenser behaviour, which NeoForge does not have.
5. Tame state, owner (`SynchedEntityData`) and `Projectile.ownerUUID` are plain reads; ADR-009 already established that such reads are racy but safe.

## Decision

### 1. Return the UUID, not a bridge (open question 1)

`ownerUuid()` and `shooterUuid()` return `Optional<UUID>`. A bridge object is a UUID plus a resolver (ADR-009 rule 8), so returning an `EntityBridge` adds no information, forces a lookup on every read and cannot say "the owner exists but is offline or unloaded". The Paper binding resolves on demand: `getShooter` returns the live entity wrapper when the UUID resolves, otherwise `null`; `getOwnerUniqueId` and `getOwnerUUID` never need resolution. Off the server thread the resolution uses the entity mirror of ADR-009 decision 2 and may answer `null` (racy snapshot); on the server thread it searches the loaded levels.

### 2. AnimalTamer (open question 2)

Exactly Paper's behaviour (fact 2): the online `Player` if present, otherwise `Server#getOfflinePlayer(uuid)` through `OfflinePlayerDirectory`; `null` only when no owner. A fake player owner (ADR-016) is an ordinary offline player: no event, no policy call. A shooter that is a fake player resolves to its ordinary living wrapper; nothing in this contract fires events or consults `ActorPolicy`.

### 3. Granularity (open question 3): a category chain plus a separate tameable flag

`TAMEABLE` leaves the enum. The Bukkit hierarchy is a chain (`Monster` and `Animals` extend `Creature`, which extends `Mob`), so one enum value names the most specific level and the binding adds every interface above it. "Tameable" is orthogonal (an animal that carries owner and tame state) and must also cover `AbstractHorse` (fact 3), so it is a flag.

- `EntityCategory category()` (`@AnyThread`, immutable per game class, cached by the platform per class): `ANIMAL`, `MONSTER`, `CREATURE`, `MOB`, `PROJECTILE`, `OTHER`, derived from the class hierarchy in this order: `Animal`, then `net.minecraft.world.entity.monster.Monster` (the class, **not** the `Enemy` marker: `Slime`, `Ghast`, `Phantom` implement `Enemy` but are plain `Mob` in Bukkit), then `PathfinderMob`, then `Mob`, then `Projectile`, else `OTHER`. Players are not categorised (they have their own bridge).
- `boolean tameable()` (`@AnyThread`, immutable per class): the class is `TamableAnimal` or `AbstractHorse`, or otherwise an `OwnableEntity` that is an `Animal`. A mod that implements `OwnableEntity` on a non-animal reports owner but not `tameable()`.
- ADR-057 section 7 adds `EntityKind entityKind()`, also per game class, for the horse and minecart families (designed).
- Vanilla keys keep the interface the existing key mapping gives them (exact `EntityType` behaviour); category and flag are the source of truth only for keys the mapping does not know (modded). One code path: the mapping is the cached answer for vanilla keys and a test asserts the two agree for every vanilla type.

### 4. Contract (`EntityBridge`; reads `@AnyThread` racy snapshots, writes `@MainThread`)

| Member | Meaning |
|---|---|
| `Optional<UUID> ownerUuid()` | `OwnableEntity#getOwnerUUID` when the entity is ownable, else empty |
| `boolean tamed()` | `TamableAnimal#isTame` / `AbstractHorse#isTamed`; for another `OwnableEntity` tameable, owner present; `false` when not `tameable()` |
| `Optional<UUID> shooterUuid()` | `Projectile#ownerUUID`, empty when none or not a projectile |
| `void setOwner(UUID owner)` | `@MainThread`; `null` clears. Sets the owner and, for a non-null owner, tamed true (Paper `setOwner`); a no-op when not ownable |
| `void setTamed(boolean)` | `@MainThread`; calls `setTame(b, true)` on `TamableAnimal` (as Paper) and clears the owner when untaming; an `AbstractHorse` only flips the flag and keeps its owner, as `CraftAbstractHorse#setTamed` does (javap, build 133); no-op when not `tameable()` |
| `void setShooter(UUID shooter)` | `@MainThread`; `null` clears. Plugins launching projectiles need it (`Projectile#setShooter`); sets `Projectile#ownerUUID` through the public `setOwner(Entity)` after resolving, or clears. No-op for a non-projectile |
| `EntityCategory category()`, `boolean tameable()` | decision 3 |

Two access-transformer lines in `accesstransformer.cfg` make `Projectile.ownerUUID` and `Projectile.cachedOwner` public (both private, non-final in vanilla 1.21.1, verified on the NeoForge 21.1.268 srg server jar): the UUID must be readable without the level lookup of `getOwner()`, and `Projectile#setOwner` ignores `null`, so `setShooter(null)` writes both fields as Paper's patched `setOwner(null)` does. An AT is not a Mixin.

All writes fail fast off the server thread with Paper's `Asynchronous ... !` text (ADR-009). No new Mixin: every member uses public vanilla API or a NeoForge-visible accessor. With no plugins nothing runs (the reads are only reached from plugin calls), so ADR-022's zero-cost rule holds.

### 5. Mob target and leash (open question 4): later, separately

*Superseded by ADR-027, which also corrects the premise below: Paper's `setTarget` and leash API fire no event on build 133.*

`Mob#getTarget`, `setTarget` and the `Leashable` members stay answered as none/false. `setTarget` must fire `EntityTargetEvent` (ADR-008 hybrid events) and leash needs `EntityUnleashEvent`, so they are an event-bearing contract, not a field read. They get their own ADR after the protection scenario passes; not part of this ADR.

### 6. BlockProjectileSource (`shooterBlock`): deferred

*Specified in ADR-027 (Accepted).*

The proposal's `shooterBlock()` has no vanilla source (fact 4): it needs the dispenser behaviour to record the block, which means a Mixin on the projectile dispense behaviour (MixinExtras, early exit without plugins, ADR-008 rules), and a NeoForge event covers none of it. It is therefore **removed from this contract** and tracked as a follow-up amendment with that Mixin. Until then `getShooter` of a dispenser-fired projectile is `null` (the same Paper answer when the shooter is unknown) and `getOwnerUniqueId` is `null`. Risk to verify at implementation: whether GriefPrevention's dispenser handling needs the block source rather than tolerating `null`; the protection scenario must include a dispenser-fired arrow before the amendment is dropped.

## Consequences

- `ErisTameable` and `ErisProjectile` return; `ErisObjects` selects the interface chain from `category()` and `tameable()` for unknown keys, and the facade follows (roadmap N1/N2 follow-up).
- The protection scenario gains a tamed-wolf, a tamed-horse, a modded-creature (`instanceof Monster`) and an arrow step; the dispenser step is the verification for decision 6.
- Known difference from Paper until decision 6 lands: no `BlockProjectileSource`.
- Implementation review points: the per-class cache of `category()`/`tameable()` (class-value, no reflection on game internals), the shooter resolution cost on the server thread (bounded, no world scan per call: index by UUID), and the test that vanilla keys agree with the category derivation.
