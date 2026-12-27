# ADR-018: Packet access and the Netty pipeline (ProtocolLib)

- Status: **Accepted** (Amendments A to E, 2026-12-21; Amendment E corrects C.2 and D.3; all three owner questions decided by owner 2026-12-21; D3 is dropped, see the owner questions)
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
- **A3. A `NmsShimRewriter` row (ADR-012 M5 ruling).** Rows rewrite bytecode call sites. ProtocolLib finds the accessor by reflection (`getMethods` filtered by shape), which the M5 ruling explicitly does not cover (condition 6). Not applicable. (ADR-012's amendment of 2026-12-23 adds reflective rows for `Level` members, but none for `getMethods`; this accessor stays.)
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
4. The other five Craft classes (`CraftParticle`, `CraftSound`, `CraftPotionEffectType`, `CraftAdvancement`, `CraftMerchantRecipe`) are **not** added now. (Changed by Amendment F.)

**Evidence rule for every facade addition (same bar as the M5 rule, 5a-5e).** A class or member joins the facade only when (a) a plugin in `local/cache` or the roadmap calls it, shown by a call-site report of the pinned jar (class, member, descriptor, caller); (b) the Paper body is read with `javap -c` on the pinned build and cited in the Javadoc; (c) the body uses only vanilla, NeoForge or facade code, fires no event Paper does not fire and adds no Mixin naming a Bukkit type; (d) a unit test and a facade test cover it; (e) it is listed in the README table and ROADMAP. For ProtocolLib, (a) holds for `CraftChatMessage.fromString` (initializer path); the other five fail (a) today and wait for a call-site report from a ProtocolLib feature that a target plugin uses.

**Phase B (track N3-c; after Phase A tests T1-T3 pass).** A CONFIGURATION-phase negotiation guard (decision 3). Hiding configuration custom payloads from ProtocolLib was the owner's Q1 and is **not built** (decided by owner 2026-12-21).

### 3. The mod-payload policy

Mods first; plugins should act fully but must not break mods (owner rule; ADR-028, ADR-031 are about events and do not cover raw packets).

- **Phase A, default (D1): no hiding, no new hook, but a hard rule in the pipeline.** Eris never adds, removes, reorders or renames a handler of the NeoForge pipeline (`encoder`, `decoder`, `neoforge:splitter`, `neoforge:vanilla_filter`, `packet_handler`, ...). Plugins with the NMS grant (the only ones that can see `io.netty`, ADR-013) can add their own handlers; that is documented as an owner-granted risk, and the grant log line (ADR-013 decision 5) says that a granted plugin can touch the pipeline.
- **Phase B, default (D2): detect and warn.** `NegotiationGuard` (platform, NeoForge events/public API only): while a connection is in the CONFIGURATION phase it records the start time; if the phase has not finished after a threshold (default 30 s; not related to a login timeout, see E.5) it logs one WARN per connection naming the connection, the phase, and the plugins that hold the NMS grant and registered a handler or listener (by name, from the grant list; the pipeline names `protocol_lib_*` identify ProtocolLib directly via `Channel#pipeline().names()`, a public Netty call). It changes nothing. Cost: a per-connection timestamp and a tick-bound check; early exit when the grant list is empty.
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


## Amendment C (2026-12-21): T0 to T5 results, G3 (configuration payload reorder), G4, and the guard's coverage

Rulings of `eris-architect` on gaps G3 and G4 of `docs/PLUGIN-ROADMAP.md` 5.3b (branch `worktree-agent-a5ef50a7f173fc665`). Evidence tags as above; **[investigator]** is `mc-internals-investigator` reading NeoForge 21.1.268, Paper 1.21.1 build 133 and ProtocolLib 5.4.0 and `f357ac8`. G2 is ruled in ADR-035 Amendment E, G5 in ADR-037.

### C.1 What T0 to T5 established (replaces the predictions of decisions 4 and 5)

- **T0 names [verified, PLAY phase, Eris without ProtocolLib].** `timeout, splitter, decompress, FlowControlHandler#0, decoder, prepender, compress, encoder, neoforge:vanilla_filter, unbundler, hackfix, packet_handler, TailContext`. With ProtocolLib the same list plus `protocol_lib_inbound_protocol_getter` (before `decoder`), `protocol_lib_inbound_interceptor` (after it) and `protocol_lib_wire_packet_encoder` (after `unbundler`); NeoForge's handlers and their order are identical (asserted). Paper build 133 has the same shape except `FlushConsolidationHandler#0` first and no `neoforge:vanilla_filter`. LOGIN and CONFIGURATION names stay source tables, confirmed at T4 (Amendment A.2).
- **T5 [verified]: decision 4's prediction was wrong.** A ProtocolLib listener asking for `World#getChunkAt` on a Netty thread gets `loaded true` on Paper and on Eris; neither throws, the connection stays usable and ticks continue. `getChunkAt` is not a `catchOp` method (ADR-009 decision 2, class 2), so Eris matches Paper. The pass criterion of T5 now reads "returns as on Paper, no deadlock, ticks continue", and the "[inferred]" sentence about Arclight issue #1953 in decision 4 is withdrawn: the no-deadlock property is the one measured, not the exception.
- **T3 [verified, with one gap].** A listener that only observes `CUSTOM_PAYLOAD` completes the join with the same payload set; the order changes (G3). A listener that cancels `c:register` keeps the client in CONFIGURATION and the guard logs one WARN naming ProtocolLib.
- **The guard's coverage limit [verified].** `NegotiationGuard` starts its clock when NeoForge registers the configuration tasks (`RegisterConfigurationTasksEvent`, after the client's pong). A stall before that (the `neoforge:network` query round trip, a cancelled pong) is **not covered**. This is accepted: covering it needs a pipeline handler or a listener swap, both forbidden by D1. Decision 3 D2 is read with this limit, and the README states it.

### C.2 G3: ProtocolLib reorders NeoForge's configuration payloads. Ruling: fix it, in the send path, armed only for granted plugins

**Facts [investigator].** NeoForge sends its negotiation payloads from the Netty thread (`handleLoginAcknowledgement`, `handlePong` and `handleCustomPayload` have no `ensureRunningOnSameThread`). Paper moves `startConfiguration` to the server thread, so its payloads are sent from the server thread in order. ProtocolLib (`NettyChannelInjector#processOutbound`, lines 518-523) reschedules a packet that has a synchronous listener when it is sent off the main thread, and passes unobserved packets straight through; the observed payload therefore arrives after later unobserved packets. Neither ProtocolLib 5.4.0 nor `f357ac8` changes this. The ordering of `minecraft:brand`, `c:version` and `c:register` against the ping, feature flags and known packs is protocol-visible, and NeoForge's negotiation depends on it.

**Options.**

