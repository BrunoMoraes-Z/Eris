# ADR-049: Inventory stacks hold the game's stack object

- Status: **Implemented**, V1 to V5 (V5 approved by review at df967752). Gate passed: scoped differentials, parity, `MixinAuditTest` and the test pack. The Refined Storage disk, Ars Nouveau repository, filled backpack and Curios checks were done as review GameTests with the real mod jars, at bridge level: no plugin, client, mod screen or restart on the booted pack
- Date: 2026-12-24
- Relates to: ADR-009 Amendment B (threads), ADR-011 (code reuse), ADR-020 (items; changes point 3 of its amendment), ADR-044 section 4a (replaces `DeathSlots`)
- Evidence tags: **[verified]** read for this ADR with `javap` on Paper 1.21.1 build 133, in the NeoForge 21.1.268 patched sources, or by a static scan of the 76-mod test pack. **[probe]** measured by the reviewer's probe on Paper 133, `main` and `feature/item-spawn`. **[to verify]** is for the implementer. Behaviour is described, not copied (ADR-011).

## Context

A stack a plugin takes from an inventory is a view of a **slot** on Eris and a view of the **stack object** on Paper. Plugin code that does not clone therefore loses or copies items on Eris **[probe]**:

| Plugin code (5 diamonds in slot 0, 16 iron in slot 1) | Paper | Eris (`main` and `feature/item-spawn`) |
|---|---|---|
| `saved = getContents(); clear(); setContents(saved)` | everything is back | **everything is lost** |
| `a = getItem(0); b = getItem(1); setItem(0, b); setItem(1, a)` | swapped | **16 iron twice, no diamonds** |
| `c = getItem(0); setItem(0, null); setItem(4, c)` | moved | **lost** |

Arena, kit and staff-mode plugins do this. They often restore minutes later, after the game, other players and mods have used the same slots.

ADR-044 solved it for the length of one event with `DeathSlots`: cells in the binding that are detached when a write goes through Eris.

## Facts

**Paper [verified]**

- `CraftItemStack` holds one field, the game's stack object. `getItem`, `getContents`, `getItemInMainHand`, `getItemInOffHand`, `InventoryView#getItem`, `getItemOnCursor`, `Item#getItemStack` and `PlayerInteractEvent#getItem` wrap the live object. An empty stack is wrapped as "no object". `EntityEquipment` returns copies.
- `setItem` puts a **copy** into the slot. `setContents` and `clear` go through `setItem`. So the replaced object is never touched, and an old view keeps its content.
- `setAmount` sets the count on the object and does nothing without an object. After `setAmount(0)`, `setAmount(5)` brings the item back.
- `setType` changes the item of the object in place. `setType(AIR)` only drops the view's reference: **the slot keeps its item**. On a view without an object it makes a new stack that is in no slot.
- `addItem` and `removeItem`, when they change part of a stack, set the amount on the old object and then call `setItem`, so the slot ends up with a copy. An older view shows the new amount and is detached from then on.
- No thread check on any of these getters and setters.
- *Death.* The listed drops are views of the inventory's objects, but a **copy** of each listed stack falls.

**NeoForge [verified]**

- `ItemStack#item` is final, so the item of an object cannot change in place.
- The game itself changes stacks in place and then calls only `Container#setChanged` (`AbstractContainerMenu#moveItemStackTo`).
- `Inventory#dropAll` hands the slot's **own object** to the item entity.
- `Inventory#clearContent` and `setItem` replace list entries; they do not touch the old objects.
- `IItemHandler#getStackInSlot` says the stack must not be modified.

**Test pack [verified, static scan]:** about 30 classes answer `Container#getItem` from something other than their own stack list: adapters over an item handler (Create, Sophisticated Core, Cucumber), over another container (Balm, CC: Tweaked, FTB Essentials), or with a computed stack (Refined Storage). `setChanged` of AE2's `ContainerAdapter` does nothing; only its `setItem` reaches the storage.

## Options

