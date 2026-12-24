# ADR-044: Item entities and death drops

- Status: **Implemented** (design by `eris-architect`): contract, platform and binding. Still to run before the merge into main: no-plugin parity and the test-pack death with a Curios item and a Tombstone grave
- Date: 2026-12-24
- Relates to: ADR-008 and ADR-028 (event order, mod veto), ADR-009 (threads), ADR-031 (final cancel, drop lists), ADR-039 (hook form, hopper pickup, the gap closed here), ADR-042 (listener registry, in flight)
- Evidence tags: **[verified]** read for this ADR in the NeoForge 21.1.268 patched sources, with `javap` on Paper 1.21.1 build 133 and the pinned GriefPrevention 16.18.5 and EssentialsX 2.21.0, or by a static scan of the test pack. **[inferred]** follows from those, not run. **[to verify]** is for the implementer. WorldGuard's jar was not available, so whether it listens to these events is **[to verify]**; the design does not depend on it. Behaviour is described, not copied (ADR-011).

## Context

GriefPrevention locks a dead player's items. On Eris they stay free for anyone. The whole chain **[verified]**:

| Step | GriefPrevention | Eris today |
|------|-----------------|------------|
| 1. `EntityDeathEvent` for a player | remembers each stack of `getDrops()`, the place and the owner, for 3 seconds | fires, `getDrops()` is always empty |
| 2. `ItemSpawnEvent` | the first remembered stack with the same type and amount, within 5 blocks, puts `GP_ITEMOWNER` metadata on the item | never fires as that class |
| 3. `ItemMergeEvent` | cancels when the item that disappears is locked | never fires |
| 4. `EntityPickupItemEvent`, `InventoryPickupItemEvent` | refuse a locked item | fire |

Step 3 is not optional: without it a free stack of the same type absorbs a locked one and the lock is gone.

**`ItemSpawnEvent` is nearly there.** It declares no `HandlerList` of its own, and neither does `CreatureSpawnEvent`: both register on `EntitySpawnEvent` **[verified]**. A plugin that listens to it therefore already switches `EntityHooks#spawn` on, and the binding already builds a plain `EntitySpawnEvent` for every item, which the listener's type filter drops. Only the class is wrong. The final cancel (ADR-031 row 4) covers items already.

## Facts about Paper **[verified]**

- *Spawn.* `ServerLevel#addEntity` returns before any event for an entity that is removed and for an item entity with an empty stack. `ItemSpawnEvent` fires for every `instanceof ItemEntity`. A cancel discards the entity.
- *Dimension change.* `addDuringTeleport` passes no spawn reason, and without one no event fires, for any entity.
- *Merge.* `ItemMergeEvent(item, target)` fires at the start of the private four-argument `merge`: the item is the one that disappears (3rd argument), the target the one that grows (1st).
- *Despawn.* `ItemDespawnEvent` fires at the age limit; a cancel sets the age to 0.
- *Death.* The event fires before the items leave the player. The drops are a live list; `null`, air and empty stacks in it are skipped. A cancelled death drops nothing and revives.

## Facts about NeoForge 21.1.268 **[verified]**

- `EntityJoinLevelEvent` is posted for loaded entities (`loadedFromDisk`), new ones and ones that change dimension. The last two look the same.
- For an item with its own entity (`Item#hasCustomEntity`) NeoForge cancels the join at `HIGH`, discards the item entity and adds the replacement in a later task, with a join of its own.
- `LivingEntity#dropAllDeathLoot` collects the drops, then calls `CommonHooks#onLivingDrops`, which posts `LivingDropsEvent`; when that is not cancelled the collection is added to the world. A player's inventory is already empty by then and mob experience is already out.
- Some deaths never get there: a spectator, and a victim whose killer's `killedEntity` answers false (a villager that becomes a zombie).
- `ItemEntity#tick` adds the extra life of `ItemExpireEvent` to `lifespan`, clamped to 32766, and discards the item if its age still reaches it.
- `ServerPlayer#restoreFrom` copies the old inventory at respawn only under the `keepInventory` rule or for a spectator.

