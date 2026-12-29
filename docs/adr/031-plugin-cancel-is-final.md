# ADR-031: A plugin's cancel is final for every bridged event

- Status: Accepted (owner decision of 2026-12-20). All four open questions decided by owner 2026-12-21; question 2 changed the scope: plugin value edits are final too, see **Amendment A** (the "cancel and deny only" sentences in the Context and Decision below are superseded by it)
- Date: 2026-12-20
- Relates to: ADR-008 (hybrid events), ADR-022 (hook activation), ADR-027 section 0, ADR-028 (**this ADR reverses its decision 3 and the "plugin never outranks a mod" half of decision 4 for every event**; decision 2, the sticky mod veto, is unchanged), ADR-030 (movement already works this way; its G1/G2 gates are the model), ARCHITECTURE 9.4
- Evidence tags: **[verified]** read in the NeoForge 21.1.268 `sources.jar` or `userdev.jar` patches in the Gradle cache (`net.neoforged/neoforge/21.1.268`) or in the platform sources; **[to verify]** at implementation.

## Context

ADR-028 decision 3 let a NeoForge `LOWEST` mod undo a plugin cancel ("mods keep the last word"). The owner reversed it: a protection plugin (GriefPrevention, WorldGuard) that cancels a break, an interaction or a pickup must not be defeatable by a mod that happens to run after the bridge. ADR-030 did this for movement by deciding at the move site. This ADR extends the rule to every cancellable bridged event.

Unchanged: a plugin can never un-cancel a mod's veto (ADR-028 decision 2). The new rule is one-directional: **the plugin's final cancel survives every later NeoForge listener.** A mod that cancelled first still wins over a plugin that wants to allow.

What "final" covers: the plugin chain's result after the whole Bukkit chain ran (the payload's `cancelled` after the last plugin listener, so a later plugin that un-cancels an earlier plugin still works as on Paper). Originally only **cancel and deny decisions** were final and value edits stayed overridable. **Superseded 2026-12-21 (Amendment A): value edits are final too, with the safe forms and limits listed there.**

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
| 20 | mob target (ADR-027) | **superseded by ADR-052**: the hook decides on the event that `CommonHooks.onLivingChangeTarget` returns, so no wrap is needed. Was: **none yet**: no bridged plugin event exists, so there is nothing to record or re-assert. The hook is `CommonHooks.onLivingChangeTarget` (verified), not `EventHooks`. A wrap joins the day a plugin-visible target event is bridged | `CommonHooks.onLivingChangeTarget`, `post(LivingChangeTargetEvent)` | target not changed | none |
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
- **Plugins present, event not cancelled by a plugin (the overwhelming case):** one boolean read before and one int read after the original `post`: target <= 2 ns over an unwrapped baseline, 0 B/op once C2 has compiled the call site, at every site including the hot ones (before that, 24 B: see B.5).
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
6. ~~Value edits are not final.~~ Superseded by Amendment A: the tests of A.6 replace this one.
7. Nested event (a plugin breaks another block inside a break listener): both verdicts honoured.
8. No plugin: no listener, no record, behaviour and cost equal to official NeoForge (the parity run of `stability-perf-engineer`).
9. The FINE line appears once per event class, never per event.

Differential (`testkit` Paper-versus-Eris runs): GriefPrevention (claim break/place/interact/chest access), WorldGuard (region flags `build`, `interact`, `chest-access`, `pvp`, `item-pickup`, `mob-spawning`, `tnt`) and EssentialsX (build-protect, chat, kits dropping) produce the same outcomes as Paper **with an ATM10-style `LOWEST` fixture mod loaded in Eris**; Paper has no such mod, so the expected result is Paper's, which is what the final veto restores.

## Consequences

- A `LOWEST` mod can no longer undo a plugin protection cancel; this is a documented, switchable difference from ADR-028 decision 3. A mod that relied on the last word at `LOWEST` for a cancel now needs the switch off or a plugin that agrees.
- 12 new wraps and one `FinalVerdicts` class in `platform`; five existing bridge listeners record verdicts; no `bridge-api` change.
- ADR-028 decision 3 is superseded here; decision 4's "never outranks a mod" is true for ordering and for mod vetoes but no longer for the end result of a cancel. ARCHITECTURE 9.4 is updated.
- A mod that fires the NeoForge event itself without the hook method is bridged but not final (recorded limitation).
- Item toss (row 17): the cancelled toss returns the stack (decided by owner 2026-12-21, landed). The return never drops through a cancellable path again; where Paper would discard what does not fit, Eris keeps it (see `docs/compatibility/known-differences.md`).

## Open questions for the owner (defaults applied)

