# ADR-037: Plugin messaging bridge (gap G5)

- Status: **Accepted** (design by `eris-architect`, 2026-12-21). Amends ARCHITECTURE 8.4 (adds a plugin-messaging rule) and ADR-018 decision 3 (Eris-owned payload codec, not a pipeline handler). Facts marked **[to verify]** must be confirmed by the engineer against Paper 1.21.1 build 133 and NeoForge 21.1.268 before the matching code is written; none is a design choice.
- Date: 2026-12-21 (Amendment A: 2026-12-21, rulings on the M-a and M-b implementation; Amendment B: 2026-12-21, rulings after the independent review, which supersede decisions 2.2, 2.4 and 4 and rulings A.2.1, A.2.3, A.2.5 and the stability claim of A.3 where they differ)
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

## Amendment B (2026-12-21): rulings after the independent review of `1ca27f0`

Evidence tags: **[source]** NeoForge 21.1.268 sources jar (patched Minecraft included), read for this amendment; **[bytecode]** `javap` of Paper 1.21.1 build 133 or paper-api 1.21.1; **[spike]** run in the GameTest server with a throwaway Mixin set, not committed; **[ffapi]** Forgified Fabric API source, branch `1.21.1` at `204211b`, read and not run; **[review]** measured by the reviewer's probes.

### B.0 What Amendment A got wrong

| Claim in Amendment A | Correction |
|---|---|
| A.2.1: `reserved` "covers every mod registration", so shadowing is impossible | **False.** FFAPI keeps payload types in `PayloadTypeRegistryImpl` and answers from an `@Inject` at the "No registration" WARN inside `getCodec` **[ffapi]**. A send-only FFAPI payload never passes `NetworkRegistry#register`. **[review]** a foreign payload on a claimed id encoded to 0 bytes. Superseded by B.1. |
| A.3: mod registrations are complete before plugins load, so the answer is stable | **False.** FFAPI resets NeoForge's `setup` flag and calls `register` whenever a receiver is added, including per-connection receivers, and its type registry accepts entries at any time **[ffapi]**. `isReserved` is a diagnostic at registration time, not the guarantee. |
| A.2.1(a): the `neoforge` namespace is reserved because `BUILTIN_PAYLOADS` are not all in `getInitialListeningChannels` | The reason is wrong: that method returns `BUILTIN_PAYLOADS.keySet()` **[source]**. The reservation stays, as a namespace rule. |
| A.2.3: one `Set.copyOf` per registration packet is a small cost | It copies everything held: 458 microseconds and 185 KB per packet at 2000 channels **[review]**. Superseded by B.2. |
| A.2.5: the `SENT` set keeps the outbound codec alive | It does not survive `release`. Superseded by B.3. |

Confirmed: `sendSupportedChannels` has one caller, `PlayerList` (whole-jar scan); the handler hops to the main thread before touching channels; the send gate tests the name as the plugin passed it while `addChannel` stores the corrected name, so Paper drops a send on `bungeecord:main` **[bytecode]** (A.2 had this as inferred).

### B.1 A mod wins, however it registers (blocking)

**Rule.** Outbound, Eris acts on the **payload's class**, never on the id. Inbound, Eris acts only at the **last step**, where the game has already decided to discard the message. Nothing is cached about who owns an id.

The reviewer's outbound direction is adopted in a stronger form (Eris leaves the lookup altogether). "Ask the original once per id" inbound is **rejected**: a codec supplied after the claim would be shadowed until restart.

Remove the `getCodec` `@WrapMethod`. New Mixin on `CustomPacketPayload$1` (same class shape and captured-field names in the dev and the production server jar **[source]**):