**Test pack** (76 mods, static scan): Curios, Tombstone, Sophisticated Backpacks, Immersive Engineering, CC: Tweaked, Create and others listen to `LivingDropsEvent`. The Mixins on `ItemEntity` belong to AE2 (`hurt`, `tick`), Artifacts (magnetism) and Immersive Engineering (an accessor); none targets the merge, the expiry, `onLivingDrops`, `dropAllDeathLoot` or `addDuringTeleport`.

## Options

**Where the death event fires.**

1. *Where it fires now* (`LivingDeathEvent`, `LOWEST`), with drops predicted from the inventory. As early as on Paper and with a full inventory. But the list is a guess: items a mod keeps, stores or adds are wrong in it. A plugin that moves a listed item into a chest and removes it from the list would leave two copies whenever the item does not fall after all, and Curios items would never be locked. Mob loot cannot be predicted.
2. *At the result of `onLivingDrops`*, after every mod. The list is exactly what falls and an edit acts on those very entities. **Chosen:** it cannot copy or lose an item, and it is the ADR-039 form. The price is in "Known differences".

**A separate hook for item spawns.** Rejected: the three spawn events share one handler list, so the hook would be on and off together with `spawn()` and save nothing.

## Decision

### 1. Item spawn (track I1)

The hook stays `EntityHooks#spawn`, from the same `LOW` listener with the same final cancel. `EntitySpawn#item()` tells the binding to build an `ItemSpawnEvent`. The platform sets it with `instanceof ItemEntity`, so a mod's own item entity type counts, as on Paper.

The platform fires nothing, for no subscriber, when the entity

- was loaded from disk (the binding threw these away after the payload and the wrapper were built, for every entity of every loaded chunk);
- is an item entity with an empty stack;
- is an item entity NeoForge has just replaced (the join is cancelled **and** the entity is removed). GriefPrevention's `ItemSpawnEvent` handler does not ignore cancelled events, so it would spend its lock on the object that disappears. The replacement has its own join;
- only changes dimension, whatever its kind. Today that is a false spawn, and a cancel destroys the traveller, because the original is already gone.

For the last one `ServerLevel#addDuringTeleport` notes the entity (non-cancellable `@Inject` at `HEAD`; the path is rare). Players are never noted: `onJoin` returns early for them, and the note would keep the player alive. `onJoin` compares by identity and clears the note only on a match, because a mod may spawn something else from its own join listener first; the end of the tick clears what is left.

### 2. Item merge (I1)

`@WrapWithCondition` on both four-argument `merge` calls in `ItemEntity#tryToMerge` (one injector, `require = 2`). The game and the mods have agreed by then, and the arguments say which item disappears.

After an allow, compare again: both entities must still be in the world and each `getItem()` must be the very stack passed as argument. Otherwise answer "do not merge". The game goes on with the stacks it read before the question, so a listener that removed the target would make the source's items vanish.

A refused pair is asked again at every search (each 2 or 40 ticks), as on Paper.

### 3. Item despawn (I1)

`@ModifyExpressionValue` on the `EventHooks#onItemExpire` call in `ItemEntity#tick`.

- If the extra life already keeps the item (`age < clamp(lifespan + extra, 0, 32766)`), answer it and fire nothing.
- Otherwise fire. A cancel sets the age to 0 and answers 0, or `1 - lifespan` when `lifespan` is below 1.

A cancel must not be turned into extra life: after a few refusals `lifespan` reaches its clamp and the item disappears anyway, and an old item no longer merges.

### 4. Death and its drops (track I2)

**One event for each death.** `LivingDeathEvent` at `LOWEST` (not cancelled) records the death: entity, damage type, killer. It is not recorded when the entity is already dead or removed, for which the game does nothing. The record is consumed

1. at `@ModifyReturnValue` on `CommonHooks#onLivingDrops`, matched by identity: fire with the drops, or with none when the result says cancelled, then apply the edits to the collection the game is about to add. The return value is never changed;
2. otherwise at the end of the tick, without drops.

