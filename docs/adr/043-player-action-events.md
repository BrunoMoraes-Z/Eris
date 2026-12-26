# ADR-043: Player action events (game mode, food, health, consume, beds, shearing, fishing)

- Status: Proposed; design by `eris-architect`. The contracts landed with this ADR; game mode, food and health (tracks P1a and P1b) and consume, beds, shearing and fishing (P2 and P3) are implemented on both sides. Owner questions at the end carry defaults
- Date: 2026-12-24
- Relates to: ADR-008 (hybrid events), ADR-009 (threading), ADR-016 (fake players), ADR-027 (dispenser), ADR-028 and ADR-031 (mod veto, plugin cancel), ADR-030 (deciding at the action site), ADR-039 (hook form, order rule, differential method), roadmap M4
- ADR-040 and ADR-042 belong to other branches.
- Evidence tags: **[verified]** read for this ADR in the NeoForge 21.1.268 sources and bytecode, in Paper 1.21.1 build 133 (SHA-256 of `paper-reference.properties`, bytecode read with `javap` and a decompiler) or in a static scan of the test pack (76 jars and their nested jars, 1057 Mixin classes, all SHA-256 equal to `mods.txt`). **[inferred]** follows from those but was not run. **[to verify]** is for the implementer. Behaviour is described, not copied (ADR-011).

## Context

`FiredEvents` has none of the events below. Who listens, by constant-pool scan of the pinned plugin jars **[verified]**:

| Event | WorldGuard 7.0.12 | EssentialsX 2.21.0 | GriefPrevention 16.18.5 | WorldEdit, FAWE |
|---|---|---|---|---|
| `PlayerGameModeChangeEvent` | yes | yes (jails) | no | yes |
| `FoodLevelChangeEvent` | yes | yes | no | no |
| `EntityRegainHealthEvent` | yes | yes | no | no |
| `PlayerItemConsumeEvent` | yes | no | no | no |
| `PlayerBedEnterEvent` | yes | no | no | no |
| `PlayerShearEntityEvent` | yes | no | no | no |
| `PlayerFishEvent` | yes | yes | yes | no |

## Scope

**In (9 events):** the seven above, plus `PlayerBedLeaveEvent` (requested; the pair of bed enter) and `BlockShearEntityEvent` (the dispenser half of shearing: the same decision and the same payload).

**Left out:**

| Event | Why |
|---|---|
| `EntityExhaustionEvent` | Fired for movement, jumping, attacks and mining, so very often; no pinned plugin listens |
| `PlayerBedFailEnterEvent` | Paper-only; its main use, the exploding bed, takes another path on NeoForge (section 5). Next candidate, together with that path |
| `PlayerDeepSleepEvent`, `TimeSkipEvent` | Night skipping is a world topic, with command and API sources of its own |
| `PlayerSetSpawnEvent`, `PlayerSpawnChangeEvent` | Beds are one of six causes; needs its own design |
| `PlayerShearBlockEvent` | Hives and pumpkins: block changes, refusable through `PlayerInteractEvent` |
| `EntityTransformEvent` | A sheared mooshroom is one of many causes |
| `EntityDropItemEvent` | Belongs with the item spawn events (the parallel track) |
| `PlayerStopUsingItemEvent` | Cannot be cancelled; no pinned plugin listens |
| `ProjectileLaunchEvent` for the bobber | Belongs with projectiles |

## Options

1. A NeoForge listener at `LOW` with a final-veto wrap (ADR-008, ADR-031). Events exist for game mode, healing and bed entry; for the other actions NeoForge has none, or one that comes too late.
2. **Hook the result of NeoForge's own event method where the event exists, and the action site elsewhere** (the ADR-039 form). Chosen.
3. Replace the methods as Paper does. Rejected: `@Overwrite` is forbidden and collides with mods.

Option 2 still puts the NeoForge event first: its listeners decide, then Eris asks the plugins about the result, once, and the answer is final without `FinalVerdicts`.

## Decision

### 1. Common rules

- Form, order and priorities are those of ADR-039 section 1: `@ModifyExpressionValue` with `order = 100`, `@ModifyReturnValue` at the high priority, `@WrapWithCondition` (v2) on calls whose result is unused, `require = 1`, a `MixinAudit` GameTest each. Two forms are added:
  - `@ModifyReceiver`, which returns the receiver unchanged and only **notes** the cause of the call that follows, or swaps the used stack (section 4).
  - `@WrapMethod`, for leaving a bed only (section 5).
