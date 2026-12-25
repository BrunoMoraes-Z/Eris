# ADR-052: Mob target events

- Status: Implemented (track T1), design by `eris-architect`. Sections 2 to 4 are built, section 5 stays deferred. No-plugin parity and the test pack boot of the acceptance list are still to run
- Date: 2026-12-25
- Relates to: ADR-009 (threads), ADR-016 (fake players), ADR-019 (entity persistent data), ADR-027 (`setTarget` of the API), ADR-028 and ADR-031 (row 20 of both, superseded here), ADR-050 (hook form, notes, "Mob targets")
- Evidence tags: **[verified]** read for this ADR in the NeoForge 21.1.268 patched sources or bytecode, in the decompiled Paper 1.21.1 build 133 server, in paper-api 1.21.1 or in a plugin jar. **[inferred]** follows from those but was not run. **[to verify]** is for the implementer. Behaviour is described, not copied (ADR-011).

## Context

Eris fires neither `EntityTargetEvent` nor `EntityTargetLivingEntityEvent`. In a scan of 37 plugin jars, ten listen to or use them: BentoBox, CraftBook, EliteMobs, EssentialsX, LevelledMobs, MythicMobs, RoseStacker, Skript, Towny and GriefPrevention **[verified: class references]**.

**GriefPrevention 16.18.5 [verified].** `EntityDamageHandler#onEntityTarget` (`MONITOR`, `ignoreCancelled`) looks only at the kinds in its set of temptable half-hostile animals. With reason `TEMPT` it writes the "lured by a player" mark into the entity's persistent data. With **any other** reason it removes the mark. So an event too many is as wrong as a missing one, and `TEMPT` alone, without the other reasons, would leave marks that never go away. Both halves ship together.

ADR-050 held this slice back because the handler needs `Entity#getPersistentDataContainer`. That is implemented (ADR-019), so the block is gone.

### Paper [verified]

- `Mob#setTarget(target, reason, fireEvent)` does nothing when the target stays the same. Otherwise it fires `EntityTargetLivingEntityEvent`; a cancel keeps the old target, and a plugin may name another target or none.
- With no reason given and a null target the reason is `FORGOT_TARGET` when the old target is alive, else `TARGET_DIED`. With no reason and a target it logs a warning and says `UNKNOWN`.
- `CraftMob#setTarget`, the taming code of `CraftTameableAnimal` and anger restored from a save pass `fireEvent = false`.
- Brain mobs fire in `StartAttacking` and `StopAttackingIfTargetInvalid`. `TemptGoal#canUse` and `TemptingSensor#doTick` fire `TEMPT` each time they find a player, not only the first time.
- `EntityTargetLivingEntityEvent` has no handler list of its own; both classes use the list of `EntityTargetEvent`. Only one site fires the plain class: an allay that walks to an item.

### NeoForge [verified]

- `CommonHooks#onLivingChangeTarget` posts `LivingChangeTargetEvent` and returns it. `Mob#setTarget` calls it with `MOB_TARGET`, `StartAttacking` with `BEHAVIOR_TARGET`; both then read `isCanceled()` and `getNewAboutToBeSetTarget()`. Mod mobs pass there too.
- It is posted also when the target stays the same. `TargetGoal#canContinueToUse` calls `setTarget` every time it runs.
- `TemptGoal`, `TemptingSensor`, `StopAttackingIfTargetInvalid`, the experience orb, the wither's side heads, `BabyFollowAdult`, `GoToWantedItem` and `PrepareRamNearestTarget` post nothing.

## Decision

### 1. Main hook: `@ModifyReturnValue` on `CommonHooks#onLivingChangeTarget`

The handler runs after every mod listener. It asks the plugins and writes the answer into the returned event: `setCanceled(true)` for a cancel, `setNewAboutToBeSetTarget` for another target. The game reads it right after, so the answer is final without `FinalVerdicts`, without a wrap and without a `[plugins.veto]` key, like the other hooks of ADR-050.

**This supersedes row 20 of ADR-028 and of ADR-031.** Those planned a `LOW` listener that delivers a mod-cancelled event to plugins. Now a change a mod cancelled fires nothing. The re-entry guard is not needed either: a plugin's own `setTarget` is silent (section 2).

