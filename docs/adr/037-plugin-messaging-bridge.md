# ADR-037: Plugin messaging bridge (gap G5)

- Status: **Accepted** (design by `eris-architect`, 2026-12-21). Amends ARCHITECTURE 8.4 (adds a plugin-messaging rule) and ADR-018 decision 3 (Eris-owned payload codec, not a pipeline handler). Facts marked **[to verify]** must be confirmed by the engineer against Paper 1.21.1 build 133 and NeoForge 21.1.268 before the matching code is written; none is a design choice.
- Date: 2026-12-21 (Amendment A: 2026-12-21, rulings on the M-a and M-b implementation)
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

## Amendment A (2026-12-21): rulings on the implementation (`dbfc29f`, `b897cef`)

Evidence tags as above; **[source]** means read this session in the pinned NeoForge 21.1.268 sources jar or by `javap` of Paper 1.21.1 build 133 (`local/systemtest/paper-base`).

### A.1 Verified facts that close the "[to verify]" items

- **[source] NeoForge public query.** None exists: `getCodec` logs "No registration for payload" when the id has no registration, and `hasChannel` answers per connection, not per id. Capturing registrations from `NetworkRegistry#register` is the only way to know without the WARN. **Closes Still-to-verify 1.**
- **[source] Paper dispatch thread.** `ServerCommonPacketListenerImpl#handleCustomPayload` calls `PacketUtils.ensureRunningOnSameThread` before `CraftPlayer#addChannel`/`removeChannel`, so `PlayerRegisterChannelEvent`, `PlayerUnregisterChannelEvent` and the plugin listener run on the **main thread**. Decision 3 matches Paper exactly. The handling sits in the common superclass, so Paper also processes `minecraft:register` in CONFIGURATION; Eris tracks both phases and replays the config-phase channels to plugins at join (the player does not exist earlier). Difference recorded: a `PlayerRegisterChannelEvent` for a channel registered in CONFIGURATION fires at join on Eris, during configuration on Paper.
- **[source] Paper send path.** `CraftPlayer#sendPluginMessage` validates through `StandardMessenger.validatePluginMessage`, gates on `channels.contains(channel)` (the channel name as the plugin passed it, against Bukkit-corrected names), builds `DiscardedPayload` and sends with `ServerGamePacketListenerImpl#send(Packet)`, from whatever thread the plugin is on.
- **[source] Paper join register.** `CraftPlayer#sendSupportedChannels` is called from exactly one place, `PlayerList#placeNewPlayer`. **Paper never announces a channel registered after the player joined.**

### A.2 Rulings on the seven deviations