- Every handler reads one volatile switch first, then requires a server level and the server thread. Player hooks also require a `ServerPlayer` that is not a `FakePlayer`.
- No payload is `Vetoable`: what a mod stopped fires nothing. **This differs from ADR-028** for the three actions that have a NeoForge event: a listener with `ignoreCancelled = false` does not hear of a change a mod cancelled. No `[plugins.veto]` key applies.
- A handler that fails logs once and answers with the game's own value.
- **Cause note.** NeoForge's methods carry no cause. A note is one main-thread record (entity, cause, server tick), written only while the hook has a subscriber. The NeoForge event built next claims it at its construction, before any listener runs, and clears it in every case; it is dropped when the entity or the server tick differs (`MinecraftServer#getTickCount`: the game time stands still under `/tick freeze`). A claim is keyed by the identity of its event until the method returns, so a mod listener that heals or changes a mode inside the event takes nothing from it. Left over: a mod that swallows the noted call leaves a note that a later call for the *same entity in the same tick* would claim, and a mod that heals another entity between the noted call and the event's construction (in a wrapper of the call) clears it.

### 2. Game mode

**Paper [verified].** `ServerPlayerGameMode#changeGameModeForPlayer` fires `PlayerGameModeChangeEvent(player, new mode, cause, cancelMessage)` when the mode differs, before anything changes. Causes: `COMMAND` (`/gamemode`), `DEFAULT_GAMEMODE` (`/defaultgamemode` with a forced mode, and at login), `HARDCORE_DEATH`, `PLUGIN` (`Player#setGameMode`), `UNKNOWN` (everything else). The message argument is `Component.empty()` for the two commands and null otherwise. **The cancel message is never shown** in build 133: `ServerPlayer#setGameMode` returns null for a cancelled event, so the commands never reach their branch for it. The contract therefore has no message.

**NeoForge [verified].** `ServerPlayer#setGameMode` calls `CommonHooks#onChangeGameType`, which posts `PlayerChangeGameModeEvent` (cancellable, the mode can be replaced) and returns the mode, or null for a cancel; null ends the change.

- **Hook:** `@ModifyReturnValue` on `onChangeGameType`. Nothing fires for null or for the current mode. A cancel returns null.
- **Causes:** `@ModifyReceiver` on the `setGameMode` call in `GameModeCommand#setMode`, `DefaultGameModeCommands#setMode` and the respawn branch of `ServerGamePacketListenerImpl#handleClientCommand`; `McPlayer#setGameMode` notes `PLUGIN` itself. A mod's own command is `UNKNOWN`.
- **Not fired:** the forced game mode at login (the player is not known to the bridge yet), and a mod that calls `changeGameModeForPlayer` directly.

### 3. Food and health

**`FoodLevelChangeEvent` on Paper [verified]:**

| Site | Arguments | After a cancel |
|---|---|---|
| `FoodData#eat(ItemStack, FoodProperties)`, from `Player#eat` | (player, old + nutrition, copy of the stack) | no food, no saturation; the item is used up |
| `FoodData#tick`, exhaustion above 4 with no saturation, not peaceful | (player, max(old - 1, 0)), no item; also fires for 0 to 0 | level kept; the exhaustion is spent |
| `CakeBlock#eat` | (player, old + 2), no item | the slice is still eaten |
| `SaturationMobEffect` | (player, old + amplifier + 1), no item | nothing added |

The reported level is not limited to 20. A changed level adds the difference; the saturation of the item stays, that of cake and effect is computed from the difference. Paper sends the health packet afterwards in all four cases. Peaceful difficulty and `setFoodLevel` fire nothing.

No NeoForge event exists. **Hooks:** `@WrapWithCondition` on the `FoodData#eat` call in `Player#eat`, `CakeBlock#eat` and `SaturationMobEffect#applyEffectTick`; `@ModifyExpressionValue` on the only `Math.max(int, int)` of `FoodData#tick`.

