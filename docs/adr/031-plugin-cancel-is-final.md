# ADR-031: A plugin's cancel is final for every bridged event

- Status: Accepted (owner decision of 2026-12-20; the defaults in "Open questions" apply until the owner says otherwise)
- Date: 2026-12-20
- Relates to: ADR-008 (hybrid events), ADR-022 (hook activation), ADR-027 section 0, ADR-028 (**this ADR reverses its decision 3 and the "plugin never outranks a mod" half of decision 4 for every event**; decision 2, the sticky mod veto, is unchanged), ADR-030 (movement already works this way; its G1/G2 gates are the model), ARCHITECTURE 9.4
- Evidence tags: **[verified]** read in the NeoForge 21.1.268 `sources.jar` or `userdev.jar` patches in the Gradle cache (`net.neoforged/neoforge/21.1.268`) or in the platform sources; **[to verify]** at implementation.

## Context

ADR-028 decision 3 let a NeoForge `LOWEST` mod undo a plugin cancel ("mods keep the last word"). The owner reversed it: a protection plugin (GriefPrevention, WorldGuard) that cancels a break, an interaction or a pickup must not be defeatable by a mod that happens to run after the bridge. ADR-030 did this for movement by deciding at the move site. This ADR extends the rule to every cancellable bridged event.

Unchanged: a plugin can never un-cancel a mod's veto (ADR-028 decision 2). The new rule is one-directional: **the plugin's final cancel survives every later NeoForge listener.** A mod that cancelled first still wins over a plugin that wants to allow.

What "final" covers: the plugin chain's result after the whole Bukkit chain ran (the payload's `cancelled` after the last plugin listener, so a later plugin that un-cancels an earlier plugin still works as on Paper). Only **cancel and deny decisions** are final. Value edits (damage amount, chat text, drop list contents, a `useItem` that is not a deny) stay overridable by a later mod, as ADR-028 section 6 documents for damage. Question 2 asks the owner to confirm this reading.

## Options (mechanism)

