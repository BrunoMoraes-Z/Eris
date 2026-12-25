# ADR-053: Boss bars

- Status: Proposed; design by `eris-architect`. Contract, platform, binding and facade are implemented (track T2)
- Date: 2026-12-25
- Relates to: ADR-007 (plugin layer, service loading), ADR-009 (threads), ADR-011 (no copied code), ADR-022 (presentation packets)
- Evidence tags: **[verified]** read for this ADR in the NeoForge 21.1.268 patched sources, in the decompiled Paper 1.21.1 build 133 server, in paper-api 1.21.1, in adventure-api 4.17.0 or in a plugin jar. **[inferred]** follows from those but was not run. **[to verify]** is for the implementer.

## Context

Nothing exists today: `Server#createBossBar` (both forms), `getBossBar`, `getBossBars` and `removeBossBar` throw, `org.bukkit.boss.BossBar` has only a generated stub, and Adventure's `showBossBar` and `hideBossBar` are the empty defaults of `Audience`, so a plugin's bar silently never appears.

In a scan of 37 plugin jars **[verified: class references]**, EliteMobs, MythicMobs, PvPManager, Quests, SimpleClaimSystem and Skript use Bukkit bars (EliteMobs and Skript keyed ones too), and AuraSkills, BetonQuest, MythicMobs and Towny use Adventure bars. EssentialsX, DiscordSRV, ChestShop and Grimac shade `adventure-platform-bukkit`, which draws its bars with Bukkit's.

### Paper [verified]

- Both forms are thin wrappers of `ServerBossEvent`; the keyed one wraps `CustomBossEvent` in the server's `CustomBossEvents`, the same list `/bossbar` uses and the world saves.
- An unkeyed bar starts full (progress 1), a keyed one empty (0). Creating a keyed bar replaces the entry with that key. `removeBossBar` only forgets the bar; its viewers keep seeing it.
- Adventure: `BossBarImplementation.get` asks a `BossBarImplementation.Provider` service for one implementation per bar. It creates its `ServerBossEvent` at the first viewer, listens to the bar, and drops both when `hideBossBar` removes the last viewer.
- No bar method has a thread guard. No code removes a player who leaves from an unkeyed or Adventure bar.
- `PlayerList#respawn` keeps the same `ServerPlayer`.

### NeoForge [verified]

- `ServerBossEvent` has public setters for everything Eris needs, and each sends its packet only on a change. **No Mixin and no access transformer.**
- Its viewers are a set of `ServerPlayer` objects. `PlayerList#respawn` makes a **new** `ServerPlayer` that takes over the old one's `connection` and entity id; nothing moves the viewers. `Entity#equals` compares ids, so the new object still finds the old entry, and packets still reach the player. A **rejoin** gets a new id: the entry of the earlier session stays beside the new one for as long as nobody removes it (corrected by T2; this ADR first said a respawn already broke removal).
- `CustomBossEvents` re-adds known viewers at login and removes them at logout; equality by entity id lets that removal find the entry of a player who died.

## Decision

### 1. Contract (landed)

| Type | Content |
|---|---|
| `GameBridge#bossBars()` | `BossBars`. The default throws until the platform implements it; T2 makes it abstract |
| `BossBars` | `create(title, color, overlay, flags)`, `createKeyed(key, ...)`, `keyed(key)`, `keyed()`, `removeKeyed(key)` |
| `BossBarBridge` | id, key, title, color, overlay, progress, flags, visible, viewers. Enums `Color`, `Overlay`, `Flag` with the names of the game and of Adventure |

- **One handle for both APIs.** Bukkit and Adventure bars are the same thing in the game.
- **Titles are JSON components.** Legacy text would lose hex colours and translations of Adventure bars and of `/bossbar` ones.
- **`create` takes everything at once and is `@AnyThread`.** A call that returns a value cannot be queued (ADR-009), and plugins build bars in async tasks. It touches no shared state.
- **Every write is `@MainThread`**; the binding queues it with `AsyncGuard.run` (ADR-009 class 3). Paper races here.
- Contract test: `BossBarContractTest`. `FakeBossBars` is the fake, reachable as `FakeBridge.bossBars`.

### 2. Platform: `McBossBars`, `McBossBar`

`McBossBar` wraps a `ServerBossEvent`; equal when the event is the same object. `create` makes a plain one, `createKeyed` goes through `MinecraftServer#getCustomBossEvents`.

**Viewers are matched by UUID.** The rules:

1. `removeViewer` removes **every** entry with the player's UUID, by the object in the set. For a `CustomBossEvent` this also clears the remembered UUID; when the set holds no entry for an online player, call `removePlayer` with the current object, so a remembered UUID goes too. Known limit: the remembered UUID of an offline player cannot be removed.
2. `addViewer` does nothing when an entry has the same UUID **and the same `connection` object** (the player died since). An entry with the same UUID and another connection is of an earlier session: remove it, then add.
3. `viewers()` answers one current `PlayerBridge` per UUID.
4. **Every write first drops the entries of players who left**: `PlayerList#getPlayer(UUID)` answers null, or a player whose `connection` is another object. Never look in `getPlayers()`: during `respawn` the player is missing there while events run, but `getPlayer` still answers the old object with the same connection **[verified]**. This needs no logout listener and no list of bars. For a keyed bar call `onPlayerDisconnect(entry)`, not `removePlayer`, so the game still remembers the viewer.
5. A player without a connection is ignored. Paper throws `IllegalArgumentException` ("player is not fully connected"); Eris cannot from a queued call.

Reads off the server thread copy a live hash set or map. They must not throw (ADR-009): copy, and on `ConcurrentModificationException` try again a few times, then answer empty.

A title that does not parse is shown as plain text (`Texts.json`). The key is parsed with `ResourceLocation.parse`, whose failure becomes `IllegalArgumentException`.

### 3. Binding: Bukkit

- `ErisBossBar` (stub `UnsupportedBossBar`, which `build.gradle` already lists without an implementation) and `ErisKeyedBossBar`. Both hold only the bridge bar; `equals` and `hashCode` follow it. **Difference:** two `getBossBar(key)` calls give equal objects; Paper's are not equal (measured by `BossBarDifferentialTest`).
- Styles: `SOLID` is `PROGRESS`, `SEGMENTED_n` is `NOTCHED_n`. Flags: `DARKEN_SKY` is `DARKEN_SCREEN`, `CREATE_FOG` is `CREATE_WORLD_FOG`.
- Titles through the binding's legacy serializer; a null title is empty text.
- Checks and messages as Paper, before anything is queued: `setProgress` `Progress must be between 0.0 and 1.0 (%s)`; null player `player == null`; keyed create `NamespacedKey key cannot be null`, `BarColor key cannot be null`, `BarStyle key cannot be null`; `getBossBar` and `removeBossBar` `key`. The keyed form skips null flags.
- `createBossBar(NamespacedKey, ...)` and `removeBossBar` off the server thread throw (`AsyncGuard.catchOp`), because they return a value.
- A `Player` argument may be the facade's `CraftPlayer`: take the bridge player with `ErisObjects#bridgeOf`. Null means the player has left; ignore it.
- `getBossBars` is an unmodifiable iterator over a snapshot. `getPlayers` is immutable.

### 4. Binding: Adventure

- `ErisBossBarImplementation` and its `Provider`, registered in `META-INF/services/net.kyori.adventure.bossbar.BossBarImplementation$Provider`. The interfaces are Adventure's extension point for platforms; `BossBar#viewers()` answers through them and only through them **[verified]**. The service is looked up once, in a static initializer, so a unit test must prove that the plugin layer finds it.
- `ErisPlayer#showBossBar`, `#hideBossBar` and `#activeBossBars`. The set of active bars is per player and safe to read from any thread.
- **CraftBukkit facade.** Its `CraftPlayer` forwards only the abstract methods of `Player`; the generator leaves default methods out **[verified in the generated `CraftPlayerBase`]**. `activeBossBars` is forwarded, `showBossBar` and `hideBossBar` are not and would stay empty without an error. `CraftPlayer` overrides both and calls `playerDelegate()`. `openBook(Book)` of ADR-022 Amendment H has the same gap; close it in the same change.
- The bridge bar is made at the first `show` with the bar's current values, and dropped with the listener when the last viewer is gone.
- **A listener callback takes no value from its arguments.** It queues "copy the current value of this part of the bar", so two changes from two threads end with the last one. A bar that lost its last viewer in between is skipped.
- Adventure bars are often changed from async tasks. Their callbacks go through `server.mainQueue()` without a warning; `showBossBar` and `hideBossBar` use `AsyncGuard.run`.
- **On quit** the binding hides all active bars of the player, after `PlayerQuitEvent`, from `ErisObjects#forget`. Without it a bar of a player who left would keep its listener forever.
- A translatable title is translated by the client. Paper also uses `GlobalTranslator` with the viewer's language; Eris does not (known difference).