- Unchanged: the game's own call runs, so mods' hooks inside `FoodData` still see it. Changed: the handler applies the difference through the public methods of `FoodData` and answers "do not run". The result is limited to 0 to 20 everywhere; Paper does not limit a changed level in the exhaustion case.
- After a refused or changed meal the platform sends the health packet, because the client ate by itself.
- **Not covered:** mods that write `FoodData` directly. In the test pack: Farmer's Delight pies, the cake of Create Crafts & Additions, Supplementaries pancakes, Mekanism's canteen and injection unit, Twilight Forest's Experiment 115, Industrial Foregoing, Artifacts, FTB Essentials `/feed` and `/heal` **[verified: call scan]**. `FoodData` does not know its player, so a general hook needs a field on it; not worth it for an event that protects nothing.

**`EntityRegainHealthEvent` on Paper [verified].** `LivingEntity#heal` fires (entity, amount, reason, isFastRegen) when the health is above 0 and the entity is in the world, also at full health. Cancel: nothing. Otherwise the edited amount is added.

| Reason | Site |
|---|---|
| `SATIATED` | `FoodData#tick`, both branches; fast for the first |
| `REGEN` | peaceful difficulty in `Player#aiStep`; wither, horse and allay healing over time |
| `MAGIC_REGEN`, `MAGIC` | regeneration effect; instant health, and harm on undead |
| `EATING` | feeding wolf, cat, camel, horse, llama |
| `WITHER_SPAWN`, `WITHER` | the wither's charge; its skull killing something |
| `ENDER_CRYSTAL` | the dragon; fired beside `heal`, which it does not use |
| `CUSTOM` | everything else, iron golem repair included |

**Hook:** `@ModifyReturnValue` on `EventHooks#onLivingHeal`, the first statement of `LivingEntity#heal`; it returns the amount after `LivingHealEvent`, or 0 for a cancel **[verified]**. Fires for an amount above 0 and a living entity with health above 0 that `isAddedToLevel()`. A cancel returns 0. A mod that calls `EventHooks#onLivingHeal` itself fires the event too, with `CUSTOM`, whether or not it heals afterwards.

- **Reasons** by cause note, `@ModifyReceiver` on the `heal` call in `FoodData#tick`, `Player#aiStep`, `RegenerationMobEffect`, `HealOrHarmMobEffect` (both calls), `WitherBoss` (both) and `WitherSkull`.
- **Known differences.** Fed or slowly healing *animals* report `CUSTOM` instead of `EATING` or `REGEN`: six more Mixins for a label (owner question 2). The dragon's crystals fire nothing. A negative amount heals nothing; Paper would take health.
- Mods' heals fire with `CUSTOM`, for every living entity.

### 4. Consuming an item

**Paper [verified].** `LivingEntity#completeUsingItem`, server players only, after the use particles and before the item acts: `PlayerItemConsumeEvent(player, copy of the stack, hand)`. Cancel: the use stops and inventory and health are resent. A changed item acts in place of the real one, and what is left of it goes to the hand. A replacement overwrites the hand whatever the result was. The food event of the same meal comes after it.

NeoForge's `LivingEntityUseItemEvent.Finish` is posted *after* `finishUsingItem` ran **[verified]**, too late to refuse.

**Hooks**, all in `LivingEntity#completeUsingItem`:

1. `@ModifyExpressionValue` on the second `isUsingItem` (the guard of the branch). A refusal stops the use, resends inventory, health and food, and answers false.
2. `@ModifyReceiver` on `ItemStack#finishUsingItem`: the changed stack, if any.
3. `@ModifyExpressionValue` on the result of `EventHooks#onItemUseFinish`: the replacement, if any, after mods had their say on the result.

The answer travels from 1 to 3 in one main-thread record bound to the player and the game time.

- **Known differences:** a refused use plays no final particles or sound. The effects a client predicts from a refused suspicious stew are taken back by a special call on Paper; Eris sends the same packets (implemented from that call; not observed with a real client). Paper also resends the inventory after every completed use, and so does Eris while a plugin listens.
- Potions, milk, honey and mod items that finish a use come through here, as on Paper. The Supplementaries lunch basket is reported as the basket **[inferred]**.

### 5. Beds