- **(a) Second listener at `LOWEST`, `receiveCanceled=true`, re-asserting the cancel.** Eris registers at runtime (hook activation, ADR-022), so it usually sorts after the mods' constructor-time `LOWEST` listeners, but a mod that registers later (server-start handlers, dynamic registration) runs after it and wins. The order within one priority is registration order, which is not a contract [to verify in `neoforged/bus`]. It adds a second listener per event. Cannot be the guarantee.
- **(b) A gated MixinExtras `@WrapOperation` on the `IEventBus.post(Event)` call inside the NeoForge hook method.** The wrap calls the original post, then reads the plugin verdict recorded by the LOW bridge listener and, if the event is no longer cancelled, cancels it again. This runs after every listener of that event, whatever its priority or registration time, and **before** the code that reads `isCanceled()`, so the vanilla/NeoForge cancel path (including NeoForge's own client resync) runs as for any cancel. Guaranteed. Chosen as the mechanism.
- **(c) A gate at the action site (ADR-030).** Needed only where there is no NeoForge event; those rows already decide at the action site and need no change.

(a) is dropped entirely: (b) strictly dominates it, and a second listener per event is overhead that guarantees nothing. Rejected also: a Mixin on `net.neoforged.bus.api.Event` or `EventBus` (a library class under every event, hot, and invasive) and any reflection on bus internals (CLAUDE.md).

## Decision

### 1. The verdict, and one wrap per post site

`platform.bridge.FinalVerdicts` (new, main thread only, plain fields, same threading as `BridgeReentry`, ADR-009): a ring of 8 `(Object event, int bits)` slots plus an `int pending` count. Bits: `CANCEL`, `USE_BLOCK_DENIED`, `USE_ITEM_DENIED`, `CLEAR_DROPS`, `CLEAR_BLOCKS`, `DENY_PICKUP`.

- **Record.** Each bridge listener, after the plugin chain and only when it applied a plugin cancel/deny to the event (never for a vetoed event, never for a payload the plugin left alone), calls `FinalVerdicts.record(event, bits)` when that domain's switch is on. No allocation: the ring is preallocated.
- **Consume.** The wrap, after the original `post`, does `if (FinalVerdicts.pending == 0) return;` (one int read; this is the whole cost for every uncancelled event). Otherwise it scans the 8 slots by identity, clears the slot, and re-applies: `if (!event.isCanceled()) { event.setCanceled(true); FinalVerdicts.undone(domain, event.getClass()); }` (plus the `Result`/list bits for the rows below).
- **Nesting.** A listener that fires another event of the same kind inside the post (a break that breaks another block) records and consumes its own slot; the ring is identity-keyed, so the outer record survives. More than 8 live entries overwrite the oldest slot: that can only lose a record, never invent one, and 8 is far above real nesting (ADR-028 section 7 caps the plugin re-entry depth at 8 as well).
- **Stale records.** An event posted by a mod directly (`NeoForge.EVENT_BUS.post(new BreakEvent(...))`, not through the hook method) is bridged and recorded, but no wrap consumes it. The slot is overwritten later; the mod's result stands. Recorded limitation, same class as ADR-030 D4.

All wraps are `@WrapOperation` with `require = 1`, an explicit `priority`, and start with `if (!VetoSettings.<domain>) return original.call(...)`. No `@Redirect`, no `@Overwrite`. Mixin targets are NeoForge classes (`CommonHooks`, `EventHooks`) and two patched Minecraft classes [to verify at implementation that Mixin can transform `net.neoforged.neoforge.common.CommonHooks` and `net.neoforged.neoforge.event.EventHooks` in the FML game layer; other mods do it. Fallback: wrap the call to the hook method at the Minecraft call site and send the resync in the wrap].

### 2. Mechanism per ADR-028 row

Resync is applied only on the final-veto path (verdict re-asserted a cancel that a mod had cleared) and only on the server thread. On the normal path (the plugin cancel stood) nothing is added: NeoForge's own cancel path already resyncs where it does. No exception reaches the mod: the wrap only calls `setCanceled(true)`, exactly what any listener may call, and the caller then follows its documented cancel branch.

| # | Row | Mechanism | Post site (21.1.268) | What the cancel path does | Eris resync on final veto |
|---|-----|-----------|----------------------|---------------------------|---------------------------|
| 1 | block break | (b) | `CommonHooks.fireBlockBreak`, the `post(BreakEvent)` before `if (event.isCanceled())` [verified, `CommonHooks.java` 565-590] | caller `destroyBlock` returns false; NeoForge sends `ClientboundBlockUpdatePacket(pos, state)` itself, **after** our wrap because the wrap sits on the post inside the method | none for the block; plus the block entity update packet when the block has a `BlockEntity` (containers, signs), so the client's BE data matches |
| 2 | block drops | (b), bit `CLEAR_DROPS` | `CommonHooks.handleBlockDrops`, `post(BlockDropsEvent)` before `if (!event.isCanceled())` [verified, 536-548] | cancel skips spawning the drops, XP and `spawnAfterBreak` | none: the block is already broken; wrap also clears `getDrops()` when the plugin cleared them, so a mod that re-added items cannot bring them back |
| 3 | block place | (b) | `EventHooks.onBlockPlace` and `onMultiBlockPlace`, `post(EntityPlaceEvent)` returning `isCanceled()` [verified, `EventHooks.java` 207-211; consumer `CommonHooks.onPlaceItemIntoWorld` 640-650] | `ret = FAIL`, every captured snapshot restored with `UPDATE_CLIENTS` | block snapshots already resend; plus the player's held slot (`ClientboundContainerSetSlotPacket`) because the client predicted the stack decrement |
| 4 | entity spawn | (b) | `PersistentEntitySectionManager.addEntity`, `post(EntityJoinLevelEvent)` [verified in the userdev patch] | returns `false`, entity never added | none (the entity never existed for clients); a player (`ServerLevel.addPlayer`) is not bridged for cancel, unchanged |
| 5 | entity death | none | not cancellable in Bukkit | | |
| 6 | entity teleport (**non-player**) | (b) | `EventHooks.onEntityTeleportCommand`, `onEntityTeleportSpreadPlayersCommand`, `onEnderTeleport`, `onEnderPearlLand`, `onChorusFruitTeleport` (`NeoForge.EVENT_BUS.post(event)`) [verified, 862-890]. **Players:** ADR-030 G1/G2 already decide at the move site; this row does not apply to a `ServerPlayer` | callers skip the move | none (the entity never moved); a pearl keeps vanilla's own handling of a cancelled event |
| 7 | chat | (b) | `CommonHooks.onServerChatSubmittedEvent`, `post(ServerChatEvent)` returning `null` on cancel [verified, 439-442; consumer `ServerGamePacketListenerImpl` patch `if (component == null) return;`] | message not broadcast | none (chat is not predicted); only the cancel is final, the edited text is not (question 2) |
| 8 | respawn position | none | not cancellable | | |
| 9 | interact block / item | (b), bits `CANCEL`, `USE_BLOCK_DENIED`, `USE_ITEM_DENIED` | `CommonHooks.onRightClickBlock` (`post(evt); return evt`) [verified, 822-826], `onLeftClickBlock`, and the right-click-item hook; consumers `ServerPlayerGameMode.useItemOn`/`handleBlockBreakAction` [verified in the patch: `if (event.isCanceled()) return ...`, and `getUseBlock() != FALSE`, `getUseItem() != FALSE`] | `RightClickBlock`: cancel returns `getCancellationResult()`; the half-denials are read independently | block update at the clicked position **and** the adjacent position `pos.relative(face)` (the client predicted a placement or a GUI), held-slot resend, and for left click the block at `pos` (break progress) |
| 10 | interact entity | (b) | `CommonHooks`/`EventHooks` `onInteractEntity` and `onInteractEntityAt` [to verify the exact names in the sources jar; patch site `ServerGamePacketListenerImpl` `onInteraction`] | interaction skipped | held-slot resend, full tracked-entity data resend (`ClientboundSetEntityDataPacket` with all values), and `ClientboundSetPassengersPacket` when the target is a vehicle or mount |
| 11 | damage | (b), hot | `CommonHooks.onEntityIncomingDamage`, `post(new LivingIncomingDamageEvent(...)).isCanceled()` [verified, 295-297; consumer `LivingEntity.hurt` returns `false`, patch line `if (onEntityIncomingDamage(...)) return false;`] | no damage, no knockback, no hurt animation | none; only the cancel is final, `amount` edits are not (ADR-028 section 6 order unchanged) |
| 12 | explosion | (b), bit `CLEAR_BLOCKS` | `EventHooks.onExplosionDetonate`, `post(ExplosionEvent.Detonate)` (not cancellable) [verified, 626] | a plugin "cancel" is the cleared affected-block list | none; the wrap re-clears the list when the plugin cleared it and a mod re-added blocks |
| 13 | piston | (b) | `EventHooks.onPistonMovePre` (`post(PistonEvent.Pre).isCanceled()`) [verified, 818; consumer `PistonBaseBlock.triggerEvent` `return false`] | piston does not move | none |
| 14 | sign edit | (c), unchanged | Mixin at the action site | no NeoForge event: nothing runs after the plugin | none |
| 15 | inventory open | (c), unchanged | `PlayerContainerEvent.Open` is not cancellable; the plugin cancel is `closeContainer()` | there is no cancel flag for a mod to clear | none; a mod that reopens a container causes a **new** open event that plugins see |
| 16 | inventory close | none | not cancellable | | |
| 17 | item toss | (b) | `CommonHooks.onPlayerTossEvent`, `post(ItemTossEvent)` returning `null` on cancel [verified, 413-428; consumers `Player.drop`, `ServerPlayer.drop`] | the dropped entity is never added | inventory resync; **the stack must go back to the player** (Paper does; today the cancelled toss returns `null` after `removeFromSelected`, a finding to confirm at implementation, question 3) |
| 18 | item pickup | (b), bit `DENY_PICKUP` | `EventHooks.fireItemPickupPre`, `post(ItemEntityPickupEvent.Pre)` [verified, 557-559; consumer `ItemEntity.playerTouch` patch: `if (result.isFalse()) return;`] | `canPickup FALSE` returns before any stack move | none; the wrap re-applies `setCanPickup(TriState.FALSE)` after the post, so a `LOWEST` mod's `TRUE` no longer wins. The ADR-028 decision that a mod-denied pickup is not relayed is unchanged. Hot path (see cost) |
| 19 | click, drag, creative, held slot | (c), unchanged | Mixins | | existing resyncs |
| 20 | mob target (ADR-027) | **none yet**: no bridged plugin event exists, so there is nothing to record or re-assert. The hook is `CommonHooks.onLivingChangeTarget` (verified), not `EventHooks`. A wrap joins the day a plugin-visible target event is bridged | `CommonHooks.onLivingChangeTarget`, `post(LivingChangeTargetEvent)` | target not changed | none |
| 21 | block dispense | (c), unchanged | `DispenserMixin` | | |
| 22 | join, quit, login, kick | none | not cancellable | | |

Reading of the table: 12 of the cancellable rows get one wrap each; the ADR-028 "no NeoForge event" rows and the not-cancellable rows are final already because nothing runs after the plugin. Rows 1 and 9 are the ones where the resync matters most, because their cancel path leaves the client with a predicted state.

#### Mixin `require` policy (reviewer ruling, mod stability first)

The wraps sit on `post` calls of shared NeoForge classes, so a mod that `@Redirect`s or replaces one of those calls would make a `require >= 1` wrap fail and stop the server from booting. Every wrap therefore uses `require = 0`. An Eris regression is still caught: `ErisMixinPlugin` keeps the target node, and at `ServerStartedEvent` `MixinAudit.checkWraps` inspects it (MixinExtras applies the wraps after the plugin's `postApply`, to the same node). One WARN per wrap that did not apply names the hook and says plugin cancels on that event are not final against mods on this server. `MixinAuditTest` and the GameTest `theFinalVetoMixinsApplied` assert that all 21 wraps apply in our own setups.

### 3. Safe failure when a mod expected success

The state is exactly the state a plain cancel produces (the original code runs its own cancel branch). Eris adds only the client resync listed in the table, sent once, on the final-veto path. Side effects a mod already performed in its own listener (a consumed charge, a cooldown, a sound) are not rolled back, as on every hybrid and as in ADR-030. A mod that ignores the cancelled result and assumes success sees a no-op. The wrap catches nothing and throws nothing: if resync code fails it is logged at WARN once per event type and the cancel still stands.

### 4. Detection and logging

The un-cancel is detected for free: the verdict is present and the event is no longer cancelled. The listener that did it is **not** identifiable without inspecting the bus internals (forbidden by CLAUDE.md), so the per-mod line suggested by the coordinator is not possible; the finest honest key is the event class. Decision: one `FINE` line per event class per boot, `"A mod cleared a plugin cancel on <EventClass>; Eris re-applied it (ADR-031)"`, plus a plain `long` counter per event class (main thread) summarised in one `FINE` line at shutdown. Never per tick, never per event, no WARN. The line is at FINE because the situation is expected for any mod that un-cancels at `LOWEST` on purpose; an operator who wants to see it enables FINE on the `eris.veto` logger.

### 5. Cost

- **No plugins:** zero. The activating hook point has no subscriber, so no bridge listener is registered (ADR-022) and nothing records a verdict. The wraps stay installed (CLAUDE.md: one code path) and cost `static boolean` read + `pending == 0` read after the post.
- **Plugins present, event not cancelled by a plugin (the overwhelming case):** one boolean read before and one int read after the original `post`: target <= 2 ns over an unwrapped baseline, 0 B/op, at every site including the hot ones.
- **Plugin cancels:** `record` writes one preallocated slot, `consume` scans at most 8 identities: target <= 30 ns, 0 B/op. The re-assert itself (only when a mod un-cancelled) is one `setCanceled` plus the resync; the resync packets (a few) are not on any hot path because they only exist where a mod defeated a plugin.
- **JMH (`benchmarks`, no Minecraft):** `FinalVerdictBenchmark` with `idle` (pending 0), `recordConsume` (one slot) and `fullRing` (8 slots); the allocation gate gets the idle and recordConsume cases. Hot sites to run: damage (row 11), interact (row 9), pickup (row 18, which fires every tick for every item in range while a plugin listens). A regression above 2x the first accepted baseline blocks the merge, as ADR-030.

### 6. Config

`eris.toml`, table `[plugins.veto]`, all booleans, default `true`, read once at server start (no hot reload; the value is read into plain static fields before any plugin event can run, so the JIT sees a stable value):

| Key | Rows |
|-----|------|
| `blocks` | 1 break, 2 drops, 3 place, 13 piston |
| `interact` | 9 interact block/item, 10 interact entity |
| `entities` | 4 spawn, 6 non-player teleport, 11 damage (row 20, mob target, has no bridge yet and is not covered) |
| `inventory` | 17 toss, 18 pickup |
| `chat` | 7 chat |
| `world` | 12 explosion |

The coordinator's six domains are confirmed. Argued deviation: none on the rule (all events), one on naming: the table is `[plugins.veto]` so it sits beside the existing `[plugins]` keys. **Off** for a domain means ADR-028 decision 3 exactly: the bridge listener does not record a verdict, the wraps return `original.call` immediately, a `LOWEST` mod may undo the plugin cancel and nothing is logged. There is deliberately **no key for movement**: ADR-030 has none and a protection plugin's region entry flag is not a thing an operator should be able to half-disable (question 1). A malformed value logs one WARN and uses the default (`true`). The key is read by the same settings channel as `LibrarySettings` [to verify how the platform gets `eris.toml` values today].

### 7. Contracts

**No `bridge-api`, bootstrap port or `ReleaseManifest` change.** The plugin's final decision is already in each payload (`cancelled`, `useBlock`, `useItem`, drops); the new state lives entirely in `platform.bridge`. The architect gate is therefore only this ADR.

## Tests

For each wrapped row, a GameTest in `VetoGameTests` (fixture mod: a listener at `LOWEST` with `receiveCanceled=true` that calls `setCanceled(false)`, and for rows 9 and 18 sets `useBlock`/`useItem`/`canPickup` to `TRUE`):

1. A plugin cancels, the `LOWEST` fixture un-cancels: the action did not happen (block still there, nothing placed, no damage, item not picked up, entity not spawned, chat not broadcast, piston still, drops list empty) **and** the client is consistent: the test player's client-side view is checked through the packet recorder (block update at the right position, held slot resent, entity data resent).
2. The same test with the domain switch **off**: the `LOWEST` mod wins (ADR-028 decision 3 behaviour), no resync, no log line.
3. A mod's own cancel plus a plugin that tries to allow: the action stays cancelled (decision 2, regression guard).
4. Ordering: a fixture `LOWEST` listener registered **after** Eris's bridge listener still cannot win (the case (a) could not cover).
5. A plugin chain where plugin B un-cancels plugin A: the action proceeds (Paper behaviour, final verdict is the chain result).
6. Value edits are not final: a `LOWEST` mod changing the damage amount or chat text still takes effect.
7. Nested event (a plugin breaks another block inside a break listener): both verdicts honoured.
8. No plugin: no listener, no record, behaviour and cost equal to official NeoForge (the parity run of `stability-perf-engineer`).
9. The FINE line appears once per event class, never per event.

Differential (`testkit` Paper-versus-Eris runs): GriefPrevention (claim break/place/interact/chest access), WorldGuard (region flags `build`, `interact`, `chest-access`, `pvp`, `item-pickup`, `mob-spawning`, `tnt`) and EssentialsX (build-protect, chat, kits dropping) produce the same outcomes as Paper **with an ATM10-style `LOWEST` fixture mod loaded in Eris**; Paper has no such mod, so the expected result is Paper's, which is what the final veto restores.

## Consequences

- A `LOWEST` mod can no longer undo a plugin protection cancel; this is a documented, switchable difference from ADR-028 decision 3. A mod that relied on the last word at `LOWEST` for a cancel now needs the switch off or a plugin that agrees.
- 12 new wraps and one `FinalVerdicts` class in `platform`; five existing bridge listeners record verdicts; no `bridge-api` change.
- ADR-028 decision 3 is superseded here; decision 4's "never outranks a mod" is true for ordering and for mod vetoes but no longer for the end result of a cancel. ARCHITECTURE 9.4 is updated.
- A mod that fires the NeoForge event itself without the hook method is bridged but not final (recorded limitation).
- Known open finding: the cancelled item toss may lose the stack today (row 17).

## Open questions for the owner (defaults applied)

1. **Movement switch.** Default: none; `[plugins.veto]` has no `movement` key and ADR-030 stays unconditional. Say if you want one.
2. **What is final.** Default: cancel and deny decisions only. Plugin edits to the damage amount, chat text, drop contents and a non-deny `useItem` stay overridable by a later mod. Say if "final" should include value edits (it would need the same verdict mechanism for each edited field, and `LivingDamageEvent.Pre` already runs later and is the amount's last word).
3. **Cancelled toss.** Default: return the stack to the player (Paper behaviour) as part of row 17.
4. **Per-mod attribution** in the log is not available without bus internals; the default is per event class.

## Tracks

1. **Docs (architect, this commit):** ADR-031, ADR-028 pointer in decision 3 and in section 4, ARCHITECTURE 9.4.
2. **Settings (`server-loader-engineer`):** `[plugins.veto]` keys, defaults, parse with WARN-and-default, `eris.toml` template and docs; the channel to the platform [to verify].
3. **Platform (`neoforge-platform-engineer`):** `FinalVerdicts`, `VetoSettings`, the wraps (`FinalVetoCommonHooksMixin`, `FinalVetoEventHooksMixin`, `FinalVetoEntitySectionMixin`), verdict recording in `ErisBlockHooks`, `ErisGameplayHooks`, `ErisInventoryHooks`, `ErisEntityHooks`, `ErisHooks`, the resync helper, the toss stack return; GameTests 1 to 9.
4. **Stability (`stability-perf-engineer`):** `FinalVerdictBenchmark`, allocation-gate entries, no-plugin parity, tick cost with 0/1/50 plugin cancels per second.
5. **Differential (`paper-plugin-engineer` with `stability-perf-engineer`):** GriefPrevention, WorldGuard, EssentialsX with the fixture mod loaded; compatibility table in README and `docs/PROGRESS.md` updated when green.
6. **Review (`eris-reviewer`)** after each of 2 to 5.

## Reference projects

- **Youer and Arclight** (ADR-028): neither lets the plugin decision survive a later mod listener; both bridge at `NORMAL` and the mod listener order after them is whatever the bus gives. Eris deliberately goes further: the plugin's cancel is re-asserted after the post. This is the one place where Eris is not a mod-first server; the owner chose it for protection plugins.