1. **Outbound**: `@WrapWithCondition` on the `writeCap` call in `encode(FriendlyByteBuf, CustomPacketPayload)`. An `ErisRawPayload` writes its id and bytes and the handler returns `false`; anything else returns `true` and follows the untouched path. This handler is **not** gated on `MESSAGING` (stated exception to ARCHITECTURE 8.3): the `instanceof` is its early exit, and an `ErisRawPayload` exists only if a plugin sent it.
2. **Decode**: `@ModifyExpressionValue` on the `FallbackProvider#create` call in `findCodec`. It runs only after the vanilla map and `getCodec`, with every mod's injection, returned nothing. It is gated on `MESSAGING`; if `PluginChannels` serves the id for `val$protocol` and `val$packetFlow` (`@Shadow @Final`), it returns a raw codec, otherwise the value it received. Serve rule: PLAY only and not `reserved`; serverbound, the id is in the incoming set; clientbound, the id is claimed (kept because a tool with an NMS grant may clone a packet through its codec). The decode limit follows the flow: 32767 serverbound, 1 MiB clientbound (today both use 32767).
3. The raw codec's `encode` **delegates to the discard codec it replaced** for a payload that is not an `ErisRawPayload`, so a foreign payload without a codec fails as on official NeoForge. It never writes 0 bytes silently.

**The WARN.** `getCodec` still logs "No registration" on each miss. `@WrapWithCondition` on that `warn(String, Object)` call (`ordinal = 0`, `require = 0`: it is cosmetic and must not stop a boot) skips it only when `MESSAGING` is on and the id is **claimed**. Without it the log equals stock NeoForge, which already warns per message. It is a late injector in MixinExtras 0.5.5, so a mod's `@Inject` at the same call always runs before the condition **[spike, priorities 500 and 2000]**. The "wrong direction" WARN has another descriptor and is not touched.

**Claimed ids.** One concurrent set replaces `SENT` and `CODECS`: the ids plugins registered as incoming or outgoing or sent on. It decides log noise and clientbound decoding only, never precedence. It is cleared on `release`.

**Ownership for `isReserved` and `send`.** Owned means `reserved(id)` or `NetworkRegistry.getCodec` returns non-null; that call is now a pure query of the game and the mods. `isReserved` claims the id, asks for both flows and both phases, and drops the claim if the id is owned. `send` asks for both flows in PLAY on every message, so a mod that arrives late also wins outbound; a probe that throws counts as owned. The join `minecraft:register` leaves out ids owned at that moment.

**Remaining risk.** The target class `CustomPacketPayload$1` loads at the first login, not at boot, so if another mod breaks `CustomPayloadCodecMixin` the failure shows at that login, not at start-up.

| Case | Result |
|---|---|
| Codec supplied before the claim, either flow | The mod's codec **[spike]** |
| Codec supplied after the claim | The mod's codec from the next message **[spike]** |
| CONFIGURATION | Never served; mod codec or discard, as official **[spike]** |
| Cost, no plugin | One `instanceof` per custom payload sent, one volatile read per discarded message; less than today, since the `getCodec` wrap goes |
| Cost, served inbound message | The official lookup plus a few hash lookups; two lookups per plugin send |

### B.2 Channel tracking

- **Structure.** One object per connection (channel attribute) with a concurrent set of `ResourceLocation`, changed in place: the cost is the ids in the packet, not the ids held. `send` calls `contains`; only `pluginChannels()` copies, as Paper's getter does.
- **Cap: none of Eris's own, and no kick.** The hook sits on NeoForge's `addAll`, after its `maxAdhocChannelLimit` check (default 2048, range 1024 to 16384), and that set is changed nowhere else **[source]**, so the tracked set can never exceed that limit. Above it NeoForge disconnects the client, exactly as without Eris. Paper refuses channel 129 **[bytecode]**; Eris does not, because a large pack may register more. This is a recorded difference.
- **Main-thread bound.** Per connection, a `dirty` set holds the ids whose state differs from what plugins were told. Each real change **toggles** the id in it, so it never exceeds twice the limit. A packet queues **at most one task**, and none while one is pending. A run fires **at most 128 events** (what one Paper client can hold) and queues itself again for the rest.
- **Recorded difference.** A register and an unregister of one channel between two runs cancel out and fire nothing; Paper fires both. The final state is always reported.
- **No packet limiter.** Paper has one; official NeoForge does not, and adding one would change how mods' traffic is treated. Out of scope here. One plugin message is still one main-thread task, as on Paper without its limiter.

### B.3 Messages sent from `onDisable`

