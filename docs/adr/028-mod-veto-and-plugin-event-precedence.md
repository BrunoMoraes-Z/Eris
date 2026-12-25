# ADR-028: Mod veto and plugin event precedence in bridged events

- Status: Accepted
- Date: 2026-12-20
- Refines: ADR-008 (hybrid event semantics), ADR-022 (hook activation), ADR-027 section 0 (mods keep priority, plugins keep full power)

## Context

ARCHITECTURE 9.4 said a cancellation crosses between mods and plugins "and vice versa". That sentence was never defined and the code does something narrower. Every Eris bridge listener is registered at NeoForge `LOW` with `receiveCanceled=false` and returns early when a mod already cancelled (`event.isCanceled()` in ErisBlockHooks, ErisGameplayHooks, ErisInventoryHooks, ErisEntityHooks). So a plugin listener with `ignoreCancelled=false` never sees a mod-cancelled event. On Paper it would, and plugins such as loggers, anti-cheat and protection plugins depend on that.

A read-only study of the two reference hybrids on NeoForge 1.21.1 found:

- Neither Youer (MohistMC) nor Arclight (branch FeudalKings) has a written priority policy.
- Both bridge each event with one NeoForge handler at `NORMAL` with `receiveCanceled=true`.
- Youer copies the mod's cancel into the Bukkit event (plugins see `isCancelled()==true`) and never lets a plugin un-cancel it; a plugin cancel only moves the event from false to true.
- Arclight copies the cancel both ways, so a plugin can un-cancel a mod.

Priorities (CLAUDE.md): mod stability > performance > plugin compatibility. ADR-027 section 0: a mod's explicit veto is respected, but a plugin is never refused a write because the target is modded.

## Options

1. Keep today's behaviour (mod-cancelled events are invisible to plugins).
2. Youer model: mod cancel is visible and sticky, plugin cancel only adds.
3. Arclight model: cancel copied both ways, a plugin may un-cancel a mod.
4. Youer model plus a performance gate, a sticky veto that the bus re-asserts, and a re-entrancy guard (chosen).

## Decision

Owner decisions 1 to 4 (2026-12-20) plus the details below.

### 1. Cancelled events reach plugins that ask for them

A cancelled NeoForge event is delivered to plugin listeners with `ignoreCancelled=false`, already marked cancelled (`isCancelled()==true`), as on Paper and Youer. Listeners with `ignoreCancelled=true` do not run, as on Paper. The bridge listeners are registered with `receiveCanceled=true`.

### 2. A plugin can never un-cancel a mod's veto (sticky veto)

If a mod cancelled the NeoForge event, the **game action stays cancelled whatever the plugins do**. Nothing a plugin writes to the event (cancel flag, amount, drops, message, item, velocity) is applied to the NeoForge event; the bridge applies no outcome at all for a vetoed event.

What `isCancelled()` reads for later plugins: **it stays true**. The bus re-asserts the cancel after each plugin listener returns (section 5). The listener that called `setCancelled(false)` sees false on its own next read; every later listener sees true. This differs from Paper's Bukkit chain, where the un-cancel is visible to later plugins, and the reason is that on Paper the un-cancel also takes effect. In Eris the action does not happen, so presenting the event as live would make later `ignoreCancelled=true` listeners (loggers such as CoreProtect, stats, economy rewards) act on something that never occurred. That is a plugin-visible lie with real side effects; a sticky cancel is the Youer behaviour and is the safer reading of "mods keep the last word". Known difference from Paper, recorded in the compatibility notes.

A plugin cancel still applies when no mod cancelled: payload `cancelled` becomes `event.setCanceled(true)` as today.

### 3. A mod that runs after the bridge may undo a plugin's cancel (superseded by ADR-031)

> **Superseded 2026-12-20 by ADR-031.** A plugin's cancel is now final for every bridged event: a `LOWEST` mod can no longer undo it (switchable per domain with `[plugins.veto]`; with a switch off, the text below applies to that domain). Decision 2 (sticky mod veto) is unchanged.

Mods listening at NeoForge `LOWEST` (after the bridge) may call `setCanceled(false)` or change the amount. Eris does not fight it: the bridge does not re-assert, does not register a `MONITOR`-style guard and does not log. Mods keep the last word.

### 4. Plugin `EventPriority` orders plugins only (end-result part superseded by ADR-031); one bridge listener per event at `LOW`

A plugin's `EventPriority` is resolved inside `EventBus` (lower runs first). It never maps to a NeoForge priority and never outranks a mod. There is exactly one bridge listener per NeoForge event, at a fixed documented priority.

