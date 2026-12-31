# ADR-044: Item entities and death drops

- Status: **Implemented** (design by `eris-architect`), Amendment A (the death of a player) included. No-plugin parity is green (`MixinAuditTest` and every `*ParityTest`, run in review). The test pack passed, and a death on it with Curios items and a Tombstone grave left every item exactly once (server-side player, no modded client)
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
- *Death of a player.* The list is built from the inventory, without stacks that vanish on death, and is empty under the `keepInventory` rule and for a spectator. After the event **the list falls, whatever is in the inventory by then**. Then, unless the event keeps the inventory, every slot is emptied, except for stacks equal to one in `getItemsToKeep()`; an entry of that list that matches no slot is added to the inventory.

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

1. *Before the game drops anything*, right after the last mod could prevent the death. The inventory is full and the death message is not out, as on Paper. A mob's loot is not rolled yet, and items a mod adds later are not known.
2. *At the result of `onLivingDrops`*, after every mod. The list is exactly what falls, but a player's inventory is already empty.

**Chosen: 1 for real players, 2 for every other entity.** The first version of this ADR chose 2 for players too. Review showed that it destroys inventories, see Amendment A below. Mobs have no inventory a plugin could store, so 2 stays right for them.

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

### 4. Death of any other entity (track I2)

Real players are not handled here but in section 4a.

**One event for each death.** `LivingDeathEvent` at `LOWEST` (not cancelled) records the death: entity, damage type, killer. It is not recorded when the entity is already dead or removed, for which the game does nothing. The record is consumed

1. at `@ModifyReturnValue` on `CommonHooks#onLivingDrops`, matched by identity: fire with the drops, or with none when the result says cancelled, then apply the edits to the collection the game is about to add. The return value is never changed;
2. otherwise at the end of the tick, without drops.

