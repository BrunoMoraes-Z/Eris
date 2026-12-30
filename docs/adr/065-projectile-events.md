# ADR-065: Projectile hit, bow and potion events

- Status: Accepted as a design by `eris-architect`; the contracts are in `bridge-api`. Tracks H1 and H2 are implemented, with their bindings (H1b, H2b)
- Date: 2026-12-26
- Relates to: ADR-016 (fake players), ADR-025 (shooter), ADR-031 (final cancel), ADR-039 (decisions at the action site), ADR-045 (projectiles that break blocks), ADR-048 (potion meta), ADR-049 (`LiveStack`), ADR-062 (thrown items, eggs)
- Evidence: tags and sources as in ADR-064

## Context

`ProjectileLaunchEvent` fires; what happens before and after it does not. GriefPrevention needs `ProjectileHit` for chorus flowers and sets the intensity in `PotionSplash`. WorldGuard uses both potion events. EssentialsX protects god mode with `PotionSplash`.

Everything runs on the server thread and is decided after every mod, so no payload is `Vetoable` and there is no `[plugins.veto]` key.

## What Paper does [verified]

| Event | Fired in | Cancel | Values that count |
|---|---|---|---|
| `ProjectileHit` | `Projectile#preHitTargetOrDeflectSelf`, before deflection; not for a miss | **entity:** the hit does not happen, the projectile flies on. **Block:** it lands all the same; only the block's `onProjectileHit` is skipped | none |
| `EntityShootBow` | `ProjectileWeaponItem#shoot` for each projectile, before it is added; `AbstractSkeleton` and `Illusioner#performRangedAttack` | the shot ends, later projectiles included | `setProjectile`: the game's own is not added. `setConsumeItem` is read by nothing |
| `PotionSplash` | `ThrownPotion#applySplash`, also with no effect or nobody near | no effect, no particles; the potion is gone | intensities; an entity can be added |
| `LingeringPotionSplash` | `ThrownPotion#makeAreaOfEffectCloud`, before the cloud is added | no cloud, no particles; the potion is gone | the cloud; `allowsEmptyCreation` |

- `ProjectileCollideEvent` (deprecated) fires first for an entity, and its cancel is the initial state of `ProjectileHit`. The binding can fire it from the same payload.
- `WaterBottleSplashEvent` extends `PotionSplashEvent` and shares its handler list.

## What NeoForge offers [verified]

- `ProjectileImpactEvent`: cancellable, posted by every vanilla projectile and by mods through `EventHooks#onProjectileImpact`. The source for the hit.
- `ArrowLooseEvent`: posted before the ammunition is drawn and without the projectile. Not a source; it runs before Eris's site.
- Nothing for potions.

## Decision

| Hook | Site | Refusal and edits |
|---|---|---|
| hit | `@ModifyReturnValue` on `EventHooks#onProjectileImpact`, when the result is false and it is no miss | entity: answers true. **Block: answers false**, notes it on the projectile, and `@WrapWithCondition` on `onProjectileHit` in `Projectile#onHitBlock` skips the reaction |
| bow, items | the existing wrap of `addFreshEntity` in `ProjectileWeaponRefusalMixin`, before the original call | the same path as a refused launch: refund, a crossbow stays charged, the shot ends. Replaced: skips the original and answers true |
| bow, skeletons | `performRangedAttack`: `@WrapWithCondition` on `playSound`, which comes first in NeoForge, asks; the one on `addFreshEntity` uses the answer | neither happens. Replaced: only the arrow is skipped |
| splash | `ThrownPotion#onHit`: `@ModifyExpressionValue` on `hasEffects()` asks for a potion that does not linger | a cancel answers false, so no effect is applied; edits below |
| lingering | the same value answers true for a potion without effects while someone listens; `@WrapWithCondition` on `addFreshEntity` in `makeAreaOfEffectCloud` asks | not added when cancelled, or empty and not allowed |
| particles | `@WrapWithCondition` on `levelEvent` in `ThrownPotion#onHit` | skipped after a cancel |

### Hit

- An impact that answers true for a block would let every potion, snowball and arrow fly through walls. This is the one mistake to test for. The note on the projectile is reset at every impact.
- A refused piercing arrow must not hit the same entity again: Paper adds it to the arrow's ignore list.
- `EntityChangeBlock` of a projectile (ADR-045 M2) is asked inside `onProjectileHit`, so after this event and not when it was refused.
- NeoForge posts the event of a firework rocket after deflection, Paper fires before it. Not corrected.

### Bow

