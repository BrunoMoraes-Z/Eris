# ADR-062: Vehicles and riding, with the lectern and egg events

- Status: Accepted as a design by `eris-architect`; the contracts are in `bridge-api`; tracks V0 to V5 are implemented
- Date: 2026-12-26
- Relates to: ADR-016 (fake players), ADR-028 and ADR-031 (mod veto, final cancel), ADR-030 (movement), ADR-039 (decisions at the action site), ADR-045 (boats that break blocks), ADR-051 (passenger calls), ADR-057 sections 7 and 8 (kind by class, minecarts, horses)
- Takes the vehicle part of the number ADR-047, which ADR-050 and ADR-051 reserved and nobody wrote
- Evidence: **[verified]** read with `javap` on Paper 1.21.1 build 133, WorldGuard 7.0.12 and GriefPrevention 16.18.5, or in the NeoForge 21.1.268 sources; **[scan]** a constant-pool scan of the 76-mod pack; **[to verify]** at implementation. No server was run for this document.

## Context

A visitor can break, take or ride away a boat or minecart inside a claim, because Eris fires no vehicle event. Boats have no `Boat` type, and `Entity#leaveVehicle` throws.

| Event | WorldGuard | GriefPrevention |
|---|---|---|
| `VehicleDamage` | yes | yes, also reads the shooter of a projectile |
| `VehicleDestroy` | yes | no |
| `VehicleEnter`, `EntityMount` | yes: region entry of the player; a setting against mobs in vehicles | no |
| `VehicleExit` | yes: cancels when a player leaves a tamed mount where riding is denied | no |
| `VehicleMove` | yes: region entry while riding | no |
| `PlayerTakeLecternBook` | yes | yes |
| `PlayerEggThrow` | no | yes: switches hatching off and gives `getEgg().getItem()` back |

All rows **[verified]**. `leaveVehicle` for Multiverse is taken from the request, its jar was not available.

### What Paper does [verified]

1. **Damage** (`VehicleEntity#hurt`): after the invulnerability test. The attacker is `DamageSource#getEntity()`, the responsible entity, or null. A cancel makes `hurt` return false. The amount can be changed.
2. **Destroy**: in `hurt`, before `discard()` (creative) or `destroy(source)`. A cancel sets the damage to 40 and returns true. Also in `Boat#checkFallDamage`, with a null attacker.
3. **Enter and mount** (`Entity#startRiding`): after `force` or `canRide` and `canAddPassenger`, and before the rider leaves what it rides. `VehicleEnter` when the mount is a Bukkit `Vehicle` and the rider a `LivingEntity`; if that is not cancelled, `EntityMount` for everything. Only for a rider that is in a world.
4. **Exit and dismount** (`Entity#removePassenger`): the same pair. The rider's `vehicle` is already null during the event and is put back on a cancel. There is a "cannot be cancelled" flag, but no caller that sets it was found in the entity, server and CraftBukkit entity classes.
5. **Move**: from `AbstractMinecart#tick` and `Boat#tick` only, never for animals. The event has no cancel. A cart's `from` is its place at the start of the tick; a boat's is the last reported place, read again after the event. Position and rotation are compared for equality.
6. **`leaveVehicle`**: false when it rides nothing, else `stopRiding()` and true, even if the exit was cancelled.
7. **Boat settings**: `maxSpeed` (0.4), `occupiedDeceleration` (0.2), `unoccupiedDeceleration` (-1) and `landBoats` (false) are read by `CraftBoat` and by nothing else in the server. They have no effect.
8. **Lectern**: `LecternMenu#clickMenuButton`, button 3, after `mayBuild()`. A cancel returns false.
9. **Egg** (`ThrownEgg#onHit`): both random numbers are rolled every time; the count shown is 0 when nothing hatches. Only for a `ServerPlayer` owner. Paper then hatches in its own loop.

Bukkit's `Vehicle` types are `Boat`, `Minecart`, `AbstractHorse`, `Pig` and `Strider`.

