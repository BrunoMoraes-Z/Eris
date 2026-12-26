# ADR-050: Weather and entity state events

- Status: Proposed; design by `eris-architect`. Weather and lightning (tracks E1a and E1b) are implemented, the entity state events (E2a and E2b) are implemented. Owner questions at the end carry defaults
- Date: 2026-12-24
- Relates to: ADR-016 (fake players), ADR-019 (persistent data format, not written), ADR-022 (`strikeLightning`, `ErisLightning`), ADR-027 (mob targets), ADR-028 and ADR-031 (mod veto, plugin cancel), ADR-039 (hook form), ADR-042 (handler lists), ADR-044 (entity spawn hook)
- Not here: ADR-043 (player actions), ADR-045 (entities changing blocks), ADR-046 (growth), ADR-062 (vehicles), ADR-047 (brewed and thrown potions, portals; not written)
- Evidence tags: **[verified]** read for this ADR in the NeoForge 21.1.268 patched sources, in the bytecode of Paper 1.21.1 build 133 (`javap` and a decompiler), in the bytecode of the plugin jars named below, or by a static scan of the test pack. **[inferred]** follows from those but was not run. **[to verify]** is for the implementer. Behaviour is described, not copied (ADR-011).

## Context

WorldGuard's `lightning` flag cannot stop a bolt on Eris, its settings against rain, thunder, zapped pigs and villagers and powered creepers do nothing, and a player in an `invincible` region still catches fire. Paper reports each of these through events that Eris does not fire.

Two cases look open but are mostly closed already **[verified]**. WorldGuard refuses the right click that tames a wolf, so `EntityTameEvent` matters to plugins that listen to it alone. The game puts the old fire ticks back when a burning arrow's damage is refused, so a protected animal does not keep burning.

### Who listens

Methods annotated `@EventHandler`, counted in 43 distinct plugin jars **[verified]**: the 12 pinned ones with a `plugin.yml` in `local/cache/service-plugins`, and the current Modrinth builds of 31 more. The sample is what could be downloaded. mcMMO, Citizens, Slimefun, Lands, Residence and others were not available and are not counted. Skript registers its events another way, so it is missing from the counts.

| Event | Plugins | Which |
|---|---|---|
| `EntityCombustEvent` | 6 | WorldGuard, EssentialsX, EliteMobs, LevelledMobs, RoseStacker, AdvancedPortals |
| `EntityCombustByEntityEvent` | 4 | GriefPrevention, EssentialsX, Towny, PvPManager |
| `EntityCombustByBlockEvent` | 0 directly | WorldGuard, tested with `instanceof` in the parent's handler |
| `EntityTransformEvent` | 6 | WorldGuard, CoreProtect, AuraSkills, EliteMobs, Quests, RoseStacker |
| `EntityZapEvent` | 3 | WorldGuard, Towny, RoseStacker |
| `PigZapEvent` | 2 | WorldGuard, RoseStacker |
| `EntityTameEvent` | 5 | WorldGuard, EliteMobs, LevelledMobs, MythicMobs, Quests |
| `LightningStrikeEvent` | 4 | WorldGuard, Towny, BentoBox, PvPManager |
| `WeatherChangeEvent`, `ThunderChangeEvent`, `CreeperPowerEvent` | 1 each | WorldGuard |

The last three have one listener each. They are in because WorldGuard is a pinned target, the settings behind them do nothing on Eris today, and each costs one small hook.

## Scope: 11 events

`WeatherChangeEvent`, `ThunderChangeEvent`, `LightningStrikeEvent`, `EntityCombustEvent`, `EntityCombustByBlockEvent`, `EntityCombustByEntityEvent`, `EntityTameEvent`, `EntityTransformEvent`, `EntityZapEvent`, `PigZapEvent`, `CreeperPowerEvent`.

Handler lists **[verified]**: the two combust subclasses use the list of `EntityCombustEvent`. `EntityZapEvent` extends `EntityTransformEvent` but has a **list of its own**, and `PigZapEvent` uses that one. All others have their own.

### Left out

