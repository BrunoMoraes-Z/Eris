# ⚡ Paper events: details

[⬅ Progress dashboard](../PROGRESS.md)

**Goal:** every concrete Paper event fires at the moment Paper fires it, with the same cancellation effect.

**Current stage:**

- 95 of 402 fire.
- Projectile launch, egg throw and egg hatch (real players) fire; hit, bow, potion and the other projectile events do not yet.
- Vehicle damage and destruction (ADR-062, `VehicleDamageEvent`, `VehicleDestroyEvent`) are compared with Paper build 133, WorldGuard and GriefPrevention by `VehicleEventDifferentialTest`.
- Placements of several blocks (ADR-022 Amendment I, `BlockMultiPlaceEvent`: beds, doors, area tools) are compared with Paper build 133 and WorldGuard by `WorldGuardDifferentialTest`.
- Mobs changing blocks (ADR-045, `EntityChangeBlockEvent`, `EntityBreakDoorEvent`, `EntityInteractEvent`, `EntityBlockFormEvent`, and `PlayerInteractEvent(PHYSICAL)` for farmland and turtle eggs) are compared with Paper build 133 by `MobGriefingDifferentialTest`.
- Mob targets (ADR-052: `EntityTargetEvent`, `EntityTargetLivingEntityEvent`) are compared with Paper, GriefPrevention's lure mark included, by `EntityStateDifferentialTest`; the brain mobs' give-up reasons, the experience orb, the wither's side heads and the allay's item target do not fire yet.
- Boss bars (ADR-053) match Paper in `BossBarDifferentialTest`; the server-wide Adventure audience and wither, dragon and raid bars are open.
- Entity state (ADR-050: `EntityCombustEvent`, `EntityCombustByBlockEvent`, `EntityCombustByEntityEvent`, `EntityTameEvent`, `EntityTransformEvent`, `EntityZapEvent`, `PigZapEvent`, `CreeperPowerEvent`) is compared with Paper build 133 and WorldGuard by `EntityStateDifferentialTest`.
- Known differences: the replacement of a refused or running conversion has no equipment during the event; a refused mob keeps its equipment (Paper loses it); `Creeper#isPowered` and the members of `Pig`, `PigZombie` and `Creeper` are not implemented.
- A flame arrow lighting itself when shot fires a plain `EntityCombustEvent` (Paper: by-entity with the shooter), as the game sets the owner after the enchantment runs.
- Weather and lightning (ADR-050, `WeatherChangeEvent`, `ThunderChangeEvent`, `LightningStrikeEvent`) are compared with Paper build 133 and WorldGuard by `WeatherDifferentialTest`; `World#strikeLightning` returns a refused bolt with `isValid()` false.
- Known differences: a mod's own bolt fires with cause `UNKNOWN` (Paper stays silent), a spawner's bolt is `UNKNOWN`, a bolt that only a mod refused still answers `isValid()` true when no plugin listens to such cancels, and after a refused sleep reset the weather duration is drawn again.
- Player state (ADR-043, P1: `PlayerGameModeChangeEvent`, `FoodLevelChangeEvent`, `EntityRegainHealthEvent`) is compared with Paper build 133 by `PlayerStateDifferentialTest`, WorldGuard `natural-hunger-drain`, `natural-health-regen` and `game-mode` included.
- Consume and beds (ADR-043, P2: `PlayerItemConsumeEvent`, `PlayerBedEnterEvent`, `PlayerBedLeaveEvent`) and shearing and fishing (P3: `PlayerShearEntityEvent`, `BlockShearEntityEvent`, `PlayerFishEvent`, `FishHook`) are compared with Paper build 133 by `ConsumeAndBedDifferentialTest` and `ShearAndFishDifferentialTest`.
- Known differences: a refused use or cast still plays its sound; a refused catch refuses every item of it; the drops a shear event shows are a forecast unless a plugin sets them; exploding beds fire nothing; `FishHook` answers open water and the hooked entity only.
- Item entities and death drops (ADR-044): `ItemSpawnEvent`, `ItemMergeEvent`, `ItemDespawnEvent`, and `EntityDeathEvent`/`PlayerDeathEvent` carry the items that are about to fall, editable; `ItemProtectionDifferentialTest` compares them with Paper build 133.
- Stacks read from an inventory hold the game's stack object, as on Paper (ADR-049), so saving, clearing and restoring an inventory without cloning keeps the items (unit and GameTests; a differential of its own and a run on the test pack are open).
- Known differences: `PlayerDeathEvent` fires with the inventory still full, so grave plugins work (`ItemProtectionDifferentialTest`, grave rows); items that mods add to a player's drops (Curios) are not in the list and not locked by GriefPrevention; the death message and experience cannot be changed; `keepInventory` against the game's rule, `getItemsToKeep()` and cancelling a death are not supported (the items fall, with one warning); no `EntityDeathEvent` for an armor stand; a list kept after the event and first read later is empty; a free item stack larger than a locked one beside it stays separate (Paper merges it into the locked one, a vanilla-against-Paper difference in the game).
- Commands: `PlayerCommandPreprocessEvent` (typed commands and `Player#chat`, cancel and rewrite, `CommandProtectionDifferentialTest` with WorldGuard `blocked-cmds`) and `TabCompleteEvent` with argument completion of plugin commands (`TabCompleteDifferentialTest`).
- Hangings and object damage (ADR-039, `HangingPlaceEvent`, `HangingBreakEvent`, `HangingBreakByEntityEvent`, `EntityDamageByBlockEvent` for explosions on objects, plus `EntityDamageEvent` and its by-entity form for frames, stands and crystals) are compared with Paper build 133 by `HangingProtectionDifferentialTest`; `ItemFrame#getItem` is read, the other members of the hanging wrappers throw.
- Hoppers (ADR-039, `InventoryMoveItemEvent`, `InventoryPickupItemEvent`): moves by hoppers, hopper minecarts and droppers and a hopper's pickup are compared with Paper build 133 by `HopperProtectionDifferentialTest`; crafters use the same platform hook and are covered by GameTests only; mod pipes and machines that call item handlers directly fire nothing.
- Fluids and buckets (ADR-039, `BlockFromToEvent`, `BlockFormEvent`, `PlayerBucketEmptyEvent`, `PlayerBucketFillEvent`) are compared with Paper build 133 by `FluidProtectionDifferentialTest`.
- Fire (ADR-039, `BlockIgniteEvent`, `BlockBurnEvent`, `BlockSpreadEvent`) is compared with Paper build 133 by `FireProtectionDifferentialTest`; `BlockDispenseEvent` and `BlockDropItemEvent` are now listed.
- Before that: lifecycle, player pre-login/login/join/quit/chat/kick, world load/unload, entity spawn/death/teleport, player teleport/changed-world/respawn, inventory open/close/click/drag/creative, item drop/pickup, held-slot change and block break/place fire; craft events do not fire.
- A fired event is counted only when a test dispatches it (`FiredEventsTest`) and a system or differential test observes it (`WorldsDifferentialTest` observes teleport, changed-world, creature spawn, entity death and player death; world load/unload, respawn and non-player teleport are covered by `WorldEntityTest` and the platform GameTests only).
- Known differences: `EntityDeathEvent`, `PlayerDeathEvent`, `WorldUnloadEvent` and the spawn events are cancellable in Bukkit but the bridge hooks are not, so a plugin cancel is not honoured for death and unload (spawn cancel is); creature spawns carry `SpawnReason.DEFAULT`; death events carry no experience.
- **Player movement (ADR-030), platform side done (track 2):** the `player.move` hook with Paper's threshold, plugin authority over every teleport and dimension change of a player (gates on `ServerGamePacketListenerImpl#teleport` and `ServerPlayer#changeDimension`, outermost among mod wrappers), exemptions for vanilla corrections, join, respawn, fake players and bridge teleports, 19 GameTests; the Paper `PlayerMoveEvent` mapping (track 3) is done; the WorldGuard differential now drives real movement (track 4, `WorldGuardDifferentialTest`: walk across region borders, entry/exit deny, greeting/farewell, plugin and console `/tp` into a denied region, all equal to Paper) and `MoveHookBenchmark` meets the ADR-030 budget (inactive +0.4 ns, 0 B/op; below threshold +3.9 ns, 0 B/op; above threshold 23 ns, 128 B/op; teleport gate 0 ns).
- The stack of `PlayerInteractEvent` and `BlockPlaceEvent` is the live stack of the hand, and a player is never given more than 99 in one stack, which the game cannot save (ADR-049, `HeldItemDifferentialTest`).