**Enter, Paper [verified].** `ServerPlayer#startSleepInBed` computes the result, returns at once for `OTHER_PROBLEM`, and otherwise fires `PlayerBedEnterEvent(player, bed, result)` for successes and failures alike. `useBed()`: `ALLOW` sleeps in spite of the failure, `DENY` answers `OTHER_PROBLEM` (no message), `DEFAULT` keeps the result. `setCancelled(true)` is `DENY`. The respawn point is already set by then.

**NeoForge [verified].** The result goes through `EventHooks#canPlayerStartSleeping` (`CanPlayerSleepEvent`), where a mod may set or clear the problem.

- **Hook:** `@ModifyReturnValue` on `canPlayerStartSleeping`, with the vanilla result as `@Local(argsOnly = true)`. The reported result is the one after the mods.
- **A plugin's allow** overrides the *game's* refusal, as on Paper. It does not override a *mod's*: when the result is a problem that differs from the vanilla one, the allow is ignored (ADR-031 Amendment A: a mod's explicit deny beats a plugin allow). This is the only hook of this ADR that can turn a "no" into a "yes".
- Mod beds and sleeping bags that call `startSleepInBed` are covered (Undergarden, Sophisticated Backpacks **[verified: call scan]**).
- **Gap, exploding beds.** In the nether and the end `BedBlock` explodes before it asks to sleep **[verified]**, so nothing fires. Paper does fire there, with `NOT_POSSIBLE_HERE`; a cancel does not stop the explosion on Paper either, only an allow or `PlayerBedFailEnterEvent` does. The click and the explosion can be refused through their own events.

**Leave, Paper [verified].** `ServerPlayer#stopSleepInBed`, sleeping players only: `PlayerBedLeaveEvent(player, bed, true)`; the bed is the player's own block when unknown. A cancel skips everything, whatever the caller (button, morning, damage, teleport, disconnect). `setSpawnLocation` has no effect: the value is never read.

- NeoForge's `PlayerWakeUpEvent` cannot be cancelled and comes too late.
- **Hook:** `@WrapMethod` on `ServerPlayer#stopSleepInBed`; a refusal does not call the original. The method has three effects (packet, `super`, teleport), so three conditions with shared state would be more fragile. It allocates one small object per call without a subscriber; accepted, since a player gets up at human rate. It is the one exception to "0 B when idle".
- A mod that wakes a player with this method (Corail Tombstone before a teleport **[verified: call scan]**) can be refused, as any caller on Paper.

### 6. Shearing

**Paper [verified].** Sheep, mooshroom, snow golem and bogged fire `PlayerShearEntityEvent(player, entity, shears, hand, drops)` from `mobInteract`; the drops are rolled *before* the event and exactly the event's list falls. A cancel answers "pass": no wear. The dispenser fires `BlockShearEntityEvent(dispenser, entity, shears, drops)` for each entity in front of it; a cancel goes on to the next entity.

**NeoForge [verified].** The `mobInteract` branches are dead code. Both paths ask `IShearable#isShearable`, then call `onSheared`, which shears *and* returns the drops: `ShearsItem#interactLivingEntity` and `ShearsDispenseItemBehavior#tryShearLivingEntity`. No event exists.