That priority stays **`LOW` for every bridged event**, with one documented exception: `LivingDeathEvent` stays at `LOWEST` with `receiveCanceled=false`. Justification: `NORMAL` mods (the default for almost every mod) have decided before the bridge runs, so plugins see the mods' result and the plugin's own cancel is visible to `LOWEST` mods only; `LOW` leaves a band (`LOWEST`) for the mods that deliberately want the last word (decision 3). `HIGH`/`NORMAL` would let a plugin cancel before a mod could react, which inverts the priority rule. Death is the exception because Bukkit's `EntityDeathEvent` is not cancellable: it is a notification that must only fire for a death that happened, so it runs last and skips cancelled deaths (a cancelled death did not occur, and there is nothing to relay).

### 5. Mechanism and bridge-api contract change

**HookPoint (bridge-api).** Add, with exact signatures:

```java
public interface HookPoint<E> {
    Subscription subscribe(Consumer<? super E> handler);          // unchanged: never receives cancelled events
    /**
     * Subscribes a handler that is also called for events a mod already cancelled
     * while {@code wantsCancelled} answers true. The supplier is polled once per
     * event and must be a cheap volatile read.
     */
    @AnyThread
    Subscription subscribe(Consumer<? super E> handler, BooleanSupplier wantsCancelled);
    /** True while at least one subscriber's supplier answers true. One volatile read. */
    @AnyThread
    boolean wantsCancelled();
}
```

`subscribe(handler)` is defined as `subscribe(handler, () -> false)`, so existing hooks, tests and the non-cancellable hooks do not change. `SimpleHookPoint` keeps a parallel array of suppliers; `wantsCancelled()` iterates it (arrays are copy-on-write; typical length is 1).

**Payload (bridge-api).** Every payload class that has a `cancelled` flag (`BlockBreak`, `BlockPlace`, `BlockDispense`, `EntityDamage`, `EntityInteract`, `EntitySpawn`, `EntityTeleport`, `HeldSlotChange`, `InventoryClick`, `InventoryCreative`, `InventoryDrag`, `InventoryOpen`, `ItemDrop`, `ItemPickup`, `PistonMove`, `PlayerChat`, `SignEdit`; not `ExplosionBlocks`, see table) gains:

```java
public boolean vetoed();            // true when a mod cancelled the NeoForge event before the bridge ran
// plus an additional constructor overload with a trailing "boolean vetoed" parameter;
// the existing constructor stays and means vetoed=false.
```

When `vetoed` is true the constructor sets `cancelled = true`. `cancelled(boolean)` stays settable (the binding sees it as the plugin-visible flag); the platform ignores the whole payload when `vetoed()` is true. Platform Mixin-only hooks with no NeoForge event never set `vetoed`.

**Cost gate (plugin-runtime).** `EventBus` gains per slot a volatile `boolean cancelAware` (true when at least one registration has `ignoreCancelled=false`), maintained in `register` and `unregisterAll`:

```java
public boolean hasCancelAwareListeners(Class<?> type);                 // one volatile read
public void postVetoed(Class<?> type, Object event, Consumer<Object> recancel);
```

`postVetoed` behaves like `post(Class, Object)` except that after every handler invocation it calls `recancel` when the probe reports the event as not cancelled. `ErisPluginManager` exposes `boolean hasCancelAwareListeners(Class<? extends Event>)` next to `hasListeners`. `PaperBinding` passes `() -> manager.hasCancelAwareListeners(<every registration class of this hook>)` as `wantsCancelled` when it subscribes.

**Platform call site (all NeoForge-bridged listeners):**

```java
boolean mod = event.isCanceled();
if (mod ? !hook.wantsCancelled() : !hook.hasSubscribers()) return;
... build payload (vetoed = mod); hook.fire(payload);
if (mod) return;                                   // nothing is applied
if (payload.cancelled()) event.setCanceled(true); else apply outcome;
```

The listener is registered with `receiveCanceled=true`. For an uncancelled event the cost is unchanged. For a cancelled event on a server with plugins that do not ask for cancelled events, the cost is one extra listener invocation, one `isCanceled()` and one `wantsCancelled()` volatile read, with no allocation. Payload construction for an already-cancelled event happens only when some plugin listener has `ignoreCancelled=false`. No-plugin servers: the activating hook point has no subscriber, so the listener is not even registered (ADR-022), as today.