| Family | Concrete events | Fired after M0 | Fired after M1 | Fired now |
|---|---|---|---|
| Entity | 124 | 0 | 0 | 28 (food level, health regain, item spawn, item merge, item despawn, spawn, creature spawn, death, player death, teleport, pickup item, damage, damage by entity, damage by block, explode, combust, combust by block, combust by entity, tame, transform, zap, pig zap, creeper power, change block, break door, interact, target, target living entity) |
| Player | 117 | 3 (join, quit, chat) | 6 (+ async pre-login, login, kick) | 24 (consume, bed enter, bed leave, shear, fish, game mode, command preprocess, + teleport, changed world, respawn, drop item, held item, move, interact, interact entity, interact at entity, bucket empty and fill) |
| Block | 61 | 0 | 0 | 16 (shear entity, break, place, multi-place, explode, piston extend and retract, sign change, dispense, drop item, ignite, burn, spread, from-to, form, entity form) |
| Inventory | 25 | 0 | 0 | 7 (open, close, click, drag, creative, move item, pickup item) |
| Server | 20 | 0 | 5 (plugin enable/disable, server load, service register/unregister) | 6 (+ tab complete) |
| World | 19 | 0 | 0 | 3 (init, load, unload) |
| Vehicle | 9 | 0 | 0 | 2 (damage, destroy) |
| Profile | 5 | 0 | 0 | 0 |
| Raid | 4 | 0 | 0 | 0 |
| Hanging | 3 | 0 | 0 | 3 (place, break, break by entity) |
| Weather | 3 | 0 | 0 | 3 (weather change, thunder change, lightning strike) |
| Border, Brigadier | 3 each | 0 | 0 | 0 |
| Packet, enchantment | 2 each | 0 | 0 | 0 |
| Loot table, command | 1 each | 0 | 0 | 0 |
| **Total** | **402** | **3 (0.7%)** | **11 (2.7%)** | **90 (22.4%)** |