1. **Movement switch. Decided by owner 2026-12-21: no switch, keep as is.** Default was: none; `[plugins.veto]` has no `movement` key and ADR-030 stays unconditional. Say if you want one.
2. **What is final. Decided by owner 2026-12-21: value edits are final too ("let's try to treat them as final"); designed in Amendment A.** Old default: cancel and deny decisions only. Plugin edits to the damage amount, chat text, drop contents and a non-deny `useItem` stay overridable by a later mod. Say if "final" should include value edits (it would need the same verdict mechanism for each edited field, and `LivingDamageEvent.Pre` already runs later and is the amount's last word).
3. **Cancelled toss. Decided by owner 2026-12-21: yes, the item returns, as Paper does** (already landed as the `RETURN_STACK` bit). Default: return the stack to the player (Paper behaviour) as part of row 17.
4. **Per-mod attribution. Decided by owner 2026-12-21: the veto log is per event class only** (per-mod is not available without bus internals).

## Tracks

1. **Docs (architect, this commit):** ADR-031, ADR-028 pointer in decision 3 and in section 4, ARCHITECTURE 9.4.
2. **Settings (`server-loader-engineer`):** `[plugins.veto]` keys, defaults, parse with WARN-and-default, `eris.toml` template and docs; the channel to the platform [to verify].
3. **Platform (`neoforge-platform-engineer`):** `FinalVerdicts`, `VetoSettings`, the wraps (`FinalVetoCommonHooksMixin`, `FinalVetoEventHooksMixin`, `FinalVetoEntitySectionMixin`), verdict recording in `ErisBlockHooks`, `ErisGameplayHooks`, `ErisInventoryHooks`, `ErisEntityHooks`, `ErisHooks`, the resync helper, the toss stack return; GameTests 1 to 9.
4. **Stability (`stability-perf-engineer`):** `FinalVerdictBenchmark`, allocation-gate entries, no-plugin parity, tick cost with 0/1/50 plugin cancels per second.
5. **Differential (`paper-plugin-engineer` with `stability-perf-engineer`):** GriefPrevention, WorldGuard, EssentialsX with the fixture mod loaded; compatibility table in README and `docs/PROGRESS.md` updated when green.
6. **Review (`eris-reviewer`)** after each of 2 to 5.

## Reference projects

- **Youer and Arclight** (ADR-028): neither lets the plugin decision survive a later mod listener; both bridge at `NORMAL` and the mod listener order after them is whatever the bus gives. Eris deliberately goes further: the plugin's cancel is re-asserted after the post. This is the one place where Eris is not a mod-first server; the owner chose it for protection plugins.

## Amendment A (2026-12-21): plugin value edits are final too

Owner decision (2026-12-21, question 2): "let's try to treat them as final". Evidence tags as above; **[verified]** below was read in the NeoForge 21.1.268 `sources.jar` on 2026-12-21, **[to verify]** is for the implementer.

### A.1 Rule and mechanism

The rule extends section 1 unchanged in shape: **a value a plugin edited survives every later NeoForge listener of the same event, whatever its priority or registration time**, with the exceptions in A.2. No new Mixin target is needed: every value row sits on a post site that already has a wrap (section 2), so the work is more bits and slots, not more wraps. `require = 0` and the WARN-at-start audit of the section "Mixin `require` policy" apply unchanged.

- **Record, only on a real edit.** The bridge listener compares the plugin result with the value it put in the payload; it records only when they differ (one float or reference compare). A plugin that left the value alone records nothing, so a mod's legitimate later change stands. A vetoed event records nothing (ADR-028 decision 2: edits to a vetoed event are dropped).
- **Storage.** `FinalVerdicts` gains preallocated parallel slot arrays next to `EVENTS`/`BITS`: `float[] AMOUNT`, `Object[] VALUE` (a `Component`, or a small snapshot), `double[] X, Y, Z`. New bits: `SET_AMOUNT`, `SET_TEXT`, `SET_DROPS`, `SET_BLOCKS`, `ALLOW_USE_ITEM`, `ALLOW_USE_BLOCK`, `SET_TARGET`. Same ring of 8, same tick expiry, same main-thread-only rule; a record off the main thread is ignored.
- **Consume.** In the existing wrap, after the original `post` and after the `pending == 0` early return, `take(event)` returns the bits and the wrap applies the value bits **before** the cancel bits (the cancel path then sees the final value). A re-application is counted per event class with the same FINE line and counter as the cancel (`undone`), message text `A mod changed a value a plugin set on <EventClass>; Eris re-applied it (ADR-031)`; never WARN.
- **Reapply only if different.** Each apply first reads the current value and writes only if it differs from the plugin's, so the common case (no mod touched it) writes nothing.

### A.2 Per row: feasibility, mechanism, what the owner trades away

| # | Value (row) | Feasible | Mechanism and safe form | What a mod loses |
|---|-------------|----------|-------------------------|------------------|
| V1 | Damage amount (11) | **Yes, with a guard** | Post site `CommonHooks.onEntityIncomingDamage`. Record the plugin's `amount` (float slot, 0 B). After the post, if the event is not cancelled and `getAmount()` differs, call `setAmount(planned)` **unless the mod's amount is `<= 0`**: a mod that zeroes the amount is treated as a veto (invulnerability or god-mode mods that zero instead of cancelling), so the plugin cannot revive that damage; logged as a mod veto at FINE. `setAmount` sets `DamageContainer#setNewDamage` **[verified]**; armour, enchantment and absorption reductions are `addReductionModifier` entries applied later by vanilla, so they are not touched and still scale the final number. `LivingDamageEvent.Pre` runs after this site and is **not wrapped**: it stays the last word on the amount (ADR-028 section 6), which is where armour/enchant/difficulty mods rescale legitimately. | A `LOWEST` handler of `LivingIncomingDamageEvent` that rescales or caps damage after a plugin set it (damage-scaling, boss-cap, difficulty mods) is overridden when, and only when, a plugin deliberately edited the amount. Mods on `Pre` and all reduction modifiers keep working. |
| V2 | Chat text (7) | **Yes** | `CommonHooks.onServerChatSubmittedEvent`. Record the plugin's `Component` (reference store into `VALUE`, 0 B beyond the component the binding already built). After the post, if not cancelled and `getMessage() != planned`, `setMessage(planned)`. | A chat-format, prefix, translation or **moderation filter mod at `LOWEST`** is overridden when a plugin changed the text. A mod that must censor can run before the plugins (`NORMAL`/`HIGH`) and the plugin then sees the filtered text. |
| V3 | Drop contents (2) | **Yes, in a safe form; needs a bridge payload, see Amendment B** | `CommonHooks.handleBlockDrops`. Record the plugin's final `ItemEntity` list as an identity snapshot (one array, allocated only when a plugin edited the drops). Re-apply as "plugin removals stay removed, plugin additions and replaced stacks stay present, **items a mod added after the plugin are kept**". The all-or-nothing form (the list equals the plugin's) is rejected: it would silently delete loot added by mods such as auto-smelt or loot-modifier mods, which is a stability and data-loss risk. `CLEAR_DROPS` (a cleared list) keeps its stricter meaning: the list ends empty. | A mod cannot restore an item a plugin removed or swap a plugin's replaced stack; mods can still add new drops. |
| V4 | Explosion block list (12) | **Yes** | `EventHooks.onExplosionDetonate`. Record the positions a plugin removed (a snapshot, only on edit) and re-remove them after the post, generalising `CLEAR_BLOCKS` (the full clear is the special case). This is what WorldGuard-style protection depends on. | A mod cannot re-add a block a plugin protected. |
| V5 | `useItem` / `useBlock` result that is not a deny (9, 10) | **Tri-state payload and no new verdict bits, see Amendment B** | Plugin `ALLOW` is made final only against a mod that reset the field to `TriState.DEFAULT`. Against an explicit mod `FALSE` set after the plugin the **mod wins**: re-asserting `TRUE` over an explicit deny would let a plugin force an interaction a mod refused, which contradicts the sticky mod veto (ADR-028 decision 2) and can break mod GUIs, cooldowns and claim mods. A `FALSE` after the plugin is logged at FINE as a late mod veto. | A mod's late `DEFAULT` reset cannot undo a plugin allow. A mod's explicit late deny still beats a plugin allow. |
| V6 | Non-player teleport destination (6) | **Yes** | Wraps of row 6. Record `targetX/Y/Z` (three `double` slots) when a plugin changed them, re-apply after the post if different. Player movement already decides at the move site (ADR-030): a plugin `to` is final there with no change. | A mod that redirects an entity's teleport after a plugin did (dimension or structure mods) loses. |
| V7 | Block break XP, other counts | **Yes if bridged** [to verify which payload fields are edited today] | Same pattern with an `int` slot at `fireBlockBreak`. | A mod's XP change after a plugin. |
| V8 | Sign lines, inventory click/drag/creative/held slot, dispenser item, player move `to` (14, 19, 21, ADR-030) | **Already final** | Decided at the action site with no NeoForge listener after the plugin. No change. | none |
| V9 | Join/quit/kick messages (ADR-034) | **Already final if applied at the site** [to verify] | If the plugin text is applied by the site code and no NeoForge event follows, nothing to do; otherwise it joins the V2 pattern. | none, or as V2 |
| V10 | Item pickup, place, toss, piston, spawn, mob target, death | **No value to edit** | These rows carry only a cancel or a deny, already final. | none |