**Wrapper conformance.** The Paper binding builds the Bukkit event, calls `setCancelled(true)` when `payload.vetoed()`, then `bus.postVetoed(...)` with a `recancel` that calls `setCancelled(true)`. The binding keeps the plugin-visible cancel flag in the payload after the post and the platform discards it.

### 6. Damage ordering

Order on NeoForge 1.21.1 is: the mod's `LivingIncomingDamageEvent` handlers, then the plugin `EntityDamageEvent`, then the mod's `LivingDamageEvent.Pre`, which has the last word on the amount. This is also how Youer and Arclight run it. Eris today registers its damage listener on `LivingIncomingDamageEvent` at `LOW`, so plugins run after `NORMAL`/`HIGH` mod handlers of the same event and before every `LivingDamageEvent.Pre` handler: it matches. Mods at `LOWEST` on the incoming event run after the plugin and can undo its amount or cancel (decision 3). Not done and not in this ADR: Paper's per-modifier `EntityDamageEvent` damage breakdown (armor, absorption), `LivingDamageEvent.Post` and `LivingDeathEvent` ordering beyond decision 4.

### 7. Re-entrancy guard

A plugin that calls an API write from inside its own listener (the example: `setTarget` inside an `EntityTargetEvent` listener, `setType` inside a `BlockPlaceEvent` listener) triggers the game's own NeoForge event for the nested change, which would reach the bridge again.

- **Guard.** A package-private `BridgeReentry` in `platform.bridge`, main-thread only (plain fields, the hooks already require the server thread): a small identity stack of `(hook kind, subject)` keys. While `enter(kind, subject)` is active, a nested bridge listener with the same key is not fired to plugins: it returns at once. Mods still see the nested NeoForge event and the game applies its result. The key subject is the entity or block position of the event (the victim for damage, the mob for target, the packed block position for break/place).
- **Depth cap.** A depth cap of 8 over all kinds: past it the listener does not fire, and one WARN per hook kind is logged (`"Bridge re-entry limit reached for <hook>"`). This catches plugin ping-pong between two different subjects.
- **Different subject or kind is not suppressed.** A plugin breaking another block inside a break listener is a legitimate cascade, as on Paper.
- **Interaction with ADR-027 section 4.** The bridge's own `setTarget` must not fire `EntityTargetEvent` at all (Paper does not). That is the separate main-thread flag of ADR-027; this guard only handles plugin writes that Paper would also dispatch, and prevents infinite recursion. Both stay.
- **Dispense.** `BlockDispenseEvent` keeps its own depth flag (ADR-027 section 6); `BridgeReentry` is not applied to it.

### 8. Fake players

Today the platform skips fake players (`FakePlayer`) for player-initiated Paper events; ADR-016 (pending) will define the policy API. **Left open.** This ADR changes nothing there: a vetoed event from a fake player is also skipped. The relation to record: when ADR-016 allows fake players to fire events, the veto rules above apply unchanged.

### Exception: the movement domain (ADR-030)

For player movement, teleport and dimension change the owner reversed sections 3 and 4: **plugin veto wins, see ADR-030**. The decision is taken at the move site after every NeoForge event has run, so no mod (not even at `LOWEST`) can undo it. The mod veto stays sticky in both directions (a mod-cancelled event never reaches the plugin decision and a plugin cannot force it), so this is not the Arclight both-ways copy. Non-player entities keep the rules above.

## Exception: hooks decided at the action site (ADR-039, ADR-043)

Hooks that ask plugins about the result of a game or NeoForge method, after every mod had its say, have no vetoed payload: what a mod cancelled fires nothing, so a listener with `ignoreCancelled = false` does not hear of it. ADR-043 section 1 states this for game mode, healing and bed entry, which do have a NeoForge event.

## Bridged events and the change each needs

"Receive cancelled" = register with `receiveCanceled=true`, gate on `wantsCancelled()`, build payload with `vetoed`. All at `LOW` unless noted.

