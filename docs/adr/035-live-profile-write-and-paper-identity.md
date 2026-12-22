# ADR-035: Live profile write for `Player#setPlayerProfile`, and Paper identity per plugin

- Status: **Accepted** (architect rulings 2026-12-21). Item 2 carries an owner question with a default; the default applies until the owner answers.
- Date: 2026-12-21
- Relates to: ADR-009 (threading), ADR-012 (facade, NMS grant, Amendment M5 shims), ADR-013 (grant visibility), ADR-017 (transformer seam), ADR-022 (player state), ADR-025 (contract style), ADR-032 (`eris.toml`), ARCHITECTURE 6.2
- Evidence tags: **[verified]** read in this repository, with `javap -c` on `paper-1.21.1.jar` build 133, in the NeoForge 21.1.268 decompiled game (`neoformruntime/.../sourcesAndCompiledWithNeoForge_*_output.jar`) or in the SkinsRestorer 15.12.7 sources (tag `15.12.7`); **[to verify]** at implementation.

## Context

The SkinsRestorer slice (branch `worktree-agent-acc9b35d8b4ba13f9`, `docs/PLUGIN-ROADMAP.md`) stopped on two points: `Player#setPlayerProfile` has no bridge to write through, and SkinsRestorer cannot reach its Paper refresher because Eris does not answer Paper's identity probe. Both were raised to the architect.

## Item 1: `PlayerBridge#setProfileProperties`

### Facts

**Paper's sequence [verified, `CraftPlayer#setPlayerProfile`, `refreshPlayer`, `unregisterEntity`, `trackAndShowEntity`, build 133].**

