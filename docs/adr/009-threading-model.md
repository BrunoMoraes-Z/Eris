# ADR-009: Threading model for the bridge and the Paper binding

- Status: accepted (contract in `bridge-api`; items marked [inferred] are verified when the platform track implements them)
- Date: 2026-12-19
- Relates to: ADR-008 (hybrid events), ADR-012 (CraftBukkit facade), ARCHITECTURE section 9.2 and 9.3, roadmap M2 and N1

## Context

Bukkit plugins assume the server thread owns the world and that most API calls are legal only there, yet plugins do call the API from async tasks and chat threads, and Paper tolerates some of it. NeoForge mods tick on the server thread too, and some run helper threads (chunk workers, networking). Eris must (1) never let a plugin corrupt mod or vanilla state (priority: mod stability), (2) not break plugins that work on Paper, (3) never block the server thread for chunk work, and (4) cost nothing when no plugin is loaded.

### What Paper does (read at the source)

Evidence tags: **[verified 1.21.1]** read in Paper commit `35d43942e2bcdb0222e75c0f4cf5cb6236ab5f02` (`mcVersion=1.21.1`, patches under `patches/server`); **[verified 1.21.4]** read in the tree of tag `1.21.4` (the chunk system is rewritten there, so 1.21.1 internals differ). The 1.21.4 reads are pinned to tag `1.21.4` (object `70fe69cc213ba06d1575e683ecc452d70fedbb27`), not to the moving `ver/1.21.4` branch; re-resolve the SHA when citing again; **[inferred]** not re-read.