1. **Generalise `DeathSlots`**: cells in the binding, detached on each write. No contract change. Rejected: the binding sees only its own writes. When the game or a mod puts another stack into the slot, nothing detaches the cell, and the plugin's saved stack silently becomes that other item. Inside one event only plugin code runs, which is why it works there. It also needs a table of cells for every inventory a plugin ever read.
2. **Return copies.** Nothing is lost, but `getItem(0).setAmount(1)` no longer changes the slot. Many plugins take payment that way: items would be copied. Rejected.
3. **Hold the stack object, as Paper.** The view has nothing to track: who replaces the slot, and when, does not matter. Only the platform can hold the object, so the contract changes. **Chosen.**

## Decision

### 1. Contract (`bridge-api`)

New type, opaque like the rest of the bridge. It is not tied to a slot, so a cursor or an item entity can use it later.

```java
/** One game stack object, wherever the game keeps it. Equal when both stand for the same object. */
public interface LiveStack {
    @AnyThread String typeKey();          // EMPTY_KEY when empty; reads no component
    @AnyThread int count();               // 0 when empty; reads no component
    @AnyThread ItemSnapshot get();
    @MainThread void setCount(int count); // the count only; 0 empties it, more brings it back
    @MainThread void set(ItemSnapshot stack);
    @MainThread void detach();            // from now on a private copy, writable on any thread
}
```

| Type | Change |
|---|---|
| `LiveStack` | new |
| `InventoryBridge` | `LiveStack live(int slot)` and `LiveStack peekLive(int slot)`: `null` for an empty slot. They pair with `get` and `peek` (only `peekLive` leaves pending loot alone). No default method: a forgotten implementation must not compile |
| `DeathDrops` | `LiveStack live(int index)`, `null` for a death that is not a real player's; a second constructor takes the function that answers it |

`get`, `peek`, `set` and `clear` stay. No bootstrap port and no `ReleaseManifest` change. No architecture rule changes: `LiveStack` exposes no game object.

### 2. What a view does

| Case | Result |
|---|---|
| read | the object, wherever it is now |
| the slot gets another stack (plugin, game or mod) | the view keeps the old object and its content |
| the game changes the object in place | the view shows it |
| the game moves the object to another slot | the view follows it |
| `setAmount`, `setItemMeta` and the like | the object changes in place, in a slot or not, except as in section 3 |
| `setType(AIR)` | the view becomes empty, **the slot keeps its item** (today Eris clears it) |
| `setType` to another item | a new object; it takes the old one's place if the home slot still holds the old one. Only this view follows |
| an empty slot | array and `getItem` give `null` as today; an empty hand is a stack of its own, and nothing done to it reaches the slot. `ItemStack.EMPTY` is never wrapped or changed |
| the player is gone | the view keeps its content (today it reads empty) |

`addItem` and `removeItem` follow Paper for a partial change: `setCount` on the live stack, then `InventoryBridge#set`. **Not in the death event of the inventory's owner:** there the changed object stays in the slot (section 5).

### 3. Mods hold or replace the stack

**A mod replaces the stack in a slot.** The view keeps the old object. A later write through it changes that object and not the slot, as on Paper. It can neither overwrite nor delete what the mod put there. On `main` it does both.

**A mod holds the stack object** (an open backpack, a cached capability). Today every write through a view replaces the object, and the mod goes on with an orphan. Now the object stays and changes in place, as the game does it. `setCount` touches no component, so an amount change never re-encodes mod data. What still replaces the object: `Inventory#setItem`, a partial `addItem` or `removeItem` (both as on Paper) and a change of the item type.

**How the container learns of a write.** Main thread, and only if the home slot still holds the stack:

| Container | Write |
|---|---|
| **keeps its own stacks**: a player's inventory, `SimpleContainer`, `BaseContainerBlockEntity`, `ContainerEntity`, a `CompoundContainer` of two such halves, **and** two `getItem` calls gave the same object | in place, then `setItem(slot, the same object)` and `setChanged()`; see "Telling the container" below |
| **any other** (adapters) | the view holds a **copy made when it was read**, never the mod's object. A write goes to the slot, today's way (new stack, `setItem`, `setChanged()`), only while the slot's content equals that copy. Afterwards the copy takes the count the slot really has; if the container refused the write, it keeps the old content. If the slot did not match, only the copy changes. **Once emptied, an adapter view lets go of the slot for good:** it has no object that could show whether the slot is still the same, and refilling a slot that is merely empty could create items. |