| Event | Plugins | Why |
|---|---|---|
| `EntityTargetEvent`, `EntityTargetLivingEntityEvent` | 9 together | The next slice; see "Mob targets" |
| `EntityToggleGlideEvent` | 5 | Decided in the movement tick, and the client predicts it. It belongs with the player toggle events |
| `EntityPotionEffectEvent` | 3 | Plugins decide by cause (WorldGuard only by `CONDUIT`), and causes need a note at each source. A slice of its own |
| `EntityBreedEvent` | 3 | No protection plugin of the sample listens |
| `SlimeSplitEvent`, `EntityAirChangeEvent` | 0 | No listener. The air event would also sit in a per-tick path |
| `EntityTransformEvent` for `SPLIT`, `SHEARED`, `METAMORPHOSIS` | | Slimes, mooshrooms and tadpoles have action sites of their own. Shearing belongs to ADR-043 |

`ProjectileLaunchEvent` (11 plugins) and `ProjectileHitEvent` (10) lead the sample of events that no front owns. They are not entity state; they are the recommended front after this one.

## Decision

### 1. Hook form

The rules of ADR-039 section 1 apply: `@ModifyExpressionValue` (MEV), `@ModifyReturnValue` (MRV) and `@WrapWithCondition` (WWC) decide, `require = 1`, one `MixinAudit` GameTest per Mixin. A handler reads its volatile switch first, then requires a `ServerLevel` on the server thread, and fails open with one WARN. As in ADR-043, `@ModifyReceiver` returns the receiver unchanged and only **notes** the cause of the call that follows. A note is one main-thread record, written only while the hook has a subscriber, matched by the identity of the entity and cleared at the next decision whatever the outcome.

A `FakePlayer` never fires, as actor or as victim (ADR-016).

### 2. Weather

**Paper [verified].** The setters in `PrimaryLevelData` fire when the value changes, before it does; a cancel keeps the old value. Causes: `NATURAL` (weather cycle), `COMMAND` (`setWeatherParameters`), `SLEEP` (`resetWeatherCycle`), `PLUGIN` (`World#setStorm`, `setThundering`).

**NeoForge** has no weather event **[verified]**. Hook: WWC on the `setRaining` and `setThundering` calls in `ServerLevel#advanceWeatherCycle`, `#setWeatherParameters` and `#resetWeatherCycle`.

- **Fire only on a change, and never when the level data is a `DerivedLevelData`.** Its setters do nothing, but the weather cycle still runs for every dimension with sky light, so a mod dimension would report changes that never happen **[verified]**.
- **`McWorld#setRaining` and `#setThundering` must change.** They call `setWeatherParameters`, so they would report `COMMAND` and touch the other value. They ask with `PLUGIN`, then write their own value and set their own timer and the clear timer to 0, as Paper does.
- Known differences: after a refused sleep reset Paper keeps the remaining time, while NeoForge has already cleared it, so the game draws a new duration for the same weather. A mod that writes the level data directly fires nothing.

### 3. Lightning

**Paper [verified].** `ServerLevel#strikeLightning` fires for `WEATHER`, `TRAP` (skeleton horse), `TRIDENT` or `ENCHANTMENT` (`SummonEntityEffect`) and `CUSTOM` (`World#strikeLightning`). `/summon` fires `COMMAND` and a spawner `SPAWNER` from the entity-add path. A bolt added in any other way fires nothing. A bolt never fires `EntitySpawnEvent`.

**Hook: the existing `EntityJoinLevelEvent` listener of `ErisEntityHooks`**, before the spawn hook. Every bolt passes there, a mod's too, so one check covers all sources. It follows the ADR-028 and ADR-031 rules of the spawn hook: the payload is `Vetoable`, the cancel is final through `FinalVerdicts`, and the switch is `[plugins.veto] entities`.

