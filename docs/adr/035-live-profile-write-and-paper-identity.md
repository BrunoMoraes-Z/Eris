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

**Option A stays the behaviour. Option C is approved as the only permitted future form and is not built now.** Building it gains SkinsRestorer nothing (the grant is still needed, so it removes no risk and no setup step), would need the facade `refreshPlayer` as well, and exposes the plugin to Paper-only paths for no benefit. It is built when a plugin has no working path without the marker and a differential shows the Paper path works (FAWE is the likely first). Constraints for that day:

- Key `[plugins] paper-identity`, array of plugin names, default `[]`, registered in the ADR-032 table with a comment in `eris.toml`; read once at startup; matched like `nms-plugins`.
- Resolved in the plugin class loader overlay (ADR-013, ADR-012 M3), never by putting the class on a shared path; exactly `io.papermc.paper.configuration.Configuration` (and `com.destroystokyo.paper.PaperConfig`), stubs in the gate stubs directory, `NmsGrantTest`-style test that an unlisted plugin still gets `ClassNotFoundException` and a listed one gets the stub.
- One INFO line per listed plugin at enable naming the flip; a differential for that plugin first.

### Owner question (default applies while the owner sleeps)

> Should Eris ever tell a named plugin that it runs on Paper (`[plugins] paper-identity`)? **Default: no.** Nothing is built; SkinsRestorer keeps its Mapping refresher with the NMS grant. Answer yes only for a plugin that needs it, after its differential.

## Consequences

- `bridge-api` gains one method (`PlayerBridge#setProfileProperties`); implementers stub it until the platform track. No change to bootstrap ports or `ReleaseManifest`.
- `Player#setPlayerProfile` becomes implementable for every plugin that calls it, not only SkinsRestorer.
- No behaviour change anywhere until a plugin calls it; no-plugin parity unchanged.

## Verification still needed

authlib `GameProfile`/`PropertyMap` constructors; the observable "listed" point in `placeNewPlayer`; `PlayerShowEntityEvent` parity with Eris's `showPlayer`; a modded-client run after the self respawn.
