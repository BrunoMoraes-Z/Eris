# ADR-037: Plugin messaging bridge (gap G5)

- Status: **Accepted** (design by `eris-architect`, 2026-12-21). Amends ARCHITECTURE 8.4 (adds a plugin-messaging rule) and ADR-018 decision 3 (Eris-owned payload codec, not a pipeline handler). Facts marked **[to verify]** must be confirmed by the engineer against Paper 1.21.1 build 133 and NeoForge 21.1.268 before the matching code is written; none is a design choice.
- Date: 2026-12-21
- Relates to: ADR-009 (threading), ADR-012 (facade), ADR-018 and its Amendment C, ADR-028 and ADR-031 (mod veto), ADR-023 (same-name rule: mod wins), ARCHITECTURE 8.3 and 8.4, `docs/PLUGIN-ROADMAP.md` 5.3b gap G5

Evidence tags: **[verified]** read in this repository; **[investigator]** reported by `mc-internals-investigator` from NeoForge 21.1.268 and Paper build 133; **[to verify]** not read.

## Context

`Player#sendPluginMessage` on Eris validates and drops the message (`ErisPlayer`, "optional in the bridge") **[verified]**; `getListeningPluginChannels` returns empty; nothing fires `PluginMessageListener#onPluginMessageReceived` or `PlayerRegisterChannelEvent`. This is the transport of BungeeCord and Velocity plugin messaging (`BungeeCord`/`bungeecord:main`, `velocity:*`), of LuckPerms messaging, and of most proxy-aware plugins. It is very important and is not specific to ProtocolLib.

How NeoForge 21.1.268 behaves **[investigator]**:

- `DiscardedPayload(id)` carries no bytes. `NetworkRegistry.getCodec` warns and returns null for an unregistered id, so a plugin message sent as a `DiscardedPayload` would lose its data and spam the log.
- An inbound custom payload whose id is not vanilla-known reaches NeoForge's modded branch in `ServerCommonPacketListenerImpl#handleCustomPayload`, which disconnects the player.
- `minecraft:register` / `minecraft:unregister` are handled by `NetworkRegistry` (`onMinecraftRegister`, `onMinecraftUnregister`); the `MinecraftRegisterPayload` carries the client's channel list.

What Paper does **[investigator]**: it gates sends on the player's `channels` set (filled by inbound `minecraft:register`), sends `DiscardedPayload(id, bytes)`, sends `minecraft:register` of `Messenger.getIncomingChannels()` at join, and fires `PlayerRegisterChannelEvent`. The inbound limit is 32767 bytes, the outbound limit 1 MiB. Which thread dispatches `onPluginMessageReceived` and the register events, and whether Paper handles the CONFIGURATION phase too, **[to verify]** (decision 3 states the default for each answer).

## Options

1. **Keep dropping (today).** Zero risk; breaks every proxy network and every messaging plugin. Rejected: BungeeCord/Velocity support is the owner's stated importance.
2. **Register an Eris payload with NeoForge (`RegisterPayloadHandlersEvent`).** Rejected outright: ARCHITECTURE 8.4 says a payload registered by Eris must be `optional()` and the platform registers none; channel names are dynamic (set by plugins at runtime, after the registration phase); a registered id would also appear in negotiation and could shadow or collide with a mod's channel.
3. **Raw codec on demand, for channels NeoForge does not have (adopted).** An Eris `CustomPacketPayload` holding a `byte[]`, served by a `@WrapMethod` on `NetworkRegistry.getCodec` only for channels the plugins listen on that NeoForge has not registered, and a cancellable inbound inject before the modded branch.
4. **Netty pipeline handler.** Rejected: ADR-018 D1 (Eris never touches the pipeline).

## Decision

Option 3.

### 1. The `bridge-api` contract (landed with this ADR)

