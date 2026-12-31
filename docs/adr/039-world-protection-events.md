# ADR-039: World-protection events (fire, fluids, buckets, hoppers, hangings, commands)

- Status: Accepted for the scope (approved by the owner); design by `eris-architect`. Contracts landed; the platform halves of fire (T1a) and of fluids and buckets (T2a) are implemented and approved; their bindings (T1b, T2b) are implemented and in review; both halves of hoppers (T3a, T3b) are implemented and the differential passes, reviewed and approved; T5 (commands, platform and binding) is implemented, `CommandProtectionDifferentialTest` passes against Paper build 133, reviewed and approved; both halves of hangings (T4a, T4b) are implemented, the differential passes, reviewed and approved, including the source of primed TNT (section 5). Owner questions at the end carry defaults
- Date: 2026-12-22
- Relates to: ADR-008 (hybrid events), ADR-009 (threading), ADR-016 (fake players), ADR-022 and ADR-027 (block and dispenser hooks), ADR-028 (mod veto), ADR-030 (deciding at the action site), ADR-031 (a plugin cancel is final), roadmap M4
- ADR-038 is taken by a proposal on another branch.
- Evidence tags: **[verified]** read for this ADR in the NeoForge 21.1.268 patched sources, with `javap` on Paper 1.21.1 build 133, in the bytecode of the pinned WorldGuard 7.0.12 and GriefPrevention 16.18.5 jars (WorldGuard's hot listeners also in its public source, tag 7.0.12), or by a static scan of the Mixins of the 468 ATM10 jars. **[inferred]** follows from those but was not run. **[to verify]** is for the implementer. Behaviour is described, not copied (ADR-011).

## Context

WorldGuard and GriefPrevention enable on Eris, but only the player's own break, place, interact and damage are refused by the real game. Lava poured next to a claim flows in, fire spreads into it, a bucket empties into it and a hopper under a protected chest drains it.

`FiredEvents` lists 42 events. The code dispatches 44: `BlockDispenseEvent` and `BlockDropItemEvent` are fired by the platform and subscribed by the binding, but missing from that list **[verified]**. The ADR-027 platform side is on `main`: `DispenserMixin` and `ProjectileDispenseBehaviorMixin` are in the Mixin config, and `McLivingEntity` and `McEntity` implement target, AI, leash and the projectile block source. What does not exist is the *event* `EntityTargetEvent`.

## Ranking

"WG" and "GP" mean that the plugin registers a handler for the event **[verified]**. A handler for a parent event also receives its subclasses. Rank is the damage an unprotected case does today, then how easily it is done.

| # | Event | WG | GP | Unprotected case today | Track |
|---|-------|----|----|------------------------|-------|
| 1 | `BlockIgnite`, `BlockBurn`, `BlockSpread` (fire) | all | all | fire burns a protected build; nobody has to be online | T1 |
| 2 | `BlockFromTo` | yes | yes | lava or water from outside floods a claim | T2 |
| 3 | `PlayerBucketEmpty`, `PlayerBucketFill` | yes | yes | a visitor pours lava in the claim | T2 |
| 4 | `BlockForm` (fluids) | yes | yes | stone or a mod fluid's result forms across the border | T2 |
| 5 | `InventoryMoveItem` | yes | no | a hopper or hopper minecart empties a protected chest | T3 |
| 6 | `InventoryPickupItem` | no | yes | a hopper takes a dead player's locked drops | T3 |
| 7 | `HangingBreak` (and `ByEntity`), `HangingPlace` | yes | yes | paintings and frames destroyed or placed | T4 |
| 8 | `EntityDamage` on frames with an item, end crystals, armor stands | yes | yes | the item in a frame is stolen, a stand is broken | T4 |
| 9 | `PlayerCommandPreprocess` | yes | yes | `/home` or `/tpa` out of a fight or a jail region | T5 |

Row 8 was not on the request. Without it "hangings are protected" is false: a hit on a frame that holds an item is a damage event on Paper, not a hanging event, and Eris bridges living damage only.

**Two registered events are off by default.** WorldGuard registers `BlockFromTo` and returns at once unless `high-frequency-flags` or `protect-against-liquid-flow` is on; its `fire-spread` and `lava-fire` checks in `BlockIgnite` need `high-frequency-flags` too, while its `BlockBurn` check does not **[verified]**. Tests must switch it on, and the hot hooks are subscribed on every WorldGuard server whether the flags are used or not.

### Left out, and why

- **Next slice (T6 and later), registered by both or by one with a real hole:** `EntityChangeBlock` (about 35 separate Paper call sites and no common hook) and `EntityInteract` (mobs trampling crops), both now in ADR-045, `VehicleDamage`, `VehicleDestroy`, `VehicleEnter`, `PotionSplash`, `LingeringPotionSplash`, `AreaEffectCloudApply`, `StructureGrow`, `BlockFertilize`, `PortalCreate`, `BlockMultiPlace`, `EntityBlockForm`, `EntityCombust`, `ProjectileHit` (GP: chorus flowers only), `PlayerBedEnter`, `PlayerTakeLecternBook`, `PlayerFish`, `LightningStrike`. Several start with a right click that `PlayerInteract` already lets a plugin refuse.
- **`EntityTarget`:** GP only, at `MONITOR`; mob AI is warm and Paper has about 30 sites.
- **`BlockFade`:** WG only, for melting ice, snow and coral; cosmetic.
- **`ProjectileLaunch`, `VehicleCreate`:** neither plugin registers them **[verified]**.
- **`BlockPhysics`, `BlockRedstone`:** WG registers both for niche options (sand physics, rope ladders, redstone sponges). They are the hottest events of the game and would be on for every WorldGuard server. Not planned; an operator who sets those options must be told.

## Options

1. A NeoForge listener at `LOW` plus a final-veto wrap (ADR-008, ADR-031). It exists for none of these actions except the fluid placement event, and that one ignores a cancel (below).
2. **Decide at the action site, after every mod had its say** (the ADR-030 form). Chosen.
3. Wrap the block or item write itself (`setBlock`, `removeItem`). Rejected as the general form: it is too late for several of them (TNT is already primed, the item already removed) and mods of the pack wrap the same calls.

## Decision

### 1. The hook form

Every hook changes one boolean or number **the game already tests**, so a refusal takes the branch the game has for "not possible here". Forms allowed: MixinExtras `@ModifyExpressionValue`, `@ModifyReturnValue`, and `@WrapWithCondition` (v2) on a call whose result is unused. Not allowed here: `@WrapOperation`, cancellable `@Inject` (both allocate until C2 compiles the site, ADR-031 B.5), `@Overwrite`, `@Redirect`.

- The decision comes after every NeoForge listener and, with the order rule below, after mods' hooks of the same value. A plugin's cancel is therefore final without `FinalVerdicts`, and no `[plugins.veto]` key applies (as for movement, ADR-030). **Two limits:** a mod's `@ModifyReturnValue` with a higher Mixin priority than Eris's still runs later and can change the result, and so can a mod's `@ModifyExpressionValue` with a higher injector `order`.
- **Order rule (T1 to T5; measured by order probes in T1a).** The forms order differently:
  - `@ModifyExpressionValue`: a higher Mixin priority runs *first*. Priority alone would let a mod decide after Eris, so every Eris hook of this form also sets the injector's `order = 100` and runs last.
  - `@ModifyReturnValue`: a higher Mixin priority runs *later*, so Eris's high priority is enough, up to the limit above.
  - `@WrapWithCondition`: decided before any mod's `@WrapOperation` of the same call is entered, whatever the priorities. A refusal runs no mod wrapper; after an allow the mod's wrapper still decides what it does with the call.
- When a mod already prevented the action the site is not reached, or the handler sees the game's own "no" and returns it. The payloads are therefore not `Vetoable`, and a listener with `ignoreCancelled = false` does not hear of an action a mod stopped. Paper has no such case.
- A handler never turns a "no" into a "yes": a plugin cannot force what the game or a mod refused.
- A handler that fails logs once and answers with the game's own value (fail open, as `GameplayMixinSupport`).
- Every handler first reads its hook switch (one volatile read), then requires a `ServerLevel` and the server thread; otherwise it returns the game's value. Mods simulate worlds that are not server levels.
- `require = 1`, explicit `priority`, a `MixinAudit` entry and a GameTest per Mixin (ARCHITECTURE 8.3).

### 2. Fire (T1)

| Site | Paper | Eris hook | Effect of a cancel |
|------|-------|-----------|--------------------|
| Spread, `FireBlock#tick` | `BlockIgnite(SPREAD, source fire)`, then `BlockSpread`, both after the random roll and the rain test. For a target that already is fire Paper skips ignite, spread and the write; the game does not reach that case, because only an empty block has ignite odds | `@WrapWithCondition` on the second `setBlock` of the method (the one that places fire, not the age update): fires ignite, then spread | target unchanged, the loop continues |
| Burn, `FireBlock#checkBurnOut` | `BlockBurn(block, igniting fire)` after the roll, before the block reacts | `@ModifyExpressionValue` on the first `nextInt`, with the flammability as `@Local`. When the roll succeeds and a plugin cancels, answer a roll that fails | the block stays; `onCaughtFire` does not run, so TNT and mod blocks do not react |
| Lava, `LavaFluid#randomTick` | `BlockIgnite(LAVA, lava)` | section 3, the fluid placement hook | target unchanged |
| Small fireball, `onHitBlock` | `BlockIgnite(FIREBALL, owner)` | `@ModifyExpressionValue` on `isEmptyBlock` | no fire |
| Lightning, `spawnFire` | `BlockIgnite(LIGHTNING, bolt)` | `@ModifyExpressionValue` on both `canSurvive` | no fire |
| Explosion fire, `Explosion#finalizeExplosion` | `BlockIgnite(EXPLOSION, source entity)` | `@ModifyExpressionValue` on `isSolidRender` | no fire |
| Flint and steel, `FlintAndSteelItem#useOn` | `BlockIgnite(FLINT_AND_STEEL, player)`, then `BlockPlace` | `@ModifyExpressionValue` on `canBePlacedAt`, real players only | no fire, the item is not worn; the platform resends the block and the slot |
| Fire charge, `FireChargeItem#useOn` | `BlockIgnite(FIREBALL, player)` **[verified]**, then `BlockPlace` | the same | no fire, the charge is not used up; same resend |

- The igniting fire of a burn is the neighbour of the burning block on the `face` side **[verified: argument order]**.
- WorldGuard's burn handler removes the surrounding fire during the event **[verified]**. The next spread step must read the world again and never write a state captured before the event.
- `getIgniteOdds` and `getFlammability` are not hook points: they run for every scanned position before the roll.
- `BlockSpread#getNewState` is writable on Paper. A replaced state is parsed and set by the handler, which then answers "do not place"; an unparsable state is ignored with one WARN.
- **Known differences from Paper:**
  - *Refused lava fire.* When lava looks for a place above itself, Paper goes on to its next random position after a refusal; NeoForge's `randomTick` returns after the first one it tried. Eris therefore asks less often and never places more fire.
  - *Refused items are not a difference.* A refused flint and steel is not worn and a refused fire charge is not used up on either server: Paper's `ItemStack#useOn` restores the count and the components of the stack after a failed use (measured by the T1b differential).
  - *Changed spread state.* When a listener changes the state to be set, Eris writes it itself, so a mod's wrap of that `setBlock` does not run for that block.
- Not fired: `ENDER_CRYSTAL` (dragon fight only), a dispenser with flint and steel (Paper fires ignite there; on Eris the plugin gets `BlockDispense` and can refuse that), `ARROW`, and lighting campfires and candles, which Paper does report (later, with `EntityChangeBlock`; the player's click on them can already be refused through `PlayerInteract`).

### 3. Fluids and buckets (T2)

**The NeoForge trap.** `BlockEvent.FluidPlaceBlockEvent` is cancellable, but `EventHooks.fireFluidPlaceBlockEvent` returns `getNewState()` and never looks at the cancel **[verified]**. A bridge that calls `setCanceled(true)` would report success and protect nothing.

- **Hook:** `@ModifyReturnValue` on `fireFluidPlaceBlockEvent`. It runs after every listener. When the result equals the current state (a mod reverted it) nothing fires. When the result is a fire block it is `BlockIgnite(LAVA)`, otherwise `BlockForm`. A cancel returns the current state. It covers both lava-fire sites, lava on water and every `FluidInteractionRegistry` entry that is declared with a resulting block, mod fluids included. **Not covered:** a mod that registers its own interaction code and sets the block itself.
- **Known difference:** the fizz sound or level event of a refused formation still plays.

**Flow.** Paper fires `BlockFromTo` once the fluid can flow to the target, in `FlowingFluid#spread` for down and `#spreadToSides` for the sides. A cancelled *down* ends the whole spread of that tick; a cancelled side skips that side **[verified]**.

- **Hook:** `@WrapWithCondition` on the `spreadTo` call in both methods. Changing `canSpreadTo` instead is wrong: a source refused downwards would take the other branch and spread sideways.
- After a refused down flow NeoForge still counts source neighbours and may spread sideways. A second hook, `@ModifyExpressionValue` on `sourceNeighborCount`, answers 0 right after a refusal, which gives Paper's result.
- The call site is in the shared base class, so a mod fluid that extends `FlowingFluid` is covered even when it overrides `spreadTo`. A mod fluid with its own spreading code is not, as on Paper.
- A settled fluid fires nothing, and a refused flow schedules nothing, so a border does not retry every tick **[inferred from the tick code; GameTest]**.

**Buckets.** Paper fires `PlayerBucketFill` when a trial pickup gives an item, and `PlayerBucketEmpty` when the target can take the fluid; a cancel returns "fail" and resends the inventory. No NeoForge event exists in 21.1.268 **[verified]**.

- **Hook:** `@ModifyExpressionValue` on `mayUseItemAt` in `BucketItem#use`, the last guard before either branch. A cancel answers `false`, which is the game's own "fail" before any change. The platform resends the held slot and the two blocks.
- The handler computes the kind and the target as `use` does, and fires a fill only for a pickup block whose fluid is a source (or that is not a plain liquid), an empty only when the target can take the fluid. For a mod block that answers a pickup oddly it may fire where nothing would have happened; harmless.
- Mod buckets that extend `BucketItem` are covered, mob buckets included. Replacing the resulting item (`setItemStack`) is not supported: one WARN per plugin, known difference.
- The resulting item in the event is the bucket that results, not what the hand will hold: an empty bucket for every emptying, creative included, as Paper **[verified]**. In creative mode, or when filling from a stack, the hand keeps something else.
- **Powder snow** is a block placement, not a `BucketItem` use, so it is refused through `BlockPlace` and needs its own care. `SolidBucketItem#useOn` puts the empty bucket in the hand *before* NeoForge posts the place event, and NeoForge's cancel restores the blocks and the old stack object, which is no longer in the hand **[verified]**. A refusal would cost the player the bucket. `PlacementContextMixin` (on `CommonHooks#onPlaceItemIntoWorld`) prevents that, under this rule:
  - While plugins are asked, the hand holds the full bucket. Paper does the same: for this item `BlockItem#place` fires the event before `SolidBucketItem#useOn` exchanges the bucket, and a refusal returns "fail" with the exchange never happening **[verified]**. The hand is told by its item (an empty bucket), so a mod that replaces that stack with an equal one changes nothing.
  - A refusal writes nothing to the inventory, which keeps whatever the plugins made of it; a plugin that wrote over the hand has removed the bucket itself, as on Paper.
  - After an allow the empty bucket takes the hand's slot when that holds nothing, the item used up (the full bucket, or any copy of it, whatever its name or count) or a single empty bucket. Paper writes over the hand. Eris itself creates no item: one empty bucket comes back for the one used. An extra copy of the full bucket that a plugin puts in that hand is lost, and a full copy that a plugin makes elsewhere stays, both as on Paper.
  - Anything else in the slot stays, a stack of two or more empty buckets included (Paper would write over it, but it may be the player's own stack, moved there), and the empty bucket goes to the inventory, or is dropped when that is full.
  - With `[plugins.veto] blocks = false`, a later mod can let a refused placement through; the bucket is then used up and the empty one handed out by the same rule.
  - A plugin that places a second block with the same bucket from inside the event gets two blocks for one bucket, as on Paper. One empty bucket comes back.
  - Real players only, and only for a plugin's refusal. When a *mod* cancels the placement the bucket is still lost, as on official NeoForge.
- Not covered: milking (the click is refusable through `PlayerInteract`), and mod tanks that place fluid themselves. Cauldrons are covered by ADR-071: water, lava and powder snow fire the bucket events there. For powder snow that is a deliberate difference from Paper.
- **Found by the differential (T2b).** Paper reuses the result of a refused block click for the item use that follows **[verified: `handleUseItem`, build 133]**, so no bucket event is built; Eris builds it, and a refusal made only at `PlayerInteract` would not stop the bucket **[inferred]**. Lily pads and frogspawn post no NeoForge place event, so `BlockPlace` does not report them. Both are open.

### 4. Hoppers (T3)

**Where the move happens on NeoForge.** Chests, barrels, furnaces, hoppers, shulker boxes, droppers and most others expose an item handler, and the hopper asks `VanillaInventoryCodeHooks` first **[verified]**. A hook in the vanilla transfer code alone would miss almost every move. When the handler push answers "no", the vanilla path runs next and moves the item anyway, so a refusal must hold for both.

| Path | Hook | Covers |
|------|------|--------|
| push into an item handler, `insertStack` | `@ModifyExpressionValue` on the `isEmpty` of the simulated insert | hopper, dropper, crafter |
| pull from an item handler, `extractHook` | `@ModifyExpressionValue` on `canPlaceItem` (the body is `lambda$extractHook$0`) | hopper, hopper minecart |
| game containers without a handler, `HopperBlockEntity#tryMoveInItem` | `@ModifyExpressionValue` on `canPlaceItemInContainer`, only when the source is not null | the fallback, crafter into a container |

- Each fires when the target has accepted the item in simulation and before it receives it. The pull and fallback handlers test that the slot has room, since the game tests that later.
- **Refusal memo.** One main-thread record of (initiator, direction, game time). While it matches, further slots and the vanilla fallback are refused without firing again, so a plugin sees one event per attempt, as on Paper.
- **Cooldown.** When the initiator is a hopper block the handler sets its cooldown to 8 on a refusal, as Paper does. Without it a refused hopper would fire every tick. A hopper minecart has no cooldown and retries each tick, as on Paper.
- **Where a refused item goes** is the game's own path; Eris copies and holds none. Hopper and dropper: back to its slot. **Crafter: it drops in front of the crafter**, on Paper too **[verified]**, because the ingredients are spent; so a refused crafter can still throw items over a border. The other results of the same craft share the refusal.
- **Endpoints.** The destination given to `insertStack` is null for a handler on a block without a block entity, such as a composter; its position then comes from the facing of the source. In `tryMoveInItem` the direction is null for a pull and set for a push.
- **Pickup:** `@ModifyExpressionValue` on the result of `getItemsAtAndAbove` in `suckInItems` returns, only with a subscriber and a non-empty list, a view that fires as the game reaches each entity and skips the refused ones. For an item falling in, `@ModifyExpressionValue` on `intersects` in `entityInside`, only when the hopper is enabled, off cooldown and not full.
- **Deliberate differences from Paper:** Paper fires before it knows whether the target accepts; Eris does not fire for a transfer that would fail. Paper lets a plugin replace the moved item; Eris does not (one WARN per plugin). Neither WG nor GP uses it.
- **Mod blocks.** A machine that is a hopper's source or target appears as an `ItemEndpoint.Block` with its position and, if it is not a game container, no slots. The binding must give it a holder that is a `BlockState`, because WorldGuard decides from the holder **[verified]**.
- **A listener that removes a block** (a hopper limiter that breaks the hopper, for one). Nothing is done with a removed initiator afterwards: a hopper neither pulls nor picks up its own drop, and a minecart does not take the items beside it. A hopper's item in transit is moved if allowed and dropped if refused, as is the item of a plain pull whose source was removed; a dropper or crafter, whose items were still in it, has the move being asked about refused. Results a crafter had already moved before the removal stay moved, so removing it at a later question of the same craft copies them. Two more known limits: if the only move listener unregisters during the very event in which it removes the block, the removal checks of the same attempt are skipped; and a mod dropper that extends `DispenserBlockEntity` but not `DropperBlockEntity` is not covered. Paper 1.21.1 build 133 tests no removal in `tryMoveItems`, `hopperPush`, `DropperBlock#dispenseFrom` or `CrafterBlock#dispenseItem` **[verified in bytecode]**, so it can lose or copy items here **[inferred]**; this is a deliberate difference.
- **Not covered:** pipes, conveyors and machines that call item handlers directly (AE2, Create, Mekanism and so on). There is no common call site, and a wrapper around every item handler lookup would touch the hottest path of the pack. Same limit as every hybrid.
- **Corrections made by T3a**, found in the code while implementing:
  - *The minecart searches twice.* `MinecartHopper#suckInItems` has a second loop over the items beside the cart, so an item refused in the first would be taken by the second without a question. It gets the same view (`MinecartHopperMixin`); a cart that is refused may be asked twice in a tick, as on Paper **[inferred]**.
  - *A falling item is not asked at `intersects`.* `tryMoveItems` ejects first and tests the room afterwards, so "not full" at `intersects` would skip the question for an item a full hopper is about to take. `intersects` only remembers the item (hopper enabled and off cooldown); it is asked when the game's `inventoryFull` test answers "not full", and a refusal answers "full".
  - *A listener that changes things.* The game goes on with what it read before the question: a filled destination slot would be overwritten and an emptied source of a handler pull would still grow the hopper's stack. After an allow, the destination (and, for a handler pull, the source) is read again, and any difference, a replaced or removed block included, refuses the move. An item entity a listener removed is not taken. A listener's change of the slot a push takes from is overwritten when the game puts the item back, as with any server that asks with the item already taken **[inferred]**. For the same reason, after an allow only the destination is checked between plain containers: refusing because the source was removed would put the item into a block that is gone.

- **Binding (T3b).** The holder of an end is built when first asked and is the same object for `getHolder()` and `getHolder(false)`. The inventory type comes from the block or entity of the end, since the platform's block inventories carry no menu type and GriefPrevention returns at once unless the type is `HOPPER`. A double chest answers a `DoubleChest` holder, so that both halves are judged: a chest just outside a region joined to one inside shares its items. A block without a typed state answers a `BlockState` that is also an `InventoryHolder`.
- **Known differences and gaps of the binding.** `getSource()` of a double chest is not itself a `DoubleChestInventory`. Container entities other than hopper and chest minecarts (chest boats, mod vehicles) have no holder, so a plugin does not judge them. `getInventory()` of a minecart works only after a transfer showed it, and only while that game entity is in the world (a reloaded cart is another one), because `EntityBridge` has no container accessor. A move event builds its inventories and reads its item when first asked: a `getItem()` first called after the handlers returned answers the stack as it is by then, air once used up. GriefPrevention's locked death drops were not protected here; [ADR-044](044-item-entities-and-death-drops.md) closed that gap.

### 5. Hangings and object damage (T4)

- **Place:** Paper fires `HangingPlace(entity, player, support, face, hand, item)` after `survives()` and before the sound, the spawn and the item use. Hook: `@ModifyExpressionValue` on `survives` in `HangingEntityItem#useOn`; the platform resends the slot. The result is "consume" where Paper answers "fail": no arm swing difference is expected **[to verify]**. Leash knots: the `LeashHitch` wrapper that ADR-027 owner decision 4 postponed landed with T4b, so breaking a knot is reported with its type; tying one (`LeadItem`) has no hook yet and fires no `HangingPlace` (open gap).
- **Break**, in `BlockAttachedEntity` **[verified]**:

| Method | Cause on Paper | Hook |
|--------|----------------|------|
| `hurt` | `EXPLOSION` or `ENTITY` with a remover, otherwise `EXPLOSION` or `DEFAULT` | `isRemoved`, answer true: nothing breaks and `hurt` returns true, as Paper |
| `tick` | `OBSTRUCTION` when the entity's block is not air, otherwise `PHYSICS` | `survives`, answer true (tested again after 100 ticks) |
| `move` | `PHYSICS` | the length test, answer 0 |
| `push` | Paper removed the behaviour | none: vanilla stays, so a pushed hanging breaks **without an event** (gap; T4a checks what still reaches it) |

  **The return value matters.** A player's hit asks `skipAttackInteraction`, which returns the result of `hurt`; a false makes the attack go on and hit the entity a second time **[verified]**. Paper returns true for a refused break and for a refused frame item **[verified]**. Refusing through `isInvulnerableTo` would return false and give two events and two deny messages per click, so it is not used for these two. GameTest: one refused click, one event.

  The remover is the direct entity for direct damage and otherwise the responsible one, such as the shooter.
- **Object damage, frame with an item:** `@ModifyExpressionValue` on the client-side test inside the item branch of `ItemFrame#hurt`; a cancel answers true, so the item stays and `hurt` returns true.
- **Object damage, end crystal and armor stand:** `@ModifyExpressionValue` on `isInvulnerableTo`; a cancel answers true and `hurt` returns false, as Paper does for the crystal. The handler fires only when the game would go on: not for a crystal that is removed or is hit by the ender dragon, not for an invisible or marker stand, only for damage a stand reacts to. An armor stand never reaches `LivingIncomingDamageEvent` (its `hurt` does not call the living one **[verified]**), so it cannot fire twice. A blow that bypasses invulnerability (`/kill`, the void) breaks a stand before this test; Paper fires there too, Eris does not (known difference).
- `isInvulnerableTo` runs NeoForge's own invulnerability event and comes first in all of these methods, so a mod's decision is already made.

- **Binding (T4b).** Frames, glow frames, paintings, leash knots, end crystals and armor stands are wrapped under their Paper interfaces (plain and facade); a mod's block-attached entity is a plain `Hanging` in the hanging events. Object damage follows Paper **[verified with `javap`, build 133]**: an explosion without a damager is an `EntityDamageByBlockEvent` with a null block, one of primed TNT is `BLOCK_EXPLOSION`, and only an armor stand takes damage set to zero as a cancel.
- **Primed TNT (found by the differential).** WorldGuard only treats an explosion as having no member behind it when the remover is a `TNTPrimed`; without that type, TNT inside a region broke its frames. `minecraft:tnt` is now wrapped as `TNTPrimed` (plain and facade).
- **The source of primed TNT (correction, found in review).** The first form of that wrapper answered null from `getSource()`. That was a regression, not a stricter rule: a member's own TNT no longer broke blocks in the member's region.
  - *Why* **[verified in the bytecode of WorldGuard 7.0.12]**. `Cause` replaces a `TNTPrimed` by its `getSource()`. With null the root cause stays the TNT, `isKnown()` is false and the association is `NON_MEMBER`, for everybody. Before the wrapper existed the TNT was an entity of no special type and was judged by *where it was*: a member's TNT worked, but so did a stranger's inside the region. Only the source gives both answers. GriefPrevention 16.18.5 never refers to `TNTPrimed`.
  - *Paper* **[verified with `javap`, build 133]**: `CraftTNTPrimed#getSource` is the Bukkit entity of `PrimedTnt#getOwner()`, or null, with no test of whether either still exists. The game sets the owner from the igniter in `TntBlock` and, for TNT set off by an explosion, from that explosion's indirect source; it does not save it **[verified: NeoForge 21.1.268 sources]**.
  - *Contract:* `EntityBridge#primedBy()`, a read next to `leashHolder()`. Rejected: widening `shooterUuid()`, because a UUID is resolved among loaded entities and a player who left would become "nobody", unlike Paper; a field on `ExplosionBlocks`, because plugins also meet the TNT as a damager and as a remover.
  - *Rule 1, removed TNT.* `PrimedTnt#tick` calls `discard()` before `explode()` **[verified]**, so in every event that matters the TNT is already removed. The platform reads the last game object, not the live one; a read built like `leashHolder()` would pass a test on burning TNT and answer nothing to WorldGuard.
  - *Rule 2, an owner who left or respawned.* The owner field keeps the old `ServerPlayer`. A player who is online is answered with the usual wrapper, never with one bound to the old object. One who left is answered with a wrapper that is not stored: `ErisGameBridge#wrap` would put the player back into the map of online players after the quit had removed it. The same holds for a `FakePlayer`, which is never online.
  - *Cost.* No hook, Mixin or listener: nothing runs unless a plugin calls `getSource()`.
  - *Still different from Paper:* `getOrigin()` answers null and `setSource` throws; a mod's own TNT type is a plain entity and is judged by its location; the source is null once the game object of exploded TNT was collected, for a plugin that kept the wrapper.
- **The pending entity.** The entity of a `HangingPlace` is not in the world yet; its bridge answers type, location, world and `isAlive` (GameTest), which GriefPrevention needs to judge the location.
- **Frame item.** `ItemFrame#getItem()` reads the stack through `ItemBridge#entityItem` (ADR-020), so WorldGuard's `item-frame-rotation` flag applies.
- **Known gaps of the binding.** The other members of these entities (facing, rotation, art, poses) throw. Living damage from primed TNT is still reported as `ENTITY_EXPLOSION`, unlike Paper, and `EntityDamageByBlockEvent` is fired only for object explosions, not for living victims. Paper fires an already cancelled event for damage to an invisible stand; Eris fires none. A mod's subclass of the item frame is an `ItemFrame` in the hanging and damage events (it holds a stack), but elsewhere it is a plain entity, and a mod's subclass of the painting is a plain `Hanging`.
- **A hanging entity a plugin spawns (`World#spawnEntity`).** Frames, glow frames and paintings are faced toward a support as Paper's `CraftEntityTypes#createHanging` does **[verified with `javap`, `paper-1.21.1.jar`]**, including the fallback: with no support they face north and pop off later. One difference, in paintings: Paper tests a side with `Painting.calculateBoundingBoxStatic(.., 16, 16)`, read as blocks **[verified in that bytecode; not run on a Paper server]**, so near the ground every wall is rejected and the painting pops off and drops an item that did not exist before. Eris tests the box of the smallest painting (one block) and lets `Painting#create` pick the largest variant that survives there, so a plugin can see another facing and variant than on Paper.

### 6. Commands (T5)

- NeoForge's `CommandEvent` fires for every source, after parsing, and cannot carry a rewritten text the Bukkit way. Paper fires only for the player's command packets.
- **Hook:** `@WrapWithCondition` on the `performCommand` call in `performUnsignedChatCommand` and `performSignedChatCommand`. Mods still get `CommandEvent` afterwards and may cancel.
- **The signature trap.** The signed path must collect the signed arguments even for a cancelled command, as Paper does **[verified]**; skipping it earlier would leave the client's message chain ahead of the server's, and later signed messages would be refused **[inferred]**. The chosen call is after that step.
- A rewritten text is parsed and run without signatures by the handler, which then answers "do not run the original". With secure profiles enforced, a rewritten unsigned command that needs signed arguments is refused with the game's message, as Paper.
- The command text may hold a password (`/login`): Eris never logs it.
- **Corrections made by T5a**, found while implementing:
  - *Order.* Paper fires before it parses **[verified: build 133]**; Eris's call site is after the parse. A command the listeners leave unchanged therefore runs with the parse and the command source from before they ran (a listener that moves the player or changes permissions is seen by the next command). Running it from the handler instead would bypass mods' wraps of that call.
  - *Commands the game refuses.* Paper also fires for an unsigned command then refused under secure profiles, and for a signed one whose signatures fail to decode. Eris does not; neither server runs the command.
  - *The two rewrite paths differ.* Only the unsigned one refuses a rewrite that needs signed arguments. The signed one runs it with an empty signing context, as Paper does **[verified]**.
  - *Mod wraps.* A rewritten command is run by Eris, so a mod's wrap of the packet handler's `performCommand` call does not see it; `CommandEvent` still does.
  - *`Player#chat`.* "For the player's command packets only" is narrower than Paper: `CraftPlayer#chat` reaches the same code through `handleCommand` **[verified]**, so `Player#chat("/...")` fires the event there. The hook is not widened; the binding fires the event itself and hands the result to the bridge, which drops one slash only (`//wand` runs `/wand`). Unlike Paper, it does not refuse a command with signed arguments under secure profiles.

### 7. Who the actor is (ADR-016)

- **World-driven hooks fire for every source:** fire, burn, spread, form, flow, item move, item pickup, hanging break, object damage. There is no player to skip; a mod machine that starts a fire or a flow is judged where the fire or the fluid goes.
- **Player-driven hooks fire for real players only:** bucket, hanging place, flint and steel. A `FakePlayer` keeps NeoForge's behaviour, so a mod's deployer with a lava bucket still works inside a claim, but the lava's flow over a border is refused. This is ADR-016's safe default until its policy API exists.
- A fake player as the remover or the damager is passed as the entity it is: the plugin decides.

### 8. Mods of the ATM10 pack on the same methods

Static scan, every Mixin class of the pack, jar-in-jar included **[verified]**; how they behave together is **[to verify]** with an order probe and an ATM10 boot under `-Dmixin.debug.verify=true`.

| Class | Mods | Meets an Eris hook? |
|-------|------|---------------------|
| `FireBlock` | Supplementaries, FTB Chunks, Moonlight, Create Crafts & Additions, Bumblezone, Eternal Starlight | **Yes:** Supplementaries wraps the same `setBlock` in `tick`. The others act on odds and on the removal, before and after ours. FTB Chunks zeroes the odds in its claims, so no event fires there |
| `FlowingFluid` | Ad Astra, Create, Create Crafts & Additions, Immersive Engineering, FTB Chunks, XyCraft | No: they change what can flow, before our call |
| `BucketItem` | Architectury (inject after the ray trace) | No, runs earlier |
| `HopperBlockEntity` | Lootr, FramedBlocks | FramedBlocks works in `tryMoveInItem`, after the item was set |
| `VanillaInventoryCodeHooks` | Sophisticated Core (`isFull`) | No |
| `ItemFrame` | FTB Chunks (head of `hurt`), Bumblezone | No, runs earlier |
| `BlockAttachedEntity` | Repurposed Structures, Bumblezone (loading log only) | No |
| `LightningBolt`, `Explosion`, `SmallFireball`, `FlintAndSteelItem` | Architectury, Create Enchantment Industry, Bumblezone, Amendments, Supplementaries, MFFS, Valhelsia Core and others | Bumblezone injects in `spawnFire`; the rest elsewhere |
| `EventHooks` | Aether (`finalizeMobSpawn`) | No |
| `CommonHooks#onPlaceItemIntoWorld` | none found | Eris touches it twice: the powder snow rule of section 3, and the context for `BlockPlace` (below) |

`@WrapWithCondition` on a call whose value is unused is supported by the bundled MixinExtras 0.5.5 **[verified in its bytecode]**, and T1a's order probe showed that it chains with a wrap of the shape Supplementaries uses (section 1). A run with the real pack is still to do.

**Hand and item of `BlockPlace`.** They come from the `UseOnContext` of `CommonHooks#onPlaceItemIntoWorld`, which is the stack and the hand the player really used (`PlacementFrames`; records nest, a placement that throws leaves one behind and it is forgotten at the end of the tick). ADR-022 guessed them by comparing the placed block with the block of the held item; that is wrong whenever the two differ (powder snow, and the wall form of torches, signs, banners and skulls), and then reports the off hand. A place event that a mod posts without this method has no context and keeps the guess. ADR-022 points here.

### 9. Performance

**No subscriber.** One volatile read per site, 0 B before and after C2. The switch is per hook and on only while a plugin listens.

- Proof: the ADR-031 B.5 GameTest method (the merged handler alone, 0 B per call, with an allocating control), **plus** the same run with C1 only (`-XX:TieredStopAtLevel=1`), which that amendment showed is where a hidden 24 B appears.
- `ParityTest` and the idle MSPT budget unchanged.

**With a subscriber.** GP and WG subscribe all of these for the whole session, so this is the normal case on a protected server.

| Hook | Expected rate | Budget per event, Eris's share (empty plugin handler) |
|------|---------------|-------------------------------------------------------|
| flow, ignite, spread, burn | bursts of hundreds per tick | 1 us, 400 B |
| form | up to one per generator and tick | 1 us, 400 B |
| item move | about 5 per second and running hopper (one push and one pull each 8 ticks) | 1.5 us, 600 B, item not read |
| item pickup, hanging, object damage, bucket, command | human or farm rate | 10 us, no allocation limit |

**T1a baseline (ignite-only spread):** with a listener for `BlockIgnite` and none for `BlockSpread`, one spread attempt measured 368 to 520 B against the 400 B above. The cause is two reads of the fire state, before and after the listeners, which are needed to see a block a listener changed. Accepted: 520 B is the recorded baseline of this path, and the 2x rule below counts from it. The 400 B budget stands for the other hot hooks.

**T2a baselines (empty listener):** flow 56 B per event, form 80 to 104 B. Both are well inside their 400 B; the 2x rule counts from 56 B and 104 B.

**T3a baselines (empty listener, item not read, C2):** push 344 B, pull 456 B, plain container 344 B per event (about 0.1 us); 1000 running hoppers, 250 events a tick, cost 27 to 48 us a tick more than without a listener, about 400 B per event. The 2x rule counts from 456 B and 344 B. With the real plugins: see the T3b baselines.

**T3b measurement** (`HopperPerfTest`, a real server, 1000 hoppers, 250 move events a tick, main-thread allocation; each figure is the difference to a boot without a listener, so it carries the noise between boots): platform and binding with an empty listener about 450 to 470 B per event (560 to 810 B while the event built both inventories eagerly); a listener that asks the three holders 1 400 to 1 550 B; WorldGuard 7.0.12 with no region defined about 5 650 to 5 800 B per event (6 130 B before the lazy inventories), against 4 600 B on Paper build 133 (one run), about 1.8 MB a tick against 1.4 MB. **Time:** with WorldGuard the main thread spends about 2 to 6 us more per event than without it on Eris, about 1 us on Paper (one run), WorldGuard's own work included; the CPU counter moves in steps of 15.6 ms and the baselines are noisy, so these are ranges. With an empty listener the counter shows no reliable difference; the platform GameTest measures about 0.1 us and the binding alone under 0.1 us in a loop, within the 1.5 us. **The holders are outside the 600 B figure**, which is defined for an empty handler.

The numbers of the other tracks are **provisional**: they were not measured. The first accepted run of each track records its baseline, and a later result above twice the baseline blocks the merge (as ADR-030).

- Measured with a load GameTest per hot track: 1000 running hoppers (T3), 2000 spreading fluid cells and a burning wool block of 10x10x10 (T1, T2), three states each: no plugin, an empty listener, the real plugins. Report tick time and bytes per event. Target with an empty listener: at most +0.5 ms per tick for the 1000 hoppers.
- `benchmarks` cannot host Minecraft code (profile `CORE`), so no JMH figure is promised for the Mixins; the payload classes and the hook guard can be added there.
- The payloads carry coordinates and lazy readers: the state text and the item snapshot are built only when read. The binding must keep that property: a Bukkit `BlockState` or `ItemStack` built eagerly in the event constructor would undo it. A cached text per game state is allowed.

### 10. Contracts (landed with this ADR)

`bridge-api`, no Minecraft or Paper type. Hook getters are `@AnyThread` default methods that answer `HookPoint.none()`, so existing implementations compile and never fire. All fire on the main thread; payloads are main-thread confined.

| Hook | Payload |
|------|---------|
| `BlockHooks#ignite`, `burn`, `spread`, `form`, `flow` | `BlockIgnite`, `BlockBurn`, `BlockSpread`, `BlockForm`, `BlockFlow` |
| `PlayerHooks#bucket`, `command` | `PlayerBucket`, `PlayerCommand` |
| `InventoryHooks#moveItem`, `pickupItem` | `InventoryMove`, `InventoryPickup`, both with `ItemEndpoint` |
| `EntityHooks#hangingPlace`, `hangingBreak`, `objectDamage` | `HangingPlace`, `HangingBreak`, `ObjectDamage` |

One read was added later, in the review of T4: `EntityBridge#primedBy()` (section 5). It is not a hook.

Editable values: the new state of a spread and a form, the command text. Everything else is cancel only. Contract tests: `ProtectionPayloadsTest`, and `ThreadContractTest` for the closed set of player hooks. No contract is added for the events left out; each later track brings its own.

**Corrections made by T4a**, found in the code and in the bytecode of Paper build 133:

- *Refused placement.* No swing either way, but "consume" is not "fail" for the game: the item-used statistic of the hanging item is still awarded **[verified: GameTest]**, and the `ITEM_USED_ON_BLOCK` criterion is triggered **[inferred from `ServerPlayerGameMode#useItemOn`]**. Left as is.
- *Invisible armor stand.* Paper does fire, with the event already cancelled, so that a plugin can allow the damage. Eris stays silent: a hook never turns a "no" into a "yes".
- *Damage a stand ignores.* Paper fires for every damage that passes the invulnerability and marker tests, also for damage the stand does not react to and for a player who may not build. Eris fires only when the game would act.
- *Zero damage on a stand.* Paper treats a final damage of 0 as a cancel. `ObjectDamage#amount` is read-only, so the binding maps it (T4b).
- *Leash knots and mod entities.* `hangingBreak` fires for every `BlockAttachedEntity`, as Paper's sites do, so the binding sees entities that are neither frames nor paintings.
- *`push`.* A scan of the calls in the 21.1.268 jar found no caller that can reach a `BlockAttachedEntity`: every one targets a living or pushable entity, or (the player's knockback) needs a `hurt` that succeeded after the attack was not skipped. Only a mod's own call breaks a hanging without an event.
- *Cost with an empty listener* (C2, one boot): place 336 B, break 256 B, damage 344 B, about 0.1 us each, payloads and entity wrappers included.

## Tracks

In priority order. **At most two run at once:** the platform half (a) and the binding half (b) of the same topic. The next topic starts when both halves are approved. The contracts let (b) work against the fake bridge from the first day.

| Track | Owner | Content |
|-------|-------|---------|
| **T1a** Fire, platform | `neoforge-platform-engineer` | section 2, and the fluid placement hook of section 3 for lava fire; order probe with Supplementaries' form of wrap |
| **T1b** Fire, binding and test | `paper-plugin-engineer` | the three events with lazy states; `FiredEvents` gains them and the two missing ones; differential |
| **T2a** Fluids and buckets, platform | `neoforge-platform-engineer` | section 3 |
| **T2b** Fluids and buckets, binding and test | `paper-plugin-engineer` | `BlockFromTo`, `BlockForm`, both bucket events; differential |
| **T3a** Hoppers, platform | `neoforge-platform-engineer` | section 4, load GameTest |
| **T3b** Hoppers, binding and test | `paper-plugin-engineer` | the two events; holders for `Hopper`, `HopperMinecart`, chests and a generic `BlockState` for mod blocks; `getHolder(false)`; differential |
| **T4a** Hangings, platform | `neoforge-platform-engineer` | section 5 |
| **T4b** Hangings, binding and test | `paper-plugin-engineer` | `Hanging`, `ItemFrame`, `Painting`, `EnderCrystal` and `ArmorStand` wrappers (none exists today **[verified]**; without them the events cannot be built), plain and facade; differential |
| **T5** Commands | `neoforge-platform-engineer`, then `paper-plugin-engineer` | section 6; small, one after the other; may move up if a slot is free |

After each topic `stability-perf-engineer` runs the no-plugin parity, the C1 and C2 allocation runs, the load scenario and an ATM10 boot; `eris-reviewer` reviews (a) and (b) separately.

### Differential tests

Same jars and script on Paper build 133 and on Eris. The steps must cause the **real game action** (console `setblock`, a client packet), not call the Bukkit event as the existing drivers do. Each has a protected area and an unprotected control next to it.

| Test | Steps | Compared |
|------|-------|----------|
| T1 `FireProtectionDifferentialTest` | WG region with `fire-spread` and `lava-fire` denied, `high-frequency-flags: true`; a GP claim; wool inside and outside, fire lit outside with `/setblock`, raised random tick speed; lightning; TNT in the claim beside fire | final blocks: inside intact, control burned |
| T2 `FluidProtectionDifferentialTest` | lava and water sources outside the border, above and beside; a real bucket packet inside by a stranger and by the owner; lava meeting water at the border | final blocks, the player's hand, the plugin's messages |
| T3 `HopperProtectionDifferentialTest` | a protected chest above an unprotected hopper and the reverse; a hopper minecart; a dropper; a hopper over locked death drops | item counts at the end; none lost, none duplicated |
| T4 `HangingProtectionDifferentialTest` | place, hit and shoot frames and paintings; take the item out of a frame; hit an armor stand and a crystal; an explosion; remove the support | entities and items left |
| T5 `CommandProtectionDifferentialTest` | a region with blocked commands; a rewriting fixture plugin; a signed command (`/msg`), cancelled, then a second signed one | which commands ran, that the client stays connected |

**TNT cases of T4 (WorldGuard only).** They light real TNT with flint and steel through the client. The four that use a player's TNT each compare one weak block right beside the TNT, never the crater, whose edge is random, and each also reports that the TNT block is gone (it was lit). Every row reports, after the wait, that no `minecraft:tnt` entity is left near the stage (it went off): entities far from the client do not tick, and "the block stays" would pass with TNT that never exploded.

| Case | Expected on both servers | What it shows |
|------|--------------------------|---------------|
| a member lights TNT in their own region | the block breaks | the regression above |
| a member lights TNT outside, beside the border | the block inside breaks | the source decides, not the location |
| a stranger lights TNT inside a region with `interact allow` | the block stays | the same, the other way round; without that flag WorldGuard refuses the click and nothing explodes. Not `tnt allow`: the break check reads that flag as well. The flag is enough to light it |
| a stranger lights TNT outside any region | the block breaks | control |
| TNT without an owner (`/summon`) inside the member's region | the block stays | no source is still nobody |

The expected column was read from the bytecode and then confirmed by the run: Paper build 133 and Eris give every row as listed **[verified]**.

Fire is random: compare end states after a bound, never event counts or order across positions. The order of events *within* one position is checked by a fixture that logs it.

GameTests on the Eris side, which Paper cannot show: the source of TNT read inside the explosion hook when its fuse really ran out, and that of TNT whose owner left; a mod fluid at the border, a mod machine with an item handler and no container, a `FakePlayer` with a bucket, a refused hopper next to a second target, TNT not primed by a refused burn, a mod listener at `LOWEST` that changes the fluid placement state, and item conservation over 10 000 moves of hoppers, droppers and crafters with random refusals, counting items dropped in the world.

## Consequences

- `bridge-api` grows by 13 types and 12 default methods; no bootstrap port and no `ReleaseManifest` change.
- About twelve new Mixin classes in `platform`, none of which can stop a mod's own decision; each is a new place a game update can move, listed for `docs/PORTING.md`.
- A plugin that is slow in these events now costs tick time that it did not cost before. The per-plugin timing of `/eris status` shows it.
- ADR-008's rule "NeoForge listener at `LOW`" has a second exception after ADR-030, for the reason in section 3.

## Risks

- **T3 is the riskiest:** an error loses or duplicates items. The conservation GameTest gates it.
- The names `lambda$extractHook$0` and the call ordinals are pinned to 21.1.268; `require = 1` turns a change into a build-time failure, never a silent hole.
- A plugin handler that writes blocks during a flow or burn event re-enters the fluid or fire code; the platform keeps no state between the event and the write except the hopper memo and the one-shot flow flag.

## Compared with the reference projects

Arclight, Youer and Mohist inherit CraftBukkit's fire sites (**[inferred]** from their design, not read for this ADR). Adopted: the same events at the same decision points. Avoided: replacing whole vanilla methods, which is what collides with the fire and fluid Mixins of a pack like ATM10.

## Owner questions (defaults applied)

1. **Frames, armor stands and crystals** (row 8) were not on the list. Default: include them in T4; otherwise a visitor can still take the item out of a frame.
2. **Machines with buckets.** A mod machine acting through a fake player can still pour a bucket inside a claim. Default: leave it as it is now and schedule the ADR-016 policy API right after this slice. The alternative, treating machines as players, would break automation in claims.
3. **Mod pipes** can still pull from a protected chest. Default: accept and state it in the README; owners use FTB Chunks claims for it.