- **Causes by note** at the add call in `ServerLevel#tickChunk` (`WEATHER`; the second `addFreshEntity`, not the horse), `SkeletonTrapGoal` (`TRAP`; the call is inside a lambda, `lambda$tick$0` in the development and in the installed server jar **[verified in E1a: the injector applies]**), `SummonEntityEffect` and `SummonCommand` (`COMMAND`). `McWorld#strikeLightning` notes `CUSTOM` itself. `McWorld#spawnEntity` notes `CUSTOM` too, as Paper's spawn reason does. Without a note the cause is `UNKNOWN`.
- **The note of `SummonEntityEffect` also carries the owner.** NeoForge spawns the bolt first and calls `setCause` afterwards **[verified]**, so at the join the causing player is still missing. The handler sets it on the bolt before it fires. Towny reads `getCausingEntity()` for a `TRIDENT` strike and skips the event without it **[verified]**.
- **As built (E1a):** `SummonEntityEffect` creates and adds the bolt inside one call (`EntityType#spawn`), so no bolt exists to match by identity when the note is made. Its note is a scope around that call, opened before it and closed on its result, matched by level.
- **`isEffect()` is true only for `World#strikeLightningEffect`.** Paper keeps it in a field of its own; a skeleton trap's bolt is visual only and answers false **[verified]**. NeoForge has just the visual flag, so the platform marks its own bolts.
- **Bolts no longer reach the spawn hook**, so Eris stops firing `EntitySpawnEvent` for them, as Paper.
- **`World#strikeLightning` returns the bolt even when it was refused**, as Paper does. Eris returns `null` today, which would now be a `NullPointerException` in the calling plugin. The binding marks the wrapper `notAdded()`.
- Known differences: a mod's own bolt fires with `UNKNOWN`, where Paper stays silent, so a region that denies lightning also stops mod lightning (owner question 2). A spawner's bolt is `UNKNOWN`. In a channeling strike the bolt stands at the block position during the event, not at the exact hit point.

### 4. Combust

**Paper [verified].** `Entity#igniteForSeconds(float)` fires a plain `EntityCombustEvent` for every caller. Seven sites fire a subclass instead: lava and fire blocks (`ByBlock`); lightning, burning arrows, small fireballs, a burning zombie's hit and the `Ignite` enchantment effect with an owner (`ByEntity`). The duration is in seconds and can be changed.

**Hook: WWC on the `igniteForTicks` call in `Entity#igniteForSeconds`**, the one place all callers share, mods included. Notes at the seven sites (`Entity#lavaHurt`, `Entity#thunderHit`, `BaseFireBlock#entityInside`, `AbstractArrow#onHitEntity`, `SmallFireball#onHitEntity`, `Zombie#doHurtTarget`, `Ignite#apply`) name the block or entity.

- **Changed duration:** the handler calls `igniteForTicks` with the new value itself and answers "do not run".
- **A refusal in a fire block or by lightning also takes one fire tick back.** Both sites raise the counter to 0 before they ignite. Without the correction the next tick raises it to 1 and the entity burns in spite of the cancel. Paper makes the same correction.
- **Lava** fires only for a `LivingEntity` that is not burning yet; otherwise the entity ignites without an event, as on Paper.
- `getCombuster()` for lava is the block at the entity's feet when that is lava, otherwise null. Paper remembers the last lava block it touched, and may answer null too.
- Not covered, as on Paper: `igniteForTicks`, `setRemainingFireTicks` and `Entity#setFireTicks`.

### 5. Tame

**Hook: MRV on `EventHooks#onAnimalTame`**, asked for wolves, cats, parrots, ocelots and horses, which are Paper's sites **[verified]**, and by mods that call it (L_Ender's Cataclysm and Occultism name it **[verified]**). A refusal answers true ("cancelled"). Nothing fires when a mod already refused. A mod that calls `tame` directly fires nothing.

### 6. Transform and zap

**Mob conversions: MEV on the result of `EntityType#create` in `Mob#convertTo`.** A refusal answers null, which the method already handles by returning null.