1. **Codec wrapper skips the original for a served channel: APPROVED.** Calling the original first (decision 2.2) logs a WARN per message, which the ADR already rejected as unacceptable when no public query exists. Shadowing stays impossible because `PluginChannels#reserved` is checked first and covers every mod registration. Conditions: (a) `reserved` also reserves the `neoforge` namespace, because NeoForge's `BUILTIN_PAYLOADS` are not all in `getInitialListeningChannels`; (b) a GameTest registers a test mod payload and asserts the wrapper returns the original for it (D2 core). Decision 2.2 is superseded accordingly.
2. **`@ModifyExpressionValue` on `isModdedPayload`: APPROVED.** Same effect as a HEAD `@Inject` without a `CallbackInfo` allocation, and it chains with other mods' wraps. The `(Object) this instanceof ServerGamePacketListenerImpl` guard keeps CONFIGURATION payloads out (the codec serves PLAY only). Decision 2.3 is superseded.
3. **`MESSAGING` and per-connection tracking on whenever the plugin bridge is open: APPROVED, decision 6 amended.** The `minecraft:register` of a client arrives once at login, before any plugin can subscribe; tracking lazily would lose it and a send-only plugin (a very common BungeeCord pattern) would never pass Paper's `hasChannel` gate. Cost for a plugin server that never uses messaging: one immutable `Set.copyOf` per `minecraft:register` packet (a few per login, bounded by `maxAdhocChannelLimit`), one volatile read in the codec wrapper and nothing per tick. Servers without plugins keep `MESSAGING` off and pay one volatile read. Decision 6 now reads: tracking follows the bridge, delivery (`channelChange`) follows a subscriber, the codec follows a non-empty channel set.
4. **`register` tail at startup with or without plugins: APPROVED as a stated exception to "exit early".** It runs once per registered payload during mod setup (hundreds of `ConcurrentHashMap#add`), changes no behaviour, logs nothing and allocates nothing per tick. It cannot be lazy: mod registrations happen before plugins load and NeoForge offers no replay. Parity rule (CLAUDE.md priorities) holds: same game behaviour, no new warnings, same tick cost. `MOD_OWNED` is never cleared by `release`.
5. **`SENT` set for the outbound codec: APPROVED.** Keeps the codec of a send-only channel alive across `updateIncoming` pruning. Bounded by the channels plugins register as outgoing (Bukkit's `validatePluginMessage` enforces this in the binding) and cleared on `release`.
6. **Send through `Connection#send` directly: REJECTED.** Required: `ServerGamePacketListenerImpl#send(Packet)` (what Paper calls), wrapped in a `catch (UnsupportedOperationException)` that returns `false`. Reasons: (i) the G3 send hook (ADR-018 C.2.1, branch `arch-g3-port` `c4fd978`) is a `@WrapWithCondition` on the `Connection#send` call **inside** `ServerCommonPacketListenerImpl#send`; a direct `Connection#send` bypasses it, so a ProtocolLib `Play.Server.CUSTOM_PAYLOAD` listener (D4) would never see plugin messages and its cancel/modify rights would not apply; (ii) other mods' injections on `send` and the `isTerminal` close are skipped; (iii) ordering: in PLAY both paths end in `Connection#send`, so two sends from one thread keep their order; but a packet a granted ProtocolLib listener holds or reorders (G3, residual risk in ADR-018 C.2) is held on the `send` path only, so a direct plugin message would overtake it, which Paper never does. Going through `send` keeps one discipline for every play packet. On the engineer's `checkPacket` concern **[source]**: `checkPacket` calls `hasChannel`, which reads `ChannelAttributes.getOrCreateAdHocChannels`, a plain `HashSet` that the network thread mutates. The concern is real but it is the same exposure every NeoForge mod sending off the server thread has, and Paper-on-NeoForge parity means accepting it; the send gate (`clientChannels` snapshot, which is filled after NeoForge's own set) already guarantees the id is in that set, so the residual failure is a `contains` that returns false during a concurrent resize, which throws `UnsupportedOperationException` and is now caught and answered `false`. `suspendFlushingOnServerThread` is a flush optimisation only and is reinstated by the same call.
7. **A second `ErisGameBridge` does not take the sink: APPROVED.** `install` returns false, the second bridge's `updateIncomingChannels` is a no-op and `release` by a non-owner leaves the owner's state. Only tests build a second bridge. Condition: the second bridge logs one DEBUG line saying it is not serving messaging, so a misconfigured reload is diagnosable.

**`Player#sendPluginMessage` accepts both BungeeCord spellings: APPROVED as a superset.** On Paper `channels` holds Bukkit-corrected names, so the gate passes for `BungeeCord` and silently drops `bungeecord:main` **[inferred from `StandardMessenger` correction rules and the bytecode above, not run]**. Eris sends in both cases. No plugin can depend on the drop. Recorded in the compatibility notes; D1 covers the `BungeeCord` spelling only.

### A.3 `bridge-api` gaps

- **a and b (plugin name and outgoing registrations): ADOPTED as one method.** `PluginMessagingBridge#isReserved(String wireChannel)` (`@AnyThread`, default `false`, landed with this amendment). The binding calls it from its `Messenger` overrides of `registerIncomingPluginChannel` **and** `registerOutgoingPluginChannel` (new override), logs **one WARN per plugin and channel naming the plugin** when it is true, and leaves reserved channels out of `updateIncomingChannels`. `updateIncomingChannels` stays `void` (the platform stays defensive and logs at DEBUG only, because it cannot name a plugin). `sendPluginMessage` on a reserved channel keeps returning `false`; the binding no longer logs INFO for the reserved case. Mod registrations are complete before plugins load, so the answer is stable at registration time. A reserved-by-mod channel registered through `Messenger` is still registered Bukkit-side (Bukkit state is not ours to veto), only never served.
- **c (channels registered after join): MATCH PAPER, no change.** Paper announces the incoming set once, in `placeNewPlayer` **[source]**. Eris sends it once at join and does not announce later registrations. The ADR's earlier silence on this is now an explicit decision; a plugin that registers after a player joined sees that player's channels only if the client registers them itself (Paper identical).

### A.4 Required before merge and what follows

Blocking: (1) ruling 6 code change; (2) gap a/b code in the binding and platform `isReserved`; (3) ruling 1 conditions (namespace, GameTest); (4) ATM10 `MixinAuditTest` run: four injectors on `NetworkRegistry` and one on `ServerCommonPacketListenerImpl` against the real pack (NeoForge network internals, version-pinned, other mods may target `register` or `getCodec`); (5) D3 join trace, no plugin, byte-identical to official NeoForge, plus a trace with a plugin present that never uses messaging (no `minecraft:register` added, no new log line). May follow, in this order: D1, then D2 (the GameTest in condition (b) covers its core meanwhile), then D4 (needs the G3 branch merged), then D5 (pinned Velocity). Merging before D1 is acceptable for mod stability because the no-plugin and no-messaging paths are covered by D3; it is not acceptable to mark G5 as done in `docs/PROGRESS.md` or the README table before D1 passes.