- **Hooks:** in each of the two methods, `@ModifyExpressionValue` on `isShearable` (a refusal answers false, the game's own "not now", with Paper's result for both paths) and on the result of `onSheared` (the list a plugin set).
- **Drops are a forecast.** They cannot be known without shearing. The platform rolls a list of its own when a listener asks: wool for a sheep, five mushrooms, a pumpkin, the bogged's loot table; empty for a mod entity. If no listener sets drops, the game's own fall, mods' additions included, so a sheep's reported amount may differ from what falls. If one does, exactly those fall. The binding must also notice a changed stack inside `getDrops()`, since Paper's stacks are live.
- **Dispenser position.** The method only knows the block in front, so `DispenserMixin` records the current `BlockSource` while the shear hook has a subscriber. A behaviour run by a mod without a dispenser fires nothing.
- **Covered:** mod entities with `IShearable` (Undergarden's mog) and shears that extend `ShearsItem`. **Not covered:** mods that call `onSheared` themselves: Mekanism's shearing module, Ars Nouveau's cut spell, Industrial Foregoing's rancher **[verified: call scan]**.

### 7. Fishing

**Paper [verified].** `PlayerFishEvent(player, caught, hook, hand, state)`:

| State | Site | Caught, hand | After a cancel |
|---|---|---|---|
| `FISHING` | `FishingRodItem#use`, before sound and spawn | none, hand | no bobber |
| `LURED`, `BITE` | `FishingHook#catchingFish` | none, no hand | the fish is gone, waiting starts over |
| `FAILED_ATTEMPT` | the same, when the bite ran out | none, no hand | ignored |
| `CAUGHT_ENTITY` | `FishingHook#retrieve` | the entity, hand | returns 0, the bobber stays |
| `CAUGHT_FISH` | the same, per item, with 1 to 6 experience set | the item entity, not in the world yet; hand | returns 0, the bobber stays, no item, experience or statistic |
| `IN_GROUND`, `REEL_IN` | the same, after the above, on the ground or with nothing | none, hand | returns 0, the bobber stays |

NeoForge has `ItemFishedEvent` only: cancellable, after the loot roll; a cancel removes the bobber **[verified]**.

| State | Eris hook |
|---|---|
| `FISHING` | `@WrapWithCondition` on `addFreshEntity` in `FishingRodItem#use`; a refusal also clears `player.fishing` |
| `LURED` | `@ModifyExpressionValue` on the second `Mth.nextInt` of `catchingFish`; a refusal answers 0 |
| `BITE` | the same on the third read of `timeUntilHooked` (the test after the countdown); a refusal answers 1, so no bite starts and the next tick begins to wait again |
| `FAILED_ATTEMPT` | `@WrapWithCondition` on the first `SynchedEntityData#set`, always answers "run" |
| `CAUGHT_ENTITY`, `IN_GROUND`, `REEL_IN` | `@ModifyExpressionValue` on `shouldStopFishing` in `retrieve`; a refusal answers true, and the method returns 0 with the bobber still there |
| `CAUGHT_FISH` | below |

- **Catch.** `@ModifyExpressionValue` on `ItemFishedEvent#isCanceled`, after every mod. The handler builds the item entities of the whole catch and fires once per item. Allowed: `@ModifyExpressionValue` on the `new ItemEntity` and on the experience `nextInt` hand the game those very entities and the event's experience; a `@WrapWithCondition` skips an orb of zero. Refused: it answers "cancelled", a `@WrapWithCondition` keeps the bobber from being discarded and a `@ModifyReturnValue` answers 0. **One refusal refuses the whole catch:** nothing was spawned, so nothing is lost or doubled. On Paper, items before the refused one were already given and the fish can be reeled in again.
- **One question per reel-in.** The states of `retrieve` exclude each other on Eris; Paper asks a second time (`IN_GROUND`) when a catch or a hooked entity is also on the ground.
- **Hand:** `retrieve` does not know it; it is the main hand when the used stack *is* the main hand stack, otherwise the off hand.
- **Known differences.** A refused cast still plays its sound, swings the arm and counts the use statistic; Paper answers "pass". A refused catch triggers no advancement criterion. A refused bite may show a few bubbles.
- **`FishHook`.** The binding needs a wrapper (plain and facade). The contract gives open water and the hooked entity; wait and lure times, angles, weather influence and `pullHookedEntity` need fields NeoForge does not have and throw, as other missing members. Plugins that shorten the wait do not work yet (owner question 3).
- A mod rod that overrides `use` with its own code fires no `FISHING`; a bobber extending `FishingHook` fires the rest if it calls the base methods.

### 8. Who the actor is (ADR-016)

- Game mode, food, consume, beds, fishing and shearing by hand: **real players only**. A `FakePlayer` that shears or eats keeps NeoForge's behaviour and fires nothing.
- Health and the dispenser fire for **every source**: there is no player to skip.

### 9. Mods on the same methods

Static scan of the test pack **[verified]**; joint behaviour is **[to verify]** with an order probe and a pack boot under `-Dmixin.debug.verify=true`.

| Method | Mod | Meets an Eris hook? |
|---|---|---|
| `FoodData#tick` | L_Ender's Cataclysm: `@WrapOperation` on `heal(F)V` | **Yes**, the call Eris notes the reason on. If the mod skips the heal, the note expires with the tick. Order probe required |
| `Player#eat` | Artifacts: `@Inject` at the head | No, runs earlier |
| `Player#canEat` | Farmer's Delight | No |
| `LivingEntity#triggerItemUseEffects` | Create (cancellable), Supplementaries | No, after our guard |
| `ShearsItem#createToolProperties` | Moonlight | No |
| `FishingHook`, `FishingRodItem`, `BedBlock`, `CakeBlock`, the effects, the withers, `ServerPlayerGameMode`, the two commands, `ShearsDispenseItemBehavior`, `EventHooks`, `CommonHooks` | none | No |

No mod of the pack targets `completeUsingItem`, `stopSleepInBed` or `setGameMode`. The full ATM10 was not scanned.

### 10. Performance

**No subscriber:** one volatile read per site, 0 B before and after C2, proved as in ADR-039 section 9 (merged handler alone, C1 and C2, with an allocating control). Exception: `@WrapMethod` of section 5.

**No hook runs every tick for every player.** The food hook sits inside the exhaustion branch and the heal hooks inside the branches that heal, so an idle player adds no read at all; NeoForge posts `LivingHealEvent` there anyway. Only a bobber in the water is read each tick while a fish approaches.

| Hook | Expected rate | Budget with an empty listener, Eris's share (provisional) |
|---|---|---|
| health | at most 2 per second for a hurt player with a full bar; mobs with regeneration; mod heals | 1 us, 400 B |
| food | at most one per 4 points of exhaustion; each tick under the saturation effect | 1 us, 400 B |
| the rest | human rate | 10 us, no allocation limit |

The load GameTest: 200 hurt mobs with regeneration and 1000 heals a tick, three states (no plugin, empty listener, WorldGuard); target with an empty listener at most +0.5 ms for the 1000 heals. The first accepted run records the baseline and a later result above twice that blocks the merge. **Recorded baseline** (`PlayerStateGameTests#healLoadStaysWithinBudget`, Ryzen 9 5900HX, JDK 21.0.2, two runs; the two states alternate every round and each keeps its smallest round): 1000 heals take 24 to 26 us and 48 B per heal without a plugin, 84 to 105 us and 280 B per heal with an empty listener, so Eris's share is +60 to +79 us per 1000 heals and 232 B per heal. The GameTest gates at +1 ms and +400 B; the twice-the-baseline rule is applied by reading its `ERIS-LOAD` line, since timings of this size vary too much between machines to assert. The WorldGuard state is measured with track P1b by `HealPerfTest` on real servers, with the binding and the Bukkit event included: 200 heals a tick (the game merges a second instant effect of a tick, so one command heals each of 200 pigs once), 40 000 events per window of 200 ticks. Allocation per heal on Eris over no listener: +379 B with an empty listener (inside the 400 B budget, which was Eris's share of the platform alone) and +428 B beside WorldGuard 7.0.12; Paper build 133 allocates no more with a listener than without one. CPU time was inside the noise of the loaded machine of that run (Ryzen 9 5900HX, other builds running): the main thread used 2.3 to 3.8 s of CPU per window in every state, on both servers, so the +0.5 ms target is not confirmed by it. Items and drops are read only when a listener asks; the binding must keep that.