- **Not at `addFreshEntity`:** by then the equipment has been moved to the new mob, and a refusal would destroy it. Paper has exactly that loss. On Eris a refused mob keeps its equipment.
- Before it fires, the handler copies position, age, AI flag, name, persistence and invulnerability to the new mob, so plugins see a usable entity. The game repeats the same copies **[to verify: harmless for mod mobs]**. The new mob has no equipment yet during the event (known difference).
- **Reason from the two types:** villager to zombie villager `INFECTION`, zombie villager to villager `CURED`, zombie kinds in water `DROWNED`, skeleton to stray `FROZEN`, piglins `PIGLIN_ZOMBIFIED`, everything else `UNKNOWN`. A hoglin is `UNKNOWN` on Paper as well **[verified]**.
- **Reset the timer after a refusal**, or the game asks again every tick. NeoForge hands the timer's setter to `EventHooks#canLivingConvert`; an MRV there notes it while the hook is active. Zombie, skeleton and zombie villager get 300, piglin and hoglin 0. This matches Paper, except that Paper ends a refused cure, while on Eris it is asked again after the timer runs out.
- **As built (E2a):** two places of Twilight Forest use the result of `convertTo` without a null check and would stop the server on a refusal: `RisingZombie#aiStep` and `EntityUtil#convertEntity` (transformation powder, ominous fire). A conversion either of them asks for fires nothing; the hook finds them by a stack walk, only while a plugin listens. The other `convertTo` callers of the pack handle null **[verified in bytecode]**.
- **As built (E2a):** `TransformReason` values without a site here (`SHEARED`, `SPLIT`, `METAMORPHOSIS`) are not in the payload's enum. A `LIGHTNING` payload with a zombified piglin as replacement is `PigZapEvent` alone; any other is `EntityZapEvent`, then `EntityTransformEvent`.

**Pig and villager struck by lightning** do not use `convertTo`. Answering null at `create` would fall through to the normal strike and hurt the animal, but on Paper nothing happens to it. So: WWC on `EventHooks#onLivingConvert` decides, and the calls that follow (add to the world, `releaseAllPois` for the villager, `discard`) are skipped through a `@Share`d flag.

- A pig fires `PigZapEvent` only.
- A villager fires `EntityZapEvent`, then, if that was allowed, `EntityTransformEvent` with `LIGHTNING` **[verified]**. On Paper the witch has no position yet at the first event; on Eris it has.
- The game's "Villager ... was struck by lightning" line is logged even when the change is refused.

### 7. Creeper

WWC on the `entityData.set` call in `Creeper#thunderHit`, cause `LIGHTNING`. The strike still hurts and ignites the creeper, as on Paper. `SET_ON` and `SET_OFF` belong to the API setter, which Eris does not have.

### 8. Mods of the test pack

Static scan of 1057 Mixin classes **[verified]**, limited to Mixins that name their target by class and to the methods hooked here. CorgiLib and Oh The Trees You'll Grow inject into `ServerLevel#tickChunk`, where Eris only notes a cause. Two horse Mixins of Supplementaries use `convertTo`, one also `canLivingConvert`; their conversions fire `UNKNOWN` **[inferred]**. The scan found nothing else. The full ATM10 was not scanned **[to verify]**.

### 9. Performance

No subscriber: one volatile read per site and 0 B, proved in `NoPluginAllocationGameTests` for every hook. With a subscriber:

| Hook | Expected rate | Provisional budget per event, empty handler |
|---|---|---|
| combust | every tick for each mob burning in the sun and each burning fireball, as on Paper | 1 us, 400 B |
| lightning, tame, transform, zap, creeper, weather | rare | 10 us, no allocation limit |

The first accepted run records the baseline; twice the baseline blocks the merge.

**As built (E2b):** differential rows 1 to 7 are in `EntityStateDifferentialTest`, without the GriefPrevention half of row 2. The WorldGuard keys are `weather.disable-pig-zombification`, `weather.disable-villager-witchification` and `weather.disable-powered-creepers`. The rows were not each run with their hook off. One difference was found: a flame arrow lights itself inside the constructor of the arrow, before the game sets its owner, so Eris fires the plain form there where Paper names the shooter; the differential leaves projectiles out of its combust record.

## Contracts

All additive. They land with E1a and E2a and are reviewed there against this section.

| Change | Content |
|---|---|
| `WorldHooks#weather()`, default `none()` | `WeatherChange`: world key, `Kind` (`RAIN`, `THUNDER`), new state, `Cause`, `cancelled`. One hook; the binding picks the event by kind |
| `WorldHooks#lightning()`, default `none()` | `LightningStrike`: bolt, `Cause`, `vetoed`, `cancelled`. `Vetoable` |
| `EntityBridge#lightning()`, default empty | `LightningInfo`: made by `strikeLightningEffect`, causing player |
| `WorldBridge#strikeLightning` | Documentation only: a refused bolt is returned too; empty only when there is no world or no bolt |
| `EntityHooks#entityState()`, default a "none" instance | `EntityStateHooks` with `combust()`, `tame()`, `convert()`, `creeperPower()` |
| `EntityCombust` | entity, `Source` (`PLAIN`, `BLOCK`, `ENTITY`), optional block, optional entity, seconds (editable), `cancelled` |
| `EntityTame` | animal, player, `cancelled` |
| `EntityConversion` | original, replacement (not in the world yet), `Reason`, optional bolt, `cancelled` |
| `CreeperPower` | creeper, bolt, `cancelled` |