### A.3 Cost with no plugins and with plugins

- **No plugins:** zero. No listener is registered (ADR-022), nothing records, `pending == 0` after every post. No new wraps. The wraps stay one `static boolean` read plus one int read, 0 B/op once C2 has compiled the call site, as in section 5 (before that, 24 B: see B.5).
- **Plugins present, no edit (the common case):** the listener adds one compare per edited field and records nothing: 0 B, no change to the section 5 numbers.
- **A plugin edits a primitive or reference field (V1, V2, V6, V7):** one preallocated-slot write on record and one compare on consume: 0 B, target <= 30 ns, as the cancel path.
- **A plugin edits a collection (V3, V4):** one small snapshot array per edit, allocated by the bridge listener on the edit path only. This is the one allocation of this amendment; it is bounded by the edited list, never happens at idle or with no plugins, and is listed in the allocation gate as a documented exception rather than a zero-alloc case.
- Recording needs the payload's original value: each affected listener keeps it in a local it already has (the amount before the chain, the component handed in). No extra hot-path state.

### A.4 Conflicts and what this trades away (summary for the owner)

1. A mod that deliberately rescales damage or rewrites chat or a teleport target **after** the bridge (LOWEST) loses to a plugin that edited the same field. Mods that act earlier, or on `LivingDamageEvent.Pre`/reductions, are unaffected. This is the intended trade: plugin value edits now behave like protection cancels.
2. Two forms are deliberately **weaker than "plugin always wins"**, because the strong form harms mod stability: a mod that zeroes damage keeps its veto (V1), a mod's explicit deny beats a plugin allow (V5), a mod's added drops survive (V3).
3. A moderation or censorship mod at `LOWEST` on chat is defeated by a plugin edit (V2). Operators who need the mod to win turn the `chat` value key off.
4. The recorded limitation of section 1 (events a mod posts itself, not through the hook method) applies to values as to cancels: bridged and recorded, not consumed, mod's result stands.
5. Reversal of the earlier statement in ADR-028 section 6 ("Mods at `LOWEST` on the incoming event ... can undo the plugin's amount"): now true only with the `damage` value switch off.