## Contracts (landed with this ADR)

All additive, default `HookPoint.none()`, `@AnyThread` to read, fired on the main thread.

| Hook | Payload | Editable |
|---|---|---|
| `PlayerHooks#gameModeChange` | `GameModeChange` | cancel |
| `PlayerHooks#foodChange` | `FoodChange` | level, cancel |
| `PlayerHooks#consume` | `ItemConsume` | item, replacement, cancel |
| `PlayerHooks#bedEnter` | `BedEnter` | three-valued `use` |
| `PlayerHooks#bedLeave` | `BedLeave` | cancel |
| `PlayerHooks#fish` | `PlayerFish`, with `FishingHookBridge` | experience, the caught item's stack, cancel |
| `EntityHooks#regainHealth` | `HealthRegain` | amount, cancel |
| `EntityHooks#shear` | `EntityShear` (player or dispenser) | drops, cancel |

No existing signature changed. Tests: `PlayerActionPayloadsTest`, and the closed hook set of `ThreadContractTest`.

## Tracks

At most two at once: the platform half (a) and the binding half (b) of one topic; (b) works on the fake bridge from the first day. The binding subscribes a hook only while a plugin listens, by whatever mechanism ADR-042 leaves in place, so (b) starts after ADR-042 is merged.

| Track | Owner | Content |
|---|---|---|
| **P1a** | `neoforge-platform-engineer` | sections 2 and 3, the cause note, load GameTest, order probe with Cataclysm's form of wrap |
| **P1b** | `paper-plugin-engineer` | the three events, `FiredEvents`, `PlayerStateDifferentialTest` |
| **P2a** | `neoforge-platform-engineer` | sections 4 and 5 |
| **P2b** | `paper-plugin-engineer` | the three events, `ConsumeAndBedDifferentialTest` |
| **P3a** | `neoforge-platform-engineer` | sections 6 and 7, `FishingHookBridge` |
| **P3b** | `paper-plugin-engineer` | the three events, `FishHook` wrapper, `ShearAndFishDifferentialTest` |