- Enum constants carry Bukkit's names. The entity payloads are not `Vetoable`: they are decided after every mod.
- `EntityStateHooks` is an interface of its own, like `EntityWorldHooks` of ADR-045, so the two branches meet in one line of `EntityHooks`.
- Contract test: `EntityStatePayloadsTest`; `ThreadContractTest` gains the new interface.

**Binding.** New classes `WeatherEvents` and `EntityStateEvents`. `convert()` is subscribed while either `EntityTransformEvent` or `EntityZapEvent` has a listener. The event constructors demand `Pig`, `PigZombie` and `Creeper`; the binding has none of them, so it needs wrappers, plain and facade. `ErisLightning` answers `getCausingPlayer`, `getCausingEntity` and `isEffect` from `LightningInfo`. `FiredEvents` gains the 11 classes.

## GriefPrevention and entity persistent data

GriefPrevention's `isHostile` calls `Entity#getPersistentDataContainer()` for hoglins, polar bears and pandas **[verified]**. Eris does not support that call, so the handler throws, and the failure boundary disables a plugin after 10 failures in its window. For GriefPrevention that means every claim is open.

- **It is reachable today** through entity damage, whose handler asks the same method **[verified in the bytecode, not run]**.
- `EntityCombustByEntityEvent` adds a second way for the same three animals. Accepted for this front, because fire usually comes with damage that already asks.
- `EntityTargetEvent` would throw each time one of these animals changes its target, without any player action. That blocks the target slice.

The fix is entity persistent data, a small track of its own that needs the entity part of ADR-019 first. ADR-048 (on another branch) has the container class. NeoForge's public `Entity#getPersistentData()` is a candidate for the storage.

## Mob targets: facts for the next slice

*Continued in ADR-052. The persistent data that blocked this slice is implemented (ADR-019).*

- `CommonHooks#onLivingChangeTarget` returns the event both for `Mob#setTarget` and for brain mobs, so one MRV covers most cases, mod mobs included **[verified]**.
- NeoForge posts it even when the target stays the same; Paper then fires nothing. The hook must compare.
- A plugin's own `setTarget` stays silent (ADR-027).
- `TEMPT` comes from `TemptGoal` and `TemptingSensor`, which never reach that method. GriefPrevention needs it. The experience orb (BentoBox) and `StopAttackingIfTargetInvalid` do not reach it either.
- Paper names a reason at about 30 sites. The sample reads only `TEMPT` and `TARGET_DIED`.

## Tracks

E1 and E2 are independent; within each, the platform half lands the contracts first.

| Track | Owner | Content |
|---|---|---|
| **E1a** Weather and lightning, platform | `neoforge-platform-engineer` | sections 2 and 3, `McWorld` changes |
| **E1b** The same, binding and test | `paper-plugin-engineer` | three events, `ErisLightning`, differential |
| **E2a** Entity state, platform | `neoforge-platform-engineer` | sections 4 to 7 |
| **E2b** The same, binding and test | `paper-plugin-engineer` | eight events, `Pig`, `PigZombie`, `Creeper`, differential |

If the day runs short, `convertTo` (the first half of section 6) is cut first: it has the most rules, and WorldGuard only needs the lightning half.

### Differential rows

Same jars and script on Paper build 133 and on Eris. A logging fixture records class, cause and actor. Every row has an unprotected control that **must** change, otherwise the row fails. Every refusal must come from the new event alone: where a plugin already refuses the click or the damage, the end state proves nothing, so the fixture cancels only the event under test. Each row must fail with its hook switched off; check that once.

**`WeatherDifferentialTest` (E1b, area `worlds`)**