### A.5 Config

Value finality gets its **own switches**, because the mod-stability cost differs from a cancel's and a server may want protection cancels final while keeping mod-first damage or chat. A sub-table of `[plugins.veto]`, booleans, default **`true`** (owner: treat as final), read once at start into plain static fields like the cancel keys, malformed value logs one WARN and uses the default:

```toml
[plugins.veto.values]
blocks = true     # V3 drop contents, V7 break XP
interact = true   # V5 allow results (only against a DEFAULT reset)
entities = true   # V6 non-player teleport destination
damage = true     # V1 damage amount (own key: the most contested value)
chat = true       # V2 chat text
world = true      # V4 explosion block list
```

Rules: a value key is independent of the cancel key of the same domain, and the wrap is active when either is on (`VetoSettings.blocks || VetoSettings.valueBlocks`); off for a value key means ADR-028 behaviour for that field only: the bridge does not record it, a later mod change stands, nothing is logged. There is still no movement key. `damage` is split from `entities` because it is the one value that mods rescale on purpose; the cancel domain list of section 6 is unchanged.

### A.6 Tests (replace Tests item 6)

A new `VetoValueGameTests` class, one GameTest per row. Fixture: a **mod listener at `LOWEST` on the same NeoForge event that edits the value after the plugin** (test plugin edits first at `NORMAL`, bridge at `LOW`, fixture at `LOWEST` registered after Eris's listener):

1. V1: plugin sets 7.0, fixture sets 20.0: the victim takes 7.0 after reductions. Variants: fixture zeroes the amount (damage stays 0, FINE line), a fixture adds an armour `addReductionModifier` at `LOWEST` (still applied on 7.0), a fixture on `LivingDamageEvent.Pre` rescales (its value wins).
2. V2: plugin edits the text, the fixture rewrites it: broadcast text is the plugin's. Variant: the fixture runs at `HIGH` (before the bridge) and the plugin sees its text.
3. V3: plugin removes one drop and replaces another, the fixture re-adds the first and adds an extra: the removed item stays removed, the replacement stays, the extra survives. Plugin clears all: list stays empty.
4. V4: plugin removes two blocks from the list, the fixture re-adds them: both stay removed.
5. V5: plugin `ALLOW`, fixture resets to `DEFAULT`: use goes through; fixture sets explicit `FALSE`: the mod wins and FINE logs a late mod veto.
6. V6: plugin changes the destination of a chorus fruit teleport, the fixture changes it back: the plugin's destination is used.
7. For every row: the value switch **off** gives the fixture's value (ADR-028 behaviour); a plugin that does not edit leaves the fixture's value untouched and records nothing; a vetoed event applies no plugin edit; nested events keep their own slots; one FINE line per class.
8. No plugin: no listener, no record, parity run unchanged.
9. JMH: `FinalVerdictBenchmark` gains `recordValue` (float/reference slot) cases; the allocation gate adds the `recordValue` zero-alloc case and lists V3/V4 snapshot allocation as the documented edit-path exception.
10. Differential: a Paper-versus-Eris run with a damage-editing plugin (for example a custom test plugin and, where available, MythicMobs-style damage modifiers) and the `LOWEST` fixture mod loaded in Eris: the expected result is Paper's, which is what V1-V6 restore.

### A.7 Tracks

1. **Docs (architect, this commit):** Amendment A, ADR-018/021/030 owner answers, ARCHITECTURE 9.4.
2. **Settings (`server-loader-engineer`):** `[plugins.veto.values]` keys, defaults, WARN-and-default parse, `eris.toml` template, docs; the channel to the platform.
3. **Platform (`neoforge-platform-engineer`):** `FinalVerdicts` value slots and bits, `VetoSettings` value fields, record-on-edit in `ErisGameplayHooks` (damage, chat, interact), `ErisBlockHooks` (drops, break XP), `ErisEntityHooks` (teleport), the explosion hook, apply-before-cancel in the existing three wrap mixins; GameTests A.6 items 1-8. No `bridge-api` change is expected: the payloads already carry the plugin's values [to verify for break XP and teleport destination; if a payload lacks the original-value field, that is a `bridge-api` change and returns to the architect first].
4. **Stability (`stability-perf-engineer`):** item 9, no-plugin parity, the allocation-gate exception entry.
5. **Differential (`paper-plugin-engineer` with `stability-perf-engineer`):** item 10.
6. **Review (`eris-reviewer`)** after each of 2 to 5.

### A.8 Owner questions (defaults applied)

1. **Defaults of the value switches.** Default: all `true`, as the owner asked. The two most likely to surprise a modpack are `damage` (V1) and `chat` (V2, moderation mods); say if either should default to `false` until tested on a real pack.
2. **Strong form for V5, V1 and V3.** Default: the safe forms above (mod explicit deny wins, mod zero damage wins, mod-added drops survive). Say if the owner wants the strong "plugin always wins" form for any of them.
3. **Switch granularity.** Default: the six keys of A.5 with `damage` split out. Say if a single `values = true` is preferred.

## Amendment B (2026-12-21): the `bridge-api` contract for V3 and V5

Architect ruling after the implementation stopped at two blockers. **[verified]** below was read in this repository on `worktree-agent-a909f431c866d07cb`; **[to verify]** needs the Paper 1.21.1 / CraftBukkit sources (`mc-internals-investigator`) before the differential is trusted. **Corrected 2026-12-21** after `javap` of Paper 1.21.1 build 133 `ServerPlayerGameMode#destroyBlock` (see "B.4 Corrections"): where B.2 and B.4 differ, B.4 holds.

### B.1 V5: tri-state result, no ALLOW verdict bits

`PlayerInteract` carried `boolean useBlock/useItem` (initially true), so a plugin ALLOW was indistinguishable from no edit and Paper's `Event.Result` DEFAULT/ALLOW/DENY was flattened. Change (landed in `bridge-api`):

- `PlayerInteract.useBlockResult()` / `useBlockResult(Tri)` and `useItemResult()` / `useItemResult(Tri)`. Mapping: `Tri.UNDEFINED` = DEFAULT, `TRUE` = ALLOW, `FALSE` = DENY. Initial value `UNDEFINED`. A field of two enum references: 0 B, main thread only, same confinement as before.
- The boolean `useBlock()`/`useItem()` getters stay and mean "not `FALSE`"; the boolean setters stay as `Tri.of(b)`. Nothing that compiled before breaks.
- **Seed before fire.** The platform sets the result from the NeoForge event's current `TriState` before `interact.fire` (DEFAULT to `UNDEFINED`, `TRUE` to `TRUE`, `FALSE` to `FALSE`), so a plugin sees a mod's earlier deny as DENY, as Paper would show its own.
- **Finding that changes A.2 V5.** **[verified]** consumers read `getUseBlock() != FALSE` and `getUseItem() != FALSE` (section 2 row 9). `TRUE` and `DEFAULT` are therefore the same to the game, and a late mod `DEFAULT` reset cannot undo a plugin ALLOW: there is nothing to re-assert. The only case where ALLOW could matter is against an explicit `FALSE`, which A.2 already decides in favour of the mod. Ruling: **no `ALLOW_USE_ITEM`/`ALLOW_USE_BLOCK` bits, no ring slots, no wrap change.** Deny bits (`USE_BLOCK_DENIED`, `USE_ITEM_DENIED`) stay final as in section 1. Apply rule in the bridge listener: a plugin result of `FALSE` is applied and recorded; `TRUE` or `UNDEFINED` writes nothing to the event (a seeded mod `FALSE` therefore survives a plugin ALLOW, and no allocation or record happens). Optional FINE line "a mod denied after a plugin allowed" is not implemented (it would need the record this ruling removes).
- The Paper side maps `Event.Result` to `Tri` both ways (`GameplayEvents`), so plugin A's ALLOW is visible to plugin B on the same event, which is the Paper-visible part of the parity.

### B.2 V3: drops reach plugins through a new payload and hook point

**Today:** the plugin chain never sees the drop list. `BlockBreak` carries `exp` and `dropItems`; the platform turns `dropItems=false` into a cancel of NeoForge's `BlockDropsEvent` (this also skips experience and `spawnAfterBreak` per section 2 row 2, whereas Bukkit's `setDropItems(false)` keeps the experience: confirmed, fixed in B.4 (the experience is popped by the wrap, `spawnAfterBreak` stays skipped)). No Paper `BlockDropItemEvent` is fired by Eris.