### What NeoForge offers [verified]

- `EntityMountEvent` covers mounting and dismounting and mods cancel it. It is posted **before** the game's own conditions, so a listener would report rides that never start.
- `EntityTickEvent.Post` follows the tick of every entity, passengers included.
- There is no event for vehicle damage, lecterns or eggs.

## Options

| Question | Options | Decision |
|---|---|---|
| Enter and mount | one hook per Bukkit event, or one per decision of the game | One: `EntityMount` and `EntityDismount`. The binding fires the Bukkit pair in Paper's order, because only it knows what is a `Vehicle` |
| Riding site | a listener on `EntityMountEvent`, or the result of the call that posts it | The result: it is after every mod, so a cancel is final without `FinalVerdicts` |
| Move site | Mixins in `Boat#tick` and `AbstractMinecart#tick`, or a listener on `EntityTickEvent.Post` | The listener, registered only while a plugin listens. It covers mod vehicles that replace `tick`, and without a listener it does not exist |
| Mod vehicles | ignore them, or a kind by class | Kind by class (ADR-057): `BOAT`, `CHEST_BOAT`, `VEHICLE` for any other `VehicleEntity` |
| Boat settings | Mixins that apply them, or stored values | Stored by the binding, as they do nothing on Paper |

## Decision

### 1. Types

| Kind | Game class | Bukkit type |
|---|---|---|
| `BOAT` | `Boat` | `Boat` |
| `CHEST_BOAT` | `ChestBoat` | `ChestBoat` |
| `VEHICLE` | another `VehicleEntity` | `Vehicle` only |