1. `org.spigotmc.AsyncCatcher.catchOp(reason)` throws `IllegalStateException("Asynchronous " + reason + "!")` when the caller is not the server thread, after logging an ERROR with the stack **[verified 1.21.1, `Improve-and-expand-AsyncCatcher.patch`]**. On 1.21.4 the test is `TickThread.isTickThread()` instead **[verified 1.21.4]**.
2. The guarded operations are a closed list of reasons, not "everything": `teleport` (`ServerGamePacketListenerImpl.internalTeleport`), `Entity add`, `Entity add by UUID`, `Entity remove`, `Entity move`, `Entity start/stop ticking`, `Entity start/stop tracking`, `Update chunk status`, entity chunk save/load/unload/manager tick, `effect add`, `play sound` **[verified 1.21.1]**; plus `chunk load`, `chunk unload`, `world save`, `getNearbyEntities`, `player kick`, `accessing sent chunks` **[verified 1.21.4; the Spigot ones are inherited by 1.21.1, inferred]**.
3. Plain getters and many setters are **not** guarded: `getChunkAt(x, z)`, `isChunkLoaded`, `getLoadedChunks`, `getEntities` and the entity reads in `CraftEntity`/`CraftWorld` carry no check **[verified 1.21.4, `CraftWorld`, `CraftEntity`]**. They are racy but do not throw; plugins rely on that (async tasks that read a player's location or health).
4. `PluginManager#callEvent` throws `IllegalStateException(name + " may only be triggered synchronously.")` for a synchronous event fired off the main thread, and the reverse for asynchronous events fired on the main thread **[verified 1.21.4, `PaperEventManager`]**. So every Bukkit event Eris fires inherits the rule, which already guards `PlayerTeleportEvent` and friends.
5. `CraftEntity#teleport` fires `EntityTeleportEvent` (and `PlayerTeleportEvent` for players), then moves; cross-world moves go through the game's teleport path **[verified 1.21.4]**.
6. `Entity#teleportAsync(location, cause, flags)` clones the location, asks the chunk system to load the destination area asynchronously (`loadChunksForMoveAsync`), then **on the main thread** adds a `POST_TELEPORT` ticket for the loaded chunks and calls `teleport(...)`, completing the future with its result; failures complete exceptionally after logging **[verified 1.21.1, `More-Teleport-API.patch`; same shape on 1.21.4]**.
7. `World#getChunkAtAsync(x, z, gen, urgent, cb)` schedules a load with priority `HIGHER` when urgent and calls back with the `Chunk` (or `null`); `getChunksAtAsync` loads a rectangle and calls back once **[verified 1.21.4; 1.21.1 API is the same, the Moonrise internals are 1.21.4-only]**. The callback thread is the server thread **[inferred; confirm against the 1.21.1 `Rewrite-chunk-system.patch`]**.

### What the NeoForge 21.1.268 chunk code allows (read in the decompiled game, local `sourcesAndCompiledWithNeoForge`)

- `ServerChunkCache#getChunkFuture(x, z, status, create)` **blocks the server thread** when called on it (`mainThreadProcessor.managedBlock(future::isDone)`). Called from any other thread it returns without blocking: it posts `getChunkFutureMainThread` to the main-thread executor and chains the holder's future; the future completes on whatever thread finishes the chunk, **not** necessarily the server thread. The non-blocking main-thread variant is private.
- With `create == true` it adds a `TicketType.UNKNOWN` ticket at the level of the requested status and generates the chunk if absent. There is no "load only if it exists on disk" mode in this call.
- `ServerPlayer#teleportTo(ServerLevel, ...)` in the same level goes through `connection.teleport`; across levels through `changeDimension`, which fires `EntityTravelToDimensionEvent` (cancellable) and then `PlayerChangedDimensionEvent`. `PlayerList#respawn` fires `PlayerRespawnPositionEvent` (mutable, before the new `ServerPlayer` is built) and then `PlayerRespawnEvent` (post).
- `LevelEvent.Load` and `Unload` are not cancellable; `EntityJoinLevelEvent` carries `loadedFromDisk` and is cancellable; `EntityTeleportEvent` subclasses (command, spread players, ender pearl, chorus fruit, ender entity) are cancellable.

## Options

1. **Throw like Paper everywhere**: simple, but a bridge method marked main-thread-only would throw for reads Paper tolerates, breaking async plugins.
2. **Queue everything to the next tick** (the ADR-008 command model): keeps plugins alive, but cannot give return values (teleport's boolean, health) and hides ordering bugs; mutations would apply a tick late and out of order.
3. **Block the calling thread until the server thread serves the call**: deadlocks when the server thread waits on the caller (Bukkit `callSyncMethod` patterns, shutdown); rejected.
4. **Paper's rule, made explicit per method (chosen)**: reads that Paper tolerates become `@AnyThread` racy snapshots; operations Paper guards, and every state mutation, are `@MainThread`; violations throw Paper's exact exception; only void, registration-like calls that already have a queue are queued.

## Decision

1. **Annotation semantics** (`bridge-api`, checked by `ThreadContractTest`, which now discovers every interface in the package (from the class directory or from the jar) so a new bridge type cannot skip the check):
   - `@AnyThread` on a method that reads state: a *racy snapshot*. It never throws, never blocks, may be one tick stale, may see a torn pair of fields (for example x and z from different ticks). The implementation may touch only fields the game itself reads off the server thread, or a mirror the platform keeps (copy-on-write or volatile). Identity facts (UUIDs, keys, names, seed, height limits) are immutable and exact.
   - `@AnyThread` on a method that starts asynchronous work (`WorldBridge#chunkAsync`, `EntityBridge#teleportAsync`): it hops to the server thread itself and the future completes on the server thread (decision 4).
   - `@MainThread` on every mutation, on `nativeHandle()` and on the synchronous chunk load. Collection reads that Paper does not guard are `@AnyThread` (mirror, see decision 2). A test fails if a `set*`, `remove` or `kick` method lacks `@MainThread`, and if the unguarded collection reads lose `@AnyThread`.
2. **Violation policy**. A call that breaks a `@MainThread` contract is a programming error and is handled in two layers:
   - The **Paper binding** is the first line, with three classes of Bukkit method:
     1. **Guarded by Paper** (`catchOp(reason)`: teleport, entity add/remove/move, effect add, play sound, chunk load/unload, world save, player kick, accessing sent chunks, `getNearbyEntities`): the binding throws `IllegalStateException("Asynchronous " + reason + "!")` with Paper's reason text, so plugin `try`/`catch` and tests match Paper. `getNearbyEntities` is guarded on 1.21.4 [verified 1.21.4, `CraftWorld`, `CraftEntity`]; on 1.21.1 it is a Spigot/CraftBukkit method that the Paper patch set does not touch, so it is [inferred] to be guarded there as well. Eris throws for it until verified otherwise.
     2. **Reads Paper does not guard**: never throw. A read with an `@AnyThread` bridge method calls it. A collection read (`World#getEntities`, `getLivingEntities`, `getPlayers`, `getLoadedChunks`, `Chunk#getEntities`, `Entity#getPassengers`) is also `@AnyThread` in the bridge and is served off-thread from a **copy-on-write mirror**: a snapshot list the platform rebuilds on the server thread at the end of each tick, but only while an off-thread caller has asked within the last N ticks (demand-driven, so a server whose plugins never read from async threads pays nothing, and a pack with many entities pays one list copy per tick only for the worlds being read). On the server thread the read goes straight to the game. The first off-thread call of a plugin and method logs one WARN naming the plugin, the method and the call site; it is a racy best-effort snapshot, may be one tick stale and may contain entities already removed. Paper itself races here.
     3. **Unguarded mutations off-thread** (for example `setHealth`, `setVelocity`, `setGameMode`, `setFlying` from an async task): a **void** setter is queued to the next tick through `MainQueue`, with one WARN per plugin and method; Paper races, Eris applies it once on the server thread. Ordering is only guaranteed relative to other queued calls: a later `@AnyThread` read in the same async task can still return the old value, because the write has not run yet. A setter whose Paper counterpart is guarded (`teleport`, `effect add`, `kick`, entity add/remove) never queues: it throws like Paper. A call that returns a value is never queued; it throws.
   - The **platform** is the second line: every `@MainThread` mutator of a bridge starts with one `server.isSameThread()` check and throws `IllegalStateException("Asynchronous <operation>!")` if it fails, so a binding bug cannot reach mod state. The check is a thread-identity compare, not a lock.
   - Events inherit Paper's rule (fact 4) because the binding fires them through `callEvent`.
3. **No blocking, ever**: the platform never blocks the server thread waiting for another thread (chunk loads, futures) and never blocks a caller thread waiting for the server thread. `Future#get`/`join` do not appear in `platform`; a review rule.
4. **Asynchronous chunk loading** maps onto public vanilla API only (no Moonrise/C2ME internals, which other mods may replace):
   - `WorldBridge#chunkAsync(x, z, generate, urgent)` is callable from any thread. If the caller is the server thread, the platform submits the work to a small platform pool so that `getChunkFuture` takes its non-blocking off-thread branch (on the server thread it would block through `managedBlock`). The submitted work calls `ServerChunkCache#getChunkFuture(x, z, ChunkStatus.FULL, true)`, which adds a vanilla ticket and returns a future; the platform completes the bridge future with `thenApplyAsync(..., server)` so every completion stage runs **on the server thread**. [inferred, verify at implementation: `server` as the `Executor` completes on the next server-thread task slot, not in the middle of another task.]
   - `generate == false`: the vanilla call always generates, so the platform first asks the chunk storage whether the chunk exists on disk (an asynchronous read through `ChunkMap`/`IOWorker`), and completes empty without creating a holder when it does not. [inferred; `mc-internals-investigator` verifies the public read path before the platform track starts.]
   - `urgent` has no vanilla equivalent in 1.21.1; it is accepted and ignored by the platform unless a priority hook exists (the contract keeps the parameter so Paper's signature maps one to one).
   - Lifetime: the chunk is loaded while the completion stages run. The vanilla ticket expires on its own after its timeout, exactly like Paper's async load. A plugin that needs the chunk to stay uses `loadChunk`/plugin tickets (deferred, see roadmap M2).
   - The future never completes exceptionally and never hangs: it completes empty when the world unloads, the server stops, or the chunk status is `UNLOADED`. The platform registers pending futures per world and drains them on `LevelEvent.Unload` and on server stop.
5. **`teleportAsync`** is `chunkAsync` (urgent for players) on the destination chunk, then on the server thread `teleport(request)`, completing with its boolean. It is the Paper algorithm without `loadChunksForMoveAsync`, which vanilla lacks; the destination's chunk is enough because vanilla's own teleport loads the neighbours as it always did (same behaviour as official NeoForge, no new blocking). Vanilla's `teleportTo` still loads the chunks it needs synchronously; that is vanilla's cost, unchanged.
6. **Teleport and double events**. `EntityBridge#teleport` only moves; the binding fires `PlayerTeleportEvent`/`EntityTeleportEvent` first and passes the final destination. The `EntityHooks#teleport` hook fires only for game-originated moves (NeoForge `EntityTeleportEvent` subclasses). The platform sets a main-thread flag around `teleport(...)` so that any hook or NeoForge event the vanilla path posts while it runs is not forwarded to plugins a second time. [inferred: `teleportTo` posts no `EntityTeleportEvent` itself, so the flag is defensive; the cross-level path posts `PlayerChangedDimensionEvent`, which is wanted and forwarded.]
7. **Hooks from foreign threads**. Every hook fires on the server thread (ADR-008). A platform listener that is invoked off the server thread (a mod firing a NeoForge event from a worker) does not fire a cancellable or outcome-bearing hook (it would race the game); it drops it, counts it, and logs one WARN per event class and mod when it can name the mod. For a notification-only hook (`WorldLoad`, `WorldUnload`, `PlayerChangedWorld`, `EntityDeath`) it re-posts the notification to the server thread with `server.execute`. Which events actually arrive off-thread is verified per hook by the platform track.
8. **Identity across threads**: a bridge object holds a UUID or key and resolves the live game object per call, so a bridge object may be passed between threads freely; only the calls obey the contract. `nativeHandle()` is `@MainThread` on every bridge (`PlayerBridge`, `EntityBridge`, `WorldBridge`, `ChunkBridge`) and returns `null` when the object is gone (convention shared with the CraftBukkit facade, ADR-012: `CraftWorld#getHandle()` is `(ServerLevel) world.nativeHandle()`, `CraftEntity#getHandle()` likewise, resolved on every call, never cached).

## Consequences

- Plugins that read state from async tasks keep working through the `@AnyThread` set; the set is the compatibility surface and is documented per method.
- Plugins that mutate from async tasks get Paper's exception where Paper throws and a one-WARN queued write where Paper races. A plugin that depended on the race to corrupt data loses that behaviour by design.
- The platform's thread guard costs one comparison per mutation; the hooks stay a volatile read when idle.
- Every `@AnyThread` read in the platform must be reviewed against the game class it touches. Open verification: `SynchedEntityData` (health, custom name, flags) and food data may take a lock or race; if a read is not safe, the platform serves it from a mirror updated on the server tick, and the annotation stays.
- The queue-void-setters rule extends the existing `MainQueue` (M1) to the Paper binding's entity and world setters.
- Not in this ADR: Folia-style regions (`RegionScheduler`, `EntityScheduler`) stay out; the schedulers run on the main thread (roadmap M0 notes).

## Decisions taken by the user (2026-12-19)

World base name (`level-name`, as Paper), the collision rule for dimension names (`namespace_path`, persisted table, hash suffix), `World#getEnvironment` for mod dimensions (from the `effects` key) and the world UID source (`uid.dat`, as Paper): accepted, recorded in ADR-015 Amendment A. They do not change the thread contract.

## Blocker for closing M2 (resolved by the platform track, 2026-12-19)

Resolution, verified in the game and by `generateFalseFindsChunksOnDisk`: `ServerChunkCache.chunkMap.chunkScanner().scanChunk(pos, new CollectFields(new FieldSelector(StringTag.TYPE, "Status")))` reads only the `Status` field through the IO worker, which also consults writes not yet flushed (`IOWorker.scanChunk` checks `pendingWrites` like `loadAsync`). The chunk "exists" only when the persisted status is `minecraft:full`, which is Paper's rule (`CraftWorld#isChunkGenerated` compares the persisted status with FULL **[verified 1.21.4]**); a proto-chunk on disk would be finished by generation, so it counts as absent. Otherwise nothing is created. Two corrections to decision 4 found on the way: vanilla's `UNKNOWN` ticket lasts one tick, so an asynchronous load across ticks fails as "unloaded" unless the platform holds its own ticket for the duration (`ASYNC_LOADING`), and `getChunkNow` still answers null for a chunk whose future just completed (the visible chunk map is promoted at the next tick), so the completion uses the future's own value.

Original text of the blocker, kept for the record: the read path for "does this chunk exist on disk" used by `chunkAsync(..., generate=false)` (and `World#loadChunk(x, z, false)`) must be verified and implemented before M2 can close: vanilla `getChunkFuture(..., true)` always generates, so without it `generate=false` would create chunks Paper would not.

## Needs verification before the platform track

1. The 1.21.1 chunk callback thread for `getChunkAtAsync` (fact 7).
2. The public read path for "does this chunk exist on disk" without creating it (**blocks closing M2**).
3. Which NeoForge events can post off the server thread in 21.1.268 (`EntityJoinLevelEvent` on chunk load, `LevelEvent.Load` for runtime dimensions).
4. `SynchedEntityData` and `FoodData` thread-safety for the `@AnyThread` reads.
5. Behaviour of mods that replace the chunk system (C2ME, Moonrise ports) with the `getChunkFuture` approach in a test with such a mod.

### Verification results (platform track, 2026-12-19)

1. Completion thread: stages run on the server thread through `whenCompleteAsync(..., server)`; `chunkLoadsSyncAndAsyncWithoutBlocking` asserts it. `BlockableEventLoop.execute` runs inline on the calling thread when the server is stopped, so the platform drains pending futures on `ServerStoppingEvent`, on `LevelEvent.Unload` and on close, and re-checks `isSameThread` in every completion.
2. The `generate=false` read path: resolved above.
3. Events off the server thread: none was observed in the GameTests; the guard (drop and count cancellable hooks, re-post notifications) is implemented and unobserved. Not verified against a mod that fires events from workers.
4. `SynchedEntityData` in 1.21.1 has no lock (array of items) and `FoodData` is plain fields, so the `@AnyThread` reads are racy but safe; `AttributeMap` (max health) is a hash map read without a lock, racy as well.
5. Mods that replace the chunk system: not tested.


## Amendment A: the pre-login hook is the one hook that does not fire on the server thread (2026-12-19, accepted by `eris-architect` with changes)

Decision 7 says every hook fires on the server thread. `PlayerHooks#preLogin()` is the single exception, on purpose, and **this exception cannot be extended to another hook without a further amendment** (`ThreadContractTest` keeps the set closed). Amendment F is such an amendment and adds `tabComplete`. Paper's `AsyncPlayerPreLoginEvent` runs off the server thread so that plugins (LuckPerms reads its database there) may block; observed on Paper build 133, it runs on the game's `User Authenticator` thread while `PlayerLoginEvent` runs on the server thread (`LoginDifferentialTest`, 0 differences).

- The platform wraps `ServerLoginPacketListenerImpl#startClientVerification`, which the game calls from the network thread (offline mode) or from its authenticator thread (online mode). With a subscriber it hands the continuation to a daemon pool (`Eris pre-login #n`). Neither the network thread nor the server thread ever waits. The game's own 600-tick `slow_login` timer is untouched and the continuation is skipped when the client already left.
- **The pool is bounded:** 8 threads (created on first use, idle threads time out) and a queue of 256 pending logins. A login that finds the queue full continues synchronously without the plugin hooks.
- **At shutdown** (bridge close) the pool is shut down with `shutdownNow`: logins still pending are dropped and their connections are closed by the server stopping; the threads are daemons, so they never keep the JVM alive.
- **Fail open skips only the plugin hooks.** If the hook machinery fails or the queue is full, the login continues as if no plugin listened; the vanilla ban, whitelist, IP-ban and player-limit checks still run.
- **With no login subscriber the vanilla flow is unchanged.** The hooks are subscribed lazily, only while a plugin listens to the matching Paper event; the verdict is deferred, the pool created and the kick wrapped only then. A plugin that does not listen leaves every vanilla path as it is.
- Handlers of this hook must not touch game state and run in the same failure boundary as every other handler; a plugin exception is isolated by the event bus. The happens-before edges that make the payload's plain fields safe are the executor submit (payload built before it) and the read of the outcome on the same thread after the handlers returned.
- `PlayerLogin` (main thread) carries the game's ban, whitelist and player-limit verdict as its initial result, so a plugin can override it as on Paper. While a login subscriber exists the platform skips the game's login-phase check and decides once, when the configuration phase ends. Vanilla's order (verdict first, then disconnecting an online session of the same profile) is kept: a connection the game would have refused never kicks an online player (`aRefusedJoinerNeverKicksTheOnlineSessionOfTheSameProfile`).

Amendment (M4 slice 2): an `@AnyThread` read of world state may take the hop to the server thread of ADR-022 (queued, a few per tick, no time limit since ADR-022 Amendment F) instead of reading directly; the annotation promises that any thread may call, not that the call never waits.


## Amendment B: item stack copies through the opaque handle are any-thread (2026-12-21, ruling of `eris-architect`, ADR-018 blocker B2)

Evidence: **[verified]** ProtocolLib 5.3.0 report in `docs/PLUGIN-ROADMAP.md` 5.3a (on the first inbound packet `PacketContainer` initialises on a Netty thread, `MinecraftGenerator.<clinit>` calls `CraftItemStack.asNMSCopy`, `McItems#nativeHandle` throws `IllegalStateException("Asynchronous item native copy!")`, the initialiser fails and Netty drops the client); with the guards removed the client joins. **[verified 1.21.1, per the N3-b report]** Paper's `asNMSCopy` and `asCraftMirror` carry no `AsyncCatcher` call, and they are not on the closed list of decision 2.

### Ruling

1. **Option (a), narrowed to three methods.** `ItemBridge#nativeHandle(ItemSnapshot)`, `#snapshotOfHandle(Object)` and `#applyToHandle(Object, ItemSnapshot)` are `@AnyThread` and the platform does not check the thread. They never throw a thread error. Decision 1's rule "`nativeHandle()` is `@MainThread` on every bridge" is about the **game-object** bridges (`PlayerBridge`, `EntityBridge`, `WorldBridge`, `ChunkBridge`), whose handles resolve a live object from a registry that only the main thread may read; the test `gameObjectHandlesAreMainThread` lists exactly those four and is unchanged. The item methods share the name but not the semantics: they convert between an immutable snapshot and a game stack object, they do not resolve a live game object by identity.
2. **Option (b) is rejected.** The platform cannot tell a detached stack from one held by a slot: `net.minecraft.world.item.ItemStack` has no owner pointer, and the facade's mirror is the same `CraftItemStack` shape in both cases. Worse, the case ProtocolLib exists for is a mirror of a stack **owned by a packet**, written from the Netty thread (`applyToHandle`); a "detached only" rule could not classify it and would break it. Option (c) is rejected: a plugin-specific exception is a second code path keyed on a name, and the same call happens from any plugin that converts items off-thread (async chat or economy plugins that build icons).
3. **Why this is safe enough for mod stability.** (i) `nativeHandle` builds a new object from an immutable snapshot; it reads only frozen registries (`BuiltInRegistries`, `server.registryAccess()`, frozen once the server runs, decision 1 and ADR-020) and shares no state, except that a snapshot's `OpaqueOrigin` holds a stack the binding itself copied. (ii) `snapshotOfHandle` reads one stack and copies it (`stack.copy()`); on a stack that no one else holds it is exact, on a stack in an inventory it is a racy read, which decision 1 already allows for `@AnyThread` reads and Paper allows here. It writes nothing. (iii) `applyToHandle` is the only mutation: it changes count and the component patch of the **given** stack. On a stack that a main-thread inventory also holds this races the main thread (the patch map is not concurrent); Paper has the same race, and the stack is reached only through an object the plugin already holds after an NMS or mirror call. It cannot reach a mod's state by itself: it never touches a world, an entity, a container or an event. The risk is the plugin's, the same class as raw NMS access under the grant (ADR-013).
4. **Mutations rule (decision 1) amended.** "Every state mutation is `@MainThread`" has one exception: the in-place write of a **caller-supplied** game stack object (`applyToHandle`). It mutates no state that the bridge or the platform owns. Every other `ItemBridge` method stays as it was: `newStack`, `parse`, `toSnbt`, `fromSnbt`, `sameItemAndComponents`, `createContainer`, `dropItem`, entity item reads and writes are `@MainThread` (they touch menus, entities or the codec's `TagParser`; Paper's equivalents in the facade are not reached from ProtocolLib's call-site list).
5. **No new warning.** Unlike decision 2 class 3 there is no one-WARN-per-plugin line: ProtocolLib would trigger it on every packet type, and the call is legal on Paper. The risk is documented in the grant log (ADR-013) only, which already says a granted plugin may touch game objects.
6. **Codec threading.** `ItemCodec` (platform) is documented "main thread only"; the three methods above now run off-thread, so the class must be safe for them: no mutable shared field, no `HashMap` on a static, and `ops()` reads `server.registryAccess()` only. The code is as of 2026-12-21 (`ItemCodec`, `McItems`); the platform engineer re-reads it for shared state and adds the multi-thread test below.

### Other off-thread paths on ProtocolLib's call-site list (ADR-018 / roadmap 5.3a)

Checked against `versions/mc-1.21.1/craftbukkit` and the platform:

| Path | Guarded today? | Ruling |
|---|---|---|
| `CraftItemStack.asNMSCopy`, `asBukkitCopy`, `asCraftMirror` get and set | yes, through the three methods above | lifted by this amendment |
| `CraftItemStack.asCraftMirror` itself, `asCraftCopy`, `copyNMSStack` | no (pure object creation or `ItemStack.copy`) | no change |
| `CraftMagicNumbers.getBlock/getMaterial`, `CraftBlockData.getState`, `CraftChatMessage.fromString`, `CraftPlayer#getHandle`, `CraftWorld#getHandle`, `CraftServer#getServer` | no guard found in `versions/mc-1.21.1/craftbukkit` (grep for `isSameThread`, `requireMainThread`, `MainThread` finds nothing there) | no change. `CraftPlayer#getHandle` and `CraftWorld#getHandle` resolve through a `@MainThread` `nativeHandle()` of decision 8; ProtocolLib calls them from Netty threads in `BukkitUnwrapper` and `BukkitConverters`. **Open, for N3-b to prove, not ruled here:** if either throws off-thread, it needs its own amendment, because there the guard protects a live-object lookup. |

The N3-b engineer reports whether the second row passes off-thread (a Netty-thread test that calls each member); a failure is a new blocker, not a licence to lift more guards.

### Exact change for the platform engineer

In `versions/mc-1.21.1/platform/src/main/java/dev/brms/eris/mc1211/platform/bridge/McItems.java`:

- Delete `bridge.requireMainThread("item native copy");` from `nativeHandle(ItemSnapshot)`, `bridge.requireMainThread("item snapshot");` from `snapshotOfHandle(Object)` and `bridge.requireMainThread("item native write");` from `applyToHandle(Object, ItemSnapshot)`. Nothing else in that file changes.
- In `ItemCodec`, change the class Javadoc "Main thread only: it reads the registries of the running server." to say that `toStack`, `toStackOnto` and `snapshot` may run on any thread (frozen registries only, no shared mutable state) and the remaining methods are main-thread.
- Tests: (1) a unit or GameTest that calls `nativeHandle`, `snapshotOfHandle` and `applyToHandle` from a non-server thread and asserts no exception and a correct round trip (custom name, enchantments, a component with no codec kept through the origin); (2) a concurrency smoke test that runs `nativeHandle` from several threads on distinct snapshots; (3) keep a test that the other `ItemBridge` methods still throw `Asynchronous ...!` off-thread.
- No change in `versions/mc-1.21.1/craftbukkit`.

`bridge-api` change made with this amendment: `ItemBridge#nativeHandle`, `#snapshotOfHandle` and `#applyToHandle` are `@AnyThread` with Javadoc stating the race; the class Javadoc names the exception. `ThreadContractTest` still passes (the item bridge is not in its handle list, and none of the three is a `set*`, `remove` or `kick`).

### Consequences

- ProtocolLib 5.3.0 enables and a client joins (to be proven by `ProtocolLibEnableTest` once re-enabled); no ProtocolLib-specific code exists.
- The thread guard on the item handle copies is gone for every plugin, as on Paper. A plugin that writes a stack in a slot from an async task races exactly as on Paper.
- Mod stability: no new access to world, entity or container state off-thread; the codec reads only frozen registries. With no plugins nothing calls these methods.

## Amendment C: the async pool when the server stops (2026-12-22, ruling of `eris-architect`)

### Context

The async pool is bounded while the server runs (half the processors, at least two threads, and a queue of 4096). Paper's pool has no limit (`CraftAsyncScheduler`: a `SynchronousQueue` and up to `Integer.MAX_VALUE` threads), so on Paper a submitted task is already running when the server stops, and `waitForAsyncTasksShutdown` waits up to 5 s for it. To lose no task, the first implementation (`Scheduler#startQueuedAsync`) resizes the pool to one thread per waiting task in one step, before the plugins are disabled.

Problems with that step:

- **It can skip every `onDisable`** (read in the code, not reproduced). When the system refuses a thread, for example under a container's process limit, the `OutOfMemoryError` leaves `ThreadPoolExecutor#setCorePoolSize` (JDK 21 source: `addWorker` has no catch). It leaves `PaperBinding#close` before `runtime.disableAll()`, and `PluginService` only logs it. No plugin then saves its data.
- **It is slow on the server thread.** Measured on the development machine (Windows, JDK 21): about 4 s to reach 4096 threads, 0.25 s to reach 256. The world is saved after this.
- **It is rarely needed.** Short tasks drain through a few threads faster than thousands of threads can be made.

### Options

1. Accept the one-step growth. Rejected for the reasons above.
2. A fixed cap at stop. Rejected: if the tasks holding the cap all block, the ones behind them are lost.
3. Virtual threads for the overflow. Rejected on Java 21: `synchronized` pins them (Decision, ARCHITECTURE 9.3).
4. **Growth in steps while tasks still wait. Chosen.**

### Ruling

The pool is bounded while the server runs. At stop:

1. Before the plugins are disabled, and while a submitted task still waits for a thread, the pool doubles every 50 ms, never beyond one thread per unfinished task. When nothing waits, this returns at once and adds no thread.
2. The step ends when the queue is empty, so every task starts while its plugin's classes can still load.
3. A thread that cannot be started never escapes this step. Catch the error, set the pool's core and maximum back to the threads it has, log one warning and go on draining with those.
4. The step takes at most 2 s, then `disableAll` runs in every case. The wait after it keeps the full 5 s of `SHUTDOWN_GRACE`, as Paper gives running tasks. The two waits together are at most 7 s.
5. Tasks still waiting after the step stay in the queue. `Scheduler#shutdown`, which calls `startQueuedAsync` a second time today, continues the same guarded growth inside its 5 s and has no growth code of its own, so the one-step resize is gone from both places. Any task that never started is counted and reported per plugin, next to the existing message for tasks still running.
6. No task is interrupted. `DetachedTask`s get a thread like the others but are not waited for once they run.

**What this guarantees.** Tasks that block, even on each other, all get a thread, as on Paper: from 8 threads, 4096 take nine steps. A task can fail to start only if the system refuses more threads, or if the queue does not empty in the time given; Paper would have met the first case earlier, while running. Neither is silent. No bounded rule can promise more, because the world save must not wait without a limit.

### Work and acceptance

`plugin-runtime` (`Scheduler`) and `versions/*/paper` (`PaperBinding#close`). Required before the branch `protection-plugin-gaps` merges (merged with these tests, `41f514a2`):

- a full queue of short tasks drains, and the largest pool size stays well below the number of tasks;
- more blocked tasks than threads, waiting on one still in the queue, all finish;
- a thread factory that fails after N threads: no error escapes, the queue drains, `disableAll` runs;
- tasks that never start are counted per plugin;
- `AsyncShutdownDifferentialTest` stays green.

### Additions from the implementation (accepted by `eris-architect`, 2026-12-22, read against the code of `41f514a2`)

Accepted with three clarifications (items 1, 5 and 8) and three additions (items 9 to 11). The review of the first implementation and the implementation of this amendment found cases the ruling does not cover. The code does the following.

1. **A plugin disabled while the server runs** (`disablePlugin`, a failed `onEnable`) takes the same growth before its `onDisable`, limited to the steps its own queued tasks need (the queue is first in, first out, so tasks ahead of its last one get threads too). Afterwards its tasks that still have no thread are withdrawn, counted in one line and never run, the class loader closes, and the pool returns to its configured size (only idle threads end). `disablePlugins` at run time takes one step for all plugins. Before this, the loader closed under queued tasks, which then failed with `NoClassDefFoundError`; on Paper they would already be running. A plugin disabled because its boundary **tripped** takes no growth: its tasks do not run anyway, so they are withdrawn and counted as dropped. The growth runs on the server thread, so a run-time disable can hold the tick for up to 2 s; it costs nothing when none of the plugin's tasks waits.
2. **Class loaders at stop.** Item 5 leaves tasks queued through `disableAll`, which would run them against a closed loader. A plugin that still has queued tasks keeps its loader open until the scheduler's wait is over. Tasks still queued then are withdrawn before the count is reported, so a counted task cannot run later.
3. **Tripped boundary.** A task skipped because its plugin's boundary tripped is counted in the same line, separately from the tasks that got no thread.
4. **Pool sizes.** Growing sets the maximum before the core size; shrinking sets the core size before the maximum, which may not go below it. Threads are started one at a time: one `setCorePoolSize` for a whole doubling starts them all before the clock is read, so the 2 s of item 4 would not hold.
5. **A thread refused inside `execute`**, which the growth makes possible (the core size may be above the threads that exist), never escapes to the plugin or the server tick. The task goes to the queue for the threads there are; with no thread at all, or a full queue, it is logged as not run.
6. **After a refused thread at stop** `shutdown` does not try to grow again: it drains with the threads there are. This reads item 5 ("continues the same guarded growth") together with item 3 ("go on draining with those").
7. **Interrupts** do not shorten the growth or the wait, as Paper's loop swallows them; the flag is restored.
8. **What late tasks use.** On a dedicated server, if a task is still running after the wait (a `DetachedTask` included), the JDBC drivers, the library resolver, the facade and the plugin layer are left in place until the process ends; Paper never removes its driver. A server whose process goes on releases them as before. The port for this is in `plugin-runtime` (`PluginBinding#processEndsAfterClose`, `#layerStillInUse`), not in `bridge-api`. This covers what plugins share. A plugin's own class loader still closes when the plugin is disabled, unless it had tasks in the queue (item 2).
9. **A plugin being disabled never trips its failure boundary.** Its tasks may then fail on calls that a disabled plugin may not make, and a trip would drop its other tasks, which still have to save. Its failures are still logged and counted. A single disable marks the plugin just before `onDisable`. `disableAll` marks every enabled plugin before it disables the first, because a task may also fail on a call to a plugin disabled earlier. The mark comes after the growth step, so a plugin can still trip during that step, as in normal running. A boundary that had already tripped stays tripped.
10. **After a refused thread the step does not end.** The threads that exist go on draining the queue within the same 2 s, at stop and on a run-time disable, so that tasks still start before their class loader closes. A refused thread can therefore delay `disableAll`, or the one `onDisable`, by up to 2 s. If no thread exists at all, the step ends at once; at stop the final wait then still lasts its 5 s before the tasks are counted.
11. **Time before the world save.** The game saves the worlds after the plugins are disabled and the waits are over. The two waits can take up to 7 s (Paper: 5 s), plus the time the plugins spend in `onDisable`. They end early when no task is left, so a normal stop does not pay this. It matters where the process is killed after a fixed time: Docker's default is 10 s, which can leave about 3 s for `onDisable` and the save, too little for a large modded world. Such a server needs a longer stop timeout, for example 60 s (`docker stop -t 60`, or `stop_grace_period: 60s` in Compose).

## Amendment D: offline player reads that a plugin acts on (2026-12-25)

### Context

Off the server thread the Paper binding answered `OfflinePlayer` reads from a cache that only server-thread reads filled. Two uses on a real server failed. EssentialsXSpawn calls `Player#hasPlayedBefore` from an async task, and the never-filled flag answered `false`: every rejoin, and the first join after a restart, got the welcome message, the spawn teleport and the newbie kit. `Player#getPlayerProfile` off the server thread returned no properties, and a plugin that wrote that profile back erased the skin.

### Rule

A cache default is never an answer to a read that a plugin acts on.

1. **Filled on entry.** When a player is wrapped (login or join) and again at join, the server thread records `hasPlayedBefore`, `getFirstPlayed` and `getLastPlayed` before any plugin event. The profile is recorded at join, with or without listeners, and again after each `setPlayerProfile` write. A quit records that the player has played and when, without reading the data file, which the game may not have saved yet.
2. **Recorded values are answered at once** off the server thread: `hasPlayedBefore` of a wrapped player (Paper decides it once at join), `true` for anyone else, and a first or last played time other than `0` (also behind `getLastLogin` and `getLastSeen`). A `false` or `0` that may only mean "never read" takes the brief server-thread read that `isBanned` uses (250 ms), and stands only when no tick answers.
3. **`getPlayerProfile` and `isWhitelisted`** off the server thread take the same brief read; the fallback is the recorded value.
4. **Name and list lookups** stay answered from the cache at once.

No change to `bridge-api`.

### Consequences

- Off the server thread these reads can wait up to one tick, and up to 250 ms while the server thread is busy. Paper answers them without waiting. An async loop over many offline players pays one tick per player whose value is not recorded.
- **When the server thread is itself waiting for the caller** (`get` or `join` on the server thread for an async task, or an `onDisable` that waits for its own tasks), no tick can answer. Each such read, `isBanned`, `isWhitelisted` and `getPlayerProfile` included, blocks for 250 ms, holds the server thread as long, and returns the recorded value or, with none, the default. While the server is stopping they return it without waiting.
- When no tick answers for a player who has not been seen in this run, the answer is still the cache default.

### Known gap: the profile during login

On the platform a player has no readable profile until the player list holds them, which is after `PlayerLoginEvent` and before the join hook. In that window `Player#getPlayerProfile` has the name and UUID only, on any thread, where Paper includes the skin. The binding cannot read what `bridge-api` does not give it.

It does prevent the damage: such a profile, or any other made without the connected player's properties, is ignored by `setPlayerProfile` on its own player while it is still empty. A profile to which a plugin added properties, or from which it removed or cleared them, and a profile the plugin created itself, are written as given. A plugin that only reads the skin in this window still finds none. Closing the gap needs the platform to answer `ProfileBridge#ofPlayer` for a player who is logging in.

## Amendment E: plugin-made inventories and detached item values are any-thread (2026-12-26, proposed by the Paper track, pending `eris-architect` review)

### Context

SkinsRestorer 15.12.7 builds its `/skins` GUI on a common-pool thread (`Bukkit.createInventory`, player heads, `setItem`) and opens it on the server thread. Eris threw `Asynchronous inventory create!`. **[verified, Paper 1.21.1 build 133, constant pool of every `org/bukkit/craftbukkit` class]** `AsyncCatcher`/`TickThread` appear only in `CraftServer`, `CraftWorld`, `CraftEntity`, `CraftLivingEntity`, `CraftHumanEntity`, `CraftPlayer`, the scoreboard manager and the shutdown thread; `CraftInventory`, `CraftInventoryCustom`, `CraftInventoryCreator`, `CraftItemStack` and `CraftItemFactory` carry no check.

### Ruling asked for

1. `ItemBridge#newStack`, `#parse`, `#toSnbt`, `#fromSnbt`, `#sameItemAndComponents` and both `#createContainer` are `@AnyThread`. They read only frozen registries, `ItemCodec` keeps no mutable state (Amendment B point 6), and each builds new objects from immutable arguments.
2. `InventoryBridge` methods (not `nativeHandle`) and `LiveStack` writes work on any thread **for a container made by `createContainer`**, marked by its storage class (`PluginContainer`). No annotation changes: they stay `@MainThread`, which remains the rule for every other container, with the exception written in the Javadoc.
3. This holds while a player has the container open. The storage is a fixed-size list of references, so a concurrent slot write cannot resize it under the server thread. Through a `LiveStack` of such a container, a count change and a same-item write change only the held object, as Paper's mirror does: nothing is stored into the slot, so a concurrent click can neither duplicate nor destroy an item because of them (a write of the slot read earlier would). The races that remain and are Paper's: a player's click against a plugin's slot write (`set`, `addItem`) can lose or duplicate an item; an in-place component write of a stack the server thread is reading (the case Amendment B accepted for `applyToHandle`) can make that read throw; and a click that moves a stack object out of the container (a hotbar swap) leaves an earlier `LiveStack` writing, off-thread, to a stack now in a player's inventory. One race is Eris's own: a game object cannot change its item, so `LiveStack#set` with another type (Paper changes it in place) checks that the slot holds the object and then stores a new one, and a click between the two can duplicate or lose the item.
   **Choice for `eris-architect`:** accept these (implemented), or allow off-thread writes only while the slot still holds the object, which refuses calls Paper accepts and still leaves the check-then-write window.
4. Player, ender chest, block, entity and mod containers keep the guard (Paper races there; Eris throws). Opening and closing stay on the server thread.
5. This supersedes, for the methods of point 1, the sentence of Amendment B point 4 that keeps them `@MainThread` for touching "menus, entities or the codec's `TagParser`": they touch no menu or entity, and each parse builds its own reader (`ItemParser`, `WireSnbt`, which has no mutable static state).

## Amendment F: completion requests are offered off the server thread (2026-12-28, accepted by `eris-architect` with changes)

### Context

Paper fires `AsyncTabCompleteEvent` off the server thread for every completion request of a player, before the line is parsed **[verified, build 133, `ServerGamePacketListenerImpl#handleCustomCommandSuggestions0`]**. LuckPerms 5.5.96 completes `/lp` from it.

### Ruling

1. `PlayerHooks#tabComplete` is the second hook that does not fire on the server thread (`ThreadContractTest` lists both). Its payload (`PlayerTabComplete`) is confined to the firing thread.
2. The platform takes a request from the network thread only while a plugin subscribes, fires the hook on a pool of its own (4 threads, as Paper; a queue of 256; 8 requests per player, the running ones included) and, when nobody cancelled or answered it, hands the packet back to the game on the server thread as `PacketUtils#ensureRunningOnSameThread` does.
3. A request over either limit is dropped unanswered. Handing it to the game would let a flood get past a plugin that cancels completion.
4. `Player#hasPermission` and the other reads a listener makes there follow the rules of an async task.

5. Lifecycle: the pool is created on first use, its threads are daemons and time out when idle. Requests still queued when the last subscriber leaves go to the game. Closing the bridge uses `shutdownNow`: queued requests are dropped unanswered. A failure of the hook machinery sends the request to the game; only overflow drops one.

`PlayerHooks#localeChange` and `CommandBridge#selectEntities` passed the contract review.

## Amendment G: the server ping is offered off the server thread (2026-12-28, ruling of `eris-architect`; the contract is in `bridge-api` since 2026-12-31 and fired since the same day)

Paper fires `PaperServerListPingEvent` on the network thread, and the API marks the event as always asynchronous **[verified, build 133 and the API jar]**, so it cannot be fired on the server thread.

1. `ServerInfoBridge#ping` becomes the third hook off the server thread (ADR-069 section 4). `ThreadContractTest` lists it. Its payload is confined to the firing thread.
2. It runs on a pool of its own: 2 threads and a queue of 64, a first choice to be measured. No limit per address: behind a proxy every ping has the same one.
3. A request over a limit, or one still queued when the bridge closes, is closed unanswered. Requests queued when the last subscriber leaves get the game's answer. A failure of the hook machinery also gives the game's answer.
4. Threads are daemons, created on first use, and time out when idle.
5. The game answers the ping packet that follows with a pong and closes the connection (`ServerStatusPacketListenerImpl#handlePingRequest` **[read, 21.1.268]**). A client may send both requests at once, so a ping packet that arrives while the status is still on the pool waits for it.

## Amendment H: profile lookups are offered on the thread that makes them (2026-12-28, ruling of `eris-architect`, not implemented)

Paper fires its lookup and fill events inside authlib's services, on whatever thread asks: the server thread for `/op <name>`, a worker for a player head. The events are marked asynchronous by the calling thread **[read, build 133]**.

1. `ProfileHooks#lookup` and `#fill` (ADR-070) fire on the thread that makes the lookup. They have no pool: the caller waits for the network there anyway, and hopping to the server thread could block both.
2. The payload is confined to that thread and holds only values, no player or world.
3. `ThreadContractTest` lists both when they are added. The set stays closed.
4. A failure of the hook machinery lets the lookup go on unchanged.

## Amendment I: a kick made inside a plugin handler removes the player after the action (2027-01-01)

A kick saves and removes the player. `ServerCommonPacketListenerImpl#disconnect` does it with `executeBlocking(connection::handleDisconnection)` **[read, 21.1.268]**, which acts at once only when the channel is already closed. On a network connection the close lands on the event loop later, so the removal usually comes from the connection tick; with a connection that closes synchronously, or when the event loop wins, it happens inside the handler. The game code that raised the event then goes on with a saved player: a block placed from a stack the save still holds, a picked up item lost, a death dropping an inventory that is in the save.

Paper removes inline (`disconnect0` calls `onDisconnect`) and guards the sites: processed disconnects handle no more packets, `ServerPlayer#die` returns for a removed player **[verified, build 133]**.

**Decision.** One guard at the removal instead of one at each hook:

1. A disconnect of a play connection made on the server thread while a plugin handler is on the stack skips the inline removal. The check runs only on a disconnect and takes the innermost `SimpleHookPoint#fire` frame; the tick start and end events do not count because they fire between actions. It covers `Player#kick`, bans, `/kick` run by a handler, a mod disconnecting under a handler, and every hook present or added later.
2. `PlayerKickEvent`, its cancel and the disconnect packet stay where they were.
3. The game's connection tick removes the player; a connection it does not tick is removed by a server task.
4. Packets not yet dispatched are dropped (`shouldHandleMessage`). Chat or a command already queued on the server may still run [to verify].
5. A kick outside any handler (a command, a scheduled task) is unchanged.

Until the removal the player is online: `isOnline` answers true, the action the handler did not cancel completes, and `PlayerQuitEvent` comes afterwards. No contract changed (`PlayerBridge#kick` says only that it disconnects).

**A kick is not a cancel.** An action whose event was not cancelled completes, and the player is saved after it. No hook refuses because of a kick; a plugin that wants to stop the action cancels the event. Hooks still refuse for a player who died, was removed or has really disconnected. Paper build 133 has no such check in the block and item use classes read; its `die` has one.

Not covered: an event the binding raises inside a plugin's API call made outside any handler. The removal is then inline, as on Paper, and the binding method must check the player again after the event. The same call made inside a handler is covered by the outer hook.

Without plugins the guard is off. The removal stays inline only once the tick loop has ended (`isStopped`) or plugins are being stopped, not when `isRunning` is false: a handler that calls `Server#shutdown` clears that flag with the action still to finish (ADR-072). Removals still waiting when plugins are stopped are made first, so their quit events are heard.

## Amendment J: a player's handle off the server thread after a respawn (2027-01-02, ruling of `eris-architect`, not implemented)

`CraftPlayer#getHandle()` off the server thread answers the last handle seen on the server thread. Paper reuses the player's game object at a respawn **[read, build 133, `PlayerList#respawn`]**; NeoForge builds a new one. So an async task, or ProtocolLib on a Netty thread, gets the dead body until something on the server thread asks for the handle. The wrapper also keeps that body, with its inventory and world, in memory.

**Options.** (a) *Mark `nativeHandle` `@AnyThread`.* Rejected: it does not help. The bridge holds a reference to the old object too, and finding the new one searches the player list, a plain map that only the server thread may read. It would also weaken the rule for worlds and chunks. (b) *Wait for the server thread.* Rejected by decision 3. (c) **Push the new object to the wrapper: chosen.** It exists for every other entity (`RetainedWrapper#heldBy`, ADR-059 decision 8).

**Ruling.**

1. `nativeHandle()` stays `@MainThread` on every bridge.
2. The binding gives a player's wrapper to `retainWrapper` when it admits the player. The platform keeps it for the player and calls `heldBy` with the new object where the player's bridge is pointed at it (`McEntity#refresh`), not at `PlayerEvent.Clone`: before that point a call on the server thread would still write the old object back. A machine is never given one.
3. That point must be reached for every respawn (death and End return) as soon as the new object is in the player list, whoever listens. The wrapper of a player who left is let go of.
4. Between the removal of the old object and that point, every thread gets the old one.
5. The facade does not change: `CraftEntity#heldBy` stores the handle in a volatile field.