| # | Hook | NeoForge source (priority) | Change |
|---|------|---------------------------|--------|
| 1 | block break | `BlockEvent.BreakEvent` (LOW) | receive cancelled, vetoed payload, re-entry key = block position |
| 2 | block drops | `BlockDropsEvent` (LOW) | receive cancelled, vetoed payload; plugin item edits dropped when vetoed |
| 3 | block place | `BlockEvent.EntityPlaceEvent` (LOW) | receive cancelled, vetoed payload, re-entry key = block position |
| 4 | entity spawn | `EntityJoinLevelEvent` (LOW) | receive cancelled, vetoed payload |
| 5 | entity death | `LivingDeathEvent` (LOWEST, exception) | none: stays `receiveCanceled=false`, Bukkit event not cancellable |
| 6 | entity teleport | `EntityTeleportEvent` (LOW) | receive cancelled, vetoed payload |
| 7 | chat | `ServerChatEvent` (LOW, `CHAT_PRIORITY`) | receive cancelled, vetoed payload; message edits dropped when vetoed |
| 8 | respawn position | `PlayerRespawnPositionEvent` (LOW) | none: not cancellable |
| 9 | interact block (right, left) and item | `PlayerInteractEvent.RightClickBlock`/`LeftClickBlock`/`RightClickItem` (LOW) | receive cancelled, vetoed payload; `useBlock`/`useItem` results of the plugin dropped when vetoed |
| 10 | interact entity | `EntityInteract`, `EntityInteractSpecific` (LOW) | same as 9 |
| 11 | damage | `LivingIncomingDamageEvent` (LOW) | receive cancelled, vetoed payload; amount edits dropped when vetoed; re-entry key = victim |
| 12 | explosion | `ExplosionEvent.Detonate` (LOW) | none: not cancellable on NeoForge; a plugin cancel keeps clearing the block list |
| 13 | piston | `PistonEvent.Pre` (LOW) | receive cancelled, vetoed payload |
| 14 | sign edit | Mixin (no NeoForge event) | none: no mod veto exists to relay |
| 15 | inventory open | `PlayerContainerEvent.Open` (LOW) | none: not cancellable on NeoForge; plugin cancel unchanged |
| 16 | inventory close | `PlayerContainerEvent.Close` (LOW) | none: not cancellable |
| 17 | item toss / drop | `ItemTossEvent` (LOW) | receive cancelled, vetoed payload |
| 18 | item pickup | `ItemEntityPickupEvent.Pre` (LOW) | none for a refused pickup: a mod-denied pickup (`canPickup == FALSE`) is **not relayed**, vetoed or not, as before this ADR (performance decision, see the notes); a pickup that is not denied reaches plugins as today |
| 19 | click, drag, creative, held slot | Mixins (no NeoForge event) | none |
| 20 | mob target (ADR-027, future hook) | `LivingChangeTargetEvent` (LOW) | **superseded by ADR-052**: decided after every mod, a mod-cancelled change fires nothing. Was: born with this contract: receive cancelled, vetoed payload, re-entry key = mob, suppressed during the bridge's own `setTarget` |
| 21 | block dispense (ADR-027) | `DispenserMixin` | none: Mixin order unchanged, no NeoForge event; own depth flag |
| 22 | join, quit, changed world, login, pre-login, kick | various | none: not cancellable, or not from NeoForge events |

## Implementation notes

- **Vetoed delivery in `SimpleHookPoint.fire` (track A2).** `HookPoint` promises that a plain `subscribe(handler)` never receives a vetoed payload, so `fire` must know the veto. Chosen: a marker interface `Vetoable { boolean vetoed(); }` implemented by the 17 payloads of section 5 plus `PlayerInteract`; `fire(E)` does `event instanceof Vetoable v && v.vetoed()` once per call and, for a vetoed payload, skips every handler whose `wantsCancelled` supplier does not read true (a throwing supplier counts as false). Rejected: a `fire(payload, vetoed)` overload, because it lets the call site pass a flag that disagrees with the payload (a silent plain-handler leak) and forces every platform call site to change; with `Vetoable` the `fire(E)` signature is unchanged, the payload stays the single source of truth, and the non-vetoed fast path is one `instanceof` with no allocation. The suppliers are read per handler on the firing thread, so a handler whose plugin unregistered its last cancel-aware listener mid-flight simply stops receiving vetoed payloads.
- **`PlayerInteract` veto (track A2).** It gains `vetoed()` and a trailing-`boolean vetoed` constructor overload (the old constructor means `false`). Agreed reading: for rows 9 and 10 the veto is the NeoForge event's cancel flag only. A `useBlock`/`useItem` of `FALSE` written by a mod (`setUseBlock(DENY)`, `setUseItem(DENY)`) is not a veto: the event is not cancelled, so the payload is built normally with `vetoed=false`, and the platform keeps applying the plugin's `useBlock`/`useItem` on top as today. `PlayerInteract` has no `cancelled` field; the binding derives the Bukkit event's cancel state from `vetoed()`.

## Consequences