A `BEHAVIOR_TARGET` change with a null answer leaves the brain without a target, as on Paper.

### 2. When nothing fires

Each of these is a required test, because an extra event removes GriefPrevention's mark:

1. **A mod cancelled the change.**
2. **The target stays the same**: `getNewAboutToBeSetTarget()`, after mods, is the mob's `getTarget()`. Not compared for `BEHAVIOR_TARGET`, which runs only without a target.
3. **Writes of the bridge**: `McLivingEntity#setTarget` and the two `setTarget(null)` calls in `McEntity#setOwner`. The support class holds the mob being written, matched by identity and restored in a `finally`, so another mob that a mod retargets meanwhile still fires.
4. **A mob that is not in the world, when no note names the reason** (section 3). `NeutralMob#readPersistentAngerSaveData` sets the target while the entity loads, where Paper is silent. The test cannot be "not in the world" alone: a zombie reinforcement gets its target before it is added, and Paper fires for it.
5. **A `FakePlayer`** as the new target (ADR-016).
6. Off the server thread or outside a `ServerLevel`.

### 3. Reasons

A `@ModifyReceiver` on the `setTarget` call notes mob, target and reason, and returns the mob unchanged. The note is one main-thread record in static fields (no allocation), written only while the hook has a subscriber, matched by identity of the mob and of the target the game asked for: `getOriginalAboutToBeSetTarget()`, not the new one, or a change a mod redirected would lose its reason. The next decision reads and clears it whatever the outcome, the silent ones included, and **before** it calls a plugin, because a listener can cause another target change.

| Site | Reason |
|---|---|
| `HurtByTargetGoal#start` | `TARGET_ATTACKED_ENTITY` |
| `HurtByTargetGoal#alertOther` | `TARGET_ATTACKED_NEARBY_ENTITY` |
| `NearestAttackableTargetGoal#start` | `CLOSEST_PLAYER` for a `ServerPlayer`, else `CLOSEST_ENTITY` |
| `TargetGoal#canContinueToUse` | `CLOSEST_ENTITY` |
| `TargetGoal#stop` | `FORGOT_TARGET`, also when the target is dead |
| `OwnerHurtByTargetGoal#start`, `TraderLlama$TraderLlamaDefendWanderingTraderGoal#start` | `TARGET_ATTACKED_OWNER` |
| `OwnerHurtTargetGoal#start`, `Vex$VexCopyOwnerTargetGoal#start` | `OWNER_ATTACKED_TARGET` |
| `DefendVillageTargetGoal#start` | `DEFEND_VILLAGE` |
| `IronGolem#doPush` | `COLLISION` |
| `Bee$BeeHurtByOtherGoal#alertOther`, `Panda$PandaHurtByTargetGoal#alertOther` | `TARGET_ATTACKED_ENTITY` |
| `ZombifiedPiglin#alertOthers` (the call is in a lambda) | `TARGET_ATTACKED_NEARBY_ENTITY` |
| `Raider$HoldGroundAttackGoal#start` and `#stop` | `FOLLOW_LEADER` |
| `Phantom$PhantomAttackPlayerTargetGoal#canUse`, `BeehiveBlock#angerNearbyBees`, `BeehiveBlockEntity#emptyAllLivingFromHive` | `CLOSEST_PLAYER` |
| `Zombie#hurt` (the reinforcement) | `REINFORCEMENT_TARGET` |
| no note, `BEHAVIOR_TARGET` | `CLOSEST_PLAYER` for a `ServerPlayer`, else `CLOSEST_ENTITY` |
| no note, null target | `FORGOT_TARGET` when the old target is alive, else `TARGET_DIED` |
| no note, a target | `UNKNOWN`, without a log line: a mod's own goal is the normal case here |

The `INVOKE` targets of the goal and block classes exist in the development jar **[verified]**. The owner of the call differs by class (`Mob`, `IronGolem`, `Panda`, `Vex`, `Phantom`, `Raider`, `Bee`). The calls in `IronGolem`, `Zombie` and the `ZombifiedPiglin` lambda were read in the source only; the lambda's name in the installed server jar is **[to verify]**.

