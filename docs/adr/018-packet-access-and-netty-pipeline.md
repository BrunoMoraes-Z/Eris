# ADR-018: Packet access and the Netty pipeline (ProtocolLib)

- Status: **Accepted** (all three owner questions decided by owner 2026-12-21; D3 is dropped, see the owner questions)
- Date: 2026-12-21
- Relates to: ADR-009 (threading), ADR-012 and its M5 amendments (facade, shim rows), ADR-013 (NMS grant), ADR-017 (class transformer seam), ADR-028 and ADR-031 (mod veto, plugin cancel), ARCHITECTURE sections 8.3 and 8.4, `docs/PLUGIN-ROADMAP.md` sections 3.1 (track N3) and 5.3

Evidence tags: **[verified]** read in the ProtocolLib 5.3.0 sources or the cited Eris/Mixin file on 2026-12-21; **[investigator]** reported by `mc-internals-investigator` from the Arclight, Youer and NeoForge 21.1.268 trees, not re-read here; **[inferred]** not read, verify at implementation.

## Context

ProtocolLib 5.3.0 (GPL-2.0, Mojang-mapped, declared maximum 1.21.1, sha256 `a91028876b974f870e1ac90cb433a1a4cb06930a39f2c0edc50d6165e26e940d`) is a target plugin (ROADMAP N3). How it works **[investigator]**:

- Outbound: it replaces the private `Connection.channel` with a `NettyChannelProxy`; outbound events fire in `write` before every handler. Inbound: handler `protocol_lib_inbound_interceptor` after `decoder`; also `protocol_lib_inbound_protocol_getter` before `decoder` and `protocol_lib_wire_packet_encoder` after `encoder`. At accept it replaces the final `ServerConnectionListener.channels` with a `ListeningList`. It reads packet registries from `GameProtocols`/`ConfigurationProtocols` and the `IdDispatchCodec` fields, and the protocol from the `ProtocolInfo` field of `PacketEncoder`/`PacketDecoder`.
- It needs `MethodHandles.Lookup.IMPL_LOOKUP` (Unsafe) and ByteBuddy `INJECTION` to define subclasses of game classes in its own loader.
- It only touches packet types that have a listener **[investigator]**.

NeoForge 21.1.268 negotiates mod payloads during CONFIGURATION (`c:version`, `c:register`, `minecraft:register`, `neoforge:network`) inside the listener and `NetworkRegistry`, not as pipeline handlers, and adds `neoforge:splitter` and `neoforge:vanilla_filter` after `encoder` **[investigator]**. A ProtocolLib listener on `CUSTOM_PAYLOAD` can cancel or edit those payloads, which stalls or disconnects modded clients. This is the largest mod-stability risk of the stage (ROADMAP 5.3).

Blockers on Eris today:

1. **No public static `MinecraftServer` accessor.** `NetworkManagerInjector#inject` calls `FuzzyReflection.fromClass(MinecraftServer).getSingleton()` **[verified, `NetworkManagerInjector.java:75`]**, which looks for a public no-argument static method returning the class (or a public static field of the class's own type) **[verified, `FuzzyReflection.java:151`]**. Vanilla and NeoForge have neither, so ProtocolLib throws and disables itself. Arclight adds a Mixin member with a public/static access transform; Youer uses a Paper source patch **[investigator]**.
2. **The facade has no `CraftChatMessage`.** `WrappedChatComponent`'s static initializer binds `CraftChatMessage.fromString(String, boolean)` **[verified, `WrappedChatComponent.java:75`]**; a missing class fails the class and every chat wrapper. `CraftParticle`, `CraftSound`, `CraftPotionEffectType`, `CraftAdvancement` and `CraftMerchantRecipe` are also absent, off the main path **[investigator]**.
3. ProtocolLib's reflection heuristics depend on vanilla class shapes; a partial ATM10 Mixin scan found no conflict **[investigator]**.
4. Unproven: whether a plugin in a granted loader can `setAccessible` private and final game fields, use Unsafe and define classes (ByteBuddy `INJECTION`) on Eris.

## Options

1. **(a) Do nothing.** ProtocolLib stays disabled. Zero risk, but ProtocolLib is a dependency of many plugins.
2. **(b) `PacketBridge` first.** An Eris API that observes and edits a whitelist of clientbound vanilla packets at `Connection#send` (ROADMAP 5.3 plan 3). Safest for mods, but a hot-path Mixin, a new `bridge-api` contract, and ProtocolLib would still not run on it.
3. **(c) Real channel for NMS-granted plugins, minimal facade additions, an accessor, then a negotiation guard (recommended by the investigator).** Eris owns no pipeline hook. The plugin gets the real `Channel` through the existing NMS grant (ADR-013). `PacketBridge` deferred.

For the accessor (blocker 1):

- **A1. Public static `@Unique` method in a platform Mixin on `MinecraftServer`.**
- **A2. Access transformer.** An AT changes the access of an existing member; it cannot add a method. Not applicable. (It is also "broad" under ARCHITECTURE 8.3.)
- **A3. A `NmsShimRewriter` row (ADR-012 M5 ruling).** Rows rewrite bytecode call sites. ProtocolLib finds the accessor by reflection (`getMethods` filtered by shape), which the M5 ruling explicitly does not cover (condition 6). Not applicable.
- **A4. `@Overwrite`/`@Redirect`/coremod.** Forbidden (ARCHITECTURE 8.3).

## Decision

Option (c), in phases A and B; `PacketBridge` stays deferred until a plugin needs a supported subset and ADR-018 is amended.

### 1. The accessor mechanism: A1, as a recorded exception to the M5 member rule

`MinecraftServerAccessorMixin` in `versions/mc-1.21.1/platform`:

- Adds `@Unique(silent = true) public static MinecraftServer getServer()` to `MinecraftServer`, returning `ServerLifecycleHooks.getCurrentServer()` (NeoForge's own public holder; null before start and after stop). It adds no field, changes no existing method and has no injection point, so it cannot change behaviour: nothing in the game or in mods calls a member that did not exist.
- **Mixin allows it [verified].** `MixinPreProcessorStandard` (SpongePowered/Mixin master) renames only non-public `@Unique` methods; a public `@Unique` method keeps its name and is discarded with a WARN only if the target already has it (`silent = true` suppresses the WARN). The only static-visibility validation in that class is for fields ("contains non-private static field"). **[Verify]** against the Mixin version bundled in NeoForge 21.1.268 with a GameTest: the method is present via reflection, `Modifier.isPublic|isStatic`, and `FuzzyReflection`-style lookup (`getMethods`, no params, static, return type `MinecraftServer`) finds exactly one. If the target already has a same-signature member, the spike reports it and the name changes (the name is not load-bearing for ProtocolLib; WorldEdit's fast adapter, ROADMAP N2, wants `getServer`).
- **Reconciling the M5 rule.** The rule (ADR-012, M5 amendment) says "a member that CraftBukkit adds to a Minecraft class is not added to the game class (no Mixin that names a Bukkit type)". Its reasons were: the platform may not import Bukkit, and a CraftBukkit-shaped surface on game classes is visible to every mod. Exception, recorded here: **a member may be added to a game class when all hold** (a) it names only Minecraft and NeoForge types and no Bukkit or Eris type; (b) it is a pure accessor of state the game already holds (a static getter, no field, no behaviour change, no call into plugin code); (c) it is `@Unique(silent = true)`, so a mod or another Mixin that defines the same member wins and ours is discarded; (d) a plugin in `local/cache` or the roadmap needs it by reflection, so the shim-row route cannot serve it (the M5 condition-6 gap), with the Paper/Arclight shape cited; (e) a GameTest asserts it is applied (`MixinAudit.isApplied`, ARCHITECTURE 8.3, `require = 1`, explicit `priority`) and another asserts it returns the live server on the server thread and null before start; (f) it is listed in the README compatibility table. Each further member needs these six items. Members that need a field or a new constructor still go through the shim route or an ADR.
- **Cost and no-plugin parity.** One extra method in the class file, never called. No hook, no early-exit needed because there is no handler. Installed with and without plugins, like every Eris injection (CLAUDE.md priorities). Not conditional on the grant: the Mixin phase precedes plugin loading (ADR-002), and a conditional config plugin would add a second code path.
- The Mixin names no `Player`, `Bukkit` or Paper type, so ARCHITECTURE 6.2 holds.

### 2. Phases and facade additions

**Phase A (track N3-a, N3-b; starts now, no owner input).**

1. T0 spike and pipeline dump (below), run first: on a granted-plugin loader, `setAccessible` on `Connection.channel` and `ServerConnectionListener.channels`, `Lookup.IMPL_LOOKUP` via Unsafe, ByteBuddy `INJECTION` into the game classes' package, and a dump of handler names per phase (LOGIN, CONFIGURATION, PLAY) on ATM10. If a step fails, the cause is recorded here and the corresponding mitigation (an ADR amendment) is decided before more code; the gate is the spike, not the plan.
2. The accessor of decision 1.
3. `CraftChatMessage` in the facade (`versions/mc-1.21.1/craftbukkit`), exactly the members ProtocolLib binds plus the ones its `ComponentParser`/`WrappedChatComponent` use: `fromString(String, boolean)` returning `Component[]`, and the sibling methods that the call-site list from the real jar names (generated with the N2 call-site tool, not guessed).
4. The other five Craft classes (`CraftParticle`, `CraftSound`, `CraftPotionEffectType`, `CraftAdvancement`, `CraftMerchantRecipe`) are **not** added now.

**Evidence rule for every facade addition (same bar as the M5 rule, 5a-5e).** A class or member joins the facade only when (a) a plugin in `local/cache` or the roadmap calls it, shown by a call-site report of the pinned jar (class, member, descriptor, caller); (b) the Paper body is read with `javap -c` on the pinned build and cited in the Javadoc; (c) the body uses only vanilla, NeoForge or facade code, fires no event Paper does not fire and adds no Mixin naming a Bukkit type; (d) a unit test and a facade test cover it; (e) it is listed in the README table and ROADMAP. For ProtocolLib, (a) holds for `CraftChatMessage.fromString` (initializer path); the other five fail (a) today and wait for a call-site report from a ProtocolLib feature that a target plugin uses.

**Phase B (track N3-c; after Phase A tests T1-T3 pass).** A CONFIGURATION-phase negotiation guard (decision 3). Hiding configuration custom payloads from ProtocolLib was the owner's Q1 and is **not built** (decided by owner 2026-12-21).

### 3. The mod-payload policy

Mods first; plugins should act fully but must not break mods (owner rule; ADR-028, ADR-031 are about events and do not cover raw packets).

- **Phase A, default (D1): no hiding, no new hook, but a hard rule in the pipeline.** Eris never adds, removes, reorders or renames a handler of the NeoForge pipeline (`encoder`, `decoder`, `neoforge:splitter`, `neoforge:vanilla_filter`, `packet_handler`, ...). Plugins with the NMS grant (the only ones that can see `io.netty`, ADR-013) can add their own handlers; that is documented as an owner-granted risk, and the grant log line (ADR-013 decision 5) says that a granted plugin can touch the pipeline.
- **Phase B, default (D2): detect and warn.** `NegotiationGuard` (platform, NeoForge events/public API only): while a connection is in the CONFIGURATION phase it records the start time; if the phase has not finished after a threshold (default 30 s, below the vanilla login timeout) it logs one WARN per connection naming the connection, the phase, and the plugins that hold the NMS grant and registered a handler or listener (by name, from the grant list; the pipeline names `protocol_lib_*` identify ProtocolLib directly via `Channel#pipeline().names()`, a public Netty call). It changes nothing. Cost: a per-connection timestamp and a tick-bound check; early exit when the grant list is empty.
- **Phase B, optional (D3, Q1): protect. DROPPED (decided by owner 2026-12-21): not built, no `[packets]` table; the text below is kept only as the record of the rejected option.** `[packets] protect_negotiation = true` would hide the configuration-phase negotiation payloads from plugin listeners. Mechanism candidates (each needs `mc-internals-investigator` before it is chosen): a class transformer on ProtocolLib's listener dispatch (brittle, version-pinned to the 5.3.0 sha256, GPL-2.0 so no code copied, ADR-011) or an Eris-side pre-filter that removes the four negotiation channels from what the pipeline presents to a plugin handler. Side effect to state to the owner: hiding all configuration custom payloads also hides plugin-messaging registration traffic, so the protected set must be exactly the NeoForge negotiation set, not every payload. Not built until Q1 is answered.
- **Why observe-only is not the default in Phase A.** An observe-only guarantee cannot be enforced at the plugin's position in the pipeline: ProtocolLib acts in the channel proxy before every handler on the way out and in its own handler on the way in, so any Eris enforcement point would be after the plugin's edit. Enforcement therefore needs D3's transformer; until then the policy is documented risk plus detection.

### 4. Threading (ADR-009)

- Packet listeners run on Netty event-loop threads (inbound) or on the sending thread (outbound, often the server thread). ADR-009's contract applies unchanged: bridge methods marked `@MainThread` throw Paper's `IllegalStateException("Asynchronous ...!")` off thread, `@AnyThread` reads are racy snapshots, and the platform never blocks the server thread (decision 3 of ADR-009). A ProtocolLib listener that calls `World#getChunkAt`-style synchronous loads from a Netty thread therefore gets Paper's exception from the binding instead of blocking, which removes the deadlock shape in Arclight issue #1953 (a listener thread blocking on the main thread while the main thread waits on it) **[inferred; the issue itself was not read in this pass, verify with the investigator]**.
- What the binding cannot police: a granted plugin calling raw NMS (`ServerChunkCache#getChunk`) from a Netty thread; vanilla's off-thread `getChunk` blocks that thread on the server thread, a deadlock only if the server thread waits on that thread (for example, a synchronous flush inside a listener). That is the plugin's NMS-grant risk, documented with the grant; the platform adds no lock between the two (CLAUDE.md priorities).
- Test T5 (below) proves a listener that does an off-thread Bukkit chunk lookup neither deadlocks nor stalls ticks.
- Mixin/transformer code added by this ADR (the accessor) is thread-neutral: it reads NeoForge's `ServerLifecycleHooks.currentServer`, a volatile field.

### 5. Tests

Run on the ATM10 system test unless stated; each gets a differential run without ProtocolLib to prove no-plugin parity.

| Test | Content | Pass criterion |
|---|---|---|
| T0 | Pipeline dump and access spike: join a vanilla client and a NeoForge-lite client, dump `pipeline().names()` per phase, with and without ProtocolLib; run the access spike of Phase A step 1 | Names recorded in this ADR; spike steps pass or the failure is written into this ADR |
| T1 | ProtocolLib enabled; a test plugin listens to `Server.CHAT` (system chat) and `PlayerInfo` and counts packets | Counts match the server's own log of sent chat and player info; no ProtocolLib error in the log |
| T2 | Same plugin modifies a chat packet text and a PlayerInfo entry | The change is visible in the client packet trace (testkit `ClientJoinTest` client) |
| T3 | ProtocolLib with a listener on `CUSTOM_PAYLOAD` that only observes, then one that cancels everything; a modded client joins | Observe-only: negotiation completes and the packet trace equals the baseline; cancel-all: result recorded and the guard (D2) logs its WARN |
| T4 | A NeoForge-lite client (real negotiation registrations) joins with ProtocolLib active, later | Same trace as official NeoForge without ProtocolLib, for every phase |
| T5 | A listener doing an off-thread `World#getChunkAt` | Paper's exception is raised; ticks continue; no deadlock |

T4 is later: it needs the NeoForge-lite client from the testkit track.

### 6. Track split

| Track | Owner | Scope | Depends on |
|---|---|---|---|
| N3-a | `neoforge-platform-engineer` | `MinecraftServerAccessorMixin` with its GameTests (applied, public static, returns server), the Mixin-version check, plus the pipeline-dump hook used by T0 | none |
| N3-b | `paper-plugin-engineer` | `CraftChatMessage` in the facade (call-site report, `javap`, tests), the call-site report for ProtocolLib; the T0 access spike with a test plugin | N3-a for the accessor, may start the spike in parallel |
| N3-c | `neoforge-platform-engineer` | `NegotiationGuard` (D2) only; D3 is dropped | T1-T3 results |
| N3-t | `stability-perf-engineer` | T0-T5, no-plugin differential, ATM10 `MixinAuditTest` run covering the new Mixin | N3-a, N3-b |
| N3-d | `eris-architect` | Amend this ADR with T0 results; review of every new `bridge-api` surface (none planned) | T0 |

## Owner questions

- **Q1. Decided by owner 2026-12-21: no.** Eris does not hide the NeoForge negotiation payloads from ProtocolLib; only the D2 detect-and-warn guard is built and D3 is dropped. (Question as asked: should Eris hide configuration-phase NeoForge negotiation payloads (`c:version`, `c:register`, `minecraft:register`, `neoforge:network`) from ProtocolLib listeners, even though that needs a version-pinned class transformer on ProtocolLib? **Default: no hiding in Phase A; build only the D2 detect-and-warn guard; revisit with T3 evidence.** Phase A does not wait for this answer.)
- **Q2. Decided by owner 2026-12-21: yes (already landed, Amendment A).** May the accessor Mixin add `MinecraftServer#getServer()` to a game class, as the one exception to the M5 rule, under the six conditions in decision 1? **Default: yes (it is needed by ProtocolLib and by WorldEdit's fast adapter, and has no behaviour).**
- **Q3. Decided by owner 2026-12-21: no `[packets]` table** (D3 is dropped, so the table has no purpose). Should `eris.toml` get an `[packets]` table for D3 now?

## Consequences

- With the accessor, the NMS grant and `CraftChatMessage`, ProtocolLib may enable on Eris, with the risks listed above; without the grant ProtocolLib sees no game classes and stays disabled, as today.
- One new Mixin target class (`MinecraftServer`), no behaviour hook, no change to official NeoForge behaviour. Parity test: T3 and T4 baselines.
- The M5 amendment gains a narrow exception with six conditions; the member-adding exception must not be cited for CraftBukkit-shaped members (those keep the shim route).
- Risks: ProtocolLib uses Unsafe and ByteBuddy `INJECTION`, which may fail from a granted loader (blocker 4, T0); the heuristics may fail on a pack Mixin that changes a packet class shape (only a partial ATM10 scan done); a listener on `CUSTOM_PAYLOAD` can still break negotiation: with D3 dropped the only protection is the D2 warning and the documented NMS-grant risk (owner decision 2026-12-21).
- Not decided here: the `PacketBridge` (deferred); Folia-style packet scheduling; ViaVersion-style protocol translation (needs its own ADR).

## Still to verify

1. The Mixin version bundled in NeoForge 21.1.268 accepts the public static `@Unique` member (GameTest), and `MinecraftServer` has no same-signature member.
2. T0: access from a granted loader, handler names per phase.
3. The Arclight issue #1953 mechanism (investigator).
4. A complete ATM10 Mixin conflict scan for the packet classes ProtocolLib reflects on, and `MixinAuditTest` with the new Mixin.
5. The call-site report of ProtocolLib 5.3.0 for the facade members (decision 2).

## Amendment A (2026-12-21): the accessor mechanism as landed, and the T0 dump

Status of the ADR is unchanged. This amendment replaces decision A1 as written and rules on T0. Evidence tags as above.

### A.1 Mechanism: decision 1 and the Mixin check were wrong **[verified]**

- Mixin 0.8.7, bundled in NeoForge 21.1.268, rejects any non-private static method in a Mixin class: `MixinApplicatorStandard.checkMethodVisibility` (line 781) throws `InvalidMixinException` whatever `@Unique` says. The statement in decision 1 that "a public `@Unique` method keeps its name" was read from Mixin master and does not hold for a static method here. A1 as written cannot work; the "[Verify]" item in decision 1 and Still-to-verify item 1 are answered by this.
- What landed in commit f175f50:
  - `MinecraftServerAccessorMixin` declares `@Unique(silent = true) private static MinecraftServer getServer()` returning `ServerLifecycleHooks.getCurrentServer()`.
  - The public `IMixinConfigPlugin#postApply` hook in `ErisMixinPlugin` then clears `ACC_PRIVATE` and sets `ACC_PUBLIC` on that one method in the target `ClassNode`. If a same-signature member already existed before the Mixin (so ours was renamed or dropped), it changes nothing and logs INFO; if no such method was merged it also logs INFO.
  - This is the shape Arclight uses (`@TransformAccess`) **[investigator]**.
- **No reflection on Mixin internals.** The step uses only the public Mixin config-plugin API (`IMixinConfigPlugin#postApply`, a `ClassNode` it hands over) and ASM. The CLAUDE.md rule on Mixin internals is not touched.
- **M5 exception, restated.** A member may be added to a game class when all hold: (a) it names only Minecraft and NeoForge types, no Bukkit or Eris type; (b) it is a pure accessor of state the game already holds (a static getter, no field, no behaviour change, no call into plugin code); (c) it is declared `@Unique(silent = true)` and `private static` in the Mixin, and the only post-merge change is `postApply` widening that one method's access, doing nothing if a same-signature member already existed, so a mod's or another Mixin's member wins; (d) a plugin in `local/cache` or the roadmap needs it by reflection, so the shim-row route cannot serve it (M5 condition 6), with the Paper/Arclight shape cited; (e) a GameTest asserts it is applied (`MixinAudit.isApplied`, `require = 1`, explicit `priority`), that it is public and static with exactly one match for the `FuzzyReflection` shape, and that it returns the live server on the server thread; (f) it is listed in the README compatibility table. Each further member needs these six items and its own named `postApply` branch; a generic "widen anything" step is not allowed.
- **Condition (e), "null before start".** No GameTest can observe the not-started state (a GameTest runs only on a started server). That half rests on the NeoForge `ServerLifecycleHooks#getCurrentServer()` contract (null before start and after stop) and is not tested by Eris. The GameTests `serverAccessorAdded` and `serverAccessorIsUnique` cover the rest.
- The README note ("public static `MinecraftServer#getServer()`", same-signature mod member wins) is still accurate and is not changed.

### A.2 T0 ruling: the pipeline dump is a probe plugin, not Eris code

- Decision 2 step 1 and track N3-a ("the pipeline-dump hook used by T0") are replaced. **Eris gets no production hook and no test mod for the dump**; it must not add code whose only job is to report a pipeline, and the pipeline rule of decision 3 (D1) stays "Eris never touches it".
- The dump is done by a **probe fixture plugin in `test-plugins`** (NMS-granted through the ADR-013 test-server `[nms]` list, never in product code). On `PlayerJoinEvent` it reads the pipeline names of the joining player, by `((CraftPlayer) p).getHandle()` to the `ServerPlayer`, its `connection` (`ServerGamePacketListenerImpl`), that listener's `Connection`, and `channel`'s `pipeline().names()`, and logs one line per phase it can observe. It runs unchanged in three setups: Eris without ProtocolLib, Eris with ProtocolLib 5.3.0, and Paper 1.21.1 build 133 (the same probe jar, resolving `CraftPlayer` through the facade on Eris and CraftBukkit on Paper). The three lines are compared and the Eris lines are recorded in this ADR.
- **Phase coverage: PLAY only, plus source tables.** A join hook runs in PLAY, so only PLAY names can be observed from a plugin. CONFIGURATION and LOGIN names are **not** dumped in T0. They are taken from (a) the NeoForge 21.1.268 and vanilla sources (handler registration in `ServerConnectionListener` and `Connection#configureSerialization`, which `mc-internals-investigator` reads and tabulates) and (b) ProtocolLib's own constants, which gives the expected list. They are confirmed by a trace at the later NeoForge-lite client run (T4), where the client's negotiation is real; T0 does not wait for it. The pipeline during CONFIGURATION is the same `Channel` object, with the codec handlers swapped in place by phase changes, so a PLAY dump plus the source tables is enough to unblock the access spike; any difference found by T4 is an amendment, not a T0 failure.
- **Can a granted plugin reach those members? Not proven; two likely blockers, both for the T0 spike to answer, not for this ADR.**
  - The facade has `CraftPlayer#getHandle()` returning `ServerPlayer` (`versions/mc-1.21.1/craftbukkit`), and the NMS grant exposes `net.minecraft.*` and `io.netty.*` (ADR-013 decision 2), so the types resolve.
  - Visibility **[inferred, not read in this pass]**: `ServerPlayer#connection` is public in vanilla, but the `Connection` held by `ServerCommonPacketListenerImpl` is `protected` (a public getter may exist in the NeoForge patch set), and `Connection#channel` is private in 1.21.1 (ProtocolLib replaces the private field, see Context). There is no `channel()` method to call. If the probe has no public path, it uses `setAccessible(true)` on those fields, which is exactly the Phase A step 1 spike (blocker 4); whether a granted loader allows it depends on the Java module/`opens` state of the game layer, and a failure is written here and decided by amendment before more code.
  - `Connection#channel` may be a public field in some mappings; the probe tries the public path first and logs which path worked. The Paper run uses the same probe code, so a path that works on Paper but not on Eris is an Eris gap.
- Track N3-a loses the dump hook; N3-b owns the probe plugin together with the access spike; N3-t runs it in the three setups. The T0 row of the test table is read as "PLAY dump from the probe plugin in three setups, plus the access spike; CONFIGURATION and LOGIN names from source tables, confirmed in T4".


## Amendment B (2026-12-21): blocker B2 ruled, item copies are any-thread

Blocker B2 of the N3-b report (`McItems#nativeHandle` throws on the Netty thread that initialises `PacketContainer`) is decided in **ADR-009 Amendment B**: `ItemBridge#nativeHandle`, `#snapshotOfHandle` and `#applyToHandle` are `@AnyThread` and unguarded, as on Paper; no ProtocolLib special case; the platform engineer's change is listed there. Decision 4 (Threading) of this ADR is otherwise unchanged. The `CraftPlayer#getHandle` and `CraftWorld#getHandle` calls from Netty threads (`BukkitUnwrapper`, `BukkitConverters`) are not yet proven off-thread and are the next thing N3-b checks.