### Acceptance

- Each (a): a GameTest per hook for allow, cancel and every edit; `FakePlayer` fires nothing; a mod's cancel fires nothing; 0 B idle; `ParityTest` unchanged; `MixinAudit` for each class.
- Each (b): events built with Paper's constructor arguments, unit tests on the fake bridge, and the differential below with 0 undocumented differences. `eris-reviewer` reviews (a) and (b) separately; the pack boots under `-Dmixin.debug.verify=true`.
- Same jars and script on Paper build 133 and Eris; steps are real actions (client packets, console commands), never a call to the Bukkit event. A fixture logs each event with its values; a second one cancels or edits on command.

| Test | Steps |
|---|---|
| `PlayerStateDifferentialTest` | `/gamemode`, `/defaultgamemode` with a forced mode, `Player#setGameMode`, each allowed and refused; eat bread nearly full, eat cake, `/effect` saturation, hunger until the bar drops; heal by food, `/effect` regeneration and instant health, peaceful; WorldGuard `natural-hunger-drain`, `natural-health-regen` and `game-mode` flags |
| `ConsumeAndBedDifferentialTest` | drink a potion and eat, with cancel, changed item and replacement; bed by day, by night, beside a monster, too far, each with default, deny and allow; leave by button, morning and damage, refused once |
| `ShearAndFishDifferentialTest` | shear the four entities by hand and by dispenser, with cancel and set drops; cast, reel in empty, from the ground and with an entity, a catch with a changed item and no experience, a refused catch reeled in again |

Random values (wool amount, wait, loot, natural experience) are compared by kind or set by the fixture, never by value. `MinimalClient` can click blocks and use items today; the bed button, holding a use to its end and the reel-in timing are **[to verify]** and may need additions in `testkit`.

## Consequences

- `bridge-api` grows by 9 types and 8 default methods; no bootstrap port and no `ReleaseManifest` change.
- About 20 new Mixin classes in `platform`, all small; the call ordinals of sections 4 and 7 are pinned to 21.1.268 and belong in `docs/PORTING.md`.
- The ADR-008 rule "NeoForge listener at `LOW`" is not used here, as in ADR-030 and ADR-039.

## Risks

- **Catches and consumed items** (sections 4 and 7) can lose or double an item when an edit and a mod's change meet. Conservation GameTests: 1000 random catches and 1000 random meals, with refusals and edits, counting the items.
- The pending item entity is exposed before it is in the world. Hangings do the same (ADR-039), but reading *and writing* the stack through `ItemBridge` on such an entity is **[to verify]**.
- A plugin that keeps a player asleep through a teleport or a disconnect leaves an odd state, as on Paper.

## Compared with the reference projects

Arclight, Youer and Mohist inherit CraftBukkit's sites (**[inferred]** from their design, not read for this ADR). Adopted: the same decision points. Avoided: replacing `FishingHook#retrieve`, `FoodData` and `completeUsingItem` as a whole, and bringing the dead shearing branches back beside NeoForge's own, which would skip mod entities.

## Owner questions (defaults applied)

1. **A plugin allow for sleeping.** Default: it beats the game's refusal (by day, with monsters near) but not a mod's.
2. **Reasons of animal healing.** Default: `CUSTOM` for fed animals, horses and allays; six more Mixins would give Paper's reason.
3. **Fishing wait times** (`FishHook#setWaitTime` and the like), used by plugins that speed up fishing. Default: a later track, once such a plugin is a target.
4. **The forced game mode at login.** Default: no event.