1. **Do nothing; document.** A listener on `CUSTOM_PAYLOAD` makes the order random per run; a vanilla client may lose the brand. Many ProtocolLib plugins listen on `CUSTOM_PAYLOAD` (proxy and anti-cheat plugins). Rejected: it violates the owner's rule that plugins must not break joins.
2. **Paper-style: hop NeoForge's handlers to the server thread.** Changes mod behaviour (mod tasks and `RegisterConfigurationTasksEvent` listeners would run on another thread). Rejected: mod stability first.
3. **Wrap the send path for granted plugins (adopted).** A MixinExtras `@WrapWithCondition` (explicit `priority`, `require = 1`, no `@Redirect`/`@Overwrite`) on the `Connection#send(Packet, PacketSendListener, boolean)` call inside `ServerCommonPacketListenerImpl#send(Packet, PacketSendListener)` in `versions/mc-1.21.1/platform` (form amended in C.2.1; the first form was a `@WrapMethod`). It is **not** a pipeline handler and does not touch the NeoForge pipeline (D1 holds: D1 forbids adding, removing, reordering or renaming handlers; a method wrapper on the listener's own send adds none, and ADR-018's own accessor already established that Eris injections are always installed and exit early). The earlier ROADMAP sentence "Not a hook of Eris" is withdrawn for G3: it is an Eris-side fix.

**Decision: option 3**, with these rules (**rules 1, 2, 4, 6 and 7 are amended by E.2 to E.4**) (each has a named test, `ConfigSendOrderTest` in the platform GameTests or `ProtocolLibConfigOrderTest`):