| # | Action | Compared |
|---|---|---|
| 1 | `/weather rain`, `thunder`, `clear`, then `rain` twice | events, order, cause; nothing for the repeat |
| 2 | the same, refused by WorldGuard's weather and thunder settings; control: settings off | the weather afterwards |
| 3 | a fixture calls `setStorm` and `setThundering` | `PLUGIN`; the other value untouched |
| 4 | `/summon lightning_bolt` inside a region with `lightning deny`, control outside | `COMMAND`; bolt present; no `EntitySpawnEvent` |
| 5 | a fixture calls `strikeLightning` in both places | `CUSTOM`; the bolt is returned when refused |
| 6 | a channeling trident on a mob in a thunderstorm | `TRIDENT`; the causing player |

**`EntityStateDifferentialTest` (E2b, area `events`)**

| # | Action | Compared |
|---|---|---|
| 1 | an animal in fire and one in lava; the fixture cancels only the combust event, control allowed | `ByBlock`; fire ticks after some seconds; the refused one never burns |
| 2 | a burning arrow shot by the client; the fixture cancels only the combust event and the damage goes through, control allowed. Then the same in a GriefPrevention claim, events only | `ByEntity`, combuster and shooter; burning or not |
| 3 | a zombie in the sun; a fixture that changes the duration | plain event; fire ticks |
| 4 | taming a wolf; the fixture cancels only the tame event, control allowed, with enough bones that the control always succeeds | tamed or not |
| 5 | `/summon lightning_bolt` on a pig, a villager and a creeper, each with WorldGuard's setting on and off | event classes and order; entity type, health and powered state afterwards |
| 6 | a zombie under water with a short `DrownedConversionTime`, refused by the fixture, control allowed | reason; type; the number of asks in a fixed time |
| 7 | a zombie villager near the end of its cure, allowed | `CURED` |

WorldGuard 7.0.12 reads the weather settings from `weather.disable-weather` and `weather.disable-thunderstorm` **[verified in E1b]**; the keys of the other settings are **[to verify]**. The fields read are `disableWeather`, `disableThunder`, `disablePigZap`, `disableVillagerZap` and `disableCreeperPower`.

**GameTests**, for what Paper cannot show. `WeatherGameTests` (`worlds`): a level with derived data fires nothing; a mod bolt is `UNKNOWN`; a mod veto is sticky and a `LOWEST` mod cannot undo a plugin's cancel. `EntityStateGameTests` (`events`): `FakePlayer` silent; a refused conversion **keeps its equipment** and no item exists twice; no new ask before the timer runs out; a refused pig keeps its health and mods get no `LivingConversionEvent.Post`; notes never leak to another entity; each Mixin applied.

Then no-plugin parity, the allocation runs and a boot of the test pack under `-Dmixin.debug.verify=true`.

## Options rejected

1. **NeoForge listeners only.** `EntityStruckByLightningEvent` comes before the game knows whether a pig converts and has no replacement entity; `LivingConversionEvent.Pre` has only a type; there is no weather or ignition event.
2. **Hook `PrimaryLevelData`, as Paper.** It does not know its world.
3. **Decide combust at each of the seven sites.** More hooks, and mod callers of `igniteForSeconds` would fire nothing.

## Consequences

- `bridge-api` grows by eight public types and four default methods. No bootstrap port and no `ReleaseManifest` change.
- About 15 small Mixin classes. List them in `docs/PORTING.md`.
- `EntitySpawnEvent` no longer fires for lightning bolts.
- A plugin that refuses combust or lightning now also decides for mod sources that use the game's methods.

## Risks

- **The fire tick correction and the `convertTo` refusal** are the two places where a small error lets an entity burn or loses items. Differential row 1 and the equipment GameTest gate them.
- A listener that removes the entity during the event: the handler checks `isRemoved()` afterwards and answers a refusal.
- `EntityHooks`, `PaperBinding` and `FiredEvents` are also changed by ADR-043 and ADR-045. Merge those first where possible.

## Compared with the reference projects

Not read for this ADR. Adopted from Paper: events, causes and order. Avoided: patching the setters and `igniteForSeconds` with a second signature. Added: mod lightning, and equipment that survives a refused conversion.

## Owner questions (defaults applied)

1. **Mob targets** have as many listeners in the sample as combust (9 plugins each, counting subclasses), but they need entity persistent data first. Default: leave them for the next slice and do the persistent data track before it.
2. **Mod lightning.** Should `LightningStrikeEvent` fire for bolts that mods add? Default: yes, as `UNKNOWN`, so a region's `lightning deny` holds.