1. `setPlayerProfile(profile)`: `CraftPlayerProfile.asAuthlibCopy(profile)` builds a new `GameProfile`. If `ServerPlayer.sentListPacket` is false (the join has not yet sent the player its own list entry) it **assigns `Player.gameProfile` and returns**: no refresh.
2. Otherwise: for every online player `other` with `other.canSee(this)`, `other.unregisterEntity(this)`: it removes the player from the tracker entry (`ChunkMap.TrackedEntity#removePlayer`) and sends `ClientboundPlayerInfoRemovePacket`. Then it **assigns `Player.gameProfile`** (the whole copy, so name and UUID may change). Then for every such `other`, `trackAndShowEntity` (a `setUUID` swap to the profile's id, `ClientboundPlayerInfoUpdatePacket.createPlayerInitializing`, `TrackedEntity#updatePlayer`, a `PlayerShowEntityEvent`). Then `refreshPlayer()`.
3. `refreshPlayer()` sends the player itself, in order: `ClientboundRespawnPacket(createCommonSpawnInfo(level), KEEP_ALL_DATA)` (byte 3), `onUpdateAbilities`, `connection.internalTeleport(x, y, z, yaw, pitch, emptySet)` (no event), `PlayerList#sendPlayerPermissionLevel`, `sendLevelInfo`, `sendAllPlayerInfo`, `ClientboundSetExperiencePacket`, one `ClientboundUpdateMobEffectPacket` per active effect. The respawn goes to the **same** dimension.
4. There is no `catchOp` in the bytecode: Paper does not guard a call from another thread.

**Client side [verified, NeoForge 21.1.268 `ClientPacketListener#handleRespawn`].** A same-dimension respawn creates **no** new `ClientLevel` (only a dimension change does). It always creates a **new `LocalPlayer`** (`gameMode.createPlayer`), reassigns the entity id, copies entity data and attributes when the keep flags say so (`KEEP_ALL_DATA` does), and fires `ClientHooks.firePlayerRespawn`, which posts `ClientPlayerNetworkEvent.Clone`. This is the packet the game already sends after a death, so client mods already handle it; what they lose is what they rebuild on `PlayerRespawnEvent`, which the server fires only for a real respawn.

**Server side [verified, `ServerEntity#addPairing`/`removePairing`].** NeoForge's `StartTracking` and `StopTracking` are fired from `ServerEntity#addPairing` and `removePairing` (`EventHooks.onStartEntityTracking`, `onStopEntityTracking`), which `TrackedEntity#updatePlayer` and `removePlayer` reach. They fire only through the tracker entry. `Visibility` (platform, ADR-022) already re-pairs this way and the `setCanSee` GameTests assert both events.

**The granted NMS path already sends this respawn today** (SkinsRestorer's `Mapping1_21`), so the bridge adds no new mod exposure; it moves the same packets into code Eris owns and tests.

### Rulings

1. **Accepted, renamed and narrowed.** `PlayerBridge#setProfileProperties(List<ProfileProperty> properties)`, `@MainThread`, void. Not `setProfile(ProfileData)`: the proposal carried a UUID and a name that the platform would ignore, and a contract must say what it does. Name and UUID of the live profile never change through the bridge. The binding (`ErisPlayer#setPlayerProfile`) takes the properties from the plugin's `PlayerProfile`; if its id or name differs from the live player's, it applies the properties only and logs one WARN per plugin ("changing name or UUID through setPlayerProfile is not supported"). Labelled difference from Paper (Paper swaps the whole profile).
2. **The write replaces the object, it does not mutate it.** The platform builds a new `GameProfile(uuid, name, newPropertyMap)` and assigns it to `Player#gameProfile` through a Mixin accessor with `@Mutable` (no reflection, no `@Overwrite`; the accessor is inert unless called). Reason: the old profile is held by `ClientboundPlayerInfoUpdatePacket` entries that the network thread encodes after the main thread has moved on, and `PropertyMap` is a plain multimap; mutating it in place races with those encodings. Replacing the field is what Paper does. A mod that cached the old `GameProfile` keeps the old textures (same as Paper). **[to verify]** the authlib 1.21.1 constructor and `PropertyMap` API with `javap` before coding.
3. **Order (Paper's, kept).** Platform, on the main thread: (a) if the player is not yet listed (its own list entry has not been sent; Paper's `sentListPacket`; **[to verify]** in `PlayerList#placeNewPlayer` which point Eris can observe, the rule being "before the join's own `ClientboundPlayerInfoUpdatePacket` to this player"), replace the field and return; (b) otherwise, for every online viewer for which `Visibility#canSee(viewer, target)` holds, unpair through the tracker entry (`removePlayer`) and send `ClientboundPlayerInfoRemovePacket`; (c) replace the field; (d) for each such viewer send `createPlayerInitializing` and re-pair through `updatePlayer`; (e) the self sequence of point 3 above, with the vanilla `teleport(x, y, z, yaw, pitch)` standing in for `internalTeleport` (the ADR-012 M5 shim row says why they are equal). Put (b) to (d) in `Visibility` (one method taking the swap as a `Runnable`), not in a second tracker path, so `StopTracking` and `StartTracking` fire for mods and the hidden-player table is honoured.
4. **Mod-safety ruling.** Accepted. The self-respawn is the same packet vanilla sends after a death; the dimension events (`PlayerChangedDimensionEvent`) and `PlayerEvent.Clone` / `PlayerRespawnEvent` are **not** fired, because there is no new `ServerPlayer` and no dimension change, and firing them would make mods reset or duplicate real state. Residual risk, stated: a mod that rebuilds client-side state only from `PlayerRespawnEvent` loses it on the client's new `LocalPlayer` until its next sync. **[to verify]** with a modded client (the tests run without mods); not a blocker because the call happens only when a plugin asks, so without plugins there is zero cost and no behaviour change. The platform logs one INFO line the first time per server run, naming the calling plugin.
5. **Threading (ADR-009 class 3).** The platform method is `@MainThread` and throws `IllegalStateException` on a direct off-thread call. The binding calls it through `AsyncGuard.run`, which queues to the next tick with one WARN. This is a labelled superset of Paper, which does not guard the call.
6. **Reads are unchanged.** `ProfileBridge#ofPlayer` returns the new properties after the swap; `Player#getPlayerProfile` stays a copy (as Paper).
7. **Stubs now, implementation later.** `PlayerBridge#setProfileProperties` is added to `bridge-api` in this change; `McPlayer` and the test fake throw `UnsupportedOperationException` ("ADR-035, not implemented") until the platform track fills them. `ErisPlayer#setPlayerProfile` is not wired by this change.

### Instructions

- `neoforge-platform-engineer`: implement rulings 2 to 5 in `McPlayer` and `Visibility`; GameTests: properties replaced and `getGameProfile` identity changes; viewer sees tab `remove` then `add` carrying the new textures; `StopTracking` then `StartTracking` for a paired viewer; a hidden viewer receives nothing; self packets in Paper's order (respawn with keep byte 3, abilities, position, permission level, level info, player info, experience, one effect packet per effect); no `PlayerEvent.Clone`, `PlayerRespawnEvent` or dimension event; a call before the join list entry only replaces the field.
- `paper-plugin-engineer`: wire `ErisPlayer#setPlayerProfile` (copy the properties, WARN on a name or UUID mismatch, `AsyncGuard`), then re-run `SkinsRestorerDifferentialTest`; the refresher stays the Mapping one (item 2).
- `stability-perf-engineer`: add the modded-client check (ATM10 client) to the open verification list.

## Item 2: Paper identity

### Facts [verified, SkinsRestorer 15.12.7]

- `ClassInfo#paper` is `Class.forName` of `com.destroystokyo.paper.PaperConfig` or `io.papermc.paper.configuration.Configuration`.
- The Paper refresher needs **both** that and `SRBukkitInit#hasPaperMethods`: `CraftPlayer.getDeclaredMethod("refreshPlayer")` on the class named `<craftbukkit package>.entity.CraftPlayer`. That class loads only for a plugin with the NMS grant (ADR-013), and the facade `CraftPlayer` does not declare `refreshPlayer` today.
- `SRBukkitInit#initSkinApplier` (line 81) always registers `injector.getSingleton(BukkitPropertyApplier.class)` before `detectRefresh`, whatever the platform. Its static initialiser loads `com.mojang.authlib.GameProfile` and `Property` by name and writes the `properties` field by reflection, which is the NMS grant again. So **SkinsRestorer 15.12.7 needs the grant on the Paper path too**. The proposal's claim that the Paper path needs no grant is false.
- Other `ClassInfo#isPaper` use (`SRBukkitAdapter#determineProxy`) only reads a `paper.yml` file if one exists. Harmless.
- FAWE refuses to run unless `PaperSupport.isPaper()` (roadmap, FAWE block) and then takes Paper-internal paths (ADR-033 notes), which Eris does not offer.

### Options

- **A. Never answer the probe (today).** Zero risk; SkinsRestorer works through its Mapping refresher (verified differential, documented differences).
- **B. Answer globally.** Every plugin that probes flips to Paper-only paths at once; FAWE and any PaperLib user would reach internals Eris does not provide. Rejected.
- **C. Per plugin, `[plugins] paper-identity = [names]`.** The plugin loader serves the two marker names to listed plugins only, as stubs with no link to Minecraft, the way ADR-012 Amendment M3 serves the `CraftServer` name.

### Decision

**Owner decision (2026-12-21): option C is approved and built now.** Eris tells only the plugins listed in `eris.toml` that it is Paper, never globally; the default (an empty list) is still option A, so nothing changes for a server that does not opt in. Building it does not by itself make a plugin work better (SkinsRestorer still needs the NMS grant, and see Amendment B for what listing it does today); it is the opt-in that FAWE-style plugins need and that each plugin's differential decides. Constraints, all kept:

- Key `[plugins] paper-identity`, array of plugin names, default `[]`, registered in the ADR-032 table with a comment in `eris.toml`; read once at startup; matched like `nms-plugins`.
- Resolved in the plugin class loader overlay (ADR-013, ADR-012 M3), never by putting the class on a shared path; exactly `io.papermc.paper.configuration.Configuration` (and `com.destroystokyo.paper.PaperConfig`), stubs in the gate stubs directory, `NmsGrantTest`-style test that an unlisted plugin still gets `ClassNotFoundException` and a listed one gets the stub.
- One INFO line per listed plugin at enable naming the flip; a differential for that plugin first.
- Built: `ParentPolicy#withPaperIdentity` and `PluginClassLoader` serve exactly the two names from the `eris-gate-stubs` resources to a listed plugin's own loader (`versions/mc-1.21.1/paper/src/gate`, shapes checked with `javap` on Paper build 133: `Configuration` is a final class with a private constructor and the constants `VERSION_FIELD`, `LEGACY_CONFIG_VERSION_FIELD`, `FINAL_LEGACY_VERSION`; `PaperConfig` is an empty public class). A stub defined by one plugin's loader is never handed to a dependent or to the global group (`findOwnClass` refuses it unless the name is in that plugin's own jar). Identity is not a grant: a listed plugin without the NMS grant still gets the grant-hint `ClassNotFoundException` for `net.minecraft.*`. Tests: `PaperIdentityTest` (listed plugin gets both, unlisted gets `ClassNotFoundException`, no leak to a dependent or the global group, no implied grant).

### Owner question (answered)

> Should Eris ever tell a named plugin that it runs on Paper (`[plugins] paper-identity`)?

Answered yes on 2026-12-21, option C, per plugin only. The default list is empty.

## Consequences

- `bridge-api` gains one method (`PlayerBridge#setProfileProperties`); implementers stub it until the platform track. No change to bootstrap ports or `ReleaseManifest`.
- `Player#setPlayerProfile` becomes implementable for every plugin that calls it, not only SkinsRestorer.
- No behaviour change anywhere until a plugin calls it; no-plugin parity unchanged.

## Verification still needed

authlib `GameProfile`/`PropertyMap` constructors; the observable "listed" point in `placeNewPlayer`; `PlayerShowEntityEvent` parity with Eris's `showPlayer`; a modded-client run after the self respawn.

## Amendment A (2026-12-21): a profile write during the join hook, and the caller's name

Evidence tags as above. Client facts are from the NeoForge 21.1.268 decompiled client sources; Paper facts from `javap` on build 133.

### Facts

- **[verified]** The client builds a new `PlayerInfo` for every `ClientboundPlayerInfoUpdatePacket` entry whose id is not in `playerInfoMap` (`putIfAbsent`) and drops it on `ClientboundPlayerInfoRemovePacket`. The skin of any player entity, the local one included, is `AbstractClientPlayer#getSkin`, which reads `PlayerInfo#getSkin()` through a **per-entity cached** `playerInfo` field that is filled by the first non-null lookup and never refreshed (`getPlayerInfo`). So a remove and add of the tab entry changes what the tab list and **new** entities show; an entity object that already cached the old `PlayerInfo` keeps the old skin until it is destroyed (a viewer's `RemotePlayer`: unpair and re-pair, which ruling 3 already does) or replaced (the local player: only `handleRespawn` creates a new `LocalPlayer`).
- **[verified]** Eris fires the plugin `PlayerJoinEvent` from `PlayerLoggedInEvent`, after `players.add` and after the join's own list packets reached the joiner (ADR-034 decision 10). Paper's `sentListPacket` is still false there, so on Paper a join-time write swaps the field and nothing else, and the later list packet carries the new profile. On Eris the old entry has already been sent.
- **[to verify]** whether a vanilla client consumes the cached lookup (`isCreative`, `isSpectator`, render) between the list packet and a following remove/add of the same server tick. Packets of one tick normally run in one client main-thread batch, so the window should be empty; it is not proven.

### Rulings

1. **Join-time write: option (a), without the self respawn.** The platform keeps a `joining` marker per player UUID in `ErisJoinState` (main-thread map, set immediately before `PlatformHooks.JOIN` fires for that player and cleared in a `finally`; ADR-034 decision 10 already owns that state). `McPlayer#setProfileProperties` for a player whose marker is set does **not** run the Paper sequence of ruling 3. It runs: (b) to (d) for every viewer through `Visibility` (unpair, remove, replace the field, add, re-pair: the joiner is already paired to viewers, whose `RemotePlayer` cached the old skin, so this part is required); then, for the joiner itself, only a `ClientboundPlayerInfoRemovePacket` followed by `createPlayerInitializing` carrying the new profile (its own tab entry), and **no** respawn, abilities, position, permission, level info or experience packets. A write to *another* player during someone's join hook is an ordinary write.
   - Why not (c): a respawn during the join is the one thing the mod-stability priority forbids us to add for free: client mods hold the `LocalPlayer` created by the login packet (`ClientPlayerNetworkEvent.LoggingIn` already fired) and the client is still on its level-loading screen. Paper does not do it either (`sentListPacket`), so (a) is also the closer behaviour.
   - Why not (b) as the primary: a deferred respawn is the same packet one tick later, and still a respawn; it stays the **fallback** (see Verification).
   - Residual risk, stated: if the client cached the old self `PlayerInfo` before the remove/add, its own first-person hand and third-person model keep the old skin until the next respawn, relog or dimension change; other players and the tab list are correct. Labelled difference from Paper.
   - Platform must also treat "the join hook is running for this player" as the only window; a write after the hook returns is the full sequence.
2. **Caller name: an explicit parameter, not a caller-context.** `PlayerBridge#setProfileProperties(List<ProfileProperty>, String origin)` is added as a `@MainThread` default method (the one-argument form stays the abstract one and the new form delegates to it by default, so no implementer breaks). The platform overrides the two-argument form, makes the one-argument form call it with `null`, and uses `origin` (null prints as "unknown") in the one INFO line. The binding reads the plugin name from its calling context **when the plugin calls**, before `AsyncGuard`, and the queued lambda captures it, so a call queued to the next tick still names the right plugin. Rejected: a thread-local or ambient caller context (hidden state that is wrong exactly in the queued case, and a new global in the bridge).

### Instructions

- `neoforge-platform-engineer`: add the `joining` marker to `ErisJoinState` and set it around the JOIN hook in `ErisHooks` (try/finally); implement ruling 1 in `McPlayer` and `Visibility` (the viewer part is shared with the normal path; the self part is the two tab packets); override the two-argument method and make the one-argument one delegate; GameTests: a write from inside a JOIN hook gives viewers remove then add with the new textures and `StopTracking`/`StartTracking`, gives the joiner remove then add and **no** respawn, abilities or position packet, leaves the marker empty afterwards (also after a throwing hook), and a write from a later tick still sends the full sequence; the INFO line names the origin.
- `paper-plugin-engineer`: wire `ErisPlayer#setPlayerProfile` to the two-argument form, capturing the plugin name before `AsyncGuard`; a binding test with a queued call asserts the captured name.
- `stability-perf-engineer`: with a scripted vanilla client, join with a hook that writes a new skin; assert the joiner's own `LocalPlayer` renders the new skin (read `getSkin` after join). If it renders the old one, switch the joiner's self part to option (b) (the full sequence, deferred to the first tick after the hook) behind a one-line change, and record it here. Add the modded-client check to the existing list.

### Verification still needed

Whether the local player caches the old `PlayerInfo` in the join window (above); the ATM10 client after a join-time write.

## Amendment B (2026-12-21): what listing SkinsRestorer 15.12.7 does today

Evidence: `SkinsRestorerDifferentialTest` run with `paper-identity = ["SkinsRestorer"]` plus the grant, against Paper build 133; SkinsRestorer 15.12.7 sources (tag 15.12.7).

- **[verified]** `SRBukkitInit#hasPaperMethods` only *probes* `CraftPlayer.getDeclaredMethod("refreshPlayer")`. The selected `ModernPaperSkinRefresher` never calls it (`PaperSkinApplier#applySkin` uses `getPlayerProfile`, `getProperties().removeIf/add`, `setPlayerProfile`, `sendHealthUpdate`). Only `LegacyPaperSkinRefresher` invokes it, and it is not chosen while `Player#setPlayerProfile(PlayerProfile)` exists. The facade `CraftPlayer` now declares `private void refreshPlayer()` (Paper's name and access) so the probe passes; its body re-applies the live profile through `setPlayerProfile`, which runs Paper's `refreshPlayer` sequence (read with `javap -c` on build 133) and also the viewer refresh. The body is not exercised by this plugin; a shape test covers the declaration.
- **[verified]** With both entries, Eris logs `Using ModernPaperSkinRefresher` (same as Paper) and the one INFO identity line.
- **[found, fixed]** Paper's `PlayerProfile#getProperties()` returns the profile's live, mutable `PropertySet` (`javap -c`: it returns the field). Eris returned an immutable copy, so `removeIf` threw `UnsupportedOperationException` and the skin was not applied. `ErisPlayerProfile#getProperties` is now a live set (test `ErisPlayerProfilePropertiesTest`). This was a Paper-contract bug for any plugin, not only for a listed one.
- **[found, open]** The Paper path then calls `Player#sendHealthUpdate()`, which Paper implements by sending `ClientboundSetHealthPacket` (`javap -c` on `CraftPlayer`). Eris has no such member (`UnsupportedOperationException`, logged as an ERROR by the failure boundary, skin already applied). It needs one new `PlayerBridge` method, for example `@MainThread default void sendHealthUpdate(double health, int foodLevel, float saturation)`, plus the zero-argument form in `ErisPlayer` reading the player's current health, food and saturation. **Proposed to `eris-architect`; not implemented here.**
- **Result (run with SkinsRestorer listed):** the refresher row is gone, the player's own packets match Paper up to the missing second `health` (the `sendHealthUpdate` call), the observer's tab entries match, and the two entity-pairing rows remain as before. The Eris log has the one ERROR above, which the test forbids, so the differential keeps SkinsRestorer **unlisted** (it runs its Mapping refresher, as before) and the documented rows are unchanged. List it only after `sendHealthUpdate` lands; then the `console: Using` row and the `health | health` row of `KNOWN_DIFFERENCES` should disappear and the test must be trimmed to the two pairing rows.

## Amendment C (2026-12-21): `sendHealthUpdate`

Evidence: `javap -c` on `CraftPlayer`, Paper 1.21.1 (`paper-1.21.1.jar`).

- **[verified]** Paper has `sendHealthUpdate(double, int, float)` (builds `ClientboundSetHealthPacket(float, int, float)`, sends it to that player's connection, no validation, no clamp) and `sendHealthUpdate()` (reads `getScaledHealth`, `FoodData#getFoodLevel`, `FoodData#getSaturationLevel`, then builds the same packet). Neither writes server state or fires an event.

### Rulings

1. **Signature and threading:** `@MainThread default void sendHealthUpdate(double health, int foodLevel, float saturation)` on `PlayerBridge`. Main thread because it touches the connection; off-thread the platform throws `IllegalStateException` and the binding queues it with one warning (ADR-009 class 3).
2. **Default stub:** throws `UnsupportedOperationException("sendHealthUpdate")`. A silent no-op would hide a missing platform override from a plugin that relies on the packet; a throw is what Eris did before and keeps every implementer compiling.
3. **Zero-argument form lives in the binding (`ErisPlayer`), not the bridge.** It is composition of existing reads (`health`, health scale, `foodLevel`, `saturation`) and adds no platform capability; Paper's scaled health is a binding concern (health scale is Bukkit semantics). A second bridge method would be one more contract for no gain. The binding reads the three values on the main thread (queued like any main-thread call) and calls the three-argument form.
4. **Mods:** unaffected. One packet to one client, no state change, no event, and it exits at once for a player without a connection. No-plugin parity unchanged (nothing calls it).
5. **Tests:** No bridge-api test (the module tests no default bodies). Platform GameTest: the call sends exactly one `ClientboundSetHealthPacket` with the given (float-narrowed, unclamped) values to that player and none to others, and the player's health, food and saturation are unchanged afterwards. Binding test: the zero-argument form passes the current health (scaled when a health scale is set), food and saturation; an off-thread call is queued once with the warning.
6. **After it lands:** list SkinsRestorer in the differential per Amendment B (drop the `console: Using` and `health | health` rows).

## Amendment D (2026-12-21): the identity default is now data-driven (ADR-036)

Item 2's "the default (an empty list) is still option A" holds for the list, not for the whole decision. ADR-036 adds `[plugins] paper-identity-auto` (default `true`) and `paper-identity-deny`. With the switch on, the curated database of ADR-036 may turn the identity on for one verified jar, matched by its sha256 (a later version matched by name and main class never gets the identity, ADR-036 A4; initially SkinsRestorer 15.12.7, whose differential passes with both the grant and the identity). Identity is never inferred from bytecode. The precedence is deny list, then force list, then database (ADR-036 item 2). Plugins whose verified path is the non-Paper branch (WorldEdit, WorldGuard, FAWE) are recorded as `off`.


## Amendment E (2026-12-21): `org.spigotmc.SpigotConfig` for ProtocolLib only (gap G2)

Ruling of `eris-architect` on G2 of `docs/PLUGIN-ROADMAP.md` 5.3b. Evidence tags: **[verified]** read in the repository or measured in the ProtocolLib tests; **[investigator]** reported by `mc-internals-investigator`; **[to verify]** the engineer must confirm before building.

### Facts

- **[verified]** ProtocolLib's `Util.SPIGOT` is `Class.forName("org.spigotmc.SpigotConfig")`. On Eris the class is absent, `Updater.create` returns null and `ProtocolLib.checkUpdates` logs one ERROR per start: `[ProtocolLib] INTERNAL ERROR: Cannot perform automatic updates.` ProtocolLib continues. Paper logs nothing.
- **[investigator]** With a `SpigotConfig` class present ProtocolLib builds a `SpigotUpdater`, an HTTP GET to the update API every 12 h, as on Paper.
- **[investigator]** Serving `SpigotConfig` globally is unsafe: Floodgate requires `SpigotConfig.bungee`, and CoreProtect, DiscordSRV and SkinsRestorer change behaviour when it exists. This is the same shape as the Paper-identity marker classes (item 2, option B rejected).
- **[verified, closes the earlier to-verify; ProtocolLib 5.3.0 and the 5.4.0 snapshot]** `Util.SPIGOT` has exactly two readers. `Updater.create` (Updater.java:52) returns a `SpigotUpdater` instead of null. `Statistics.getServerBrand` (Statistics.java:54) is reached only when `Bukkit.getServer().getName()` equals "CraftBukkit" and reads the brand for metrics. No game or packet logic depends on it and no field of the class is ever read. The stub therefore needs no members at all.

- **Widening note.** If the stub is ever served to another plugin, it needs at least `public static boolean bungee`, which Floodgate reads reflectively, and that value must match the real proxy setting (Eris's `bungeecord`/velocity configuration), not a constant. Until then it stays empty and ProtocolLib-only.

### Options

- **A. Do nothing.** One ERROR per start. Rejected: it breaks the "no new errors" bar for the most important plugin dependency, and tests already name the line as a known error.
- **B. Serve the class globally.** Rejected (above).
- **C. Fold into `identity`.** ProtocolLib's identity verdict is `off`, and ADR-036 A4 never carries identity `on` to an assumed match, so the ERROR would come back on the first ProtocolLib build after 5.3.0. Rejected.
- **D. A third per-plugin marker with its own database field (adopted).** Same mechanism as the two identity markers (item 2, option C), separate switch.

### Decision

1. **Marker.** `ParentPolicy#withSpigotConfig` and `PluginClassLoader` serve exactly `org.spigotmc.SpigotConfig`, as a stub from the `eris-gate-stubs` resources, to a plugin whose decision says so. The stub has no link to Minecraft and is an empty public class with a public no-argument constructor, served to ProtocolLib only (ProtocolLib never reads a field). and is never handed to a dependent or the global group (same refusal rule as the identity stubs). It is not identity and not a grant: a plugin that gets it without a grant still gets the grant-hint `ClassNotFoundException` for `net.minecraft.*`.
2. **Database field.** The `[[plugin]]` entry of ADR-036 A3 gains `spigot-config` (`on` | `off`, default `off`, loader-read). The guard test checks the value set. ProtocolLib 5.3.0 gets `spigot-config = "on"`; every other entry stays `off`.
3. **No new `eris.toml` key (the force-list half is withdrawn by Amendment F).** The switch follows `paper-identity-auto` (default `true`) and is blocked by `paper-identity-deny`; the force list `paper-identity` also turns it on for a listed plugin. This keeps zero configuration for the owner and adds nothing to the ADR-032 table. The two names are read as "Paper-likeness".
4. **Assumed matches (ADR-036 A4).** `spigot-config = on` **is carried** to assumed matches, unlike identity `on`. The condition (the stub changes no game or packet logic) is **met**: the two readers are the updater branch and a metrics-brand read that runs only when the server name is "CraftBukkit"; the worst case is one HTTP GET, and the ERROR would otherwise reappear on every ProtocolLib update. If a later ProtocolLib release adds a reader that touches game or packet logic, the field becomes verified-only like identity; the database refresh (ADR-036) re-checks the readers of each new ProtocolLib line before it is listed as verified.
5. **Logging.** The one INFO identity line of ADR-036 item 6 gains `Spigot config: yes|no`; no extra line.
6. **Network.** The 12 h update GET is ProtocolLib's own behaviour, exactly as on Paper. The server owner can disable it in ProtocolLib's `config.yml`; Eris does not suppress it.
7. **Test.** `SpigotConfigMarkerTest` in the Paper binding (listed plugin gets the stub, unlisted gets `ClassNotFoundException`, no leak to a dependent or the global group); the ProtocolLib run asserts the ERROR is gone and removes `PlibSupport.KNOWN_ERROR_MARKERS` for it; a Floodgate-style probe plugin not in the database still gets `ClassNotFoundException`.

### Owner question (default applies)

Should ProtocolLib be told it runs on Spigot (so its updater runs and logs no error), at the price of a 12-hourly HTTP request that ProtocolLib makes on Paper too? **Default: yes.**

### Impact

`paper-plugin-engineer`: loader, stub, database field, strict parser and `CompatDatabaseTest`, README table line. No `bridge-api`, bootstrap or `ReleaseManifest` change. Cost with no plugins: zero.

## Amendment F (2026-12-21): the force list does not grant the Spigot marker

Amendment E contradicts itself: its title, the widening note and item 1 say ProtocolLib only, while item 3 lets the `paper-identity` force list turn the marker on. The code follows item 3, so every plugin an admin lists there also gets the empty `SpigotConfig` stub, with or without a database entry. A listed Floodgate would read `SpigotConfig.bungee` from a class that has no such field, the case the widening note forbids.

**Decision.** Item 3 now reads: only the database field `spigot-config = "on"` grants the marker, and the switches can only block it.

- `CompatPolicy`: `spigotConfig` is true only when the plugin is not in `paper-identity-deny`, `paper-identity-auto` is on, and a database entry (verified or assumed, item 4 unchanged) has the field on. The force list is not read.
- `CompatDecisions`: with no pass, and for a plugin the pass did not see, `spigotConfig` and `anySpigotConfig` are false.
- `paper-identity` keeps its meaning for the Paper identity.

**Consequence.** With `paper-identity-auto = false`, ProtocolLib logs its one updater ERROR per start again, even if listed in `paper-identity`. That is the conservative side, and an owner who turned the automatic mode off can turn it on.

**Tests.** The force case of `CompatPolicyTest.theSpigotMarkerObeysDenyForceAndAutoOff` expects false, with and without a database entry that has the field off; a listed plugin whose entry has it on still gets it; `CompatDecisions.listsOnly` gives false. Owner of the change: `paper-plugin-engineer` (track P3-b of ADR-018 Amendment E).