If time runs short, the first six rows, the three "no note" rows and section 4 are the minimum. The other rows then report `UNKNOWN`; list them as open.

### 4. `TEMPT`

| Site | Hook | Cancel | Another target |
|---|---|---|---|
| `TemptGoal#canUse` | `@ModifyExpressionValue` on `Level#getNearestPlayer` | answers null, so the goal does not run | a player is used; anything else is null |
| `TemptingSensor#doTick` | `@WrapWithCondition` on `Brain#setMemory(MemoryModuleType, Object)` | the call is skipped and the memory **stays as it was**, as on Paper | a player: the handler writes it and skips the call; anything else: it erases the memory and skips the call |

Do not turn a cancel in the sensor into an erase. `canContinueToUse` calls `canUse`, so the event repeats while an animal follows a player, as on Paper. A null result of `getNearestPlayer` fires nothing.

### 5. Deferred

| Not fired | Why |
|---|---|
| `StopAttackingIfTargetInvalid` (`TARGET_INVALID`, `TARGET_OTHER_LEVEL`, and the brain mobs' `FORGOT_TARGET` and `TARGET_DIED`) | Both actions to skip are in a nested lambda. **Consequence:** a hoglin that loses its target through its brain fires nothing. GriefPrevention's mark is still removed when it takes a target |
| Experience orb (`CLOSEST_PLAYER`, `FORGOT_TARGET`) | BentoBox is the one listener, and the binding has no `ExperienceOrb` wrapper |
| Wither side heads, `PrepareRamNearestTarget` | Not through the hook; no listener in the sample asks for them by name |
| `BabyFollowAdult` (`FOLLOW_LEADER`), `GoToWantedItem` (the plain `EntityTargetEvent`) | Not hostile targets. The second needs the binding to pick the class by the target |

The contract already carries their reasons, and `EntityTarget#entity()` is an `EntityBridge`, so closing them needs no contract change. Bukkit's `PIG_ZOMBIE_TARGET`, `RANDOM_TARGET` and `CUSTOM` are left out: Paper never fires them **[verified]**.

### 6. Known differences from Paper

- **Enderman.** NeoForge's `EnderMan#setTarget` sets the angry look and the speed *before* it asks; Paper does it after. A refused enderman looks angry until its goal stops and clears the target, which happens at the goal's next check **[inferred]**. A mod's cancel has the same effect on official NeoForge, so Eris leaves it.
- `ZombifiedPiglin#setTarget` also remembers the player and starts its sound timers before the event, on both servers.
- `NeutralMob#stopBeingAngry` and `Wolf#mobInteract` say `FORGOT_TARGET` on Paper also when the target is dead; Eris says `TARGET_DIED` then.
- A `TEMPT` target that is not a player stops the goal; Paper follows it.

## Contract (landed)

| Change | Content |
|---|---|
| `EntityStateHooks#target()`, default `none()` | `HookPoint<EntityTarget>`, main thread |
| `EntityTarget` | entity, `Reason`, optional target (replaceable; `targetChanged()`), `cancelled`. Not `Vetoable` |

The binding calls `target(...)` only when the plugin's target is not the one it was given, so an untouched event never rewrites a mod's choice. Contract test: `EntityTargetPayloadTest`. `FakeBridge.target` is the fake hook.

**Binding.** `EntityStateEvents#onTarget` asks `hasListeners(EntityTargetEvent.class)`, builds `EntityTargetLivingEntityEvent` and copies cancel and target back. Reason by `TargetReason.valueOf(reason.name())`. `lazy(...)` names **both** classes. The entity and its target may be wrappers of the CraftBukkit facade, on the way out and back, so take the bridge entity the way the binding does for other events, and compare bridge entities, not wrappers, to see whether the plugin changed the target. A target that belongs to no entity of this server is ignored. `FiredEvents` gains both classes; its comment says the plain class is only heard through its subclass.

## Track T1 (one engineer, both sides)

| Owns | Files |
|---|---|
| Platform | `ErisEntityStateHooks`, `EntityStateMixinSupport` (or a new `TargetMixinSupport`), the new Mixins and the Mixin config, `McLivingEntity`, `McEntity`, their GameTests, `NoPluginAllocationGameTests` |
| Binding | `EntityStateEvents`, `PaperBinding`, `FiredEvents`, `EntityStateEventsTest`, `FiredEventsTest` |
| Testkit | the target rows of `EntityStateDifferentialTest`, their fixture, a GriefPrevention row |
| Docs | this ADR, `docs/PORTING.md` |

The rows use the existing test classes and the existing fixtures `statedrive` and `protdrive`, so no test needs to be registered: `testkit/build.gradle`, `test-plugins/build.gradle`, `TestEnvironment`, `test-areas.properties` and `MinimalClient` belong to T2.

Not touched: everything in the T2 list of ADR-053, `FakeBridge`, `docs/ARCHITECTURE.md`, `docs/adr/README.md`, `docs/PROGRESS.md`, `README.md`. Lines for the last four go into the engineer's report.

### Acceptance

**GameTests** (area `events`): each rule of section 2, one test each; a cancel by a plugin survives a `LOWEST` mod listener that un-cancels; a replaced target; each reason of section 3 that was built; `TEMPT` by goal and by sensor, cancel, replaced and erased; a note never reaches another mob or target; every Mixin applied (`MixinAudit`).

**Differential** (Paper build 133 and Eris, same jars and script; every refusal has a control that must change):

| # | Action | Compared |
|---|---|---|
| 1 | a player holds wheat near a cow; the fixture allows, then cancels | `TEMPT`; the cow follows or not. Compare that events come, not how many |
| 2 | a zombie near a player; allowed, then cancelled | `CLOSEST_PLAYER`; target afterwards |
| 3 | a player hits a wolf in a pack | `TARGET_ATTACKED_ENTITY` and `TARGET_ATTACKED_NEARBY_ENTITY` |
| 4 | the fixture calls `Mob#setTarget` | no event |
| 5 | GriefPrevention: a panda lured with bamboo, then made to take a target | the persistent data key present, then gone |

**Performance.** No subscriber: one volatile read per site and 0 B. With a subscriber and an empty handler: provisional 1 us and 400 B per event for `TEMPT` and targets; an unchanged target allocates nothing, because `canContinueToUse` asks all the time. The first accepted run records the baseline.

Then no-plugin parity and a boot of the test pack under `-Dmixin.debug.verify=true`. The Mixins of the test pack were not scanned for the methods hooked here **[to verify]**.

## Options rejected

1. **A NeoForge listener for `LivingChangeTargetEvent`.** A later mod could undo a plugin's cancel, so it needs `FinalVerdicts`; and it does not know the reason.
2. **Guess the reason from the mob's state** (for example "it was hurt by the target"). No Mixins at the goals, but wrong whenever two causes meet.
3. **A stack walk for the reason.** Too slow for a hook asked by every following animal.
4. **`TEMPT` only.** GriefPrevention's mark would never be removed.

## Compared with the reference projects

Not read for this ADR. Adopted from Paper: events, reasons, the silent cases. Avoided: the second `setTarget` signature, which a source patch adds and mods do not know.

## Risks

- A listener that removes the mob or the target during the event: the handler checks `isRemoved()` on the mob and on a replaced target afterwards; a removed one counts as a cancel.
- About 18 small Mixin classes. Those in section 3 change nothing, so a failure costs a reason, not a game rule.

## As built

- Every row of the reason table is built. `ZombifiedPiglin#alertOthers` is `lambda$alertOthers$3` in both the development jar and the installed server jar.
- The hook is `ErisTargetHook`, the switch and the notes are `TargetMixinSupport`.
- A listener that removes a replaced target cancels the change.
- The reinforcement site is proven by the Mixin audit and by a test of the note on a mob that is in no world, not by a spawned reinforcement.
- Measured (GameTest, allocation run, 21.1.268): 0 B per call with no plugin; 0 B for an unchanged target with a listener; 208 B and about 0.2 us per changed target and 128 B and under 0.1 us per `TEMPT` with an empty listener.