The payload carries everything its encoder needs (B.1 item 1), so encoding after `release` keeps the bytes **[spike]**. No shutdown order changes. `release` may clear all state.

### B.4 One source of truth for `PlayerRegisterChannelEvent`

The per-connection state of B.2 is the only source, and **one main-thread method, `reconcile`, is the only emitter**. The network thread changes the set, toggles `dirty` and schedules `reconcile`; it never carries a list of changes. `reconcile` does nothing until `onJoin` marks the connection joined; `onJoin` then calls it, which reports the CONFIGURATION channels and anything that arrived during the join, once. A task already queued finds `dirty` empty.

`reconcile` clears `dirty` even when no plugin listens to the events, so a later subscriber does not receive a backlog (Paper gives none). The `watching` flag is removed.

### B.5 `minecraft:brand`: match Paper, as a read-only observation

Paper's serverbound codec list is empty, so the brand arrives as raw bytes and reaches `dispatchIncomingMessage`; `StandardMessenger` reserves only `minecraft:register` and `minecraft:unregister` **[bytecode]**. Listening for the brand is therefore supported API.

- **Decision: match for listening.** While `minecraft:brand` is in the incoming set, plugins receive the brand re-encoded as a length-prefixed string. The game's `BrandPayload` and codec are untouched and mods still see it. No new Mixin: the existing `isModdedPayload` hook adds one type test.
- The client sends it when CONFIGURATION starts **[source]**, before the player exists on Eris. It is stored on the connection and delivered at join (Paper: during configuration). A later brand is delivered by the next main-thread run: of several that arrive between two runs, only the last one is delivered.
- **Sending stays refused**, as Paper's gate does in practice for a client that never registers the channel. Every other `minecraft:*` id stays reserved in both directions.
- `isReserved("minecraft:brand")` returns `false`, because it answers "would listening be ignored".
- Cost of matching: one stored string per connection on plugin servers, and later delivery than Paper. Cost of not matching: brand-detection plugins get a WARN and silently see nothing.

### B.6 Lost channel updates (blocking, found by the reviewer's race probe)

`ErisServer#incomingChannelsChanged` reads the Messenger and pushes the set without a lock; 92 of 20000 concurrent registrations left a channel unserved **[review]**. The read, the filter and the push run under **one lock** in the binding. `McPluginMessaging` drops its own `accepted` copy and reads the set of `PluginChannels`.

### B.7 Tests and gates

| Test | Pass criterion |
|---|---|
| FFAPI-shaped probe Mixins (inject at the WARN, cancellable; priorities 500 and 2000; `eris.test.mixinProbe`) | The mod codec is used in both flows, supplied before and after the claim; `send` and `isReserved` follow |
| Foreign payload on a claimed id with no codec | Same exception as with messaging off; never 0 bytes |
| WARN | Absent for a claimed id; present for an unclaimed id and with messaging off |
| Encode after `release` | Bytes identical |
| Clientbound decode of a claimed id above 32767 bytes | Bytes kept |
| Register during join; CONFIGURATION registration; late subscriber | One event; one event; no backlog |
| Flood | Bytes per packet do not grow between 128 and 2000 held channels; one pending task; at most 128 events per run and all delivered |
| Brand | Delivered at join and in PLAY; `BrandPayload` still reaches the game; other `minecraft:*` still reserved |
| Race (`RevRaceTest` turned into an assertion) | 0 lost of 20000 |
| `theRawCodecIsServedOnlyForFreeChannels` | Rewritten: `getCodec` no longer returns the raw codec |

Blocking before merge: B.1, B.2, B.3, B.4, B.6 with the tests above; `NoPluginAllocationGameTests` extended to a custom payload encode; `MixinAuditTest` on ATM10 with the new target; D1, D3 and D4 again (D4 covers ProtocolLib reading the payload). B.5 may follow. A run with the real FFAPI jar is a follow-up for `stability-perf-engineer`.

Known pack Mixins on these classes (ATM10, classes with "mixin" in their path): Cyclops Core (`checkPacket` head) and owo-lib (`@ModifyReturnValue` on `getCodec`); none targets `CustomPacketPayload$1`.