- `GameBridge#pluginMessaging()` (default `PluginMessagingBridge.none()`) returns `PluginMessagingBridge`:
  - `@AnyThread void updateIncomingChannels(Set<String>)`: the binding replaces the set of channels some plugin listens on (the Messenger's incoming set). The platform keeps an immutable snapshot in a volatile field. Called from any thread (a plugin may register a channel from an async task).
  - `@AnyThread HookPoint<PluginMessageIn> inbound()`: a message from a client on a channel in the incoming set.
  - `@AnyThread HookPoint<PluginChannelChange> channelChange()`: a client registered or unregistered one channel.
- `PlayerBridge#sendPluginMessage(String channel, byte[] data)` returns `boolean` (`@AnyThread`, default `false`) and `PlayerBridge#pluginChannels()` returns the client's registered channels (`@AnyThread`, racy immutable snapshot, default empty). Both are `default` so existing implementers and fakes keep compiling (ADR-035 Amendment C precedent).
- `PluginMessageIn(PlayerBridge, String channel, byte[] data)` and `PluginChannelChange(PlayerBridge, String channel, boolean registered)` are records, fired on the main thread (decision 3).
- **Channel names on the bridge are wire ids** (`namespace:path`). The binding owns the Bukkit mapping: Bukkit's `StandardMessenger` rewrites the legacy name `BungeeCord` to `bungeecord:main`, so the binding passes `bungeecord:main` to the bridge and gives plugins back the name they registered. A unit test covers `BungeeCord` both ways and a `velocity:player_info` style name.
- The bridge holds no Minecraft, NeoForge, Netty or Bukkit type (ARCHITECTURE 6.2).

### 2. Platform mechanism (`versions/mc-1.21.1/platform`, NeoForge and Minecraft types only)

All pieces exit on the first volatile read when the incoming set is empty and no plugin hook is subscribed (decision 6).

1. **Raw payload.** `ErisRawPayload(ResourceLocation id, byte[] data)` implements `CustomPacketPayload`; its `StreamCodec` copies the remaining readable bytes. It is never registered with NeoForge.
2. **Codec lookup.** `@WrapMethod` on `NetworkRegistry.getCodec` (MixinExtras, explicit `priority`, `require = 1`). Armed only when the incoming snapshot contains the id. It **calls the original first**; if the original returns a codec (built-in or a mod's registered payload) that result is returned untouched, so a mod channel can never be shadowed and the vanilla paths are unchanged. Only if the original would return null for an id in the snapshot, the wrapper returns the raw codec. To avoid NeoForge's "unregistered" WARN it checks NeoForge's public registration state (`NetworkRegistry` public query, or `PayloadRegistrar` data exposed by the API) first, **[to verify which public query exists in 21.1.268; if none, the WARN is accepted once per id, not per message]**.
3. **Inbound.** A cancellable HEAD `@Inject` on `ServerCommonPacketListenerImpl#handleCustomPayload` for an `ErisRawPayload` whose id is in the snapshot, placed **before** the modded branch, cancelling after queuing the dispatch. A payload that is not an `ErisRawPayload` is never touched.
4. **Registration.** A tail hook on `onMinecraftRegister` and `onMinecraftUnregister` updates a per-connection channel set (a `@Unique` field or a weak map, decided by the Mixin audit) and fires `channelChange()` once per channel. Cost: only on a registration packet, which happens a few times per login.
5. **Send.** `PlayerBridge#sendPluginMessage` checks (a) the channel is not registered by a mod or built in, (b) the player's set contains it (Paper's `hasChannel` gate), (c) the size is at most 1 MiB; then builds an `ErisRawPayload` and sends it through the connection's normal send path. Otherwise it returns false and the binding logs once per plugin and channel.
6. **Join register.** At join, when the incoming set is non-empty, the platform sends a `minecraft:register` listing the incoming channels through NeoForge's `MinecraftRegisterPayload` (public type), never a hand-built payload. With an empty set, nothing is sent. Its effect on a NeoForge-lite client is a T4 item.

### 3. Threading (ADR-009)

- **Outbound is `@AnyThread`.** Proxy plugins send from async tasks. The platform hops to the connection's executor itself, never blocks, and never calls into game state from the caller thread (it reads the player's connection through the UUID, ADR-009 decision 8). Ordering of two sends from one thread is preserved.
- **Inbound handlers and `PlayerRegisterChannelEvent` run on the main thread.** Decision: dispatch from the server thread (the handler queues with `server.execute`), because plugin listeners usually touch the game state and the binding fires Bukkit events (ADR-009 decision 2). **[to verify]** Paper's real dispatch thread (the investigator reads build 133); if Paper dispatches `onPluginMessageReceived` on the Netty thread, Eris still dispatches on the main thread (a safe superset) and the difference is recorded in the compatibility notes, since plugins written for the Netty thread also work on the main thread.
- **Phases.** The raw channel is served in the PLAY phase. **[to verify]** whether Paper also handles plugin messages in CONFIGURATION; if it does, the same hooks cover `ServerConfigurationPacketListenerImpl` (same superclass) and the join `minecraft:register` is sent at the start of configuration. The default until verified is PLAY only.

### 4. Mod safety: Messenger channels never shadow a mod channel

