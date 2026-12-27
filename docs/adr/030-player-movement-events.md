# ADR-030: Player movement events and plugin authority over player movement

- Status: Accepted (owner decisions of 2026-12-20; the defaults in "Open questions" are applied until the owner says otherwise)
- Date: 2026-12-20
- Relates to: ADR-008 (hybrid events), ADR-009 (threading), ADR-020/022 (hook activation), ADR-027 section 0, ADR-028 (mod veto and precedence; **this ADR reverses its section 3 and 4 for the movement domain**), ARCHITECTURE 8.3 and 9.4
- Evidence tags: **[verified]** read with `javap -c -p` on Paper 1.21.1 build 133 (`local/systemtest/paper-base/versions/1.21.1/paper-1.21.1.jar`, `paper-api-1.21.1-R0.1-SNAPSHOT.jar`), on the NeoForge 21.1.268 merged jar the platform compiles against (`versions/mc-1.21.1/platform/build/moddev/artifacts/neoforge-21.1.268.jar`), or in the 21.1.268 `userdev` patches and sources jars; **[inferred]**; **[to verify]** at implementation.

## Context

WorldGuard (entry, exit, greeting, farewell flags) and every region plugin need `PlayerMoveEvent`. Eris has no hook for it: NeoForge has no player-move event [verified: no patch touches `handleMovePlayer`; the only movement-related patches are `EntityTeleportEvent` subclasses, `EntityTravelToDimensionEvent` in `Entity#changeDimension` and `ServerPlayer#changeDimension`, and `checkRidingStatistics` in `handleMoveVehicle`].

The owner added a rule that reverses ADR-028 for this domain: **a plugin's cancel is authoritative over mods for player movement, teleport and dimension change.** A protection plugin that forbids entering, leaving or teleporting into a region must also stop a mod's home, waystone, portal or command teleport, and a NeoForge `LOWEST` mod must not be able to undo it.

## Paper 1.21.1 semantics [verified, `ServerGamePacketListenerImpl#handleMovePlayer`]

- **Where.** After the thread check, `containsInvalidValues`, `wonGame`/`isImmobile`/`updateAwaitingTeleport` exits, the speed checks, the call to `ServerPlayer#move`, and the "moved wrongly" / `hasNewCollision` / `PlayerFailMoveEvent` corrections, in the branch where the packet position is accepted: Paper calls `absMoveTo(packet position)` and then builds the event. A passenger (`isPassenger`) takes an earlier branch and fires no `PlayerMoveEvent`. `handleMoveVehicle` fires `PlayerMoveEvent` with the same shape (the class holds exactly two references).
- **"Last position".** Per-connection fields `lastPosX/Y/Z`, `lastYaw/lastPitch`, `hasMoved`, `justTeleported`. The first packet seeds them (`hasMoved`). They are overwritten with `to` **before** the event is called, only when the event fires. `internalTeleport` resets them to the destination and sets `justTeleported`.
- **Threshold.** `from` is the last position; `to` is `player.getLocation().clone()` with the packet's raw x/y/z (if `hasPos`) and yaw/pitch (if `hasRot`) written over it. The event fires when `(lastX-x)^2 + (lastY-y)^2 + (lastZ-z)^2 > 0.00390625` (1/256) **or** `abs(lastYaw-yaw) + abs(lastPitch-pitch) > 10.0f` (no wrapping), **and** `!player.isImmobile()`. Because `last` moves only when the event fires, slow drift accumulates until it crosses the threshold.
- **Below the threshold** the packet still applies (`absMoveTo`) and vanilla continues; if the player's location differs from `from` while `justTeleported` is set, `justTeleported` is cleared and the handler returns (the packet is swallowed).
- **Cancel.** `teleport(Location from)`, which is `internalTeleport` with an empty relative set: **no `PlayerTeleportEvent`**, `lastPos` reset to `from`, `awaitingPositionFromClient` and a `ClientboundPlayerPositionPacket` sent, the handler returns (fall damage, chunk update, `lastGood` bookkeeping skipped).
- **`to` changed** (`Location.equals`, bit comparison): `CraftPlayer#teleport(to, PLUGIN)`, which **does** fire `PlayerTeleportEvent` (cause `PLUGIN`, cross-world allowed); the handler returns.
- **Rate.** At most one event per accepted packet; the client sends one position packet per tick while it moves, so up to 20 per player per second (more only if the client bursts; vanilla tolerates a few per tick). A still player fires nothing. 100 moving players is about 2000 events/s.
- **Teleport causes.** The no-cause overloads (`ServerGamePacketListenerImpl#teleport(DDDFF)`, `ServerPlayer#teleportTo(level,...)`, the `Set` variants) use `TeleportCause.UNKNOWN`. Paper passes `EXIT_BED` from `stopSleepInBed`, `SPECTATE` from the camera, `DISMOUNT`, the portal causes via `callPortalEvent` (`PlayerPortalEvent`, then `PlayerTeleportEvent` in `changeDimension`), `PlayerChangedWorldEvent` after a world change, `EntityTeleportEvent`/`EntityPortalEvent` for non-players.
- **Related events.** `io.papermc.paper.event.player.PlayerFailMoveEvent` (corrections), `com.destroystokyo.paper.event.player.PlayerJumpEvent` (fired inside `handleMovePlayer`), `PlayerTeleportEndGatewayEvent`. `VehicleMoveEvent` (not cancellable) is fired only from `Boat` and `AbstractMinecart` [verified by class constant pool]. None is in scope here; they are tracked in the roadmap.
- **WorldGuard** reads `PlayerMoveEvent`, `PlayerTeleportEvent` and the vehicle events for its session handlers **[to verify]**: no WorldGuard jar is available under `local/`. The slice's differential test is the proof.