- In the pack **[scan]**: mod boats of Biomes We've Gone, Regions Unexplored, Deeper and Darker, Ars Nouveau and Supplementaries' cannon boat; carts of Immersive Engineering, Lootr and Supplementaries; Tombstone's flying carpet as the one `VEHICLE`.
- A mod's chest boat is a `ChestBoat`, unlike a mod's chest cart (ADR-057): `EntityBridge#containerInventory()` gives it a real inventory. That accessor also ends the `getInventory()` of chest and hopper carts that throws outside an item transfer.
- `getBoatType` and `getWoodType` answer `OAK` for a variant Bukkit does not know. They never throw. `getBoatMaterial` uses the item the boat drops.
- A menu over a removed chest boat or cart (`InventoryCloseEvent`) keeps its slot count, reads empty and refuses items: they are saved, dropped or copied elsewhere by then. **Difference from Paper:** its view reads and writes the old object. After an unload Paper has saved it already, so that copy duplicates.
- A logout with a menu open (any menu, not only a vehicle's) closes it before `PlayerQuitEvent` and the save while a plugin listens for `InventoryCloseEvent`, as on Paper: a handler reads and writes the real inventories and the change is saved. NeoForge alone closes it from `Player#remove`, after the save, where the handler's moves were lost or duplicated. **With a subscriber, mods therefore see `PlayerContainerEvent.Close` (and `removed()`) before the save too**, and before the logout listeners that run after Eris's. Without one, NeoForge's order is unchanged. A menu a quit handler opens is closed before the save the same way. A menu that throws while closing is logged, left closed, and does not stop the logout.
- `leaveVehicle` needs no contract: `vehicle()` and `stopRiding()` exist.
- The `Boat` wrapper belongs to track V1 here, no longer to track M2b of ADR-045.

### 2. Platform sites

All follow ADR-039: a value the game already tests, one null check while nobody listens, `require = 1`, a `MixinAudit` test each.

| Hook | Site | Refusal |
|---|---|---|
| damage | `VehicleEntity#hurt`: `@ModifyExpressionValue` on `isInvulnerableTo` | answers true, so `hurt` returns false. An edited amount goes into the argument before `setDamage` |
| destroy, hit | `VehicleEntity#hurt`: `@WrapWithCondition` on `discard()` and on `destroy(DamageSource)` | skips the call and sets the damage to 40 |
| destroy, fall | `Boat#checkFallDamage`: `@ModifyExpressionValue` on `isRemoved()` | answers true: no `kill()`, no drops |
| mount | `Entity#startRiding(Entity, boolean)`: `@ModifyExpressionValue` on `EventHooks#canMountEntity` | answers false. The handler first evaluates `force` or `canRide` and `canAddPassenger`; if they fail it asks nobody and lets the game refuse |
| dismount | `Entity#removeVehicle`: `@WrapWithCondition` on `removePassenger` | puts the `vehicle` field back and skips the call |
| move | listener on `EntityTickEvent.Post` | none |
| lectern | `LecternMenu#clickMenuButton`: `@ModifyExpressionValue` on `mayBuild()` | answers false |
| egg | `ThrownEgg#onHit`: `@ModifyExpressionValue` on both `nextInt` calls | see section 5 |

The lectern menu does not know its position. A `@ModifyReturnValue` on `LecternBlockEntity#createMenu` stores it on the menu. A menu without it (a mod's own) fires nothing.

### 3. Dismount, the risky one

WorldGuard really cancels exits, and a refused exit that had to happen leaves a ghost rider. `EntityDismount#cancellable()` is false when:

- the rider or the mount is removed, or the rider is dead;
- the player is disconnecting;
- it happens inside `Entity#unRide`, which the game calls before a dimension change, the end credits and at logout. A refusal there would leave an entity riding across two worlds;
- it happens inside `startRiding`, where the rider changes mounts. The game does not look at the result there and would put the rider on two passenger lists. The mount was already allowed by the plugins.

**Difference from Paper:** there every exit can be cancelled. Mod and world stability comes first. In a teleport within one world a cancel counts: the rider goes back to its mount at the next tick. `EntityBridge#teleport` then answers false.

While the handlers run, a mount of the same rider is refused. Without that a plugin that remounts inside the event adds the rider twice. A plugin that calls `leaveVehicle` inside the event does not loop, because the rider's vehicle is already empty.

NeoForge's event already lets mods refuse a dismount, so mods must cope with a refused one. Create stores the seat of a passenger without looking at the result of `startRiding` **[verified]**; that a refusal leaves no broken seat is **[to verify]** in V3.

### 4. Move, the hot one

WorldGuard is always subscribed, so the cost while active matters, not only the idle one.

- The listener returns at once for anything that is not a `VehicleEntity`.
- It compares six numbers before it creates anything. The last place of a boat or other vehicle is kept in primitives on the entity (`@Unique` field), created on the first report. A cart uses `xo`, `yo`, `zo`, `yRotO`, `xRotO`, which the game sets right before the tick.
- The first tick of a boat after it loads, or after the first plugin subscribes, only records. A stored place from an earlier subscription is discarded.
- The place is read again after the handlers, since WorldGuard teleports inside the event.

**Budget:** nothing registered and nothing allocated with no listener; no allocation for vehicles at rest and for other entities while one listens; with an empty handler, 100 moving carts among 5000 other entities add at most 0.05 ms per tick. The last number is a target to measure in V4, not a measurement. If it is missed, the listener is replaced by two Mixins and mod vehicles with their own `tick` are lost.

### 5. Egg

While a plugin listens and the owner is a real player, the handler rolls both numbers in the game's order, fires, and:

- unchanged outcome: answers the game's two `nextInt` calls with those numbers, so the game's own code, and any mod that changes it, hatches the egg;
- edited outcome: answers "nothing hatches" to the game and spawns the entities itself as Paper does. An unknown or unspawnable type hatches nothing.

With a listener an egg uses two random numbers where the game uses one, as on Paper. `Egg#getItem` needs `ItemBridge#thrownItem`; without it GriefPrevention fails and the player loses the egg.

### 6. Mods

- **A mod's refusal stands** and fires nothing. FTB Chunks protects vehicles at the head of `hurt` **[verified]**, so its claims decide first.
- **Machines and explosions** that hurt a vehicle fire with the responsible entity or none, like `ObjectDamage`. A `FakePlayer` is reported as the attacker there. As a rider, for lecterns and for eggs it fires nothing (ADR-016).
- **Mod mounts** (Create seats and contraptions, turtle seats) are not `Vehicle`, but fire `EntityMount`, which WorldGuard checks in the same way as `VehicleEnter`.

**Gaps that stay:**

1. A rider carried by a mod entity that is not a `VehicleEntity` (a Create train) enters a region without an event. No Bukkit event fits.
2. **Region entry on a horse, pig or other client-driven animal** is `PlayerMoveEvent` from `handleMoveVehicle`, as on Paper (slice 2 of ADR-030). The differential drives a boat; a driven pig is covered by a GameTest only.
3. `AbstractHorse` is not a Bukkit type on Eris yet (ADR-057 track 5 step 4), nor is `Strider`. Until then they fire `EntityMount` but not `VehicleEnter`, and WorldGuard's exit check, which needs a tamed vehicle, does nothing.
4. A mod that removes its vehicle by itself fires no destroy event. The flying carpet goes back into the inventory on a crouching click; plugins see only `PlayerInteractEntityEvent`, where GriefPrevention does test `instanceof Vehicle`.
5. A mod vehicle that replaces `hurt` without calling the original fires nothing. None was found in the pack by reading the carpet and the cannon boat; the others were only scanned.
6. WorldGuard knows boats and carts by `EntityType` as well. For a mod's type its `vehicle-destroy` and `vehicle-place` flags do not apply and its general build check does.
7. A burning arrow at a TNT cart explodes it before `super.hurt`, on Paper too. The explosion event covers the blocks.

### Notes from V2

- A vehicle a handler removes, or sends to another dimension, is treated as refused: no damage and no destroy. The game would otherwise drop the vehicle item (and, for a copy left behind by a dimension change, the contents) a second time. **Difference from Paper**, where the game goes on.
- An edited amount of NaN is treated as a refusal.

### Egg as implemented (2026-12-26)

`PlayerEggThrowEvent` and, for the same eggs, `ThrownEggHatchEvent` (the exclusion below is lifted for it). Paper also fires the latter for eggs with no player behind them (dispensers, mobs); `EggThrow.player` is non-null, so those stay silent until the contract allows it.

### V3 as implemented

- The game discards a saved vehicle, contents included, when a joining player cannot be put back on it. The mount events fire while the saved ride is restored, its passengers included, but their cancel is **not honoured**. **Difference from Paper**, which discards the vehicle.
- A plugin's refusal of the **spawn** of a saved ride's entities is not honoured either, with or without a mount listener: the game would drop the vehicle and its contents. The spawn event still fires, and what its handler spawns itself can be refused. **Difference from Paper**, which fires the event with reason `MOUNT` and discards a refused vehicle.\n- A handler that separates two parts of a restored ride (removes one, or sends it to another world) leaves them apart, and the game's discard is skipped: the vehicle stays in the world.
- **Eight refusals per rider, server tick and player packet** (`RidingMixinSupport.REFUSALS_PER_TICK`). A later exit of the same rider in that budget is not cancellable; each interact, use item, use item on block and player command packet starts a new one. AE2's spatial storage asks a passenger off and recurses until it is off; without a limit a refusal overflows the stack. The limit leaves room for a second exit from the game or from a player's click (a lead on a mob in a boat). **Difference from Paper**, which honours every cancel. Clicking again, also many times in one tick, therefore does not get round the refusal.
- A logout, `unRide`, the switch inside `startRiding`, and a plugin teleport to another world are not cancellable. A same-world `Entity#teleport` whose exit is refused answers false and moves nothing.
- As on Paper, a refused exit leaves the player sneaking, so it is asked again every tick while the key is held, and its rider tick runs.
- A mod that moves a riding player with `ServerPlayer#changeDimension` leaves it riding, as in the game; nothing is asked.
- Plugins compiled against the old `org.spigotmc.event.entity` mount and dismount events are not rewritten.
- The Create seat of section 3 was not tried.

### Lectern as implemented

- The `Lectern` of the event has its block, location and a read-only one-slot inventory with the book. `Block#getState` of a lectern stays a plain tile state, not a `Lectern`: its contents are not implemented, and a holder that throws would break plugins that read any holder.
- **Open difference:** Eris reports a lectern menu to Bukkit as a chest view without a holder, so a plugin that refuses the screen itself (WorldGuard does, for a stranger) does not refuse it here. The take is refused.

### Move as implemented

- The listener is `ErisVehicleMoves`; the last place of a boat or mod vehicle is on the entity (`VehiclePlaceMixin`).
- Budget measurement (GameTest `theListenerStaysCheap`, one run in the shared GameTest JVM with another build running on the machine): 100 moving carts and 5000 other entities, empty handler, **0.051 ms** per tick more than without the listener, against the target of 0.05 ms; a second run, after the world key was cached, read **0.036 ms**. Posts for vehicles at rest and other entities allocate the same with and without it. Neither ran in a separate JVM and the machine was shared, so both are indicative only; the listener stays.
- `PlayerMoveEvent` for a driven vehicle (gap 2 below) is slice 2 of ADR-030, built with this track.

## Tracks

At most two at once. Each platform track is reviewed before its binding track starts.

| Track | Owner | Content | Accepted when |
|---|---|---|---|
| **V0** | `paper-plugin-engineer` | `Entity#leaveVehicle` | unit test: nothing ridden, left, refused by a mod |
| **V1a** | `neoforge-platform-engineer` | kinds, `BoatBridge`, `containerInventory`, `thrownItem` | GameTests over every vanilla type and mod test classes; items conserved through unload and dimension change |
| **V1b** | `paper-plugin-engineer` | `Boat`, `ChestBoat`, plain `Vehicle`, `Egg`, cart inventories; plain and facade | shape test; `getItem`, `getInventory` never throw |
| **V2a** | `neoforge-platform-engineer` | damage and destroy | GameTests: hit, creative, arrow, explosion, fall, edited amount, chest boat refused with its items |
| **V2b** | `paper-plugin-engineer` | the two events | differential with WorldGuard and GriefPrevention: member and stranger |
| **V3a** | `neoforge-platform-engineer` | mount and dismount | GameTests for each case of section 3, one passenger list per rider at the end, a Create seat |
| **V3b** | `paper-plugin-engineer` | the four events | differential: order, enter refused, exit refused, logout while refused |
| **V4a** | `neoforge-platform-engineer` | move | allocation GameTest and the measured budget |
| **V4b** | `paper-plugin-engineer` | the event | differential: a cart and a boat with a player into a denied region |
| **V5a** | `neoforge-platform-engineer` | lectern and egg | GameTests: refused take keeps the book; each egg outcome |
| **V5b** | `paper-plugin-engineer` | the two events, a `Lectern` state with block, location and book | differential with GriefPrevention: the egg comes back, the book stays |

V0 and V5a are independent. V1 comes before V2, V3 and V4, which need the types.

`VehicleCreate`, `VehicleUpdate`, the collision events, `PlayerLecternPageChange` and `ThrownEggHatch` are not included: neither protection plugin uses them.

## Consequences

- `bridge-api` grows by nine types, three kinds and six default methods. No bootstrap port and no `ReleaseManifest` change.
- About six new Mixin classes, listed for `docs/PORTING.md` when they are written.
- No `[plugins.veto]` key: the decisions are made at the action site (ADR-039).
- `EntityDismountEvent` comes with `VehicleExitEvent` at no extra cost, though nobody asked for it.
- Without plugins each site is one null check, and the tick listener is not registered.

## Compared with the reference projects

By design, not read for this document: Arclight, Youer and Mohist inherit CraftBukkit's sites. Adopted: the same decision points and the same order. Avoided: replacing the riding methods of `Entity`, which mods such as ModernFix also change.