- `EntityShootBow` comes before `EntitySpawn`, as on Paper.
- **`AmmoRefund` works only while `PluginSpawnRefusal#armed()`**, which today means a spawn listener. A listener of this hook must arm it too. Otherwise a refused shot loses the arrow, and one from Infinity or creative mode hands one out.
- Paper does not give drawn ammunition back. Eris does, as for a refused launch.
- `bow` is a `LiveStack`, because Bukkit gives a mirror and plugins change durability through it. `consumable` is a copy, because the arrow already has its own.
- A fake player as shooter fires nothing. Its arrow still fires `hit`.
- **Gap:** a mod bow that overrides `shoot` or spawns its own arrow fires only the launch event.

### Potions

An unedited splash is left to the game's own code. For an edited one the values the loop reads are answered from the payload: the entity list, `isAffectedByPotions`, the distance and the intensity local. The game's loop, and any Mixin in it, still applies the effects. The verdict is kept on the potion and cleared when `onHit` ends.

- **Water bottles** fired nothing here; ADR-071 track A2 added their contract, and they now raise `WaterBottleSplashEvent`, which `PotionSplashEvent` listeners receive as on Paper.
- Paper adds a cloud for a lingering potion without effects; NeoForge does not, and neither does Eris unless a plugin asks. A listener alone must not change the game.
- `AreaEffectCloudApply`, which WorldGuard uses for damage, is not part of this.
- **Entities outside the world.** The arrow and the cloud are not in a world while plugins see them. The platform must hold on to the object for the event, as `EntitySpawn` does, and the binding uses its `PendingSpawns`.
- The binding needs `ThrownPotion#getEffects` and `getPotionMeta`, which throw today. GriefPrevention and WorldGuard call `getEffects` in the event. The item's meta (ADR-048) has the data, so no contract is needed.

## As implemented in the bindings

- `ProjectileCollideEvent` seeds the cancelled state of `ProjectileHitEvent`; either one alone works.
- A splash is written back only when the entities or intensities differ from what the game computed.
- `ThrownPotion#getEffects` and `getPotionMeta` work; `setItem`, `setPotionMeta` and `splash` still throw.
- `AreaEffectCloud`: the particle methods throw, and `getColor` answers a colour that was set, else the game's colour of a potion without effects. The mix of effect colours is not computed, because `PotionEffectType#getColor` has no data source yet.

## Contracts

`EntityHooks#projectiles()` answers `ProjectileHooks` (`ProjectileHit`, `EntityShootBow`, `PotionSplash`, `LingeringSplash`). `ProjectileImpact` is what was hit. `EntityBridge#areaEffectCloud()` answers `AreaEffectCloudBridge`, with `CloudPotion`; it throws until H2 implements it, so H2b must follow H2.

## Tracks

| Track | Owner | Content | Accepted when |
|---|---|---|---|
| **H1** | platform engineer 2 | hit and bow | GameTests: each vanilla projectile against a refused block and entity; piercing; target, bell, TNT; the ammunition counted for bow, crossbow, Multishot, Infinity and creative with **only** this hook subscribed; replaced arrow; skeleton |
| **H2** | platform engineer 2, after H1 | potions, `AreaEffectCloudBridge` | GameTests: refused, intensity 0 and edited, entity added, unedited equals the game; cloud edited, refused, empty |
| **H1b, H2b** | `paper-plugin-engineer` | the events, the `AreaEffectCloud` wrapper, `ThrownPotion` members, both plain and facade | differentials: GriefPrevention with a chorus flower and a harmful potion, WorldGuard with both potions |

Files and the split with ADR-064 are in its "Tracks" section. Engineer 2 owns `ProjectileWeaponRefusalMixin`, `AmmoRefund`, `PluginSpawnRefusal`, the `Projectile`, `ThrownPotion` and skeleton Mixins, `ErisEntityHooks`, `McEntity` and a new `ErisProjectileHooks`.

## Consequences

- `bridge-api` grows by eight types and two accessors. No bootstrap port and no `ReleaseManifest` change.
- Pack Mixins on these classes **[scan]**: Supplementaries in `ProjectileWeaponItem` (`useAmmo`, `draw`) and `AbstractSkeleton` (the quiver takes the arrow before the event, so a refused skeleton shot costs its quiver one), and Moonlight in `ThrownPotion#dowseFire`. None was found that wraps a call hooked here.
- Without plugins each site is one null check.

## Compared with the reference projects

By design, not read for this document: Arclight, Youer and Mohist inherit CraftBukkit's sites. Adopted: the same decision points. Avoided: replacing `applySplash`, which would drop what mods add to it.