- A channel is served as an Eris raw channel **only if** NeoForge has no registration for the id and it is not built in. The wrapper calls the original `getCodec` first (decision 2.2), so shadowing is impossible by construction, not by a list.
- A plugin that registers an incoming or outgoing channel the platform sees as already registered by a mod or built in (for example `minecraft:brand`, or a mod's `create:...` payload) gets one WARN naming the plugin and the channel, and that channel is **ignored** for Eris delivery: the mod wins, consistent with ADR-023 and the owner's command-conflict ruling. `sendPluginMessage` on it returns false.
- The raw payload is never negotiated: it is not registered, so the vanilla-client negotiation of ARCHITECTURE 8.4 is unchanged (an `ErisRawPayload` is only sent after the client announced the channel in `minecraft:register`, so a vanilla or NeoForge client never receives an id it did not ask for).
- Size limits (inbound 32767, outbound 1 MiB) are enforced before any allocation larger than the limit; a larger inbound message is dropped with one WARN per player and channel, never disconnected.
- A plugin cancel does not apply (this is not a gameplay event, ADR-031 is not involved); `PluginMessageIn` carries no veto.

### 5. Tests

| Test | Content | Pass criterion |
|---|---|---|
| U1 | Unit tests: name mapping `BungeeCord` and `velocity:*`, size limits, set snapshot | Match Paper's `StandardMessenger` |
| P1 | Platform GameTests: codec wrapper returns the original for a registered id and the raw codec otherwise; `MixinAuditTest` lists the Mixins | Applied, `require = 1` |
| D1 | Differential Paper vs Eris with a test plugin and the testkit protocol client acting as the proxy: client sends `minecraft:register` naming `bungeecord:main`, then a `bungeecord:main` message; plugin replies with `sendPluginMessage` | Plugin receives identical bytes; the client receives byte-identical payload bytes; `PlayerRegisterChannelEvent` fires once per channel |
| D2 | Same with a mod-registered channel (a test mod channel) and a plugin registering the same name | Plugin ignored with one WARN, mod payload unchanged, no disconnect |
| D3 | No-plugin parity: ATM10 join trace identical to official NeoForge; no `minecraft:register` added | Byte-identical |
| D4 | `ProtocolLibPayloadPhasesTest` (G5 half, now enabled) | The plugin message reaches a `Play.Server.CUSTOM_PAYLOAD` listener |
| D5 (later) | Real Velocity (forwarding mode `none`, offline) in front of Eris, `BungeeCord` `Connect` and `PlayerCount` messages round trip | Works as on Paper. **Real BungeeCord IP forwarding is out of scope**: it depends on `SpigotConfig.bungee`, which Eris does not serve globally (ADR-035 Amendment E) |

D1 is feasible now (no proxy needed: a protocol client sends the bytes a proxy would send). D5 depends on a pinned Velocity jar and is a follow-up track.

### 6. Zero cost without plugins

- Without a plugin that registered an incoming channel the snapshot is empty. `getCodec` wrapper: one volatile read, then the original. `handleCustomPayload` inject: one volatile read before any cast. `onMinecraftRegister` tail: one volatile read of "any hook subscriber". Join register: not sent. The Mixins are installed with or without plugins (CLAUDE.md priorities); they change no behaviour and allocate nothing.
- The per-connection channel set is created lazily on the first register packet and only when a plugin hook is subscribed.

### 7. Tracks

| Track | Owner | Scope | Depends on |
|---|---|---|---|
| M-a | `neoforge-platform-engineer` | `ErisRawPayload`, the three Mixins, per-connection set, join register, `PluginMessagingBridge` implementation in `McPlayer`/`ErisHooks`, GameTests P1, D3 | the `bridge-api` change in this ADR |
| M-b | `paper-plugin-engineer` | `ErisPlayer#sendPluginMessage`, `getListeningPluginChannels`, `PlayerRegisterChannelEvent`, `PluginMessageListener` dispatch from the hooks, Bukkit channel mapping, `updateIncomingChannels` on Messenger changes, `FakeBridge`, U1 | same |
| M-c | `stability-perf-engineer` | D1, D2, D4, ATM10 parity, D5 follow-up with a pinned Velocity | M-a, M-b |
| M-d | `mc-internals-investigator` | The three **[to verify]** items first (public NeoForge registration query, Paper's dispatch thread, phases) | none |

## Owner questions

- **Q1.** Real proxy test (D5): pin a Velocity jar in `test-plugins`? **Default: yes, as a follow-up after D1 passes.**

## Consequences

- Plugin messaging works for proxy networks. Mods keep every channel they register. No new warning on a server without plugins.
- ARCHITECTURE 8.4 gains the rule: a payload Eris serves is never registered with NeoForge and only for a channel the client announced and NeoForge does not own.
- Risk: the `getCodec` and `handleCustomPayload` Mixins sit on NeoForge network internals (public Mixin targets, version-pinned, covered by `MixinAuditTest`); a NeoForge update may move them. Risk: dispatching on the main thread adds up to one tick of latency to a proxy message.

## Still to verify

1. Public NeoForge query for "is this id registered" in 21.1.268.
2. Paper build 133: dispatch thread of `onPluginMessageReceived` and `PlayerRegisterChannelEvent`; CONFIGURATION handling.
3. The `getCodec` and `handleCustomPayload` Mixin target signatures in 21.1.268.
4. A NeoForge-lite client with the join `minecraft:register` (T4).