The last column is `api-coverage-events.tsv` at 1418ca33 plus the two target events (ADR-052), the eight entity state events (ADR-050), the two hopper events and the two command events (`PlayerCommandPreprocessEvent`, `TabCompleteEvent`), the hanging ones (2026-12-23), `WorldInitEvent` (ADR-059) and the four of ADR-045; the other two are the state at each milestone.

### Login events (pre-login, login, kick)

Where they fire (NeoForge has no event for any of them, so each is a MixinExtras wrap with `priority = 1000`, `require = 1`, an early exit when no plugin runs, and a `MixinAudit` check in `LoginGameTests`):
- `AsyncPlayerPreLoginEvent`: `ServerLoginPacketListenerImpl#startClientVerification` (`@WrapMethod`), the funnel of both the offline path (network thread) and the online path (the game's authenticator thread).
  - With a subscriber the continuation moves to a daemon pool (`Eris pre-login #n`, created on first use), so neither the network thread nor the server thread waits for a plugin; the game's 600-tick login timer keeps running and a client that left is skipped.
  - Paper runs the same event on its authenticator thread, so the observable thread contract matches (`main=false`).
- `PlayerLoginEvent`: `ServerConfigurationPacketListenerImpl#handleConfigurationFinished`, wrapping `canPlayerLogin` (the game's verdict becomes the event's initial result, so `allow()` can let a whitelisted-out or full-server VIP in, as on Paper), `getPlayerForLogin` (the player the plugins saw is the player placed) and `placeNewPlayer` (forget the wrapper if placing throws).
  - While a login subscriber exists, the earlier `canPlayerLogin` call of the login phase is skipped, so the verdict is decided once, here.
- `PlayerKickEvent`: `ServerCommonPacketListenerImpl#disconnect(DisconnectionDetails)` (`@WrapMethod`, play phase only, main thread only, once per connection, never for server shutdown, cancellation ignored for a duplicate login) and the "left the game" broadcast in `ServerGamePacketListenerImpl#removePlayerFromWorld` (`@WrapOperation`) for the edited leave message. The cause comes from the game's translation key; `Player#kick` reports `PLUGIN`.

Known differences and open items:
- A refused login is refused in the configuration phase (after the mod handshake) when a plugin listens to `PlayerLoginEvent`, instead of in the login phase; the client sees the same message. With any plugin loaded, a refused player now also gets a `ServerPlayer` constructed (mods see its construction events) so that `PlayerLoginEvent` has a player.
- The login-phase check is postponed only while a plugin listens to `PlayerLoginEvent` (hooks are subscribed lazily; with no listener the vanilla flow is untouched). Vanilla's order is kept: a connection the game would have refused never disconnects an online session of the same profile.
- Not verified on the full ATM10 pack (the four new Mixins need an `Atm10Test` run with the 1 GB heap lifted).
  - Static scan of the 468 jars: no mod's Mixin targets `startClientVerification`, `verifyLoginAndFinishConnectionSetup`, `handleConfigurationFinished` or `removePlayerFromWorld`, none uses `@Overwrite` on these classes, and the one overlap is Connectivity's `@Inject` into `ServerCommonPacketListenerImpl#disconnect`, which `LoginPackConflictTest` runs next to the kick wrap (opt-in, `-Deris.test.pack`).
- The online-mode authenticator-thread path is covered by the same funnel but untested: every test server runs offline.
- The handshake host name is not captured: `getHostname()` returns an empty string.
- `PlayerQuitEvent#quitMessage` is applied to the broadcast (ADR-034).
- Eris's `PlainTextComponentSerializer` prints translation keys where Paper prints English (Paper ships its own serializer provider); the differential fixture flattens components itself.
- While a login is between the login event and the join, `Bukkit.getOnlinePlayers()` on the main thread does not list the player (as on Paper), but off-thread `isOnline`/`getPlayer` may see the wrapper.
- `PlayerPreLoginEvent` (the synchronous deprecated pre-login) is not fired.