**Paper (verified by `javap`, see B.4; the sentence below is the original expectation):** `BlockBreakEvent#setDropItems(false)` suppresses the drops and, as far as known, `BlockDropItemEvent` is then not fired; otherwise the captured `ItemEntity`s are offered to `BlockDropItemEvent` (cancellable, `getItems()` a mutable list of `Item` entities, `getBlockState()` the broken state, `getPlayer()`), fired only for a player break.

**Decision: Eris fires `BlockDropItemEvent`.** It is the event WorldGuard, mcMMO, EssentialsX (`/drops`-style features), auto-pickup and loot plugins use, and it is the only way to express "remove or replace one drop". Scope: player breaks only (the hook is armed by the same `realPlayer` rule as `breakBlock`), once per break after the BlockBreak outcome, not for explosions, pistons or machines (Paper fires `EntityDropItemEvent`/others there; out of scope), not when `dropItems` was false. **Corrected in B.4: a creative break and a wrong-tool break fire it too, with an empty list.**

**Contract (landed):**

- `bridge-api` `BlockDropItems implements Vetoable`: `player`, `worldKey`, `x/y/z`, `state`, `size()`, `original(i)`, `current(i)`, `isRemoved(i)`, `remove(i)`, `replace(i, ItemSnapshot)`, `add(ItemSnapshot)`, `cancelled()`, `edited()`, and read-once accessors `removedMask()`, `replacement(i)`, `addedItems()`. Drops are an **indexed snapshot list**, not a mutable list: the index is the key back to the live `ItemEntity`, so the platform never compares stacks. At most `MAX_ITEMS = 64` drops are offered (one `long` mask); drops beyond 64 always spawn untouched.
- Expression of edits: removal = bit in a `long`; replacement = lazily allocated `ItemSnapshot[size]`; addition = lazily allocated list; cancel = `cancelled` (nothing spawns, **the break and its experience stand**, unlike today's `dropItems=false` path). **No edit allocates nothing** in the payload; `edited()` is the platform's one-branch exit.
- `BlockHooks.dropItems()` is a `default` method returning `HookPoint.none()` (new shared never-subscribed singleton, `@AnyThread`, no allocation), so `FakeBlocks` and any other implementation compile unchanged. `@AnyThread` on subscribe, handlers on the main thread, per ADR-022.
- Binding: each `ItemSnapshot` list entry becomes a Paper `Item` entity proxy bound to its index; `Item#remove()` / `getItems().remove(item)` call `remove(i)`, `Item#setItemStack` calls `replace(i, ...)`, `getItems().add` is not supported for entities not in the world and `World#dropItem` inside the handler is the supported way (documented limitation; `add` is for the binding's list-add of an `Item` created by `World#createEntity` **[to verify]**).

**Platform instructions (`neoforge-platform-engineer`):**

1. In `ErisBlockHooks.onDrops` (LOW, `receiveCanceled=true`), after the existing `PendingDrops` match and only when `dropItems` is true and `dropItemsHook.hasSubscribers()` (or `wantsCancelled()` for a mod-cancelled event): build `List<ItemSnapshot>` from `event.getDrops()` (first 64, `ItemBridge` conversion with `origin`) and fire `BlockDropItems(vetoed = event.isCanceled())`. Skip the whole block when there is no subscriber (zero cost with no plugins).
2. Apply only when `!vetoed && edited()`: iterate indices; remove `ItemEntity` refs in `removedMask` from `event.getDrops()` (by reference, not index, because the list shifts); for `replacement(i) != null` and not removed, `itemEntity.setItem(stack from snapshot)` (origin-based conversion, ADR-020); append each added snapshot as a new `ItemEntity` at the block centre like vanilla `popResource`; `cancelled` clears the drop list (not `setCanceled`, so XP and `spawnAfterBreak` still run). This applies to a cancelled `BlockDropItemEvent`; `dropItems=false` is different, see B.4.
3. **Finality (safe form, V3).** Record when `VetoSettings.valueBlocks && edited()`: `FinalVerdicts.recordDrops(event, ItemEntity[] removedRefs, ItemEntity[] replacedRefs, ItemStack[] replacedStacks)`. This is the one edit-path allocation of the amendment (A.3), allocated only when a plugin edited. Consume in the existing `handleBlockDrops` wrap after the post: remove every `removedRef` still in `getDrops()`; re-`setItem` a replaced ref whose stack differs; **never touch any other entry**, so items a mod added after the plugin survive; plugin-added entities are kept if a mod removed them only when they are in the record (re-add by reference). Cancel-all uses the existing `CLEAR_DROPS` meaning (list ends empty), which now also covers a cancelled `BlockDropItemEvent` (mod-added items too, as ADR-031 section 2 row 2 already says).
4. Bridge listener order is unchanged: V3 runs inside the same `BlockDropsEvent` post, so no new wrap and no new Mixin.
5. `PlayerInteract` listener: seed `useBlockResult/useItemResult` from the event, apply `FALSE` only (B.1); remove any `ALLOW_*` bit the engineer branch added; keep `USE_*_DENIED` and `CANCEL`.

**Tests (A.6 item 3 and 5 refined):**

- `bridge-api`: `BlockDropItemsTest` (landed: untouched payload allocates no edit state, indexed remove/replace/add, vetoed payload, bounds, 64 cap, `PlayerInteract` tri-state, `HookPoint.none()`).
- GameTests: plugin removes drop 0, replaces drop 1, adds one; a `LOWEST` fixture re-adds the removed entity and adds an extra; result: removed gone, replacement kept, plugin addition kept, fixture extra kept; plugin cancels: list empty, XP still granted; no plugin: the hook never builds a payload (allocation counter 0); drops over 64: the 65th spawns untouched; creative break and wrong-tool break: one event with an empty list (B.4). V5: plugin ALLOW over fixture `DEFAULT` goes through; seeded mod `FALSE` plus plugin ALLOW stays denied; plugin DENY over fixture `TRUE` stays denied.
- **Paper parity.** Add `BlockDropItemEvent` to `docs/PLUGIN-ROADMAP.md`'s event list and extend the G10 differential: a test plugin that on `BlockBreakEvent` sets `dropItems(false)` (expect no drops, XP kept, no `BlockDropItemEvent`), on `BlockDropItemEvent` removes one item, replaces another with `setItemStack`, and cancels in a third case; Paper and Eris must log the same sequence and the same dropped stacks. WorldGuard/mcMMO smoke afterwards. The `dropItems=false` XP difference noted in B.2 is the first thing the differential will show; confirmed. **B.4 supersedes the proposed fix:** clearing the list would still run `spawnAfterBreak` (silverfish), so the event stays cancelled and the experience is popped instead.

### B.3 Impact

- `bridge-api`: `PlayerInteract` (tri-state added, booleans compatible), `BlockDropItems` (new), `BlockHooks#dropItems` (default), `HookPoint#none` and package-private `NoHookPoint`. Dependency rules unchanged (no Minecraft or Paper types).
- `platform`: items 1 to 5 above; `paper`: `GameplayEvents` Result mapping, new `BlockDropItemEvent` firing with index-bound `Item` proxies.
- Cost: no plugins zero; plugins with no `BlockDropItemEvent` listener: the existing `hasSubscribers()` read; with a listener and no edit: one snapshot list per break (not a hot path), no record.
- Risks: proxy `Item` entities for drops not yet in the world (Paper's are, ours are not) can expose methods that need a world position; the binding must use the pre-spawn position and reject unsupported calls with a clear error. `MAX_ITEMS = 64` hides large loot (rare).

### B.4 Corrections from Paper 1.21.1 build 133 and the NeoForge 21.1.268 sources (2026-12-21)

Verified by `javap` of Paper `ServerPlayerGameMode#destroyBlock` and by reading `CommonHooks#handleBlockDrops` and `ServerPlayerGameMode#destroyBlock` in the 21.1.268 patched sources. They replace the **[to verify]** text of B.2.

**Paper.**

- `BlockBreakEvent#setDropItems(false)` skips `Block.dropResources` entirely: no loot, no `spawnAfterBreak` (no infested silverfish) and **no `BlockDropItemEvent`**. **The experience still pops**, with `getExpToDrop`.
- `BlockDropItemEvent` fires for **player breaks only**, **also in creative (empty list)** and **for a wrong-tool break (empty list)**, after the block is gone. Order: `BlockBreakEvent`, the break, the drops captured and not yet in the world, `BlockDropItemEvent`, the experience pop.
- Effects of the event: cancel spawns none of the captured items; removing an item from `getItems()` keeps it from spawning; adding an unspawned `Item` spawns it; an already-valid item (from `World#dropItem`) is left alone.

**NeoForge.** `CommonHooks#handleBlockDrops` posts `BlockDropsEvent` and, when it is **not cancelled**, spawns the list, runs `spawnAfterBreak` and pops `getDroppedExperience()`; a cancel skips all three. Clearing the list therefore still runs `spawnAfterBreak` (silverfish). Creative breaks and breaks where `canHarvestBlock` is false never call `playerDestroy`, so **no `BlockDropsEvent` exists** for them.

**Consequences (what was built).**

1. **`dropItems=false`.** The platform keeps `setCanceled(true)` on `BlockDropsEvent` (loot and `spawnAfterBreak` skipped, no drop event, as on Paper) and the experience is popped by the existing `handleBlockDrops` wrap after the post (`FinalVerdicts.POP_XP`, `FinalVetoSupport#blockDrops`), only while the event is still cancelled, with the amount `getDroppedExperience()` has at that point. `POP_XP` is recorded **whatever the `blocks` cancel switch says** (as `RETURN_STACK` is), because the experience the cancel would otherwise lose is a bug the switch must not bring back. The cancel and `CLEAR_DROPS` stay under the switch.
2. **The empty event.** One more Mixin, `ServerPlayerGameModeDestroyMixin` (`@ModifyReturnValue` at `RETURN` of `destroyBlock`, `require = 1`, priority 1000000, a null handler when no plugin runtime listens), tells the bridge the break finished. When the drops path did not already consume the break (the correlation marker is still set), the platform fires `BlockDropItems` with an empty list, after the block is gone. This replaces "not for a creative break (no drops event)" of B.2. The same hook pops the experience the plugins left in `BlockBreakEvent#getExpToDrop` for these two paths (NeoForge pops nothing there; Paper pops it for every removed block), after the empty event and also when `dropItems` is false. The experience a plugin is shown is seeded 0 for a creative break and for a block the tool cannot harvest, as Paper seeds it.
3. **A drops-only plugin.** `BlockDropItemEvent` needs no `BlockBreakEvent` listener: the break and drops listeners are installed when either hook has a subscriber, and `onBreak` sets a marker (player, state, position, tick) without building a `BlockBreak` payload.
4. **Cancel of the drop event** clears the list and records `CLEAR_DROPS` under the `blocks` cancel switch, **not** `CANCEL`, so the experience and `spawnAfterBreak` stand.
5. **V3 finality.** `FinalVerdicts.recordDrops(event, DropEdits)` holds the entity references the plugin removed, the replaced references with their stacks, and the added entities; the `handleBlockDrops` wrap removes the removed ones again, restores a replaced stack that differs, re-adds an added entity a mod dropped and touches nothing else. Recorded only under `VetoSettings.valueBlocks` and only on an edit.
6. **V5.** The listener seeds `useBlockResult` and `useItemResult` from the event's `TriState` (DEFAULT is `UNDEFINED`) and applies only a plugin `FALSE` that the seed did not already carry, so a mod's deny is never recorded as the plugin's. There is no `ALLOW_*` bit. The Paper binding seeds Bukkit's `Event.Result` only for a defined answer, so Bukkit's own constructor defaults (ALLOW for a clicked block, DEFAULT for the item) stay; the mapping back is DENY to `FALSE`, ALLOW to `TRUE`, DEFAULT to `UNDEFINED`. The `[plugins.veto.values] interact` key therefore has no runtime effect; it stays valid so existing files keep loading, and its comment says so.
7. **Binding.** The hook follows its listeners through `PaperBinding#listenerRegistered`, so `BlockDropItemEvent` is in `INVENTORY_EVENTS` (without it the subscription depended on the order in which `getMethods()` listed a plugin's handlers: the differential failed once for that reason, `BlockDropItemSubscriptionTest` pins it). `BlockDropItemEvent#getItems()` holds `ErisDropItem`s: index-bound items that are not in the world (`isValid()` false). `getItemStack()` returns the one stack instance (a CraftBukkit mirror writes through, so an in-place change counts), `setItemStack` and `remove()` and removal from the list map to `replace(i, ...)` and `remove(i)`. An item that is not one of the listed drops is left alone, which is the case of an item made with `World#dropItem`. Adding an unspawned `Item` is not possible (Eris has no `World#createEntity` for items), so that part of the Paper behaviour has no Eris counterpart yet.
8. **Known difference.** `Item#getLocation()` of a listed drop is the block centre (a fixed point), where Paper reports the entity's own random offset inside the block; an item a plugin adds from the binding side would also be placed at the block centre. No plugin that reads the position of an unspawned drop can rely on it on either server.

**Tests.** Platform GameTests `BlockDropItemsGameTests` (edits survive a `LOWEST` fixture, switch off, cancel keeps the experience, `dropItems=false` with and without the cancel switch including the infested-block silverfish, creative and wrong-tool empty events, 64 cap, mod-cancelled event, drops-only plugin, the V5 cases), the no-plugin allocation case for the return hook, unit tests in `BlocksTest` and `GameplayTest`, and the differential `BlockDropsDifferentialTest` with the `dropsdrive` fixture (a real dig packet from the test client).


### B.5 Stability corrections (2026-12-21)

- **Hook form.** `ServerPlayerGameModeDestroyMixin` is a `@ModifyReturnValue` at `RETURN`, not a `@WrapMethod`: the call site passes the returned boolean and the position, with no `Operation`, `CallbackInfo` or boxed value.
- **Known limit of the RETURN hook.** It does not see a return that another mod adds with its own cancellable injection after `fireBlockBreak`, which the old `@WrapMethod` saw. A break that leaves through such a return gets no empty `BlockDropItemEvent` and no plugin experience, and the pending outcome is dropped by the position and tick guards.
- **The whole call varies on its own.** The game's `setBlock` + creative `destroyBlock` allocates 1680 to 1864 B per call on 21.1.268, depending on the JVM (later runs with the hook read down to 1656). In 12 alternating with/without pairs the high readings also occurred without the hook (3 of 12 at 1760 B or more), so this is the vanilla call's variation. Nothing measured shows that the `Operation` of the old wrap caused any of it.
- **Allocation gate.** The GameTest measures the merged hook method alone (`getCurrentThreadAllocatedBytes` around 100 000 `invokeExact` calls, smallest of 5 rounds) and requires 0 B with no plugin; it also requires the merged signature `(boolean, BlockPos) -> boolean`, so no other injection form passes. The control, a handler that allocates one 16 B object, must read 16 B per call through the same path. The whole call is only held under 3072 B, which catches large regressions and nothing finer. The ceiling is above one outlier: a JVM with the hook installed read 2408 B for every call. The likely cause is code that C2 had not finished compiling: with two CPUs the call read 2280 to 2440 B in 8 of 10 JVMs.
- **24 B per call before C2 compiles the site.** The allocation run uses `-Xbatch` (foreground compilation), which makes the gates repeatable and hides this cost: until C2 compiles the call site, Eris's own hooks allocate 24 B per call with no plugin. With C1 only, `fireItemPickupPre` read 56 B against 32 with the Mixins skipped, `onEntityIncomingDamage` 56 against 32, `onItemRightClick` 72 against 48 and `clicked` 96 against 72. In the first three it is an `Object[]` allocated in the final-veto wraps (inferred: the argument array of `Operation.call`), in `clicked` the `CallbackInfo`. A site that is called rarely may never reach C2 and keeps paying it (inferred); no effect on tick time was measured. Open: try `@ModifyExpressionValue` on the `post` call, which needs neither object.
- **Experience GameTests.** `ExperienceOrb.award` merges an orb into a nearby one of the same value with chance 1/40 and keeps `count = 2` while `getValue()` reports one orb's value, so a test that summed `getValue()` lost an orb about one run in forty (amounts 2, 5, 99 contain two orbs of 1). It was a test measurement error, not interference and not a product race; the tests now sum `value * count` (`ExperienceOrbs`).