Records nest, because a listener may kill another entity. A call without a record (an armor stand, a mod's own call) fires nothing. A death off the server thread fires later without drops, as today.

**Edits.** `DeathDrops` is indexed, like `BlockDropItems`, but has no limit of 64: a modded player can exceed it and the rest would stay unlocked. Stacks are copied when first read, because GriefPrevention hears every mob death and returns before it reads the drops. A removal takes the entity out of the collection, a replacement sets its stack, an addition is a new item entity at the dead entity's position with the default pickup delay. Items a mod put in the list are listed like the others.

*When the game adds no collection* (a mod cancelled the drops, or the record is flushed at the end of the tick) the list is empty, so only additions are possible. The platform spawns them itself with `addFreshEntity`, at the position recorded with the death: a plugin that adds a head must not lose it because a grave mod took the inventory.

For a cancelled event every edit is discarded.

### 4a. Death of a player (Amendment A, track I3)

**Why.** Grave plugins read `getInventory()` in the event. With the inventory already empty, two common patterns broke, shown by the reviewer's probe against Paper and `main`:

| Pattern | Paper, `main` | First version |
|---------|---------------|---------------|
| store the contents, clear the inventory, clear the drops | the grave has everything, nothing falls | the grave is empty and nothing falls: **the inventory is destroyed** |
| the same with `setKeepInventory(true)`, first taking over drops that are not in the inventory (AngelChest's way, as reported by the review) | as above | the grave has everything and everything falls: **the inventory is copied** |

**When.** `@ModifyReturnValue` on `CommonHooks#onLivingDeath`, for a `ServerPlayer` that is no `FakePlayer`, only when the answer is "not cancelled". Every listener has run, so the death is certain and nothing has to be remembered for later: event, inventory and extra drops are done in this one call. The return value is never changed. `main` fires from a `LOWEST` listener, where a mod could still prevent the death after the plugins had taken the items.

**What is listed.** Every stack of `Inventory#getContainerSize()` slots except empty ones and those with `PREVENT_EQUIPMENT_DROP`; nothing when the game keeps the inventory. Remember for each entry its slot, the stack object and a copy made before the event. `DeathDrops` reads the **copy**, never the slot: a plugin may clear the inventory first and read the list afterwards.

**What happens afterwards.** The inventory is brought into line with the plugins' answer and the game then drops it as always. So `LivingDropsEvent`, Curios, Tombstone and soulbound items work on the real items and keep the last word. All stacks are built before the first write. One that cannot be built is skipped with a WARN (a replacement then leaves the game's stack; a mob's drops follow the same rule), and everything else is written: writing nothing lost the items a plugin had taken out of the inventory and left listed.

| Answer of the plugins | Inventory | Fall in addition |
|-----------------------|-----------|------------------|
| cancelled | not touched | nothing |
| **not kept** (the normal case) | **the list decides.** The slot of a listed stack holds that stack, or its replacement; the slot of a removed one is emptied; so is every other slot. Left alone: a slot matched by an entry of `itemsToKeep`, and, unless the game's rule was on, a stack that vanishes on death | additions; entries of `itemsToKeep` without a match; a listed stack whose slot is taken by a kept one it does not equal |
| **kept, by the game's rule** | not touched | additions |
| **kept, against the game's rule** (not supported) | not touched, so what the plugins left in it falls | additions; every stack still in the list that is no longer in the inventory (match each with one equal stack, its own slot first) |

- A slot is written only when it does not already hold the right stack. With no edit and no change to the inventory nothing is written, and the game drops its own objects.
- "Equal" is item, components and count. One slot satisfies at most one entry.
- Emptying the other slots is Paper's rule, and it is needed: a plugin that moved a listed stack to another slot would otherwise have it twice. Only plugin code ran in between, so no mod loses an item by it.
- What falls in addition goes through `ServerPlayer#drop(stack, true, false)` at once. It is a normal item spawn, so GriefPrevention locks it, but a grave mod does not collect it.

**Item conservation (hard acceptance criterion).** No answer makes Eris lose an item that Paper keeps or drops, and none makes it create one that Paper does not, for everything the plugins do inside the event. Two differences are accepted: an item Paper keeps in the inventory lies on the ground, as on `main`; and where Paper both keeps and drops an item, Eris drops it once. Items that vanish on death do so even if a plugin asked to keep them, as on `main`. One WARN for each server run:

> A plugin asked to keep the items of a dead player or to cancel a death. Eris does not support that yet: the items drop as usual and no item is lost.

The WARN is for "kept, against the game's rule" with a non-empty inventory, for `itemsToKeep` without the game's rule, and for a cancelled death. The second pattern above has emptied the inventory itself, needs nothing more and logs nothing.

**Fallback.** If I3 cannot meet this criterion, the player's event goes out as on `main` (this moment, an empty list, every edit ignored, nothing written) and GriefPrevention's lock stays a gap. The item events and mob drops do not depend on it.

**Views of the inventory (I3b).** A Paper stack taken from an inventory is the stack object: it keeps its content when the slot is emptied or refilled, and a change through it (`setAmount`, a partial `removeItem` or `addItem`) changes the listed drop, which is the same object. On Eris every inventory stack holds the game's stack object (ADR-049), so clearing or refilling a slot leaves a stored view intact and the listed drops are the same objects the views hold. Because the slot's own object falls on Eris where a copy falls on Paper, every stack of the dying player's inventory given out during the event, and every listed one, is detached when the event ends, before the platform writes (ADR-049 section 5).

**GriefPrevention's lock** works **[inferred; the lock rows must show it]**: it reads the list in the event and finds each stack again when the game spawns it. A listed stack that a grave mod takes never spawns, and its entry expires after 3 seconds.

### 5. Threads, veto, actors

- Everything fires on the server thread (ADR-009).
- A spawn a mod vetoed is delivered as today (ADR-028), except the replaced item above. Merge, despawn and death are not `Vetoable`.
- All hooks are world-driven: they fire for every source, machines and fake players included (ADR-039 section 7).

### 6. Contract (`bridge-api`, landed)

| Type | Change |
|------|--------|
| `EntitySpawn` | `item()` and a four-argument constructor; the old constructors answer false |
| `EntityDeath` | `drops()`; no longer for real players. `keepsInventory()` was removed with Amendment A |
| `PlayerDeath` | new (Amendment A): `drops()`, `keepInventory`, `itemsToKeep`, `cancelled` |
| `DeathDrops` | new |
| `ItemMerge`, `ItemDespawn` | new |
| `EntityHooks` | `playerDeath()`, `itemMerge()`, `itemDespawn()`, default `HookPoint.none()` |

Tests: `ItemPayloadsTest`. No bootstrap port and no `ReleaseManifest` change. `EntitySpawn#loadedFromDisk()` is always false once I1a lands; it is removed later, when no other branch touches its callers.

## Performance

- *No plugin:* the merge, expiry, drops and travel sites cost one volatile read, 0 B. The join listener exists only with a bridge, as today.
- *Plugin without a listener:* the same, plus the join listener's existing check.
- *With an item spawn listener:* the baseline is what an item costs today, a payload, a wrapper and an `EntitySpawnEvent`. The change may add nothing to it, and loaded chunks become cheaper. The stack is never read by Eris itself. Budget: 1 us and 400 B for each item with an empty listener. If today's path is already above 400 B, its measured value is the budget.
- *Merge, despawn:* 400 B with an empty listener. *Death:* no allocation limit, but a listener that does not read the drops causes no stack copy.
- *Later, after ADR-042:* a server whose only listener on the shared list is for `CreatureSpawnEvent` still builds an event for each item. The baked `RegisteredListener` array could tell. Not part of this ADR, to keep off that branch.

## Known differences from Paper

- **Items mods add to a player's drops are not in `getDrops()`** (Curios slots, for one), so GriefPrevention does not lock them. Remaining gap: they are known only after the inventory is gone, and one event cannot come at both moments. The same holds for a listed stack that a mod changes on its way to the ground.
- `setDroppedExp`, `setKeepLevel`, `setNewExp` and the death message have no effect, as today. A mob's experience is already out.
- `keepInventory` against the game's rule, `getItemsToKeep()` and cancelling a death: the items fall (section 4a). A plugin that stores the items *and* leaves them in an inventory it asks to keep has them twice, on Paper too; one that empties the inventory only later finds it already dropped, as on `main`.
- No `EntityDeathEvent` for an armor stand. Paper fires one; NeoForge spawns the stand item and its equipment outside the collected drops, so the list would be wrong.
- **Which stack disappears in a merge** is the game's choice. Paper's `ItemEntity#tryToMerge` lets the searching item absorb the other whatever the sizes (verified with `javap` on build 133); vanilla and NeoForge let the larger stack absorb. A free stack larger than a locked one beside it therefore ends up inside the locked one on Paper (when the free stack searches, the locked one would disappear and GriefPrevention refuses; when the locked one searches, it absorbs the free one) and stays separate on Eris, where the locked one is always the one that would disappear. No item is lost and no lock is lost on either. Eris keeps the game's rule.
- A stack a plugin took from the inventory **before** the death event follows the object to the ground, where Paper drops a copy (ADR-049): a pickup or merge of the dropped item shows in it.
- A plugin that keeps `getDrops()` and reads it for the first time after the event sees an empty list (the contract payload is valid only during the event). On Paper the list holds the stacks.
- A mod entity whose death code skips `dropAllDeathLoot` gets its event at the end of the tick, without drops.
- No spawn event, lightning strike or mount event is raised during the whole promotion of a chunk to `FULL` (block entity loads, mods' `ChunkEvent.Load` listeners, the chunk's entities): a handler that loads another chunk of the level there waits forever. For the entities of a newly generated chunk this is what Paper does (build 133 no longer calls `SpawnReason.CHUNK_GEN` **[verified]**). Entities that code adds during a load (a mod's listener, what a join listener spawns) are asked about on Paper build 133 and not on Eris, where `EntityAddToWorldEvent` follows within about a tick. Mods still get `EntityJoinLevelEvent`.

**Next slice: keepInventory.** The event now comes early enough. Still missing: the copy to the new player at respawn that no `Clone` listener doubles, and an answer for a player who leaves while dead.

## Implementation steps

**State:** I1, I2 and I3 are implemented.

I1 and I2 may be developed at the same time, and in each the binding can start at once against the fake bridge. Merge them one after the other: both platform halves edit `ErisEntityHooks` and the Mixin config, both binding halves edit `PaperBinding`. The lock works only with both.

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
3. GameTests (the ones about players move to I3a):
   - a list of 100 stacks;
   - remove, replace and add for a mob, with an item count before and after;
   - `LivingDropsEvent` cancelled, emptied and extended by a mod;
   - an addition when a mod cancelled the drops, and one for a villager that became a zombie: each is in the world once;
   - a villager killed by a zombie: one event, no drops;
   - a kill inside a listener; an entity hit again after its death: no second event;
   - no stack copied while nobody reads the drops.

### I2b: binding, death (`paper-plugin-engineer`)

1. New class `DeathEvents`; `PaperBinding#onEntityDeath` only delegates to it.
2. `getDrops()` is a mutable `AbstractList<ItemStack>` that builds its stacks on first use. If it was never used there is nothing to compare. Afterwards compare by identity: a listed stack that is missing, or now air or empty, is a removal; a changed snapshot is a replacement; any other non-empty stack, or a listed one present a second time, is an addition.
3. Tests: `clear`, `remove(Object)`, `removeIf`, `iterator().remove()`, `set`, `setAmount(0)`, add, one stack twice, two equal stacks of which one is removed; a cancelled event: no edit reaches the payload.

### I3a: platform, death of a player (`neoforge-platform-engineer`)

1. New `LivingDeathMixin` on `CommonHooks#onLivingDeath`, `@ModifyReturnValue`, `priority = ProtectionMixinPriority.VALUE`, `require = 1`, `MixinAudit` entry. One volatile handler in `DeathMixinSupport`, set while `playerDeath()` has a subscriber.
2. New `ErisPlayerDeathHook`, main thread and `ServerLevel` only, with the table of section 4a. Keep the decision (which slot gets what, what falls) apart from the writes, so a GameTest can check it without a world. Turn `captureBlockSnapshots` off while the handlers run, as `ErisDeathHooks` does.
3. `ErisDeathHooks`: neither record nor fire for a real player; drop the `keepsInventory` computation. An off-thread player death fires nothing and counts as dropped with the existing WARN (ADR-009): the inventory cannot be read safely.
4. A failure before the first write logs once and leaves the inventory as it is.
5. GameTests, each counting every item in the world, the inventory and the plugin's store:
   - both patterns of section 4a; storing and clearing only the drops; clearing only the inventory (everything falls); moving a listed stack to another slot; changing a stack in place;
   - the inventory cleared before the list is read for the first time: the list is still complete;
   - every row of the table, with two equal stacks, and an entry of `itemsToKeep` that matches and one that does not;
   - the rule on: `keepInventory(false)` empties the inventory and additions fall; without an answer nothing changes;
   - no edit: the item entities hold the game's own stack objects;
   - a `LivingDeathEvent` listener at `LOWEST` that prevents the death: no event, inventory untouched;
   - a `LivingDropsEvent` listener that takes, adds and cancels: a stack a plugin removed never reaches it;
   - a stack with a component that has no codec, one that vanishes on death, a spectator, a `FakePlayer`, a kill inside a listener, a throwing listener, a stack that cannot be built;
   - 0 B without a subscriber, C2 and C1 only.

### I3b: binding, death of a player (`paper-plugin-engineer`)

1. `DeathEvents#onPlayerDeath(PlayerDeath)` and one `lazy(...)` line in `PaperBinding` for the same event classes as `death()`. `onDeath` keeps the other entities.
2. Build the event as now with `DeathDropList`. Set `keepInventory` from `gameKeepsInventory()`. After the dispatch write back the list **always** (unless cancelled), then `keepInventory`, `itemsToKeep` as snapshots, and `cancelled`. The rule that discarded all edits goes away: discarding additions loses items.
3. Read every value before the first write to the payload. A stack that cannot be read is skipped alone, with a WARN (a listed one falls as it was): changing nothing would lose what a plugin took out of the inventory.
4. A stack in the list must equal the same stack in `getInventory()`, or AngelChest's search for missing drops takes everything twice. Test it for plain and modded stacks, plain and facade.
5. Remove `EntityDeath#keepsInventory()` and its uses, in the same commit as the last of I3a and I3b.

### Differential (`ItemProtectionDifferentialTest`, grave rows with I3b, fixture `itemdrive`)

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

| **grave 1**: store `getInventory().getContents()`, clear the inventory, clear the drops | the store, the ground, the inventory after respawn |
| **grave 2** (the probe): take over drops missing from the inventory, store, clear the inventory, `setKeepInventory(true)`, clear the drops | the same |
| **grave 2 with a full grave**: as before, but two stacks do not fit and are added to the drops | the same |
| store and clear only the drops | the same |
| clear only the inventory | everything falls on both |
| the `keepInventory` rule on: grave 1 with `setKeepInventory(false)` | the same |
| in each of these, the inventory as the listener sees it | equal, not empty |

**The grave rows are mandatory** and run with GriefPrevention absent. Each asserts the exact stacks on both servers, not only that the two agree: store plus ground must be the six stacks, each once.

The first row fails on `main` and must pass afterwards. `HopperProtectionDifferentialTest` stays as it is.

**Eris only** (Paper keeps the inventory, by design): EssentialsX `essentials.keepinv` and a fixture that sets `keepInventory` and clears the list without touching the inventory. Every item is on the ground, none twice, with the WARN. Remove the filter for the order of the death message from the test if the rows then agree.

**Before the merge:** no-plugin parity, `MixinAuditTest`, and a run of the test pack in which a player with a Curios item and a Tombstone grave dies: every item exists exactly once.

### Documents, by the last track to finish

`docs/PROGRESS.md` and the README table (62 of 402 events if nothing else lands first; count again), the gap in ADR-039 section 4, and the status here.

## Consequences

- GriefPrevention's death locks work for the items of the inventory, not for those a mod adds.
- Four new Mixins and three more fired event classes.
- A plugin can now remove and change drops. That is new power to destroy items, which the item conservation rule and the counting GameTests hold in check.
- Portal travel no longer fires false spawn events for any entity.

## Compared with the reference projects

Arclight, Youer and Mohist inherit CraftBukkit's early death event with drops read from the inventory (**[inferred]** from their design, not read for this ADR). Adopted: the event classes, the merge and despawn semantics and, for players, the early event. Avoided: dropping the items from the plugins' list ourselves. The list only corrects the inventory, and the game and the mods drop it.