- Plugins that log or react to cancelled events now see mod-cancelled ones, as on Paper.
- A plugin can no longer un-cancel a mod's veto (a known difference from Paper), and later plugins keep seeing `isCancelled()==true`.
- One `HookPoint` method pair, one payload accessor, one `EventBus` method pair and one `ErisPluginManager` method are added; no existing signature changes.
- `receiveCanceled=true` costs one extra listener invocation for cancelled events only while a plugin listens to that hook (ADR-022 keeps the listener off the bus otherwise).
- Plugin edits to a vetoed event are discarded silently.
- ARCHITECTURE 9.4 is updated; ADR-008 stays Accepted, its "mod already cancelled, hook skipped" sentence is superseded here.

## To verify at implementation

- Resolved: the per-event definition of "vetoed" for the `Result`-style events. `RightClickBlock`/`LeftClickBlock`: the cancel flag only, never `useBlock`/`useItem` (implementation notes). `ItemEntityPickupEvent.Pre`: a denied pickup is not relayed at all (row 18 and the pickup note).
- The `recancel` loop does not hide a plugin exception (the failure boundary runs first).
- Done (`VetoGameTests`, one per row except pickup and the drops row): a mod cancels at `NORMAL`, a cancel-aware subscriber sees `vetoed`, a plain subscriber is not called, the game action stays cancelled. Original wording of the check: a mod cancels at `NORMAL`, a plugin with `ignoreCancelled=false` sees `isCancelled()==true`, `setCancelled(false)` changes nothing in the game, a later plugin still sees true; a mod at `LOWEST` un-cancels a plugin cancel; no allocation when no plugin has `ignoreCancelled=false` (benchmark guard).
- The re-entry guard with `setTarget` inside an `EntityTargetEvent` listener (needs the target hook, row 20).

## Implementation notes (platform, 21.1.268, verified in the sources jar)

- **`ItemEntityPickupEvent.Pre`** is not cancellable: it carries a `TriState canPickup` (`DEFAULT`, `TRUE`, `FALSE`). **Decision (performance, supersedes the first reading): a mod-denied pickup (`canPickup() == FALSE`) is not relayed to any plugin.** The first implementation relayed it as vetoed, which fires one vetoed `EntityPickupItemEvent` per tick for every item in range whenever any plugin listens with the default `ignoreCancelled=false` (the common case), a hot path with no behavioural gain. Evidence from Paper 1.21.1 build 133 (`javap -c` of `ItemEntity#playerTouch` in `paper-1.21.1.jar`): `PlayerAttemptPickupItemEvent` is guarded by `pickupDelay <= 0`, and `PlayerPickupItemEvent`/`EntityPickupItemEvent` are only reached past a second `pickupDelay` check, so a pickup the game refuses (pickup delay, which is the vanilla analogue of a mod's `FALSE`) fires no pickup event; Paper also has no veto concept for pickups. Behaviour is therefore the same as before ADR-028 and the same as Paper. `TRUE` (a mod forcing the pickup) and `DEFAULT` still reach plugins, a plugin cancel still applies to them (`setCanPickup(FALSE)`), and a `LOWEST` mod can still undo it. `ItemPickup.vetoed` stays in the payload for API symmetry and is always false from the platform. GameTests: `aModDeniedPickupReachesNoPlugin`, `aDeniedPickupReachesNeitherAPlainNorAnAwareHandler`.
- **`RightClickBlock` / `LeftClickBlock`**: `setCanceled(true)` forces `useBlock` and `useItem` to `FALSE`, and the game honours `useBlock`/`useItem` independently. Chosen reading: the veto is the cancel flag only. A mod that denied only the block or only the item (`useBlock = FALSE`) leaves the other half alive, and the platform only ever writes `FALSE` (never `TRUE`), so a plugin cannot re-enable a half the mod denied. Implemented with `PlayerInteract.vetoed` (set from `event.isCanceled()` only, never from `useBlock`/`useItem`); the three listeners are registered with `receiveCanceled=true` and apply nothing when vetoed.
- **Fire fan-out**: fixed in bridge-api (`Vetoable`): `SimpleHookPoint.fire` delivers a vetoed payload only to cancel-aware handlers.
- **`BlockDropsEvent`** is registered with `receiveCanceled=true` only to clear the pending plugin outcome when a mod cancelled the drops; no plugin payload is built for it.
- `BridgeReentry` is applied to block break, block place and damage; the target key waits for the target hook.

## Reference projects

- **Adopted from Youer:** mod cancel visible to plugins, sticky.
- **Adopted from neither:** `NORMAL` priority with `receiveCanceled=true` (Eris stays at `LOW` to see mods' `NORMAL` decisions); Arclight's both-ways copy, which lets a plugin un-cancel a mod and contradicts mod stability first.