Records nest, because a listener may kill another entity. A call without a record (an armor stand, a mod's own call) fires nothing. A death off the server thread fires later without drops, as today.

**Edits.** `DeathDrops` is indexed, like `BlockDropItems`, but has no limit of 64: a modded player can exceed it and the rest would stay unlocked. Stacks are copied when first read, because GriefPrevention hears every mob death and returns before it reads the drops. A removal takes the entity out of the collection, a replacement sets its stack, an addition is a new item entity at the dead entity's position with the default pickup delay. Items a mod put in the list are listed like the others.

*When the game adds no collection* (a mod cancelled the drops, or the record is flushed at the end of the tick) the list is empty, so only additions are possible. The platform spawns them itself with `addFreshEntity`, at the position recorded with the death: a plugin that adds a head must not lose it because a grave mod took the inventory.

**The item-loss rule.** The binding discards *every* edit when, after the handlers, any of these holds: `getKeepInventory()` differs from what the event started with; `getItemsToKeep()` is not empty; the event is cancelled. The game's drops then fall as they are, with one WARN for each server run:

> A plugin asked to keep the items of a dead player or to cancel a death. Eris does not support that yet: the items drop as usual and no item is lost.

EssentialsX `essentials.keepinv` is such a plugin **[verified]**: it sets `keepInventory` and takes the kept items out of the list. Eris cannot put them back, so honouring only the second half would destroy the inventory. The reverse (`setKeepInventory(false)` under the rule, plus additions) would copy it. This rule is a hard acceptance criterion.

### 5. Threads, veto, actors

- Everything fires on the server thread (ADR-009).
- A spawn a mod vetoed is delivered as today (ADR-028), except the replaced item above. Merge, despawn and death are not `Vetoable`.
- All hooks are world-driven: they fire for every source, machines and fake players included (ADR-039 section 7).

### 6. Contract (`bridge-api`, landed)

| Type | Change |
|------|--------|
| `EntitySpawn` | `item()` and a four-argument constructor; the old constructors answer false |
| `EntityDeath` | `drops()`, `keepsInventory()`; the three-argument constructor stays |
| `DeathDrops` | new |
| `ItemMerge`, `ItemDespawn` | new |
| `EntityHooks` | `itemMerge()`, `itemDespawn()`, default `HookPoint.none()` |

Tests: `ItemPayloadsTest`. No bootstrap port and no `ReleaseManifest` change. `EntitySpawn#loadedFromDisk()` is always false once I1a lands; it is removed later, when no other branch touches its callers.

## Performance

- *No plugin:* the merge, expiry, drops and travel sites cost one volatile read, 0 B. The join listener exists only with a bridge, as today.
- *Plugin without a listener:* the same, plus the join listener's existing check.
- *With an item spawn listener:* the baseline is what an item costs today, a payload, a wrapper and an `EntitySpawnEvent`. The change may add nothing to it, and loaded chunks become cheaper. The stack is never read by Eris itself. Budget: 1 us and 400 B for each item with an empty listener. If today's path is already above 400 B, its measured value is the budget.
- *Merge, despawn:* 400 B with an empty listener. *Death:* no allocation limit, but a listener that does not read the drops causes no stack copy.
- *Later, after ADR-042:* a server whose only listener on the shared list is for `CreatureSpawnEvent` still builds an event for each item. The baked `RegisteredListener` array could tell. Not part of this ADR, to keep off that branch.

## Known differences from Paper

- `Player#getInventory()` is empty during `PlayerDeathEvent` and full on Paper. A plugin that saves the inventory there must read `getDrops()`. This also changes today's Eris, where it is full.
- The death message is already sent and experience is already out: `setDroppedExp`, `setKeepLevel`, `setNewExp` and the message have no effect, as today.
- `keepInventory`, `getItemsToKeep()` and cancelling a death are not supported (rule above).
- Because the message is out first, its order against a plugin's own output in the event is reversed. `WorldsDifferentialTest` must stay green; if it compares that order, record the difference there.
- A plugin that copies `getDrops()` into its own store *and* asks to keep the inventory ends with both: the store has its copy and the items fall. Eris drops each item once; it cannot see the plugin's copy.
- No `EntityDeathEvent` for an armor stand. Paper fires one; NeoForge spawns the stand item and its equipment outside the collected drops, so the list would be wrong.
- **Which stack disappears in a merge** is the game's choice. Paper's `ItemEntity#tryToMerge` lets the searching item absorb the other whatever the sizes (verified with `javap` on build 133); vanilla and NeoForge let the larger stack absorb. A free stack larger than a locked one beside it therefore ends up inside the locked one on Paper (when the free stack searches, the locked one would disappear and GriefPrevention refuses; when the locked one searches, it absorbs the free one) and stays separate on Eris, where the locked one is always the one that would disappear. No item is lost and no lock is lost on either. Eris keeps the game's rule.
- A plugin that keeps `getDrops()` and reads it for the first time after the event sees an empty list (the contract payload is valid only during the event). On Paper the list holds the stacks.
- A mod entity whose death code skips `dropAllDeathLoot` gets its event at the end of the tick, without drops.
- Entities of a newly generated chunk still fire a spawn event, as today; Paper is expected not to **[to verify]**.

**Next slice: keepInventory.** It needs the decision *before* the inventory is emptied, the respawn copy, and an answer for a player who leaves while dead. It may have to move the player's event earlier; the Javadoc of `EntityDeath` marks the moment as one that may change for players.

## Implementation steps

Two tracks. I1 and I2 may be developed at the same time, and in each the binding can start at once against the fake bridge. Merge them one after the other: both platform halves edit `ErisEntityHooks` and the Mixin config, both binding halves edit `PaperBinding`. The lock works only with both.

### I1a: platform, items (`neoforge-platform-engineer`)

1. `ErisEntityHooks#onJoin`, after the subscriber check: return for `loadedFromDisk`, the noted traveller, an empty stack, and `mod && entity instanceof ItemEntity && entity.isRemoved()`. Pass `entity instanceof ItemEntity` as `item`.
2. New `ItemMixinSupport` in the form of `HangingMixinSupport`: one volatile handler for each of merge, despawn and travel. New `ErisItemHooks` with two `ActivatingHookPoint`s. The travel handler is set while `spawn()` has a subscriber, so wrap that hook point too. The note lives there too; clear it at the end of the tick and when the bridge closes.
3. New Mixins `ItemEntityMixin` (sections 2 and 3; `@Shadow` for `age`) and `ServerLevelTravelMixin`: `priority = ProtectionMixinPriority.VALUE`, and `order = VALUE_ORDER` on the value hook. Each gets a `MixinAudit` entry and its GameTest.
4. GameTests:
   - an item, a mod subclass of `ItemEntity` and an item with a custom entity each give exactly one uncancelled event with `item()` true, and the entity in it is the one that ends up in the world;
   - a pig and an item sent to the nether give no event, and a handler that cancels everything does not destroy them;
   - loaded and empty items give none;
   - a refused merge leaves both stacks, and `item()` and `target()` are right for both size orders;
   - a listener that removes the target, or changes either stack, loses no item (count them);
   - ten refused despawns in a row; an item whose lifespan a mod extends fires nothing.
5. Allocation: the ADR-031 B.5 method for each site with no subscriber, C2 and C1 only.

### I1b: binding, items (`paper-plugin-engineer`)

1. New class `ItemEvents` with `onSpawn`, `onMerge` and `onDespawn`. In `PaperBinding` only: `if (spawn.item())` at the top of `onEntitySpawn`, and two `lazy(...)` lines. ADR-042 rewrites that file, so nothing more there.
2. `ItemSpawnEvent(server.objects().itemEntity(bridge))`, dispatched with the veto flag; a refusal marks the wrapper `notAdded()` as today. Use `itemEntity`, not `entity`: a mod's item type has no `Item` wrapper otherwise. Do not read the stack.
3. `ItemMergeEvent(item, target)`; `ItemDespawnEvent(item, item.getLocation())`.
4. `FiredEvents` gains `ItemSpawnEvent`, `ItemMergeEvent`, `ItemDespawnEvent`.
5. Tests: the class of each event; a listener for `EntitySpawnEvent` also gets the item event; metadata set in the spawn event is read again in pickup and merge, for a mod item type too; plain and facade.

### I2a: platform, death (`neoforge-platform-engineer`)

1. New `ErisDeathHooks` holds the records, the tick-end flush and the application of edits; `ErisEntityHooks#onDeath` moves there. The recorded entity bridge must still answer type, location and world after the entity was removed **[to verify]**: take what it needs when recording.
2. New `LivingDropsMixin` on `CommonHooks#onLivingDrops`, `priority = ProtectionMixinPriority.VALUE`, with a `MixinAudit` entry. Copy the entities of the collection to an array before firing, index it for the edits, and remove by identity.
3. `keepsInventory`: a `ServerPlayer` who is a spectator or whose level has the rule on.
4. GameTests:
   - a player with 41 stacks, and a list of 100;
   - remove, replace and add for a player and for a mob, with an item count before and after;
   - `LivingDropsEvent` cancelled, emptied and extended by a mod;
   - an addition when a mod cancelled the drops, and one for a villager that became a zombie: each is in the world once;
   - a villager killed by a zombie and a spectator: one event each, no drops;
   - a kill inside a listener; an entity hit again after its death: no second event;
   - no stack copied while nobody reads the drops.

### I2b: binding, death (`paper-plugin-engineer`)

1. New class `DeathEvents`; `PaperBinding#onEntityDeath` only delegates to it.
2. `getDrops()` is a mutable `AbstractList<ItemStack>` that builds its stacks on first use. If it was never used there is nothing to compare. Afterwards compare by identity: a listed stack that is missing, or now air or empty, is a removal; a changed snapshot is a replacement; any other non-empty stack, or a listed one present a second time, is an addition.
3. Set `keepInventory` from the payload before the dispatch and apply the item-loss rule after it.
4. Tests: `clear`, `remove(Object)`, `removeIf`, `iterator().remove()`, `set`, `setAmount(0)`, add, one stack twice, two equal stacks of which one is removed; and each trigger of the item-loss rule together with `clear()`, including `setKeepInventory(false)` under the rule plus an addition: no edit reaches the payload.

### Differential (`ItemProtectionDifferentialTest`, with I2b, fixture `itemdrive`)

Paper build 133 and Eris, same jars and script. **Real actions only:** `/kill`, `/summon`, `/tp`, hoppers. The fixture never writes `GP_ITEMOWNER`. Compare sets and counts, never order or the number of merge questions. First make sure the lock is active in the test world: GriefPrevention has one setting for PvP worlds and one for the others **[verified]**.

| Stage | Compared |
|-------|----------|
| the bot dies with 6 different stacks | the drops of the event, sorted; which items on the ground carry `GP_ITEMOWNER` and for whom |
| a hopper under the locked drops, and a control with a free item | what is left and what was taken |
| a free stack of the same type beside a locked one | smaller than the locked one: it joins the locked one on both; larger: see "Known differences"; the control pair of free stacks merges |
| the owner after respawn; a second client if the harness can run two **[to verify]** | the owner gets the items; the stranger does not |
| a listener that removes one drop, halves one and adds one, for the bot and for a cow | the items on the ground |
| a listener that cancels `ItemSpawnEvent` for one type | absent, the others present |
| `/tp` of an item and a cow to the nether | no spawn event, both arrive |
| `/summon` of an item with age 5990, the despawn refused once, and a control | still there, age restarted; the control is gone |

The first row fails on `main` and must pass afterwards. `HopperProtectionDifferentialTest` stays as it is.

**Eris only** (Paper keeps the inventory, by design): EssentialsX `essentials.keepinv` and a fixture that sets `keepInventory` and clears the list. Every item is on the ground, none twice.

**Before the merge:** no-plugin parity, `MixinAuditTest`, and a run of the test pack in which a player with a Curios item and a Tombstone grave dies: every item exists exactly once.

### Documents, by the last track to finish

`docs/PROGRESS.md` and the README table (62 of 402 events if nothing else lands first; count again), the gap in ADR-039 section 4, and the status here.

## Consequences

- GriefPrevention's death locks work, for items a mod adds to the drops too.
- Three new Mixins and three more fired event classes.
- A plugin can now remove and change drops. That is new power to destroy items, which the item-loss rule and the counting GameTests hold in check.
- Portal travel no longer fires false spawn events for any entity.

## Compared with the reference projects

Arclight, Youer and Mohist inherit CraftBukkit's early death event with drops read from the inventory (**[inferred]** from their design, not read for this ADR). Adopted: the event classes, the merge and despawn semantics. Avoided: a drop list that is a prediction, which in a pack with Tombstone and Curios can copy items.
