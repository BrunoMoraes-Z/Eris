# ADR-025: Entity owner, tamed state and projectile shooter (contract proposal)

- Status: proposed, **architect review pending** (nothing here is implemented)
- Date: 2026-12-20
- Relates to: ADR-009 (threading), ADR-022 (any-thread reads), ADR-024 (why the interfaces are withheld), roadmap M4

## Context

M4 slice 2 gave entities the `Animals`, `Monster`, `Creature` and `Mob` interfaces but withheld `Tameable` and `Projectile`: a plugin that sees the interface calls its members, and the bridge carries none of them. GriefPrevention calls `Tameable#isTamed`, `getOwner` and `getShooter` (found with `javap` on 16.18.5: `EntityDamageHandler`, `PlayerEventHandler`, `EntityEventHandler`) plus `AnimalTamer#getUniqueId` and `BlockProjectileSource#getBlock`. Until they exist a wolf is only an `Animals` and an arrow a plain entity.

## Proposal

`EntityBridge` (reads `@AnyThread` racy snapshots as ADR-009 and ADR-022; writes `@MainThread`):

| Member | Meaning |
|---|---|
| `Optional<UUID> ownerUuid()` | the owner of a tameable (vanilla `OwnableEntity#getOwnerUUID`), empty when none or not ownable |
| `boolean tamed()` | whether the entity is tamed; derived from the owner for vanilla types, from the mod's own flag where the game class says so |
| `Optional<UUID> shooterUuid()` | the owner of a projectile (`Projectile#getOwner`), empty when none |
| `Optional<BlockCoord> shooterBlock()` | set when a block (a dispenser) fired it: answers the `BlockProjectileSource` question without an entity |
| `void setOwner(UUID owner)` and `void setTamed(boolean)` | `@MainThread`; fail fast off the server thread, as every write |
| `EntityCategory category()` | `ANIMAL`, `TAMEABLE`, `MONSTER`, `CREATURE`, `MOB`, `PROJECTILE`, `OTHER`, derived by the platform from the game class hierarchy (`Animal`, `TamableAnimal`, `Enemy`, `PathfinderMob`, `Mob`, `Projectile`) |

The category flag lets a mod's creature (no Bukkit `EntityType`) get the right interface: today `ErisObjects#livingOf` looks at the API class of the type key and a modded entity stays a plain living entity. With the flag the choice no longer depends on the key.

## Open questions for the architect

1. The shooter is an `Entity` in Bukkit (`ProjectileSource` is a `LivingEntity` or a `BlockProjectileSource`): should the contract return the UUID and let the binding resolve it (as proposed), or an `EntityBridge`?
2. `AnimalTamer` is also an `OfflinePlayer`: `getOwner` must return an offline player when the owner is not online, which `OfflinePlayerDirectory` already supports.
3. Is `EntityCategory` the right granularity, or should `ANIMAL` and `TAMEABLE` be flags (a tameable is an animal)?
4. `Mob#getTarget` and leash state (currently answered as none): add to the same review or later.

## Consequences

If accepted: `ErisTameable` and `ErisProjectile` return, the facade follows (roadmap N1/N2 follow-up), and the protection scenario gains a tamed-wolf and an arrow step.