## Vanilla / NeoForge call graph [verified in the 21.1.268 merged jar]

Every server-side move of a `ServerPlayer` that a mod can cause ends in one of two methods. Callers of `ServerGamePacketListenerImpl#teleport(DDDFF[,Set])`: `ServerPlayer#changeDimension` (same-level branch, two sites), `dismountTo`, `teleportTo(DDD)`, `teleportRelative`, `teleportTo(ServerLevel,..,Set,F,F)`, `teleportTo(ServerLevel,..,F,F)`, `stopSleepInBed`, `startRiding`, `PlayerList` (two sites: join and respawn), and the packet handler's own corrections.

| Path | NeoForge event (cancellable) | Funnels into | Paper event/cause on Paper | Eris today | Eris after this ADR |
|---|---|---|---|---|---|
| client movement packet | none | `handleMovePlayer`, `handleMoveVehicle` | `PlayerMoveEvent` | nothing | **move hook (D1)** |
| `/tp`, `/spreadplayers` | `EntityTeleportEvent.TeleportCommand`, `.SpreadPlayersCommand` (in the command) | `Entity#teleportTo(level,..)` then `ServerPlayer#teleportTo` then `connection.teleport` or `changeDimension` | `PlayerTeleportEvent` `COMMAND` [to verify the cause in Paper's `TeleportCommand`] | LOW listener, mod LOWEST can undo | cause recorded, **veto at the move site (D2)** |
| ender pearl | `EntityTeleportEvent.EnderPearl` | `changeDimension(DimensionTransition)` (also for the same dimension; `EntityTravelToDimensionEvent` fires first) | `ENDER_PEARL` | LOW listener | cause recorded, move-site veto |
| chorus fruit | `EntityTeleportEvent.ChorusFruit` | `LivingEntity#randomTeleport` then `teleportTo(DDD)` then `connection.teleport` | `CHORUS_FRUIT` | LOW listener | cause recorded, move-site veto |
| portals, end gateway, any cross-level move, mod "go to dimension" | `EntityTravelToDimensionEvent` (dimension only, fired at the head of `changeDimension`) | `ServerPlayer#changeDimension(DimensionTransition)` | `PlayerPortalEvent`, `PlayerTeleportEvent` `NETHER_PORTAL`/`END_PORTAL`/`END_GATEWAY`, `PlayerChangedWorldEvent` | none (deferred in `TeleportReason`) | **veto at `changeDimension` (D2)**; cause `UNKNOWN` until the portal slice |
| mod calls `player.teleportTo(...)`, `connection.teleport(...)`, `randomTeleport`, `dismountTo`, `teleportRelative` | none | `connection.teleport` / `changeDimension` | `PlayerTeleportEvent` `UNKNOWN` (no-cause overloads) | nothing | **veto at the move site (D2)**, `UNKNOWN` |
| bed exit, spectate, mounting | none | `connection.teleport` | `EXIT_BED`, `SPECTATE`, (`DISMOUNT`) | nothing | move-site veto, `UNKNOWN` (finer causes later) |
| vanilla corrections (moved wrongly, too fast, sleeping, accept-teleport) | none | `connection.teleport` | `UNKNOWN` `PlayerTeleportEvent` on Paper | nothing | **exempt** (D3) |
| join, respawn | none | `connection.teleport` (`PlayerList`) | join/respawn events | own hooks | **exempt** (D3) |
| raw `setPos`/`moveTo`/`absMoveTo`/`setPosRaw` by a mod | none | none | none on Paper either | nothing | **not gated**; backstop below |

## Options for enforcing plugin authority over mods

1. Register the bridge at NeoForge `LOWEST` and re-assert the cancel. Rejected: the order among `LOWEST` listeners is not controlled, a mod at `LOWEST` registered later still wins, and there is no event at all for most paths.
2. A second listener at `MONITOR` that re-cancels. Rejected: not specified to be able to cancel, and again no event for direct calls.
3. Decide at the move site, after every mod event has run, with MixinExtras wrappers, and store nothing on a NeoForge event (chosen). The plugin decision is the last thing that happens before the move; a mod has nothing to un-cancel.

## Decision

### D1. `PlayerMoveEvent`: hook site, gate and threshold

- **Site.** A new `ServerGamePacketListenerImplMoveMixin` (explicit `priority`, `require = 1`). In `handleMovePlayer`: `@Inject` with `cancellable = true` at the **second** `INVOKE ServerPlayer#absMoveTo(DDDFF)V` (`ordinal = 1`, `shift = AFTER`; ordinal 0 is the passenger branch) [verified in the merged jar: ordinal 1 sits after the teleport-back branches and before the `isAutoSpinAttack` / fall-damage tail]. Technique justification (ARCHITECTURE 8.3 order): no NeoForge event exists; MixinExtras `@WrapOperation` cannot return from the enclosing method, which a cancel must do to skip the tail exactly as Paper does, so `@Inject` is the last-resort tool and is allowed; no `@Redirect`/`@Overwrite`. `handleMoveVehicle` gets the same injection in slice 2 (same shape, thresholds [to verify]).
- **Per-connection state** as duck fields on the listener (`ErisMoveState`: `lastX/Y/Z`, `lastYaw/lastPitch`, `hasMoved`), touched **only while the hook is active**. A `TAIL` injection on `teleport(DDDFFSet)` resets them (the analogue of `internalTeleport`); `justTeleported` is **not** replicated (vanilla's `awaitingPositionFromClient` already discards stale packets; recorded difference).
- **Gate, in order:** (1) `if (!PlatformHooks.MOVE.active()) return;` one volatile read, nothing else, nothing allocated, no field touched; (2) server thread (already guaranteed after `ensureRunningOnSameThread`); (3) fake player skip (ADR-016/028 section 8); (4) `isImmobile` as Paper; (5) the threshold on primitives: `MoveThreshold.exceeds(lastX, lastY, lastZ, lastYaw, lastPitch, x, y, z, yaw, pitch)`, which is `dx*dx+dy*dy+dz*dz > 0.00390625 || Math.abs(dYaw)+Math.abs(dPitch) > 10.0f`, reading the packet's raw values (`hasPos`/`hasRot` fall back to the player's current values); (6) only now build the payload (two `LocationRecord`s and one `PlayerMove`). A sub-threshold packet therefore costs the volatile read plus a few field reads and allocates nothing.
- **Apply.** Cancelled: call vanilla `connection.teleport(from...)` under the exemption flag (D3) and `ci.cancel()`; `last` is reset by the TAIL injection. `to` changed (record `equals`, which is bit-exact like `Location#equals`): the binding requests a teleport with cause `PLUGIN` through `EntityBridge#teleport` (it fires `PlayerTeleportEvent` once, as Paper) and the injection cancels. Unchanged: the vanilla tail continues.
- **Mods.** No NeoForge event exists, so no mod can veto or un-veto a move packet; only a mod Mixin on the same method can interfere (F1/F2 fixture mod, ARCHITECTURE 8.3).

### D2. Plugin authority over every other move: two gates at the move site

Both gates are MixinExtras `@WrapMethod` on the outermost vanilla methods the paths in the table funnel into, with an explicit high `priority` so Eris is the outermost wrapper among mod Mixins [to verify the MixinExtras wrap order against `priority` with the fixture mod]. Each starts with `if (!PlatformHooks.TELEPORT.active() || !server.isSameThread() || exempt) return original.call(...)`.

- **G1: `ServerGamePacketListenerImpl#teleport(DDDFFSet)`** (the 5-argument overload delegates to it): all same-level moves. Computes the absolute destination (applying the relative set), builds `EntityTeleport` with the pending cause (default `UNKNOWN`, verified as Paper's default for no-cause callers) and fires the existing `EntityHooks.teleport()`. Cancelled: **do not call the original**, then resync (below). `to` changed: call the original with the plugin's coordinates and an empty relative set; a world change goes through `EntityBridge#teleport`.
- **G2: `ServerPlayer#changeDimension(DimensionTransition)`** (implemented as the `@WrapOperation` below, not as a `@WrapMethod`): all cross-level moves, and the pearl. Same payload from the transition (`newLevel`, `pos`, `yRot`, `xRot`). Cancelled: **return `null`**, exactly NeoForge's own cancel result of `onTravelToDimension` [verified in the `ServerPlayer.java.patch`], so every caller (vanilla pearl, portals, mods) already handles it. G2 runs outside NeoForge's `EntityTravelToDimensionEvent`, so a mod that cancelled it never reaches the plugin (mod veto stays sticky, below), and a mod can no longer be asked after the plugin has refused.
- **G2 as implemented (`onTravelToDimension` wrapper).** `onTravelToDimension` is the first statement of `changeDimension`, so a `@WrapMethod` would ask the plugin before NeoForge's `EntityTravelToDimensionEvent` and a mod-cancelled travel would reach it. G2 is therefore a `@WrapOperation` on that call: it runs the event first, returns false (NeoForge's own cancel, so `changeDimension` returns null) when a mod cancelled it without asking the plugin, and otherwise asks the plugin and returns false on a cancel. The same-level `connection.teleport` inside the method is exempted by a `@WrapOperation` with `require = 2` on its two call sites, which covers exactly those calls: a teleport a mod raises elsewhere in the method (a `PlayerChangedDimensionEvent` listener) is still gated. Caveats, all accepted: (1) a plugin-changed `to` is applied by an own `teleportTo`, so `changeDimension` returns null although the player moved (a vanilla pearl treats that as a failure); (2) the original `postDimensionTransition` callback is dropped on that path; (3) the mod's travel event fires twice on that path, once for the original call and once for the relocation; (4) a vetoed pearl still applies its fall damage and consumes itself, unlike Paper, because the pearl does that after `changeDimension` returns. G1 and G2 allocate an `Operation` per call; teleports are rare, so this is accepted (the per-packet move hook uses a plain `@Inject` whose handler is an inlinable shell, see the allocation test).
- **Chorus fruit.** `LivingEntity#randomTeleport` teleports to a trial spot and, on a collision, back to the origin. Paper reverts without an event, so the gate lets the teleport that restores the position recorded with the CHORUS_FRUIT cause through (same player, same tick).
- **No double fire.** While G2 runs the original, a main-thread depth counter marks the move as decided so the same-level `connection.teleport` inside `changeDimension` does not fire G1 again.
- **Cause.** The existing LOW `EntityTeleportEvent` listener, for a `ServerPlayer`, stops firing the hook and only records the pending cause (`COMMAND`, `ENDER_PEARL`, `CHORUS_FRUIT`; consumed and cleared by G1/G2 for that player on the same tick). This removes the double fire and removes the "LOWEST mod can undo" window for players. For a **mod-cancelled** event the listener keeps the ADR-028 relay of a vetoed payload. Non-player entities are unchanged (ADR-028 rules still apply to them).
- **When a mod un-cancels after the plugin.** Impossible by construction: the plugin decision is taken after every NeoForge event of that move has finished and is applied by not running the move, not by flagging an event. A mod listener that runs later sees nothing to change.
- **Symmetry.** A mod's cancel stays sticky (ADR-028 section 2): a cancelled NeoForge event never reaches G1/G2, and a plugin cannot force a teleport a mod denied. This is not Arclight-style both-ways copying; only "a `LOWEST` mod may undo a plugin cancel" (ADR-028 section 3) and "plugin priority never outranks a mod" (section 4) are reversed, and only for player movement.
- **Safe failure** (a vetoed mod teleport): the player stays where the server has it; no exception reaches the mod (G1 returns normally, G2 returns `null`); a `ClientboundPlayerPositionPacket` for the current position is sent through vanilla `teleport` under the exemption flag, so a client that predicted the move is corrected; nothing is logged above DEBUG except one INFO per mod class on first veto. Side effects the caller did before calling (consumed item, cooldown, sound) are not rolled back; the same holds on every hybrid. A caller that ignores `null`/returns success sees a vetoed move as a no-op.
- **Plugin vs mod outcome** is documented once: the plugin wins on movement, the mod wins on everything else (ADR-028).

### D3. Exemptions (stability)

The gate never fires, and never honours a cancel, for: the packet handlers' own corrections (moved wrongly, moved too quickly, sleeping, accept-teleport) via a depth counter set by an `@WrapMethod` on `handleMovePlayer`/`handleMoveVehicle` only while a hook is active; `PlayerList` join and respawn (their own hooks); Eris's own resync and move-cancel teleports; bridge-requested teleports (the existing `suppressed` counter); fake players. **Recorded difference from Paper:** Paper fires `PlayerTeleportEvent` (`UNKNOWN`) for vanilla's rubber-band corrections; Eris does not, so a plugin cannot veto an anti-cheat correction of the vanilla game.

### D4. Backstop for ungated moves

A mod that moves a player with raw `setPos`/`moveTo`/`absMoveTo` is not caught at the move (as on Paper). The next movement packet differs from `last`, so the `PlayerMoveEvent` fires with the jump as `from -> to` and a region plugin pushes the player back. A GameTest proves it.

### D5. Contract (`bridge-api`, no Minecraft types)

```java
/** A player's position or look changed by a movement packet, fired on the main thread before the move is committed. */
public final class PlayerMove {
    public PlayerMove(PlayerBridge player, LocationRecord from, LocationRecord to);
    public PlayerBridge player();
    public LocationRecord from();                 // the last position the hook reported
    public LocationRecord to();                   // the packet position, same world as from
    public void to(LocationRecord to);            // requireNonNull; a different record makes the platform teleport (cause PLUGIN)
    public boolean cancelled();
    public void cancelled(boolean cancelled);     // true: the player is put back at from()
}

public interface PlayerHooks {
    @AnyThread HookPoint<PlayerMove> move();      // new; main thread
}

/** Paper's movement threshold, the single definition the platform and the benchmarks share. */
public final class MoveThreshold {
    public static final double DISTANCE_SQUARED = 0.00390625;   // 1/256
    public static final float ROTATION_DEGREES = 10.0f;
    public static boolean exceeds(double lastX, double lastY, double lastZ, float lastYaw, float lastPitch,
                                  double x, double y, double z, float yaw, float pitch);   // pure, allocation-free
}
```

`PlayerMove` does not implement `Vetoable`: there is no mod veto to relay (no NeoForge event; ADR-028 row 14 pattern). `EntityHooks.teleport()` and `EntityTeleport` are unchanged in shape; their Javadoc states that for players the hook fires at the move site after all mods (this ADR). Threading: payload and handlers are `@MainThread`; `HookPoint` methods stay `@AnyThread`. `MoveThreshold` lives in `bridge-api` (one definition, version-neutral, pure primitives, not duplicated logic) so JMH, which imports no Minecraft, measures the real function; if Paper changes the thresholds in another version it is split then, not before (ADR-005).

### D6. Paper binding

`PlayerMove` maps to `PlayerMoveEvent(player, from, to)` posted on the `EventBus`; `to` is read back after the post; `cancelled` is `event.isCancelled()`. The hook is subscribed only while a plugin listens to `PlayerMoveEvent` (`FiredEvents` entry), so the platform gate stays off otherwise. `PlayerTeleportEvent` for G1/G2 reuses `onEntityTeleport` (players already map to it).

## Performance budget (a per-player, per-packet path)

Targets, proposed here and to be confirmed or tightened by the first JMH run (`:benchmarks:jmh -Pjmh.include=MoveHook`, `-prof gc`; ns/op is on the benchmark machine and compared against an empty-method baseline, not an absolute):

| Case | Budget | Allocation |
|---|---|---|
| No plugin / hook inactive (one volatile read) | <= 3 ns over baseline | 0 B/op, enforced by `:benchmarks:allocationGate` |
| Subscriber present, packet below threshold | <= 15 ns | 0 B/op, enforced by the allocation gate |
| Subscriber present, above threshold, one no-op handler | <= 300 ns | <= 200 B/op (payload plus two records, comparable to Paper's three `Location`s plus event) |
| Teleport gates G1/G2 inactive | <= 3 ns | 0 B/op |

### Measured (stability track)

`MoveHookBenchmark`, JMH 1.37 with `-prof gc`, 3 forks x (5 warm-up + 8 measured) 1 s iterations, AMD Ryzen 7 7800X3D, Java 21; score and the 99.9% confidence half-width over the 24 samples. The hook cost is the difference to the baseline row (the same host method without the injection).

| Case | Baseline | With hook | Cost over baseline | Allocation | Budget |
|---|---|---|---|---|---|
| Hook inactive | 1.599 +- 0.171 ns | 1.965 +- 0.168 ns | +0.37 ns | 0.00002 B/op | <= 3 ns, 0 B: met |
| Subscriber, below threshold | 1.599 ns | 5.488 +- 0.266 ns | +3.9 ns | 0.0001 B/op | <= 15 ns, 0 B: met |
| Above threshold, one handler that keeps the payload | 1.599 ns | 23.340 +- 2.108 ns | +21.7 ns | 128 B/op | <= 300 ns, <= 200 B: met |
| Teleport gate (G1/G2) inactive | 2.651 +- 0.059 ns | 2.617 +- 0.039 ns | -0.03 ns (noise) | 0.00002 B/op | <= 3 ns, 0 B: met |

(Second run, after the fix below; the first run read +1.35 ns, +4.3 ns, 152 B/op and +0.26 ns on a busier machine, same conclusions.)

**Finding fixed by this track: the slow path must not receive the `CallbackInfo`.** `eris$moveSlow` is 349 bytes and C2 never inlines it, so passing it the `CallbackInfo` made the object escape on every call once the hook was active: 24 B per packet with a subscriber and the packet below the threshold (budget: 0 B). It showed as `IdlePathsAllocationTest` failing with `[24.0 x 5]` in a unit-test JVM, where the replica's smaller slow path ("too big" in the C2 inlining log at that call frequency) was not inlined either; the JMH run had hidden it because its hotter profile inlined the 186-byte replica. The Mixin now has `eris$moveSlow(packet)` return whether to cancel and the shell calls `ci.cancel()` itself, so only the rarely taken branch touches the object; the replica has the same shape and `@CompilerControl(DONT_INLINE)`. Not covered: a veto that is taken often enough to be in C2's profile keeps `cancel()` out of line and brings the 24 B back until recompilation; the other cancellable shells (`eris$hidden`, `eris$click`, held slot, sign, creative) pass `ci` to their slow paths the same way and pay 24 B per call only while a plugin makes them active.

The above-threshold handler stores the payload in a field. A handler that discards it lets C2 delete the allocation (11 ns, 0 B/op), which is not what the binding does (it hands the payload to the event bus), so that variant is not the budget case. The inactive and below-threshold rows are in `:benchmarks:allocationGate` and `IdlePathsAllocationTest`.

The benchmark replicates the generated shape (`CallbackInfo` field for field, a shell that reads a volatile switch, an `Operation` lambda for the `@WrapMethod`), checked against the class the Mixin processor exported for 21.1.268 (`-Dmixin.debug.export=true`). It proves the shape is free; it cannot prove escape analysis succeeds inside the 1486-byte `handleMovePlayer`, so the same question was measured in place with `./gradlew :versions:mc-1.21.1:platform:runAllocationGameTestServer` (`NoPluginAllocationGameTests`, its own namespace so it runs alone in a fresh JVM and a fresh world; `ERIS-ALLOC-CALL` is the allocation of each single call, 100 000 calls, mode; the comparison run leaves the Mixins out with `-Peris.gametest.skipMixins`). Six pairs, alternating order, in that run:

- `AbstractContainerMenu#clicked`: 56 B/call with and without the Mixin in 6 of 6 pairs.
- `ChunkMap$TrackedEntity#updatePlayer`: 416 B/call without in 6 of 6 and with in 5 of 6; the sixth "with" run read 392 (vanilla's own allocation also moves in 24 B steps with the JIT's decisions). Never above the vanilla figure.
- `handleMovePlayer`: 3.9 to 4.4 KB per call, bimodal (about 3.9 KB or 4.3 KB) with or without the Mixin (with: 3880, 3912, 4248, 4248, 4344, 4376; without: 3880, 3880, 3912, 4296, 4344, 4360). A 24 B `CallbackInfo` is not resolvable by counting bytes, so two other observations settle it. (1) C2's inlining log: in the tier-4 compile `CallbackInfo::<init>` and the shell `handler$...$eris$move` are inlined, the shell is reduced to the `PlatformHooks$Hook::active` read and `eris$moveSlow` does not appear (never taken, pruned). (2) JFR allocation samples (`jdk.ObjectAllocationSample`, throttle off, stack traces), four runs: of 479 to 1081 samples with `handleMovePlayer` in the stack per run, the `CallbackInfo` ones are 5 in total, all among the first 30 samples of a run (the interpreter and C1 phase, before C2), and none in the 3 300 or so samples after it. At 24 B in about 4 KB a per-call allocation would have been about 20 samples.

Two cautions that belong with these numbers.

- **Measure in a clean JVM.** In the shared GameTest JVM the same `updatePlayer` read 440 B/call (one `CallbackInfo` more) in every run after the first on a reused world, with the Mixin and not without it. The reason is not the Mixin: a hide test of another batch installs the tracker handler for the rest of the JVM, so the slow path `eris$hiddenSlow` is hot, C2 compiles `updatePlayer` with it inlined, and the `CallbackInfo` then escapes into the non-inlined `cancel()` and is allocated on every call even after the handler is cleared (the inlining log of that run shows `Visibility::hidden` inlined with a 15 020-call profile). A server without plugins never installs a handler, so it never pays this; a server whose plugin hid a player and later unloaded does pay 24 B per `updatePlayer` call until the method is recompiled. This is a property of Mixin's cancellable `@Inject`, not a defect of the shell, and it is the reason the measurement has its own JVM.
- Do not compare runs on a world that earlier runs used: the vanilla `handleMovePlayer` figure grew from 6.2 KB to 9.6 KB over ten runs on one world directory, with or without the Mixin.

The `benchmarks` module imports no Minecraft: it exercises `SimpleHookPoint`, `MoveThreshold` and payload construction from primitives; the Mixin itself is measured by the stability track with the ATM10 pack (tick time with 0, 1 and 50 simulated movers against official NeoForge). The allocation gate gains the two idle cases. A regression above 2x the first accepted baseline blocks the merge.

## Consequences

- Region plugins get Paper's `PlayerMoveEvent` with Paper's thresholds; no plugin means the hook is inactive and the packet path costs one volatile read.
- Plugins can veto any mod-caused player teleport or dimension change, with a safe failure; mods that bypass `teleport`/`changeDimension` with raw position writes are caught on the next packet.
- For players the LOW `EntityTeleportEvent` bridge no longer decides; existing GameTests (`VetoGameTests`, `WorldBridgeGameTests`) are updated for the new site. Non-player entities keep ADR-028.
- Known differences from Paper: vanilla corrections are not teleport events; `justTeleported` is not replicated; portal/exit-bed/spectate/dismount causes and `PlayerPortalEvent` arrive later (cause `UNKNOWN` until then); `VehicleMoveEvent`, `PlayerJumpEvent` and `PlayerFailMoveEvent` are not bridged.
- `docs/ARCHITECTURE.md` 9.4 and ADR-028 carry the "movement domain: plugin veto wins, see ADR-030" exception.

## Open questions for the owner (defaults applied)

1. Portal and gateway causes: until the portal slice, a vetoed portal reports `UNKNOWN` and fires no `PlayerPortalEvent`. WorldGuard's entry flags do not need the cause [to verify]; the veto itself works now. The portal slice is designed in ADR-064 section 1.
2. Corrections exempt from the veto (D3): **decided by owner 2026-12-21: corrections stay exempt** (anti-cheat stability over Paper parity); Accepted.
3. `handleMoveVehicle` is slice 2, after the WorldGuard entry/greeting test passes on foot. **Built 2026-12-27** (ADR-062 V4): the same threshold and last position, at the chunk tracking call after the vehicle position was accepted.

## Tracks

1. **bridge-api (architect review first):** `PlayerMove`, `PlayerHooks#move`, `MoveThreshold` plus unit tests (threshold boundary values, `to` null rejection), Javadoc on `EntityTeleport`.
2. **Platform (`neoforge-platform-engineer`):** `ServerGamePacketListenerImplMoveMixin` (move inject, state reset, correction-depth wrap), G1 and G2 wrappers, `ErisPlayerHooks#move` with `ActivatingHookPoint` and `PlatformHooks.MOVE`/`TELEPORT`, cause recording in `ErisEntityHooks`, resync. GameTests: Mixins applied (`require = 1`); inactive path moves the player as vanilla; below threshold fires nothing; above threshold fires once with Paper's `from`/`to`; cancel returns the player and fires no teleport event; changed `to` teleports with `PLUGIN`; vetoed `/tp`, ender pearl, chorus fruit, a fixture mod calling `teleportTo`/`changeDimension`/`connection.teleport`, a `LOWEST` mod trying to un-cancel (no effect), a mod-cancelled teleport staying cancelled whatever the plugin does, no double fire for a cross-level move, the vanilla correction not vetoable, join/respawn not gated, a raw `setPos` caught on the next packet (D4), off-thread caller passes through with one WARN.
3. **Paper (`paper-plugin-engineer`):** `PlayerMoveEvent` mapping, `FiredEvents`, `FakeBridge` tests (cancel, `to` rewrite, world change, `ignoreCancelled`, handler exception isolated).
4. **Stability (`stability-perf-engineer`):** `MoveHookBenchmark`, allocation-gate entries, no-plugin parity (movement packet handling and tick cost equal to official NeoForge), and a differential step in the WorldGuard test: entry denied by a region flag (the player is pushed back and a mod teleport into the region is refused), greeting and farewell messages on crossing.