1. **Armed condition (amended by E.3).** The wrapper acts only while `NegotiationGuardState.grantedPluginEnabled()` (the same condition that arms `NegotiationGuard`) is true: one volatile read, then `original.call` unchanged. With no granted plugin the trace is byte-identical to official NeoForge (test: no-grant run, same trace as today).
2. **Scope (latency corrected by E.4 item 6).** Only when `this` is a `ServerConfigurationPacketListenerImpl` and the calling thread is not the server thread. A send made on the server thread with an empty per-connection queue goes straight through. Mods, handlers, tasks and `RegisterConfigurationTasksEvent` stay on Netty; only the **send** is deferred, so the cost is at most one tick of latency per deferred packet during CONFIGURATION, once per login.
3. **Eager validation.** `NetworkRegistry.checkPacket` (NeoForge's own payload validation, which throws on the caller) runs on the caller thread before deferral, so a mod that sends a bad payload still gets NeoForge's exception on its own thread. The packet is then handed to `server.execute` and the original `send` is called there.
4. **FIFO and no overtaking (server-thread sends: E.4 item 1).** Once one send of a connection has been deferred, **every** later send on that connection in the CONFIGURATION phase joins the same per-connection queue, including sends made on the server thread, until the queue has drained. Otherwise a direct send overtakes a queued one (test: interleave Netty-thread and server-thread sends, assert wire order equals call order).
5. **`PacketSendListener`.** Passed through unchanged to the deferred call; it fires when the original `send` would have fired it.
6. **Terminal packets and `close()` (superseded by E.2: nothing is discarded).** A disconnect (`ClientboundDisconnectPacket`, `disconnect(...)`) and `Connection#disconnect`/`close` called off the server thread **bypass** the queue: the connection's queued sends are discarded, the disconnect goes straight through on the caller thread. A deferred disconnect would be lost when `close()` ran first (test: a mod kicks from a Netty task during CONFIGURATION, the client sees the disconnect).
7. **Landing after GAME (superseded by E.4 item 2).** The client's `ServerboundFinishConfigurationPacket` is handled through the same server queue (`ensureRunningOnSameThread`), so only a send enqueued after that point can land after `setupOutboundProtocol(GAME)`. At drain time the wrapper checks the connection's outbound protocol is still CONFIGURATION; if not it drops the packet and logs one WARN (connection, packet class). A configuration packet is never encoded in GAME. A connection that closed before the drain drops its queue silently.
8. **Cleanup.** The per-connection queue is a field-less side table keyed by connection and removed at phase change or disconnect (a `@Unique` field on the listener is allowed only if the Mixin audit passes; a weak map is the default). The wrapper allocates nothing when unarmed.

**Acceptance.** The disabled test `anObservingListenerKeepsTheNegotiationOrder` and the disabled Eris assertion in `ProtocolLibConfigOrderTest` are re-enabled and pass in 10 consecutive runs; the T3 observe-only trace equals the baseline; a no-grant run is byte-identical to official NeoForge; `MixinAuditTest` on ATM10 lists the new Mixin.

**Residual risk [stated, not hidden].** An asynchronous ProtocolLib listener ("Protocol Worker") reorders by design on Paper as well; this ruling fixes the synchronous case only. A vanilla client's trace can still differ from Paper by the one-tick deferral. The ATM10 stack (many mod configuration tasks sending from tasks) must run T4 with ProtocolLib before the wrapper is trusted there.

### C.2.1 Amendment (2026-12-21): the send wrap is a `@WrapWithCondition` on the inner `Connection#send` call

**Why.** `@WrapMethod` on `send` allocated 64 B per call instead of 48 in some allocation-gate runs. The likely cause is that the `Operation` was not always scalar-replaced **[inferred, no JIT output]**. The `@WrapWithCondition` form allocates no `Operation` by construction, and measured 48 B per call in 30 of 30 runs **[engineer, measured]**. The decision rests on the measurement, not on the inferred cause.

**Review at the source [source: NeoForge 21.1.268 `ServerCommonPacketListenerImpl` and `ServerConfigurationPacketListenerImpl`, decompiled sources of the pinned build].** After the wrap point the method is only `Connection#send` inside a `try`; before it, `NetworkRegistry.checkPacket` and `if (isTerminal()) close()` have already run on the caller thread. Rules 1 to 8 hold with these readings:

- **Rule 3 (eager validation)** holds by construction: `checkPacket` precedes the wrapped call.
- **Rules 4 and 5** are unchanged: the queue stores the arguments of the skipped call, including the listener and the flush flag.
- **Rule 6** (superseded by E.2) holds: a `ClientboundDisconnectPacket` returns `true` from the condition and discards the queue; the `disconnect(DisconnectionDetails)` `@WrapMethod` discards before the original runs. That wrap is not hot and stays a `@WrapMethod`.
- **Rule 7** (superseded by E.4) holds: the drain checks the connection and the encoder protocol before `Connection#send`.
- **Other mods' injections into `send`** now run on the **caller** thread (before the deferral), not on the server thread at drain. That is the thread NeoForge gives them today without plugins, so it matches official NeoForge better than the first form. A mod that `@Redirect`s the same `Connection#send` call cannot coexist with a second redirect on it; `@WrapOperation` and `@WrapWithCondition` chain. `MixinAuditTest` on ATM10 is the check.
- **A deferred `ClientboundFinishConfigurationPacket` marks the listener closed at call time.** The only reader of `closed` in 1.21.1 is `checkIfClosed`, used by the keep-alive tick: once closed, no keep-alive is sent and the connection is kicked if it is still open 15 s after `closedListenerTime`. The early mark moves that clock earlier by the deferral, one tick (50 ms) against 15 s, and the field is written from Netty in official NeoForge as well. Harmless **[source]**.
- **Later sends between the call and the drain** join the queue (rule 4), so they stay behind the finish packet. A configuration packet sent after the drain meets an unconfigured encoder, and a configuration packet that reaches the drain after the protocol left CONFIGURATION is dropped with one WARN (rule 7), as vanilla would fail to encode it.
- **The client's finish acknowledgement** cannot be sent before the client has received the finish packet, and the packet leaves in the drain. `handleConfigurationFinished` runs through `ensureRunningOnSameThread`, so it is queued on the server executor after the drain that sent the finish packet **[source plus protocol order]**. `setupOutboundProtocol(GAME)` therefore never precedes the deferred finish.
- **Exceptions.** A failure inside the deferred `Connection#send` no longer reaches the caller (vanilla wraps it in a `ReportedException` on the caller). The queue logs it; the caller had returned already. Accepted, stated.

**Ruling: approved.** Not verified here: the JIT explanation of the 64 B, and the `MixinAuditTest` run on ATM10 with the new form.

### C.3 G4: `neoforge:auxiliary_light_data` is typed as CONFIGURATION. Ruling: upstream defect, documented, no workaround

**Facts [investigator].** NeoForge bundles an `auxiliary_light_data` custom payload with every chunk. ProtocolLib types bundle sub-packets through the class-only `PacketType.fromClass`, so for the shared `ClientboundCustomPayloadPacket` class the last registration wins, which is CONFIGURATION. A listener on `Play.Server.CUSTOM_PAYLOAD` never sees these payloads; one on `Configuration.Server.CUSTOM_PAYLOAD` sees them in play.

**Decision.** Not worked around: a workaround means altering ProtocolLib's type table or the packet bundle path, which is a class transformer on a third-party jar (ADR-011, D3 dropped) or a change to the NeoForge payload. It is a ProtocolLib defect, not an Eris fault, and mods are unaffected. Record: the strict test `ProtocolLibPayloadPhasesTest` stays `@Disabled` with this ADR as the reason; the README names it under ProtocolLib; the owner is told. Revisit only if a ProtocolLib release types bundles by protocol.

### C.4 Tracks

| Track | Owner | Scope |
|---|---|---|
| N3-e | `neoforge-platform-engineer` | `ConfigSendOrderMixin` (`@WrapWithCondition`, see C.2.1) with rules 1 to 8, the per-connection queue, the shared armed flag with `NegotiationGuard`, GameTests for rules 3, 4, 6, 7 |
| N3-f | `stability-perf-engineer` | Re-enable the two disabled G3 assertions, no-grant byte-identical trace, interleave and terminal tests, T4 later; keep the G4 test disabled with the ADR reference |
| N3-g | `eris-architect` | This amendment; README line for G4 and for the guard limit |

## Amendment D (2026-12-21): G3 inbound half, the pong is held behind ProtocolLib's inbound hop

Ruling of `eris-architect` on the second G3 mechanism found while landing C.2 (send half, `9de8c3f`). Evidence tags as above. **[source]** means read in this review: NeoForge 1.21.1 `ServerConfigurationPacketListenerImpl.java.patch` and ProtocolLib 5.3.0 `NettyChannelInjector`; **[engineer]** is the T3 trace and the log line `plibprobe: thread in minecraft:register Server thread`. Three claims are **not** source-read and are listed under D.6: the exact 21.1.268 body of `handlePong`/`runConfiguration`, vanilla's handler threading, and `ProtocolScheduler#runTask`.

### D.1 Facts

- **NeoForge [source].** `startConfiguration()` sends the unregister and register payloads and `ModdedNetworkQueryPayload`, then ping id 0; the vanilla body moved to `runConfiguration()`. `handlePong` calls `super.handlePong`, and on id 0 either returns (client is not NeoForge and `initializeOtherConnection` fails) or calls `runConfiguration()`. `handleCustomPayload` sets the connection type to NeoForge on the query answer and calls `initializeNeoForgeConnection`. None of these is moved to the server thread; they run on the Netty event loop in arrival order.
- **ProtocolLib 5.3.0 [source].** `processInboundInternal` checks `hasMainThreadListener(type) && !Bukkit.isPrimaryThread()`; if true it re-enters itself through `ProtocolLibrary.getScheduler().runTask(...)` and returns. After the listeners ran on the main thread it fires the packet down the pipeline through `ensureInEventLoop(eventLoop, () -> ctx.fireChannelRead(packet))`. Only packet types with a synchronous listener hop; the others (the pong) continue immediately.
- **Consequence [engineer, consistent with the source].** The hopped `minecraft:register` reaches NeoForge's listener a tick later than the unhopped pong, so `runConfiguration` has already run when the client's register or query answer is still queued. `configureModdedClient` is gated on `hasChannel(c:version) && hasChannel(c:register)` (`ConfigurationInitialization.java:47-52`); `NetworkRegistry.hasChannel` (602-620) reads three sources: the payload setup set by the query answer, the common channels, and the ad-hoc channels filled by the client's `minecraft:register` (`onMinecraftRegister`, :693). Both calls are false because register or the query answer was not processed yet. The `c:version` and `c:register` packets are later answers to server tasks; the pong does not overtake them. A listener on the PONG type itself hops the pong too; the wrapper then runs after that hop, which adds one tick and is still correct. The same hop applies to the `neoforge:network` answer (also a configuration `CUSTOM_PAYLOAD`). **That one is worse**: `handlePong` would then read a connection type that is not yet NeoForge and take the `initializeOtherConnection` branch for a real NeoForge client. Treat it as the same defect, not a separate one, and as **unmeasured until T4**.
- **Eris cannot observe the hop.** The hop sits in ProtocolLib's `protocol_lib_inbound_interceptor`, which is before `packet_handler` (C.1). Counting packets in Eris would need a pipeline handler or a listener swap, both forbidden by D1.

### D.2 Options

| | No plugins | Cost | Risk to mods | Paper |
|---|---|---|---|---|
| (a) hold the pong behind the hop | Unarmed: one volatile read, then `original.call`; byte-identical to NeoForge | One scheduler tick (<= 50 ms) once per login, armed servers only | Handlers keep their thread (Netty). Only the pong's arrival is delayed. Mods that send in tasks see a later start, nothing else | Same hop exists on Paper. Paper's `handlePong` is empty with no ensure, and Paper starts configuration inline with no pong gate, so it has no register-before-pong dependency **[verified, D.6]**. Paper does call `ensureRunningOnSameThread` for `DiscardedPayload` custom payloads (`handleCustomPayload`), which does not matter here |
| (b) exempt negotiation channels from the hop | n/a | Needs a change inside ProtocolLib's listener manager or a pipeline handler | A listener would run on Netty instead of the main thread; plugins calling Bukkit API from it break | Paper does not do it |
| (c) detect and warn only | Identical | None | Leaves a modded client on the `initializeOtherConnection` branch, possibly kicked, and a vanilla client without the common tasks | n/a |
| (d) hop the handlers to the server thread | Identical when unarmed | Per packet | Rejected by C.2 option 2: mod tasks and `RegisterConfigurationTasksEvent` would change thread | Paper's choice only for `startConfiguration` |

### D.3 Decision: option (a), as a wrapper on the pong, armed only for granted plugins

**This is not C.2 option 2.** Option 2 moved handlers to the server thread. Here the handler body still runs on the event loop; the only server-thread step is a no-op marker task whose purpose is to be *later in the scheduler queue than ProtocolLib's hop*. The handler's thread, the mod tasks and `RegisterConfigurationTasksEvent` are unchanged. Option (b) is rejected because it reverses the contract of a synchronous listener; option (c) is kept only as the fallback in rule 7.

Rules (each has a test in D.5; rules 2 and 6 are amended by E.3 and E.6, latency by E.4 item 6):

1. **Mixin.** `@WrapMethod` (MixinExtras, explicit `priority`, `require = 1`, no `@Redirect`/`@Overwrite`) on `ServerConfigurationPacketListenerImpl#handlePong(ServerboundPongPacket)`. A `@WrapMethod` is kept here, against the C.2.1 lesson, on purpose: `handlePong` runs once per login, so an `Operation` allocation is not a hot-path cost, and the hold has to cover the whole body (`initializeOtherConnection` reads the connection type that the held register fills), which a `@WrapWithCondition` on the inner `runConfiguration()` call would leave out. The deferred task calls `original.call` from the event loop; the `Operation` is a stateless call to the synthetic original **[inferred, MixinExtras behaviour not read]** and the first GameTest (D.5-1) must call it from the event loop in `versions/mc-1.21.1/platform`, in the same class family as `ConfigSendOrderMixin`. It is listed in `MixinAuditTest`.
2. **Armed condition.** Only while `NegotiationGuardState.grantedPluginEnabled()` is true (same flag as C.2 rule 1) **and** the packet id is 0. Otherwise `original.call` unchanged: no allocation, no queue, no log.
3. **Hold.** When armed, the wrapper does not run `original`. It calls a new port `ConfigurationOrderPort#afterPluginInboundHops(Runnable)` (decision D.4), which enqueues a sync task on Eris's `plugin-runtime` `Scheduler`. That scheduler orders by `(nextRun, sequence)` and runs a delay of 0 on the next tick, so a task enqueued after ProtocolLib's hop runs after it, in the same tick or later **[verified, D.6]**.
4. **Return to the event loop.** The scheduled task does not call the handler. It calls `connection.channel().eventLoop().execute(() -> original.call(...))`. ProtocolLib's hop already submitted its fire through the same event loop earlier in the same main-thread run, and the event loop is FIFO, so the held register and the neoforge answer are handled **before** the pong. `handlePong` and everything it calls therefore run on Netty, as in NeoForge.
5. **Only the pong is held.** Client packets that follow the pong are answers to packets the server sends from `runConfiguration`, so they cannot arrive earlier than the server's own sends. Client information and the brand precede the pong. No queue of later packets is built, and no handler other than `handlePong` is wrapped. If a client sends an unsolicited configuration packet inside the window it is handled as on NeoForge (immediately).
6. **Connection lifecycle.** On the event-loop step, if the connection is no longer connected or the listener is no longer the connection's current packet listener, drop the pong silently (the connection is gone or has moved on). No per-connection state is kept: the task captures the listener and the packet, so there is nothing to clean.
7. **Failure to schedule.** If the port is unavailable, the scheduler is closed or the enqueue throws, run `original.call` inline and log one WARN naming the connection. The guard (D2) stays the only safety net and is unchanged. A slow tick delays the join by that tick; there is no timeout of its own.
8. **Single-owner constraint.** The task is owned by Eris's internal scheduler owner, not by a plugin, so it survives a plugin being disabled. If ProtocolLib is disabled its own hop is cancelled, as on Paper, and the join proceeds with the pong one tick later. If ProtocolLib's owner is blocked, its hopped packets are dropped as for any blocked plugin (`Scheduler.java:165`); the pong is released regardless.

### D.4 Contract: a new bridge port (architect-reviewed)

`dev.brms.eris.bridge.ConfigurationOrderPort` in `bridge-api`, no Minecraft or Paper types:

```java
public interface ConfigurationOrderPort {
    @AnyThread
    void afterPluginInboundHops(Runnable task);
}
```

Final contract (the interface is in `bridge-api`, `ConfigurationOrderPort`): `@AnyThread` because `handlePong` runs on Netty. The task runs on the server thread, never inline, no earlier than every synchronous plugin task queued before the call. A scheduling failure is signalled by an unchecked `RejectedExecutionException` with nothing queued; the platform catches it, runs `original.call` inline and logs the single WARN (rule 7). The port never logs that WARN itself, so the platform owns the message and the connection name.

**How the platform obtains it.** `PluginService` already holds the `PluginBinding` of the plugin layer and calls `NegotiationGuard.arm` after `binding.start`. `PluginBinding` gains `default Optional<ConfigurationOrderPort> configurationOrder() { return Optional.empty(); }` (track P3-a, in `plugin-runtime`, which already imports `bridge-api`), and `PluginService` passes it to a platform-side holder with a `volatile` field set at arm and cleared at disarm, the same lifecycle as `NegotiationGuardState`. The Mixin reads the holder; it imports nothing from `plugin-runtime`. No `ServiceLoader` (the holder is set by the code that created the layer, so there is no class-loader question). Absent means unarmed.

Implemented in `plugin-runtime` over `Scheduler` (delay 0, internal owner), published through the existing `ApiHolders` style holder. The platform Mixin reads the holder; it imports nothing from Paper or `plugin-runtime`. Absent holder means unarmed (rule 7). The method name states the guarantee so a later scheduler change cannot silently weaken it; the guarantee is tested (D.5-3).

### D.5 Tests

1. `ConfigPongHoldTest` (platform GameTest, no plugins): `handlePong` runs inline, no scheduler call, same thread; trace equals NeoForge.
2. Unit test of the Mixin guard logic: unarmed, armed with id != 0, armed with id 0, port absent (inline plus one WARN), disconnected connection (dropped).
3. `SchedulerOrderTest` in `plugin-runtime`: a task enqueued from a non-server thread after another task runs after it, across a tick boundary; the port runs on the server thread, never inline.
4. `ProtocolLibConfigOrderTest` (T3, re-enable the disabled Eris assertion): an inbound `CUSTOM_PAYLOAD` listener, vanilla client; the trace equals the baseline and includes the two `0x1` packets; 10 consecutive runs. A control run with a listener on another type shows no change and no hold side effect.
5. **T4 (mandatory before D is trusted)**: a real NeoForge client against the ATM10 stack with ProtocolLib and a `CUSTOM_PAYLOAD` listener. Assert the connection type is NeoForge at `handlePong`, the client joins, and common tasks registered. A run with the wrapper forced off must reproduce the defect (proves the test discriminates).
6. A listener that cancels `c:register` still ends in the guard's WARN (C.1 T3 unchanged).
7. `MixinAuditTest` on ATM10 lists the new Mixin; no-grant run byte-identical to official NeoForge.

### D.6 Still to verify

- Verified (N3-j, mc-internals-investigator) against the NeoForge 21.1.268 userdev patches and sources, javap of Paper build 1.21.1, and ProtocolLib tags 5.3.0 and 5.4.0, whose inbound injector and `DefaultScheduler` are byte-identical:
  - (i) `handlePong` calls `super.handlePong`, which is empty. Then, on id 0, it calls `initializeOtherConnection` if the connection type is not NeoForge, and then `runConfiguration`, all on the network thread. `configureModdedClient` is gated on `hasChannel(c:version)` and `hasChannel(c:register)`, which read the negotiated setup, the `c:register` channel and the ad-hoc channels filled by `minecraft:register`.
  - (ii) Paper's `handlePong` has no ensure and no pong gate. Paper does call `ensureRunningOnSameThread` for `DiscardedPayload` custom payloads, which does not matter here.
  - (iii) ProtocolLib's inbound hop is `ProtocolLibrary.getScheduler().runTask`, then `DefaultScheduler`, then Bukkit `runTask`, which on Eris is `ErisScheduler` with delay 0. It re-injects with `ensureInEventLoop(ctx.channel().eventLoop(), ...)`, which from the main thread is `eventLoop.execute`. The Eris Scheduler orders by (nextRun, sequence) under one lock, so the FIFO argument holds, except when the ProtocolLib owner is blocked.
- Still open: confirm that `hasMainThreadListener` is false for an async-only listener (the code that fills `mainThreadPacketTypes` in `PacketFilterManager`), and how `Util.isUsingFolia` is computed, so the Folia scheduler branch is known not to be taken on Eris.
- The T4 measurement of D.1's worse case. If T4 shows the NeoForge answer is *not* hopped (for instance a mod channel handled earlier), D.3 still stands because it also fixes the two skipped tasks.
- Residual risk **[stated]**: a main-thread-hopped listener that is slow delays the join by its own run time; asynchronous listeners reorder by design, on Paper too.

### D.7 Tracks

| Track | Owner | Scope |
|---|---|---|
| N3-h | `neoforge-platform-engineer` | `ConfigPongHoldMixin`, rules 1 to 8, test D.5-1/2/7 |
| P3-a | `paper-plugin-engineer` | `ConfigurationOrderPort` implementation in `plugin-runtime`, `SchedulerOrderTest` (the `bridge-api` interface is added by the architect with this amendment's implementation PR) |
| N3-i | `stability-perf-engineer` | D.5-4 to D.5-6, T4 |
| N3-j | `mc-internals-investigator` | D.6 items i to iii |

## Amendment E (2026-12-21): disconnects keep the queue, arming follows enabled plugins, corrections to C and D

Ruling of `eris-architect` after a full review of the G3 code. It replaces C.2 rules 1, 2, 4 (server-thread half), 6 and 7, and D.3 rule 2 (arming) and rule 6; everything else in C and D stands. Evidence: **[source]** read for this amendment in the decompiled sources of NeoForge 21.1.268 or in ProtocolLib 5.3.0 (tag `5.3.0`); **[Eris]** read in the Eris code; **[inferred]** not run or measured. Nothing here had been implemented or tested when it was written.

### E.1 Facts

- **B1 [source].** `NetworkRegistry.initializeNeoForgeConnection` sends `ModdedNetworkSetupFailedPayload` and then calls `listener.disconnect(...)`, on the Netty thread. C.2 rule 6 discards the first and sends the second, so the client gets the generic "incompatible" text and never the list of mods. This happens with any granted plugin, with or without a packet listener. Official NeoForge writes both.
- **Flushing on the caller does not fix it [source].** `NettyChannelInjector#processOutbound` reschedules a packet with a synchronous listener whenever the caller is not the main thread. Flushed from Netty, an observed failure payload would be rescheduled and the channel closed before it is written. From the server thread the listeners run inline and the write is queued on the event loop in call order.
- **An observed disconnect packet is worse [source].** ProtocolLib's reschedule calls `sendClientboundPacket(packet, null, true)`, which drops the `PacketSendListener`. That listener is what closes the connection. A kick from Netty with a synchronous listener on the disconnect packet therefore never closes by itself.
- **What `disconnect` does [source].** `ServerCommonPacketListenerImpl#disconnect(DisconnectionDetails)` sends the packet with a listener that closes the channel, calls `setReadOnly()`, then `server.executeBlocking(handleDisconnection)`. From Netty the write and close are immediate and the thread then blocks, without a limit, until the server thread runs the task. From the server thread the write and close are queued on the event loop and `disconnect` returns with the channel still open.
- **NeoForge relies on the channel being closed after a Netty disconnect [source].** `checkCommonVersion` carries on into `finishCurrentTask` after its disconnect; only `isAcceptingMessages()` (`connection.isConnected()`) stops the next task from starting. `Connection#channelRead0`, `PacketUtils.ensureRunningOnSameThread` and `startNextTask` are all gated by it.
- **Every NeoForge kick in CONFIGURATION goes through the listener [source, all callers searched].** `IPayloadContext#disconnect` and the configuration tasks call `listener.disconnect`. No vanilla or NeoForge code passes a `ClientboundDisconnectPacket` to the listener's `send`; the four places that build one outside `disconnect` call `Connection#send`.
- **Stopped server [source].** Once `isStopped()` is true, `execute` and `executeBlocking` run inline on the caller. A task queued just before that may never run.
- **Task latency [source].** `MinecraftServer#shouldRun` is `task.tick + 3 < tickCount || haveTime()`. An overloaded server can hold a task for more than three ticks, each as long as that tick takes. The "at most one tick" statements are wrong.
- **Timeouts [source].** The 600-tick login limit is in `ServerLoginPacketListenerImpl` and covers LOGIN only. CONFIGURATION has no overall limit: it is bounded by the keep-alive (15 s, then 15 s to answer) and by `ReadTimeoutHandler` (`neoforge.readTimeout`, default 30 s without inbound data).
- **When a login can reach CONFIGURATION [source].** The port is bound before `ServerAboutToStart`, but the login is advanced by `ServerLoginPacketListenerImpl#tick` on the server thread. No connection enters CONFIGURATION before the first tick, which is after `ServerStarting` and so after both enable stages.
- **Arming today [Eris].** `NegotiationGuard.arm` runs when the grant set is not empty, before any plugin is enabled. `start` can throw after that and nothing disarms. `enabledGranted` reads `running`, which is null until `start` returns. `PluginManager#enablePlugin` works at run time.
- **Rule 7 [source].** `handleConfigurationFinished` calls `setupOutboundProtocol(GAME)` and then `NetworkRegistry.onConfigurationFinished`, which sends two valid payloads through the same listener. If the queue is active they join it (rule 4) and are dropped at the drain because the encoder is GAME.

### E.2 Disconnect (B1; replaces C.2 rule 6)

**Decision: a disconnect is an entry of the same FIFO.** Nothing is discarded. The queue holds two kinds of entry: a send, and a disconnect that holds the details and the wrapped `original` call. `isAcceptingMessages` (item 4) is in the subclass and the queue field is merged into the superclass, so the two Mixins meet through a small platform interface that `ConfigSendOrderMixin` implements.

| Caller | Rule |
|---|---|
| Netty or any other thread, configuration listener, armed or a queue exists | Append the disconnect entry (create the queue if needed), schedule the drain and the fallback (E.2.3), return. Always, even if the queue is empty: packets already drained may still wait on the event loop, and an inline close from Netty would overtake them |
| Server thread, no drain running | Drain everything inline, then call `original` |
| Server thread, inside a drain (a packet listener kicks) | Append; the running drain executes it after the entries before it |
| Server stopped (`isStopped()`) | Drain on the caller, inline, as `execute` does. After a crash the plugins are still enabled (`ServerStopping` is not fired), so a payload with a synchronous listener can be lost here |
| Not armed and no queue, or not a configuration listener | `original`, unchanged |

1. **Drain.** The server thread calls `original.call(details)` for the entry. The disconnect packet follows the queued packets through the same ProtocolLib path (listeners inline, then the event loop in order), and the close is the listener of that write. The kick reason, `DisconnectionDetails` and the log line are NeoForge's own. If `original` throws, log one WARN and call `connection.disconnect(details)`.
2. **Other mods' injections on `disconnect`** run inside `original`: once per call, in call order, now on the server thread for a Netty caller. Vanilla already kicks from the server thread (keep-alive, `/stop`), so an injection must already accept that thread. A second disconnect of the same connection is a second entry; the first one closes, as today. The caller no longer blocks in `executeBlocking`.
3. **Bounded time (one check per kick, see E.12).** When a disconnect entry is appended off the server thread, schedule a check on the connection's event loop after **5 s**. If the entry has not started, the check sends the remaining entries before it from the event loop, then sends `ClientboundDisconnectPacket` directly through `Connection#send` with a listener that closes, calls `setReadOnly()`, and schedules an unconditional `connection.disconnect(details)` **1 s** later. It does not call `original`, whose `executeBlocking` would block an event loop shared with other players. The entry stays in the queue: when the server recovers, `original` runs on the closed connection, so other mods' injections still see the kick. On this path only, a payload with a synchronous listener can be lost. If `isStopped()` is true at the check, run the drain there instead. A rejected schedule runs the check at once.
   - Polling is under a short lock that is never held during a send, so a server thread stuck inside one send cannot block the check.
   - The runnable given to `channel().eventLoop()` captures only the queue. ProtocolLib inspects the fields of every runnable passed to its event-loop proxy and treats one whose type is `Packet` or a supertype (`Object` included) as an outbound packet **[source]**.
4. **While a disconnect is queued the listener behaves as closed (a cancelled kick resumes the skipped task, see E.12).** `@ModifyReturnValue` (explicit `priority`, `require = 1`) on `ServerConfigurationPacketListenerImpl#isAcceptingMessages` returns false while a disconnect entry is pending. This stops inbound packets, server-thread handlers and the next configuration task, exactly the code that a closed channel stops in NeoForge. The state is cleared only if `original` returned, the channel is open and auto-read is still on, which means another mod cancelled the disconnect. Do not call `setReadOnly()` early: it could not be undone for a cancelled kick.
5. **`ClientboundDisconnectPacket` through the listener's `send`** is an ordinary FIFO entry; the special case is removed. Residual risk: a mod that sends it from Netty and then calls `Connection#disconnect` itself closes the channel first, and the player sees no reason.
6. **Not covered.** A direct `Connection#disconnect`, `Connection#exceptionCaught` and a client that leaves close the channel without the listener. Queued packets are then dropped silently, as writes on a closed channel are. Hooking `Connection` for this would put Eris in the path of every close; rejected.

**Rejected:** flush on the caller (E.1: loses observed payloads); block the caller until the drain (the writes need the event loop the caller is blocking); keep the discard and exempt `ModdedNetworkSetupFailedPayload` (a special case for one payload, wrong for mods that explain a kick the same way).

### E.3 Arming (I1, I2; replaces C.2 rule 1 and D.3 rule 2)

1. The flag is true when **at least one granted plugin is ENABLED**. A grant for a missing or failed plugin arms nothing.
2. It is computed from `binding.plugins()` (not `running`) after the STARTUP stage and after the POSTWORLD stage, the second in a `finally`, because a stage can fail part-way. While grants exist and the flag is off, the guard's once-a-second tick check computes it again, which covers `enablePlugin` at run time with a delay of up to one second.
3. **It only turns on during a run.** A granted plugin that is disabled leaves the flag on until the server stops, because its pipeline handlers may remain. This is safe: the queue and the hold are correct with no listener.
4. It is turned off at `ServerStopping`, at `ServerStopped` (a crash skips `ServerStopping` **[source]**), in the failure path of `onAboutToStart`, and at the start of `onAboutToStart` (a flag left by an earlier server in the same JVM). Turning off also clears the pong port and the watch.
5. The pong port is published before the flag is set.
6. **Logins during a change.** No login is in CONFIGURATION during the two startup stages (E.1). For later changes the flag only decides whether a **new** queue is created: a listener that has a queue keeps using it for sends and disconnects whatever the flag says, so a direct send cannot overtake queued ones. Turning on mid-login is safe, since earlier Netty sends are already written. One cost: an unarmed send reads one more field. The allocation gate must stay at its current value.

### E.4 Order, phase check and limits (I4 and minor items; replaces C.2 rules 2, 4 and 7 where they differ)

1. **Server-thread sends.** With a non-empty queue the server thread drains it inline and then sends directly, instead of joining. Order is unchanged and nothing of a finished phase stays behind. Inside a running drain it appends.
2. **Phase check.** Each send entry records the outbound protocol read from the encoder when it is queued (`CONFIGURATION`, `GAME`, another protocol, or unconfigured). The drain sends it only if the encoder is configured at that moment and its protocol equals the recorded one; otherwise it drops it with the existing WARN. An unconfigured encoder (`outbound_config`) never matches, even if it was unconfigured when the packet was queued, because writing to it throws and kicks the player **[source]**. A pipeline with neither `encoder` nor `outbound_config` cannot be read and never causes a drop. This keeps the GAME payloads of `onConfigurationFinished` and still never encodes a configuration packet in GAME.
3. **Drain budget.** A scheduled drain sends at most 256 entries, then reschedules itself with `server.tell(new TickTask(...))`; `execute` on the server thread would run inline. An inline drain (E.2, item 1) empties the queue.
4. **Queue limit.** At 8192 waiting entries, log one WARN and call `connection.disconnect` with a reason. A client can repeat the `neoforge:network` answer, and each one queues two payloads and adds server-thread work. Official NeoForge does that work on Netty. The limit is far above an expected login **[inferred]**; T4 records the peak depth on ATM10 and the number is changed if it is within a factor of four.
5. **Late encoding: accepted, no code.** A deferred packet is encoded after `send` returns. A mod that releases or reuses a buffer inside its payload right after a **Netty** send works on NeoForge and breaks here. The same mod is already broken when it sends from the server thread, where NeoForge itself encodes later. Encoding early would run codecs twice. README names it as a limit for servers with granted plugins; T4 watches for it.
6. **Latency.** Read "at most one tick" in C.2 rule 2, C.2.1, D.2 and D.3 as: one wait for the server's task queue per burst of Netty sends, plus one scheduler tick for the pong. This is normally under a tick each and unbounded while the server is stalled. A stalled server cannot complete a login on NeoForge either, because `handleSelectKnownPacks` and `handleConfigurationFinished` need the server thread.

### E.5 Guard false positives (amends decision 3, D2)

- "Below the vanilla login timeout" is wrong (E.1). The threshold stays at the owner-approved 30 s, as a chosen value.
- The clock is restarted, not only paused, while the current task is `ServerResourcePackConfigurationTask` (the player is reading the prompt or downloading the pack) or while `channel().isWritable()` is false (the client is still receiving data). The current task is read through a Mixin `@Accessor` on the private `currentTask`; a racy read is enough for a warning.
- The WARN names the current task, and says that a granted plugin is one possible cause, not the cause.

### E.6 The inbound hold (Amendment D) checked for the same weaknesses

| Weakness | Finding | Ruling |
|---|---|---|
| Discard on disconnect | A held pong carries no data for the client, so dropping it loses nothing. But with E.2 the connection stays open while a disconnect waits, and `release` calls the handler directly, so a kicked connection would run `runConfiguration` | `release` also requires `listener.isAcceptingMessages()` |
| Arming, failed start | Same flag, same defects | Fixed by E.3 |
| Stalled server | The pong waits for the scheduler. Nothing is lost, and the login needs the server thread anyway | No timeout. The read timeout is the limit |
| Tripped boundary **[Eris]** | `Scheduler.runServerTask` runs under the "Eris" `FailureBoundary` with the default trip limit. Ten failures in a minute trip it for good; every later pong is then dropped and every login hangs | The server-owned boundary must never trip, and `release` catches and logs what it throws |
| Exceptions of the released handler | A held handler no longer runs inside `Connection#channelRead0` | `release` ends them as vanilla does (`RunningOnDifferentThreadException` is ignored, `RejectedExecutionException` and `ClassCastException` disconnect with vanilla's reasons, anything else goes to `exceptionCaught`), nothing escapes into the scheduler, and only a pong handled on the event loop is held, so a handler that moves to the server thread is not held again |
| Closed scheduler **[Eris]** | `runServerTask` reads `closed` outside the lock; a task added during `close` is lost without the exception that D.3 rule 7 needs | Check `closed` inside the lock |

### E.7 Spigot marker (I3)

Ruled in ADR-035 Amendment F: only the database field grants the marker; the lists can only block it.

### E.8 Tests

Existing tests that assert the wrong thing:

| Test | Change |
|---|---|
| `ConfigSendOrderGameTests.aDisconnectPacketBypassesAndDiscards` | Becomes `aDisconnectPacketKeepsItsPlace`: ping 1, ping 2, disconnect, in that order |
| `ConfigSendOrderGameTests.disconnectCalledOffThreadDiscardsTheQueue` | Becomes `anOffThreadDisconnectFollowsTheQueue`: the ping, then the disconnect, then closed; the caller does not block |
| `ConfigSendOrderGameTests.sendsKeepCallOrderAcrossThreads` | The server-thread send now drains inline: 1, 2, 3 are written at once; then 4 after the drain |
| `ConfigSendOrderGameTests.aSendQueuedPastTheConfigurationPhaseIsDropped` | It installs the other encoder before the send, so both protocols match under E.4. Install CONFIGURATION, queue, swap, drain |
| `CompatPolicyTest.theSpigotMarkerObeysDenyForceAndAutoOff` | The force-list case expects `false` |

New tests:

1. **System test (B1), no merge without it.** A client that answers `neoforge:network` with a missing mandatory channel receives `ModdedNetworkSetupFailedPayload`, then the disconnect with NeoForge's reason. Four runs: no grant, ProtocolLib without a listener, with a synchronous `CUSTOM_PAYLOAD` listener, and with a synchronous listener on the disconnect packet. The first three traces are equal; the fourth closes.
2. Disconnect GameTests: from the server thread with a non-empty queue; from inside a drain; two disconnects (first reason wins); a disconnect cancelled by another injection leaves the connection usable; `isAcceptingMessages` is false while pending and no further task starts.
3. On a **real event loop** (`EmbeddedChannel` runs on the calling thread and cannot show the race): the drain has run, its writes still wait on the loop, and a Netty disconnect does not overtake them.
4. Stalled server: the server thread is blocked, the client is closed with its reason within 7 s, the event loop is not blocked, and `original` runs once after recovery. Stopped server: the disconnect completes on the caller.
5. Arming: grant for a missing plugin, and for one that fails to enable (flag off, no-grant trace); STARTUP and POSTWORLD plugins (on after their stage); a throwing start (off, port cleared); run-time enable (on within a second); turned off with a non-empty queue (order kept).
6. GAME payloads of `onConfigurationFinished` arrive when a Netty send was queued just before; a packet queued while the encoder is unconfigured is dropped and the connection stays open; the drain budget yields; the queue limit closes the connection.
7. Hold: a held pong is dropped while a disconnect waits; twelve failing releases do not stop the thirteenth pong; `SchedulerOrderTest` gains add-during-close.
8. `NegotiationWatchTest`: the clock restarts during the resource-pack task and while the channel is not writable.
9. `CompatDecisions` with lists only: `spigotConfig` and `anySpigotConfig` are false.
10. Unchanged gates: `NoPluginAllocationGameTests`, `ConfigSendOrderNoGrantTest`, `ProtocolLibConfigOrderTest` (10 runs), `MixinAuditTest` on ATM10 with the new hook and accessor.

### E.9 Tracks

| Track | Owner | Scope |
|---|---|---|
| N3-k | `neoforge-platform-engineer` | E.2 to E.6 in `versions/mc-1.21.1/platform`, with GameTests 2 to 8 |
| P3-b | `paper-plugin-engineer` | The two `Scheduler` changes of E.6 and ADR-035 Amendment F, with their tests; the README line of E.4 item 5 |
| N3-l | `stability-perf-engineer` | System tests 1, 4 and 5, the gates of item 10, peak queue depth in T4; `PLUGIN-ROADMAP.md` 5.3b and `PROGRESS.md`, whose "G3 fixed" is wrong until system test 1 passes |

E.2 with system test 1 lands first. No `bridge-api`, bootstrap or `ReleaseManifest` change.

### E.10 Owner defaults (reversible, applied until the owner answers)

1. A kick waits at most 5 s for a stalled server, then closes from the network thread (plus 1 s for a client that does not close).
2. A connection with 8192 waiting configuration packets is closed.
3. The guard does not warn during the resource-pack step, so a plugin that breaks only that step is not reported.

### E.11 Still to verify

- The whole amendment is a design from source; the listed tests are the proof.
- The MixinExtras `Operation` of `disconnect` called later from another thread. The pong hold already does this in a passing GameTest; the same is **[inferred]** here.
- The `MixinAuditTest` run on ATM10. Which mods inject into `disconnect` is answered by the scan in E.12.
- The 256, 8192 and 5 s values against ATM10.

### E.12 Correction (2026-12-22): a kick that another mod cancels

Ruling of `eris-architect` on two defects found while implementing E.2 (`86e1a19`). Read from source; neither was reproduced.

**Can a mod cancel a configuration kick?** Technically yes, by a cancellable injection or a wrap on `ServerCommonPacketListenerImpl#disconnect(DisconnectionDetails)`. NeoForge has no event for it. A cancel on the `disconnect(Component)` overload happens before Eris's wrap, so nothing is queued and nothing changes. **No mod known to do it**: in a bytecode scan of the ATM10 server mods (468 files in `mods`, 634 jars with the nested ones) no Mixin cancels it. Only Connectivity 7.7 injects into `disconnect`, at `RETURN` and without cancelling; it closes the channel from the event loop if it is still open, which is compatible with E.2 **[verified by scan]**. The scan covers Mixin classes that name either listener class, not coremods or class transformers. The likely shape in another pack is a mod that lets vanilla clients in: it cancels the kick of a NeoForge check and finishes that task itself.

**Defect 1, the skipped task.** That shape fails today. The injection runs inside `original`, while the kick still counts as pending, so `finishCurrentTask` clears the current task and `startNextTask` starts nothing. NeoForge would have started the next task. The same happens when the caller goes on after its own kick (`checkCommonVersion`).

**Defect 2, the 5 s check.** One flag covers all kicks of a queue. After a cancelled kick the old check stays scheduled, so it can bypass a later kick too early. A second kick queued while the first is still pending gets no check of its own. If the first check has not fired, it bypasses the second kick on the first one's clock and with the first one's reason. If it has already fired and found nothing waiting (the first kick's `original` was running), the second kick has no time limit at all.

**Decision.**

1. **Resume.** The queue records that a task start was skipped because of a pending kick. When a cancelled kick brings the pending count to zero and a start was skipped, `startNextTask` runs once on the connection's event loop, if no task is current. The record and the clear are made under the queue's lock, so neither can miss the other. Only a recorded skip resumes; starting tasks on every cancelled kick could race a normal start.
2. **One check per kick.** Each kick queued off the server thread schedules its own check, which does nothing unless that same kick is still queued. A queue is bypassed at most once, with the reason of its first waiting kick.
3. **Inbound packets dropped while the kick waited are not replayed.** For example, a pong sent right behind a refused `neoforge:network` answer is lost, and that login does not finish. Replaying needs a buffer in front of the listener, for a case no known mod produces. Eris logs one WARN per cancelled kick, naming the connection and saying so.
4. A stalled server's bypass (E.2 item 3) still closes the connection without asking a mod that would have cancelled the kick.

**Rejected:** documenting defect 1 only (the likely shape would hang with no message); closing the connection after a cancelled kick (overrides the mod).

**Code, `versions/mc-1.21.1/platform`, owner `neoforge-platform-engineer`.**

- `ConfigSendQueue`: remove `fallbackArmed` and `fallbackDetails`. Every off-thread `Disconnect` schedules `fallbackCheck(kick)`. The check looks for that entry by identity (a record compares by value), and a `bypassed` flag under the lock makes the bypass single. The event-loop runnable may capture the queue and the `Disconnect`, never a field typed `Packet` or `Object`. Add `skipTaskStart()`: under the lock, false if nothing is pending, otherwise record and return true. In `kick`, the cancelled branch takes the record under the same lock as the decrement, logs the WARN and submits the resume through a callback given to the constructor. `forceClose` gets its `DisconnectionDetails` as a captured value.
- `ConfigSendOrderMixin`: passes that callback, bound to `this` listener, when it creates the queue. Do not find the listener through `connection.getPacketListener()`: it may have changed, and test listeners are not always installed there. If the listener does not implement the interface below (the Mixin was left out of a run), the callback does nothing.
- `ConfigDisconnectPendingMixin`: `@ModifyExpressionValue` (`require = 1`) on the `isAcceptingMessages()` call inside `startNextTask`. If the queue exists, `skipTaskStart()` decides: true gives false, otherwise the value is `connection.isConnected()`. Without a queue the value is unchanged. It also implements a one-method platform interface that calls the shadowed `startNextTask` when `currentTask` is null. An exception there goes to `fireExceptionCaught`, as in `ConfigPongHold`.

**Tests (GameTests).**

1. A cancelled kick whose `original` calls `finishCurrentTask`, as such a mod would: the next task starts once, on the event loop. It fails on `86e1a19`.
2. `returnToWorld()` while a kick waits that is then cancelled: the join task starts once (fails on `86e1a19`). With no skipped start, a cancelled kick starts nothing.
3. Two kicks, the first cancelled, the second carried out: no task starts, the second reason arrives.
4. On a real event loop: kick 1 cancelled, kick 2 queued 4 s later with the server thread blocked. The channel is still open 2 s after kick 2 and closed within 7 s of it, with the reason of kick 2. It fails on `86e1a19`.
5. On a real event loop: the `original` of kick 1 blocks the server thread, and kick 2 is queued from another thread more than 5 s after kick 1. The channel closes within 7 s of kick 2, with the reason of kick 2, while the server thread is still blocked. On `86e1a19` it does not close.
6. `aCancelledDisconnectLeavesTheConnectionUsable` stays and also expects the WARN. `whileADisconnectWaitsNothingElseStarts` is unchanged.

## Amendment F (2026-12-27): the particle, sound, effect and trade converters

Pending `eris-architect` review. Replaces decision 2.4 for four classes.

**Reproduced** with `ProtocolLibConvertersDifferentialTest` (ProtocolLib 5.3.0, granted probe): on Paper build 133 the particle, sound, effect and trade converters answer; on Eris each threw `Failed to find CraftBukkit class`, with no fallback.

**Added** to the facade, static methods with the Paper signatures: `CraftParticle`, `CraftSound`, `potion.CraftPotionEffectType`, `inventory.CraftMerchantRecipe` (`fromBukkit`, `toMinecraft`).

**`WrappedBlockData`.** The same test showed that ProtocolLib's `WrappedBlockData` failed to initialise on Eris (`ExceptionInInitializerError`), so block-change wrappers and block particles read back did not work: it looks up `CraftMagicNumbers#toLegacyData(BlockState)` and `#getBlock(Material, byte)`, which the facade lacked. Both are now present and **throw** `UnsupportedOperationException`, because Eris has no pre-1.13 data tables; `getData()` and `createData(Material, int)` therefore fail, the rest of the wrapper works.

**Evidence rule.** Item (a) is **not** met: a constant-pool scan of the other cached service plugins found no use of these ProtocolLib wrappers. They are added because they are part of ProtocolLib's public API, which dependent plugins call, and the failure was reproduced. Items (b) to (d) hold.

**Differences from Paper.**
- `CraftParticle` and `CraftPotionEffectType` hold statics only; in Paper they are also the registry values, so a cast of an effect type to `CraftPotionEffectType` still fails.
- `toMinecraft()` makes a new offer each time, and the vanilla offer has no `ignoreDiscounts`.
- A recipe without experience reward (the API default) goes through `MerchantOffer.CODEC`, the only public way to make such an offer. The codec validates and Paper's direct construction does not, so an empty result or an over-sized count is expected to throw on Eris only (expected, not tested).
- The **read** half of the trade converter still fails: it calls `MerchantOffer#asBukkit`, a CraftBukkit-added member. A reflective carrier like `LevelMembers` would serve it; that extends the 2026-12-23 ruling of ADR-012 beyond `Level` and needs `eris-architect`.

**Not added.**
- `advancement.CraftAdvancement`: the converter fails on Paper too (ProtocolLib wants a constructor Paper no longer has), and Eris has no `Server#getAdvancement`.
- `CraftRegistry`, `boss.CraftBossBar`: found in the Adventure copies shaded by EssentialsX, PlaceholderAPI and ChestShop. None holds the grant, so none can see any CraftBukkit class; Adventure then uses the Bukkit API. With a grant it also falls back (`MinecraftComponentSerializer` reports unsupported without `CraftRegistry`). Adding `CraftRegistry` would move a granted plugin's messages from the Bukkit API to packets, which needs its own client-side test.