### 5. Deferred

`Boss#getBossBar` (wither), `DragonBattle#getBossBar` and `Raid` bars. The contract fits (`McBossBar` wraps any `ServerBossEvent`), but the binding has no wrapper for these owners. EliteMobs and MythicMobs touch the dragon battle, not its bar as far as the scan shows **[inferred]**.

### 6. Known differences from Paper

- A player who left is dropped from an unkeyed bar at the next write, and `getPlayers()` does not list them. Paper keeps them until the plugin removes them.
- An off-thread write runs in the next tick, so a read right after it gives the old value.
- A write that changes nothing sends no packet.
- After a player left and came back, `BossBar#viewers()` of an Adventure bar does not count the earlier session. Paper counts it until the plugin hides the bar (measured).
- `Bukkit.getServer().showBossBar` still throws: `ErisServer` has no `audiences()` yet (designed in [ADR-056](056-player-audience.md)). A world, a player and `Audience.audience(...)` work.

## Track T2 (one engineer, both sides)

| Owns | Files |
|---|---|
| Contract | `GameBridge` (only to make `bossBars()` abstract) |
| Platform | new `McBossBars`, `McBossBar`; `ErisGameBridge`; new `BossBarGameTests`. No Mixin |
| Binding | new `ErisBossBar`, `ErisKeyedBossBar`, `ErisBossBarImplementation`; `ErisServer`, `ErisPlayer`, `ErisObjects`; `versions/mc-1.21.1/paper/build.gradle` (stub table); the services file; new `BossBarTest`; `FakeBossBars` |
| Facade | `CraftPlayer` and a new unit test beside `FacadeShapeTest` |
| Testkit | new `BossBarDifferentialTest`, new fixture `bossbardrive`, and the shared registration files for them: `test-plugins/build.gradle`, `testkit/build.gradle`, `TestEnvironment`, `test-areas.properties`. Boss event packets in `MinimalClient`, which has none |
| Docs | this ADR |

Not touched: everything in the T1 list of ADR-052 (`PaperBinding`, `FiredEvents`, `EntityStateHooks`, the Mixin config), `FakeBridge`, `docs/ARCHITECTURE.md`, `docs/adr/README.md`, `docs/PROGRESS.md`, `README.md`. Lines for the last four go into the engineer's report.

### Acceptance

**GameTests:** add, **respawn**, remove: the client gets the remove packet and `viewers()` is empty; add, respawn, add: no second add packet; a write from inside the respawn event keeps the viewer; add, leave, join, add: the add packet on the new connection; the same for a keyed bar, which also comes back by itself; a keyed bar is visible to `/bossbar` and one made by `/bossbar` is found; `removeKeyed`; each setter sends its packet once, nothing while hidden; off-thread writes throw and off-thread `create` works.

**Unit tests:** every enum mapping in both directions, the checks and messages, the queued off-thread write, the Adventure service lookup, last value wins, listener dropped after the last viewer hides or quits; a facade `CraftPlayer` shows and hides an Adventure bar and is accepted by `addPlayer` and `removePlayer`.

**Differential:** a fixture shows a Bukkit, a keyed and an Adventure bar, changes title, progress, colour, style and flags, hides them; then the same around a death and a rejoin. Compared: the boss event packets of the client by operation and content, without the random bar id, and the API's answers. Where a Paper write sends a packet without a change, the fixture always writes a new value.

**Performance.** Nothing is installed without plugins: no listener, no Mixin, no field on game objects. A write costs one walk over the bar's viewers.

## Options rejected

1. **Packets only, as `openBook` does.** Keyed bars need the game's list, and viewers, visibility and resending would be written again.
2. **`addViewer`/`removeViewer` straight to `addPlayer`/`removePlayer`.** Keeps the entries of players who left, see Context.
3. **A respawn listener that swaps the entries.** Needs a list of every bar and does not see bars made by mods or `/bossbar`.
4. **Separate contracts for Bukkit and Adventure.** Two copies of the viewer rules.
5. **`showBossBar` on `PlayerBridge`.** The bar, not the player, owns the state.

## Compared with the reference projects

Not read for this ADR. Adopted from Paper: wrap the game's own boss events, one implementation object per Adventure bar. Avoided: a field for the Adventure bar inside `ServerBossEvent`, which needs a patch.