The second row exists because of item handlers: changing their stack in place breaks their contract, and AE2 would never hear of it. Comparing content instead of identity can mistake an equal stack for the same one. That is no worse than today, where the view always writes to the slot.

**Telling the container (amended after the review of 2a50c318).** The first version called only `setChanged()`. That skipped what `setItem` does **[verified in the NeoForge sources and the pack's jars]**:

- the clamp to the container's limit. A view set to 127 diamonds stayed at 127, a count above 99 has no codec form, the chest failed to save and came back empty. `main` keeps 64;
- a mod's bookkeeping. Refined Storage's `DiskInventory` and `PatternInventory` and Ars Nouveau's `RepositoryTile` tell their network or cache from `setItem` and `removeItem`, not from `setChanged`.

While the home slot still holds the object, a write now does this:

| Write | Steps |
|---|---|
| count above 0, or new data | change the object, `setItem(slot, object)`, `setChanged()`. The clamp lowers the object itself, so every view of it reads the stored amount |
| count 0 | `setItem(slot, ItemStack.EMPTY)` **while the object still has its count**, as `main` does; then set the count to 0; then `setItem(slot, object)` to put the emptied object back; `setChanged()` |
| another item | as before: the new object goes in with `setItem` |

- *Why two calls for 0.* A container may compare with what the slot held before, so it must still see the full stack when the slot is emptied. `ChiseledBookShelfBlockEntity#setItem` does this and would leave a book visible; it is an adapter here, but a mod's own container may do the same. The second call keeps the object in the slot, so `setAmount(5)` brings it back exactly while that object is still there. A slot that is merely empty is not enough: the game may have taken the items, and refilling it would create them. `setItem` with an empty stack on an empty slot happens in every `setContents`, so mods cope with it.
- *If the container does not take the write*, it has the last word. A stack it refuses to empty keeps its count, and after a refused change to another item the view still stands for the old stack. If it stored a copy with the same item and components, the view moves on to that copy. If it refilled the slot with something else, the view is empty and the new content is left alone.
- *Count limit*, for in-place and adapter writes: the largest of `Item.ABSOLUTE_MAX_STACK_SIZE` (99), the count the view has now and the container's `getMaxStackSize()`; without a home slot, of the first two. Above 99 the game cannot save a stack, a player's inventory does not clamp in `setItem`, and a moved object can lie in a chest that is not told. A flat 99 would destroy items in a mod's bulk storage, where 2048 lowered to 2047 must stay 2047. A detached stack has no limit.
- *Furnace.* With the same object and a count above 0 the cooking goes on, as on `main` for a count change. Emptying the input resets it, as on `main`. A component change of the input no longer resets it, as on Paper.
- *Pending loot.* All of this goes through `McInventory#store`, which writes the stored list and does not generate the loot.

A write must never go to a slot that holds something else, and a write that throws must leave the slot as it was: build first, then write. If `setItem` throws, the object gets its old count and data back and the exception goes on.

### 4. Threads

Reads work on any thread and may race, as on Paper and as ADR-009 Amendment B already accepts for handles. That makes "`getContents()` on the main thread, serialise in a task" work; today it throws. **Writes off the main thread still throw** `Asynchronous item write!`, also for a stack that is in no slot any more: the platform cannot know who else holds the object. Only a detached stack is private and free to write. A plugin that clones first is not affected.

### 5. The death event: `DeathSlots` goes away

- The listed drops are `DeathDrops#live(i)`, the same objects the inventory views hold. Clearing the inventory leaves them intact, so no write needs to be watched. The hooks in `ErisInventory` and `ErisEntityEquipment` go.
- The copies `ErisPlayerDeathHook` makes before the event stay: they tell what changed.
- One thing is still needed. On Paper a copy falls; on Eris the slot's own object falls, and a pickup or merge would change what a plugin stored. So while the event runs the binding remembers the live stacks it gives out for that inventory, and calls `detach()` on them after the write-back and before the platform writes. The slot's object stays the game's own, as the ADR-044 GameTest asks.
- Each listed stack has **one** `LiveStack` for the whole event. The binding takes all of `DeathDrops#live(i)` before the first listener runs (small objects, no codec), and an inventory read that finds an equal one gives out that one. Otherwise `getItem(0).setType(X)` before the first read of the list would leave the old item in the list, and it would fall.
- If any of them was given out, the write-back runs even when the list was never read. This replaces the `changed` flag of `DeathSlots`.

- **A partial `addItem` or `removeItem` leaves the changed object in the slot** (amended after the review). With Paper's copy in the slot, a second partial change would hit the copy and not the listed drop: `removeItem(2)` twice took 4 and dropped 3 of 5, and `removeItem(2)` then `addItem(2)` lost 2. Paper has both effects. `DeathSlots` did not, and item safety relative to `main` comes first here. The listed drop always shows the sum of the changes.
- Taking a **whole** stack out (`removeItem`, `clear`, `setItem`) stays as on Paper and on `main`: the listed drop keeps its content and falls unless the plugin removes it from the list. Emptying the object would destroy what a plugin has just stored with `store.add(stack); removeItem(stack)`.

This replaces `DeathSlots` (147 lines) with a short list. It is the last track: if a grave row fails, `DeathSlots` stays for the event and the rest still ships.

### 6. Answers from the review of V1

1. **`set` with an empty snapshot is `setCount(0)`** and empties the slot. So `setType(AIR)` never calls `set`: the Bukkit stack drops its live cell for a private empty one, and the slot keeps its item.
2. **`DeathDrops#live(i)` gives one instance per index, and its supplier never answers `null`.** The platform makes it from the stack object and slot it recorded before the event, not from what the slot holds when asked. `null` means only "not a real player's death".
3. **`LiveStack` is no hash key.** `equals` and `hashCode` follow the object, which changes with a type change and with `detach()`. The binding looks for the stacks of the death event with `equals` in a list, at most 41 entries.
4. **An adapter view equals only itself**, because it holds a copy of its own.
5. **`setType` on a stack emptied with `setAmount(0)` does nothing.** On Paper it changes the item but the count stays 0, so the stack stays empty too. A later `setAmount(5)` brings back the old item on Eris and the new one on Paper; making one item appear, as Eris does today, would create items.

## Cost

- **No plugin: none.** No hook, no listener, no table. The one Mixin is `CompoundContainerAccess`, an accessor for the two halves of a double chest (accepted): it adds two methods, injects no code and is called only for a plugin. The code runs only when a plugin asks for a stack.
- **With plugins:** one small object for each non-empty slot read, next to the Bukkit stack that is made today. It should be cheaper than now: today `getContents` encodes every component of every stack to find out whether the slot is empty, and `getType` and `getAmount` encode them again.
- **Budget:** `getContents()` of a player's 41 full slots allocates at most 6656 B with the facade on, whatever components the stacks have, and calls no component codec. The bridge's half (41 `peekLive` on a `SimpleContainer`) allocates at most 2048 B. `getType()` and `getAmount()` on a view together allocate at most 96 B, and with `setAmount()` at most 192 B; none calls a codec. The first version allowed 128 B for all three and measured 96 B. Telling the container (section 3) raised that to 164 B, probably through the added slot reads and `setItem` **[from the source, not profiled]**. It is paid only when a plugin writes, and it protects items. Tests assert all these limits.
- **Why not the 4 KB of the first version.** That was an estimate of Eris's own objects only: 88 B for each slot and the array, 3792 B. The measured 6416 B has 64 B more for each slot. Most of that is attributed to the game's `Inventory#getItem`, which makes an iterator on each call and is called twice **[from the source and the object sizes, not profiled]**. The second call tells a container that hands out its own stack object from an adapter, and it stays: writing in place into a mod's adapter would break it. Folding the cell into the Bukkit stack (about 656 B) or reading the player's compartments directly (about 1 KB) was rejected: the first mixes the live, private and facade cases, the second bypasses a mod's change to `getItem`. Reconsider them only if a profile shows this path.
- A stored view keeps one stack object alive, as on Paper.

**Measured** (JDK 21, thread-allocated bytes after warm-up):

- `getContents()` of 41 full slots, called by a plugin in a booted server with the CraftBukkit facade on: **6416 B**, the same for plain and for named stacks (`NmsFacadeTest`). Without the facade it was not measured on the platform; the binding test over the fakes stays within 4 KB.
- The bridge's half, 41 `peekLive` on a `SimpleContainer`: 1640 B. The same read as snapshots, which the binding asked for before this ADR: 11480 B plain, 46576 B named (`InventoryViewGameTests`). The old full `getContents()` was not measured.
- `getType()` and `getAmount()` together: 0 B. With `setAmount()`: 115 to 136 B over five runs (`NmsFacadeTest`), since the bridge keeps each item's key string. Before that, 64 B and 162 to 200 B over seven runs of one commit: the figure varies with the JIT, so the limit failed on some runs.

## Known differences from Paper

- **A write through an object that has moved may not be saved.** If the game or a mod moved the object to another slot or container, a write changes it there, but the new container is not told: no `setItem`, no `setChanged`. If nothing else marks its chunk, the change is lost at a restart, and a mod's bookkeeping does not see it. The platform cannot know where an object went. Paper has the same limit for every write through a view. On `main` the write went to the old slot.
- A write through a view is clamped by the container and by the count limit of section 3; Paper keeps any amount in memory. A stack emptied through a view of an adapter container, a chiseled bookshelf included, does not come back in the slot with `setAmount`; only the plugin's own stack does. On `main` it does not come back at all.
- In the death event, repeated partial changes of one stack add up (section 5); on Paper only the first reaches the drop.
- A type change does not reach *other* views of the same stack, and a mod holding the object keeps the old item.
- Writes off the main thread throw.
- In adapter containers a view is a copy: it does not show later changes of the slot, also not those made through a second view, and `setItem` may clamp the amount, as today.
- A view taken **before** a death follows the stack to the ground (Paper drops a copy). Views taken in the event do not.
- **Not covered, still detached copies:** `getItemOnCursor`, `Item#getItemStack`.
- `PlayerInventory#getItem(EquipmentSlot)` gives an air stack for an empty armor slot on Paper **[verified]** and `null` on Eris. Small; V3 fixes it.
- **A hopper drains a slot.** A view taken before reads empty on Eris (`AIRx0`), and after a partial drain the reduced count; on Paper it keeps the old stack (`DIAMONDx5` after all five moved). The cause is the game's hopper code, not the view: NeoForge's item handler path splits the slot's own object (`InvWrapper#extractItem`, `Container#removeItem`, `ItemStack#split`), while Paper's `hopperPull` puts a reduced copy into the slot **[verified with `javap`]**. Eris keeps NeoForge's hopper: parity forbids changing it. Effect on a plugin that saved a chest's contents and restores them after a drain: Paper puts the items back although the hopper also has them, Eris puts nothing back **[inferred, not run]**. `InventoryViewDifferentialTest` pins one value for each server.

## Stacks of events (added later, `HeldItemDifferentialTest`)

`PlayerInteractEvent#getItem` and `BlockPlaceEvent#getItemInHand` hand out the live stack of the hand, with this contract. Before, they were copies, and a plugin that took an item through them took nothing **[probe]**. A mod-vetoed event still gets a copy (ADR-028), and so does a placement a mod made from a stack that is not in the hand. `HangingPlaceEvent` gets a copy, as on Paper.

NeoForge writes the count of a finished placement over the held stack after the event; Paper does so only for a stack its listeners left as it was. `ErisBlockHooks` compares the stack before and after the listeners, and `PlacementFrames` puts their result back when the placement returns. Without a listener there is no frame.

Known differences:

- A `setType` of the event's stack in `BlockPlaceEvent` refuses the placement. Paper places the old block and consumes one of the new item. The game on Eris still holds the old object, so nothing would be consumed and a block would appear for free.
- A `setType` of the event's stack in a right click in the air denies the use of the item. The game still holds the old object, and the result of using it would overwrite the new item. Paper goes on with the new type, so an item that acts by itself does not act on Eris in that click.
- Both checks see only a type change made through the event's own stack. A `setType` through another view of the hand, such as `getInventory().getItemInMainHand()`, is not seen: the game goes on with the old object, so in `BlockPlaceEvent` the new item stays whole and the block is free, and in an air click the old item is used **[from the code, not run]**.

## Stacks above 99

A player's inventory takes any count in `setItem`, and the game cannot save a count above 99: the whole player is then not saved (`Value must be within range [1;99]`), on Paper 133 as on Eris **[probe]**. Eris differs from Paper here on purpose: `InventoryBridge#set` on a player's inventory and `setEquipment` on a living entity clamp to the limit of a view (section 3): 99, or more where the slot already holds more or the container declares more. What exceeds it is dropped, as it already is by a chest, by an ender chest and by a write through a view. Other containers are not changed, so bulk storage keeps its counts.

## Tracks

V1 comes first. V2 and V3 can then run in parallel. V4 needs both. Nothing merges before V2 and V3 are both in: until V2 lands `McInventory#live` throws, so a build with V3 alone fails on every inventory read and must not be run as a server.

### V1: contract (`paper-plugin-engineer`, reviewed by `eris-architect`)

1. The types of section 1 with Javadoc; `ThreadContractTest` covers `LiveStack`.
2. `NoSlotInventory` and the test bridges implement the new methods, and `McInventory` gets a version that throws, so that V1 builds alone; V2 replaces it. **`FakeItems` must hold mutable stack objects with identity.** With the present slot array the binding tests would prove nothing.

### V2: platform (`neoforge-platform-engineer`)

1. `McLiveStack` in `versions/mc-1.21.1/platform`, made by `McInventory#live` and `#peekLive`; `DeathDrops#live` from `ErisPlayerDeathHook`.
2. `applyToHandle` refuses empty stacks and other item types, so share its in-place write but do not call it. `ItemStack#getItem` answers air while the count is 0, so remember the item when the view is made; do not ask an emptied object for it. The facade's `asCraftMirror` stays as it is.
3. GameTests, each counting all items before and after:
   - the slot is replaced by a mod, then written through the old view: the slot is untouched;
   - a mod holds the object while a plugin sets amount and meta: it sees both, and the slot still holds the same object;
   - a component without a codec survives `setCount` and `set`;
   - a container over an `ItemStackHandler`, one that returns copies, and one whose `setChanged` does nothing: a write arrives, `setCount(0)` empties the slot, the mod's own object is never changed, and a second view that is out of date never overwrites the slot;
   - a chest, both halves of a double chest, a furnace, a chest minecart: the chunk is marked unsaved;
   - a chest with pending loot: `peekLive` does not generate it, a write does not lose the stored stack;
   - the object moved by the game to another slot; respawn with `keepInventory`; a player who left;
   - `ItemStack.EMPTY` is still empty after every case;
   - reads from another thread work, writes throw;
   - an emptied stack: `setCount(5)` and `set` with the same item bring back the same object in the slot, with its components;
   - a death: `live(i)` is the recorded object also after a listener refilled the slot, and is never `null`.
4. No-plugin parity (`MixinAuditTest`, every `*ParityTest`) stays green, although nothing is injected.

### V3: binding and facade (`paper-plugin-engineer`)

1. `ErisItemStack`: the `Slot` cell becomes a `LiveStack` cell, with type, amount and emptiness read without a snapshot. A view **without an object** (an empty hand, or after `setType(AIR)`) uses a private cell. A view whose object has **count 0** stays live, so `setAmount(5)` brings it back: `setAmount` must lose its shortcut for empty stacks. A negative amount counts as 0. The same holds for a stack a plugin made itself: the private cell keeps its content at count 0 and reads as empty.
   **`DeathSlots` stays until V4.** Its cells and the facade's `asCraftMirror` cell keep today's rule (empty stays empty), and every `dying` branch in `ErisInventory`, `ErisObjects#mirror` and `ErisEntityEquipment` is asked before the live path. All existing death tests stay green in V3.
2. `ErisInventory`: `getItem`, `getContents`, `all` and the iterator use `live`/`peekLive`; partial `addItem`/`removeItem` as in section 2. `ErisPlayerInventory`: both hands.
3. `CraftFacade#newItemStackMirror` and the `CraftItemStack` constructor take a `LiveStack`.
4. Unit tests, plain and facade: every row of section 2 and every differential row below.
5. Allocation and codec-call test for the budget.

### V4: death event (`paper-plugin-engineer`)

Section 5. All grave rows of `ItemProtectionDifferentialTest` and the reviewer's 24 grave probes give the same result as before the track. New rows, both with the list never read and with it read afterwards: a listed stack emptied through a view does not fall; one whose type is changed through a view falls as the new type **[verified on Paper 133 by the `retype` grave rows]**. Also new: a plugin stores `getContents()` in the event **without** clearing anything, then the items are picked up: the store is unchanged, as on Paper.

### V5: changes after the review of 2a50c318

**Platform** (`neoforge-platform-engineer`), all in `McLiveStack`; `McInventory#store` stays as it is:

1. `setCount`, in place: apply the count limit of section 3. Not in the home slot: set the count, done. In it: the steps of section 3, with a separate path for 0. Replace `changed()` by one method that calls `McInventory.store(container, slot, stack)` and then handles "refused" and "stored a copy".
2. `set` with the same item: remember the old count and patch, `writeInPlace`, then the same method; restore on an exception. With another item: apply the count limit of section 3, `store`, then the same check for a copy.
3. The adapter path follows section 3: the count limit, the slot's real count after a write, a refused write, and letting go once emptied. The detached path does not change.
4. The changes to 15e2229b listed below.
5. GameTests; each fails on 2a50c318 except where marked:
   - `setCount(127)` and `set` with 127 on a chest, a double chest (both halves), a barrel and a chest minecart: the slot and all views read 64; save and load the block entity or entity, and 64 are there;
   - the same on a player's inventory, and on an object moved to a second chest: 99, and both save and load;
   - a `SimpleContainer` subclass that records its calls, as Refined Storage's: a count change, a data change and emptying each reach `setItem`, and at the first call for emptying the slot still holds the old content;
   - a `RandomizableContainerBlockEntity` subclass with an item cache, as Ars Nouveau's: the cache is right after emptying and after bringing back;
   - a chiseled bookshelf: emptied through a view, its block state shows the slot empty;
   - zero and back in a chest and a player's inventory: the same object (guard, already green). The slot emptied by a view, then filled and emptied by the game, then `setCount(5)`: the slot stays empty (guard);
   - a furnace: a count change keeps the cooking progress, emptying the input resets it;
   - pending loot: a count change, emptying and bringing back do not generate it, and nothing stored is lost (guard);
   - a container that refuses to empty, one that stores a copy, and one that throws in `setItem`: counts before and after.

**Platform, second round** (same engineer, on top of 15e2229b). Code, `McLiveStack` only:

1. `limit(container, current)` returns `max(99, current, container.getMaxStackSize())`, or `max(99, current)` when the slot no longer holds the stack. Use it in `setCount` and `set`, for in-place and adapter views. Detached views stay unlimited.
2. `empty()`, when the slot is not empty after the first `store`:
   - it holds `held`, or a stack with the same item and components: refused, `follow` as now;
   - it holds anything else: set `held` to 0 and do **not** call `store` again.
3. `set()` to another item, in place. Look at the slot after `store`:
   - it holds `held`, or a stack with the item and components of `held`: refused. Keep `stack` and `item`, and move to the stored object if it is a copy;
   - otherwise as now (`stack = next`, then `follow`).
4. `writeThrough()` reports what the slot holds afterwards, and the callers use it:
   - same item and components as `next`: the view takes `next` with the **slot's** count, whether higher or lower;
   - otherwise, same item and components as the old copy: refused. The view keeps the old copy with the slot's count;
   - anything else, or the slot did not match before the write: only the copy changes, as now.
5. An adapter view that is emptied (count 0 after the write, whether or not it reached the slot) gets the mode `DETACHED`. Its stack is already a private copy.

Tests, `InventoryViewWriteGameTests`:

- a container with a limit of 4096 whose `setItem` does not clamp, in place and as an adapter: 2048 to 2047 stays 2047, and 2047 to 3000 stays 3000. The same with a declared limit of 99: 2048 can still be lowered to 2047. (`SimpleContainer#setItem` clamps to the item's maximum, so the test container must override it);
- a decorated pot set to 127 holds 99, and it saves and loads;
- a bookshelf emptied through a view: the block shows the slot empty; `setCount(1)` then leaves the slot empty and the view reads 1. **This replaces the assertion that the book comes back**;
- an adapter slot emptied by a view, filled and emptied by the game, then `setCount(5)`: the slot stays empty. The same when the view was already out of date when it was emptied;
- a container that refuses another item, in place and as an adapter: the slot and the view keep the old item and count;
- an adapter that refuses to lower, to empty and to change data: the view reads what the slot holds;
- a container that refills itself with another item when emptied: the view reads 0 and the new item is untouched;
- the tests for 127, copies, exceptions and zero and back in chests and player inventories stay green.

Allocation: `NmsViewsProbe#budget` also reports `getType()` and `getAmount()` without `setAmount()`. `NmsFacadeTest` asserts at most 96 B for these two and 192 B for all three. The 96 B is an estimate: if it does not fit, report the value. Record it under **Measured**.

**Binding** (`paper-plugin-engineer`):

1. `ErisInventory#change`: after `setCount` on the held stack, return without `bridge.set` when `ErisObjects` says that this inventory is the dying player's; otherwise as now. Add a small query next to `ErisObjects#held` with the same three conditions, and use it in both.
2. `FakeSlots` and `FakeLiveStack` tell the container as section 3 says: clamp to a maximum, record the calls, and apply the count limit of section 3 (the fakes' containers declare 99).
3. Unit tests, plain and facade, in the death event, with the list never read, read before and read after: `removeItem(2)` twice on 5 drops 1; `removeItem(2)` then `addItem(2)` drops 5; `addItem(2)` twice drops 9; `removeItem(3)` then `removeItem(2)` still drops 2, as on Paper; a stored view taken between two changes keeps its content after the event. Outside the event an older view is still detached after a partial change.

**Differential** (`stability-perf-engineer`): the first three death rows with exact values for each server, because they differ on purpose; a chest set to 127 through a view, server restarted, 64 diamonds there on Eris. The 24 grave probes, `ItemsDifferentialTest` and the allocation limits stay green. On the test pack: take a disk out of a Refined Storage disk drive and a stack out of an Ars Nouveau repository through `setAmount(0)`; the network and the repository stop offering the items.

### Differential (`InventoryViewDifferentialTest`, `stability-perf-engineer`)

Paper build 133 and Eris, the same fixture jar. Compare the whole inventory **and** what each view reads. Each row also asserts the exact expected stacks, not only that the servers agree. Run it for a player's inventory, a plugin-made one, a chest and a double chest where the row allows it.

| Row | Steps |
|---|---|
| restore, swap, move | the three of the Context, with plain, named and damaged items |
| arena | save, clear, give a kit, wait while the game picks up, moves and uses items, clear, restore |
| staff mode | save, clear, leave and join again, restore |
| sort | `getContents()`, sort the array, `setContents()` |
| write through | `getItem(0).setAmount(3)`, `setItemMeta`, `editMeta`: the slot changes |
| two views | two views of slot 0, write one, read the other |
| after a replacement | a view of slot 0, `setItem(0, other)`, write the view: the slot keeps `other` |
| partial `addItem` and `removeItem` | a view first, then the call, then a write through the view |
| zero and back | `setAmount(0)`, read the slot, `setAmount(5)` |
| types | `setType(STONE)`, `setType(AIR)`; the same on an empty main hand |
| into itself | `setItem(0, getItem(0))`, `setContents(getContents())`, `setItem(1, getItem(0))`, then a write through the first view |
| a hopper empties the chest | a view of the chest slot, read again afterwards |
| off thread | read a stored array in an async task |

The first row fails on `main` and must pass afterwards. `ItemsDifferentialTest` stays green. One run on the test pack: save, clear and restore an inventory with a filled Sophisticated Backpack and a Curios item; the backpack's content is intact and present once.

### Documents, by the last track

The status here, the notes in ADR-020 and ADR-044, the class comments that call a stack a live view of a slot, `docs/PROGRESS.md` and the README table.

## Consequences

- The three losses are gone, for any time between saving and restoring.
- Writes through a view stop replacing the game's stack object, which is safer for mods than today.
- Plugins that relied on a view showing whatever is in the slot later behave as on Paper: it does not.
- One more bridge type, and less code in the binding once V4 lands.

## Compared with the reference projects

Arclight, Youer and Mohist ship CraftBukkit's `CraftItemStack`, which holds the object (**[inferred]** from their design, not read for this ADR). Adopted: the object, not the slot. Avoided: an in-place change of the item type, which needs a patch to `ItemStack`, and writing in place into containers that only adapt a mod's storage.
