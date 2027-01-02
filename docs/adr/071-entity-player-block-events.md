# ADR-071: Entity, player and block events: the remaining 211

- Status: Proposed by `eris-architect`. Track C (the contracts) is implemented, see "Contracts as landed", as is track A0, see "Track A0 as implemented", W1, see "Track W1 as implemented", and B4, see "Track B4 as implemented", and B1, see "Track B1 as implemented", and A2, see "Track A2 as implemented", and B2 and R1, see "Tracks B2 and R1 as implemented", and B3, see "Track B3 as implemented", and B6, see "Track B6 as implemented", and A1, see "Track A1 as implemented", and A3, see "Track A3 as implemented", and I5, see "Track I5 as implemented", and I7, see "Track I7 as implemented", and X1, see "Track X1 as implemented", and B5, see "Track B5 as implemented", and E2, see "Track E2 as implemented", and I1, see "Track I1 as implemented", and I2, see "Track I2 as implemented"; of the hooks of track C those of B1, A2, B2, R1, B3, B4, B6, A1, A3, I1, I2, I5, I7, X1 and B5 are fired. The table below is the design text, `bridge-api` is what compiles

- Status: Proposed by `eris-architect`. Track C (the contracts) is implemented, see "Contracts as landed", as is track A0, see "Track A0 as implemented", W1, see "Track W1 as implemented", and B4, see "Track B4 as implemented", and B1, see "Track B1 as implemented", and A2, see "Track A2 as implemented", and B2 and R1, see "Tracks B2 and R1 as implemented", and B3, see "Track B3 as implemented", and B6, see "Track B6 as implemented", and A1, see "Track A1 as implemented", and A3, see "Track A3 as implemented", and I5, see "Track I5 as implemented", and I7, see "Track I7 as implemented", and X1, see "Track X1 as implemented", and B5, see "Track B5 as implemented", and I1, see "Track I1 as implemented", and I2, see "Track I2 as implemented"; of the hooks of track C those of B1, A2, B2, R1, B3, B4, B6, A1, A3, I1, I2, I5, I7, X1, B5 and E1 are fired. The table below is the design text, `bridge-api` is what compiles

- Status: Proposed by `eris-architect`. Track C (the contracts) is implemented, see "Contracts as landed", as is track A0, see "Track A0 as implemented", W1, see "Track W1 as implemented", and B4, see "Track B4 as implemented", and B1, see "Track B1 as implemented", and A2, see "Track A2 as implemented", and B2 and R1, see "Tracks B2 and R1 as implemented", and B3, see "Track B3 as implemented", and B6, see "Track B6 as implemented", and A1, see "Track A1 as implemented", and A3, see "Track A3 as implemented", and I5, see "Track I5 as implemented", and I7, see "Track I7 as implemented", and X1, see "Track X1 as implemented", and B5, see "Track B5 as implemented", and I6, see "Track I6 as implemented", and E1, see "Track E1 as implemented"; of the hooks of track C those of B1, A2, B2, R1, B3, B4, B6, A1, A3, I5, I7, X1, B5, I6 and E1 are fired. The table below is the design text, `bridge-api` is what compiles
- Date: 2026-12-29
- Relates to: ADR-009 (threads), ADR-016 and ADR-040 (fake players), ADR-030 (movement), ADR-031 (final cancel), ADR-043 (its table of events left out), ADR-044 (drops), ADR-057 (types of mods), ADR-064, ADR-065, ADR-067, ADR-069 (command list, recipe click, advancements, game events), ADR-070 (other families; its rules 1 to 7 hold here)
- Evidence: **[read]** method bodies in the Paper 1.21.1 build 133 jar (`javap`), its API jar, or the NeoForge 21.1.268 sources. **[scan]** a search of class files: every Paper class that constructs one of these events; the listeners of the 12 pinned plugin jars; Mixins of the 76-mod test pack (heuristic, can miss some). **[to verify]** for the implementer. Nothing was run

## Counts

Source: `api-coverage-events.tsv` of 2026-12-29, 174 of 403 fired. Each event has exactly one source.

| | Entity | Player | Block | Total |
|---|---:|---:|---:|---:|
| **(E)** existing Eris hook, or a Mixin Eris already has at that site | 7 | 11 | 7 | 25 |
| **(N)** NeoForge event, or the result of its hook method | 2 | 10 | 1 | 13 |
| New Mixin (no mark below) | 75 | 59 | 30 | 164 |
| Never fired by Paper, or deferred | 2 | 6 | 1 | 9 |
| **Missing** | **86** | **86** | **39** | **211** |

- 196 of the 202 events to implement need a contract; 6 do not (track A0).
- **Reach, firm: 356 of 403 (88%).** 174 today, 177 from the tracks of waves 0 to 3 (tracks W1 and W2 included), and 5 that other ADRs still bring: `TradeSelectEvent`, the two crafting events, `AsyncPlayerSendCommandsEvent`, `PaperServerListPingEvent`.
- **Reach, conditional: 382 (95%).** 25 from wave 4 and `GenericGameEvent`, which waits for the same registry as `BlockReceiveGameEvent` (ADR-069 track 5).
- The other 21 are never fired by Paper, deferred here, or left out by ADR-070. Choice 1 can move these figures by a few events.

## Findings that shape the plan

1. **Most NeoForge events do not fit [read].** They come too late, cannot be cancelled, or fire more often:

| Paper event | NeoForge candidate | Why not |
|---|---|---|
| `PlayerTradeEvent`, `PlayerPurchaseEvent` | `TradeWithVillagerEvent` | After the inputs are taken, not cancellable |
| `PlayerExpChangeEvent` | `PlayerXpEvent.XpChange` | Fires for every gain; Paper only for orbs |
| `PlayerLevelChangeEvent` | `PlayerXpEvent.LevelChange` | Paper reports in `ServerPlayer#doTick`, once per tick |
| `EntityBreedEvent` | `BabyEntitySpawnEvent` | No villagers, no experience |
| `SlimeSplitEvent` | `MobSplitEvent` | The children exist already; Paper's count can be edited |
| Knockback (5 events) | `LivingKnockBackEvent` | Strength and direction, before resistance; Paper gives the final vector, explosions too |
| `EntityPotionEffectEvent` | `MobEffectEvent.*` | `Added` is not cancellable, and none has a cause |
| `EntityJumpEvent`, `PlayerTrackEntityEvent`, `PlayerAdvancementCriterionGrantEvent` | the event of the same meaning | Not cancellable |

2. **Typed wrappers are missing.** Many events have a constructor that takes `Slime`, `Villager`, `ExperienceOrb` and so on, and the binding wraps those as `Monster`, `Animals` or `Entity` **[read]**. Tracks W1 and W2 add them first; the firm figure depends on them. A mod's mob is asked about only when its wrapper has the type the event needs; no event is built with a wrong type.
3. **A cancelled trade would give the item for free [read].** NeoForge's `MerchantMenu#quickMoveStack` moves the result into the inventory and calls `onTake` afterwards. Paper changed that method: it tests for room, asks, then moves. Copying Paper's site in `onTake` alone would copy items on shift-click. See track I6.
4. **`EntitySpawn` has no reason.** `CreatureSpawnEvent` always says `DEFAULT`. The contract for `SpawnerSpawnEvent` closes that known gap too: NeoForge keeps the reason in `Mob#getSpawnType()` **[read]**.
5. **Plugins that use them [scan].**

| Plugin | Missing events it listens to |
|---|---|
| WorldGuard | `BlockPhysicsEvent`, `BlockRedstoneEvent`, `BlockExpEvent`, `BlockDispenseArmorEvent`, `CauldronLevelChangeEvent`, `MoistureChangeEvent`, `ExpBottleEvent`, `ExplosionPrimeEvent`, `EntityPotionEffectEvent`, `AreaEffectCloudApplyEvent`, `EntityUnleashEvent`, `PlayerOpenSignEvent`, both `EntityKnockbackByEntityEvent` |
| GriefPrevention | `ExpBottleEvent`, `EntityPortalEnterEvent`, `PlayerSignOpenEvent` |
| ChestShop | `BlockPhysicsEvent` |
| EssentialsX | `AsyncChatEvent`, `PlayerCommandSendEvent`, `PlayerAdvancementDoneEvent`, `BlockReceiveGameEvent`, Paper's `PlayerRecipeBookClickEvent` |
| WorldEdit, FAWE | `PlayerCommandSendEvent`; FAWE also `BlockPhysicsEvent`, `BlockRedstoneEvent`, `BlockExpEvent`, `BlockCanBuildEvent`, `NotePlayEvent` |
| SkinsRestorer | `PlayerResourcePackStatusEvent` |

## Rules added to those of ADR-070

1. **Ask before anything moves.** The question comes before a stack, a key, a bucket or a payment is touched, also where Paper asks later. A refusal then costs nothing.
2. **One site, one question.** A site that raises two events (Bukkit's and Paper's, or parent and child) has one hook; the binding fires both in Paper's order.
3. **One hook per site when the site is busy.** A `Kind` is shared only between rare sites, because listening to one wakes all of them.
4. **Causes come from notes**, as in ADR-052: the caller notes the cause, the shared site reads it, and an unknown one (a mod) gets the event's `UNKNOWN`. `EntityRemoveEvent` has no such constant: see track A3. Without a listener no note is taken.
5. **Counting.** A parent class Paper never creates by itself (`PlayerAnimationEvent`, `SlimePathfindEvent`, Bukkit's `BellRingEvent`, `InventoryBlockStartEvent`) counts as fired when a test sees its listener called through the subclass, as `EntityTargetEvent` does today. This differs from the default of ADR-070, so it is choice 1.

## Contracts: track C, one batch

All hooks default to `HookPoint.none()` and fire on the server thread: **the closed set of ADR-009 does not grow.** (`ping` of ADR-069 is off the server thread and serves none of these events; it lands with its own track.) "w" is writable, "c" cancellable. Players are `PlayerBridge`, blocks `BlockRef`, hands a boolean `offHand`, items `ItemSnapshot` unless `LiveStack` is named. Setters clamp as in ADR-070.

| Interface | Hooks and payloads | Track |
|---|---|---|
| `PlayerInputHooks` (new, `PlayerHooks#input()`) | `toggle`: player, Kind SNEAK, SPRINT, FLIGHT, on; c · `swing`: player, hand; c · `options`: old and new `ClientOptions` (locale, view distance, chat, colours, skin parts, main hand, listing, filtering) · `packStatus`: player, pack id, status · `recipeBook`: player, book, open, filtering · `unknownEntity`: player, id, attack, hand, point | A1 |
| | `jump`: player, from w, to; c · `failMove`: player, reason, from, to, allowed w, log w | H3 |
| `BlockHooks` | `damageAbort`: player, block, `LiveStack` | A1 |
| | `signOpen`: player, block, front, cause; c | B1 |
| | `cauldron`: block, old level, new level w, entity, reason; c · `moisture`: block, new state; c · `fluidLevel`: block, new state w; c · `sponge`: block, list of `BlockCoord` w; c · `sculkBloom`: block, charge w; c | B4 |
| | `tntPrime`: block, cause, entity, source block; c · `bell`: block, Kind RING, RESONATE, REVEAL, side, entity, list w; c · `note`: block, instrument w, note w; c · `canBuild`: player, block, state, hand, buildable w · `breakProgress`: block, entity, progress | B6 |
| | `physics`: block, changed state, source block; c | H1 |
| | `redstone`: block, old, new w | H2 |
| | `experience`: block, amount w | X1 |
| | `breakByBlock`: block, source, list of items w | I5 |
| | `beacon`: block, Kind ON, OFF · `beaconEffect`: block, player, effect w, primary; c · `lockCheck`: block, player, key item w, result `Tri` w, message w, sound w | E6 |
| `MachineBlockHooks` (new, `BlockHooks#machines()`) | `preDispense`: block, item, slot; c · `failedDispense`: block, effect w · `dispenseArmor`: block, item w, target; c · `dispenseLoot`: block, player, items w; c · `vaultDisplay`: block, item w; c | I5 |
| | `compost`: block, item, entity, raises w; c with an entity · `cookStart`: block, Kind BREWING, CAMPFIRE, item, recipe key, total w · `campfireCook`: block, source, recipe, result w; c · `crafter`: block, recipe key, result w; c | I7 |
| `ItemUseHooks` (new, `PlayerHooks#items()`) | `swapHands`: player, main w, off w; c · `pickItem`: player, target w, source w; c · `armorChange`: player, slot, old, new · `armorStand`: player, stand, both items, slot, hand; c · `frame`: player, frame, action, item w; c · `flowerPot`: player, block, item, placing; c · `lecternInsert`: player, block, book w; c · `lecternPage`: player, block, book, old page, new page w; c · `editBook`: player, slot, old, new w, signing w; c | I1 |
| | `itemDamage`: entity, `LiveStack`, damage w, original; c · `itemBreak`: player, item · `cooldown`: player, item key, ticks w; c · `shieldDisable`: player, damager, ticks w; c · `riptide`: player, item, velocity | I2 |
| | `launch`: player, projectile, `LiveStack`, consume w, elytra boost flag, hand; c · `readyArrow`: player, bow, arrow; c · `loadCrossbow`: entity, crossbow, hand, consume w; c | I3 |
| | `bucketEntity`: player, entity, bucket, result w, hand; c · `harvest`: player, block, hand, items w; c · `shearBlock`: player, block, `LiveStack`, hand, drops w; c · `nameEntity`: player, entity, name w, persistent w; c · `placeEntity`: player, entity, block, side, hand; c | I4 |
| `MenuHooks` | `trade`: player, view, `MerchantTrade` w, entity, reward xp w, count use w; c · `anvilDamage`: player, view, state w; c · `pickRecipe`: player, view, Kind STONECUTTER, LOOM, key w; c · `beaconChoice`: player, block, both effects w, consume w; c. `Slot#mayPickup` never fires `trade`: it is asked without a take | I6 |
| `ExperienceHooks` (new, `PlayerHooks#experience()`) | `pickup`: player, orb; c · `gain`: player, orb, amount w · `level`: player, old, new · `cooldown`: player, reason, ticks w · `mend`: player, orb, `LiveStack`, slot, repair w, ratio w; c · `orbMerge`: target, source; c | X1 |
| `PlayerHooks` | `respawned`: player, location, bed · `track`: player, entity; c · `untrack`: player, entity | A3 |
| | `spawnPoint`: player, cause, location w, forced w, notify w, message w; c · `attack`: player, target, will attack; c · `stopUsing`: player, item, ticks · `bedFail`: player, reason, block, explode w, message w; c · `deepSleep`: player; c · `spectate`: player, old, new; c · `attackCooldown`: player, target, strength; c · `disconnected`: UUID, name, address · `recipeDiscover`: player, key; c | B5 |
| | `slotChange`: player, slot, old, new, advancement w · `exhaustion`: player, reason, amount w; c · `statistic`: player, type key, value key, old, new; c | H3 |
| | `PlayerCommand` gets an optional sign and side | B1 |
| | `PlayerChat` gets the message as JSON w, recipients w, a renderer (viewer to JSON) w · `chatDecorate`: player, JSON w, command flag; c | CH |
| `EntityHooks` | `EntitySpawn` gets `origin()`: reason key and spawner block · `added`, `removed`: entity, world · `discarded`: entity, cause | A3 |
| | `leash`: entity, holder, player, hand; c · `unleash`: entity, reason, player, hand, drop w; c (for a player or distance) | B1 |
| | `dropItem`: entity, item entity; c | I4 |
| `CombatHooks` (new, `EntityHooks#combat()`) | `effect`: entity, old, new, cause, action, override w; c · `cloudApply`: cloud, list w; c | B2 |
| | `explosionPrime`: entity, radius w, fire w; c · `fireworkExplode`: firework; c · `knockback`: entity, source, cause, force, vector w; c · `velocity`: player, vector w; c | B3 |
| | `resurrect`: entity, optional hand; c | I2 |
| | `bodyArrows`: entity, old, new w, reset; c | I3 |
| `ProjectileHooks` | `targetHit`: hit, block, strength w; c · `expBottle`: hit, amount w, effect w; c · `waterSplash`: potion, hit, lists to damage, rehydrate and extinguish w; c | A2 |
| `PortalHooks` | `enter`: entity, block, type; c · `ready`: entity, target world w, type; c · `exit`: entity, from, to w, velocity before, after w; c · `PortalTravel` and `EntityTeleport` get the optional gateway block | A2 |
| `AnimalHooks` (new, `EntityHooks#animals()`) | `breed`: child, mother, father, breeder, item, xp w; c · `love`: animal, player, ticks w; c · `fertilize`: as breed without a child; c · `dye`: entity, colour w, player; c · `regrow`: sheep; c · `sit`: entity, sitting; c · `petDeath`: pet, message w; c · `enterBlock`: entity, block; c | E1 |
| `MobHooks` (new, `EntityHooks#mobs()`) | `glide`, `swim`: entity, on; c · `pose`: entity, pose · `horseJump`: horse, power w; c | E2 |
| | `ignite`: creeper, on w; c · `anger`: entity, Kind ZOMBIFIED_PIGLIN, WARDEN, target, old, new w; c · `stare`: enderman, player; c (asked at every look, so a hook of its own) · `escape`: enderman, reason; c | E2, E5 (`anger`) |
| | `horseTrap`: horse, players; c · `spell`: caster, spell key; c · `flag`: entity, Kind BAT_AWAKE, STRIDER_COLD, on; c · `puff`: fish, new state; c · `duplicate`: child, parent; c · `guardianCurse`: guardian, player; c | E5 |
| | `slime`: slime, Kind WANDER, SWIM, TURN, TARGET, yaw w, target; c · `split`: slime, count w; c · `witch`: witch, Kind READY, DRINK, THROW, item w, target; c · `turtleHome`: turtle; c (polled by the goal) · `turtleEggs`: turtle, Kind DIG, LAY, place, eggs w; c | E3 |
| | `barter`: piglin, input, items w; c · `villagerTrade`: villager, Kind ACQUIRE, REPLENISH, `MerchantTrade` w, bonus w; c · `profession`: villager, key w, reason; c · `dragonPhase`: dragon, old, new w; c · `dragonBreath`: dragon or fireball, Kind FLAME, SHOOT, HIT, cloud or fireball, targets w; c | E4 |
| | `jump`: entity; c · `move`: entity, from w, to w; c · `insideBlock`: entity, block; c · `air`: entity, amount w; c | H3 |
| | `preSpawn`: type key, place, reason, spawner, phantom's player, abort w; c · `path`: entity, target, place; c | H4 |
| Contracts of ADR-069 not landed yet | `commandList` | R1 |
| | `receiveGameEvent`, `gameEvents`, and the deferred `recipeClick` (player, key w, all w; c) and `advancement` (player, advancement view, criterion, message w; c for a criterion) | R |

Track C is one commit: interfaces, payloads, fakes, `ThreadContractTest`, Javadoc. No change to the bootstrap ports or `ReleaseManifest`.

## Tracks

"Tests" always means GameTests plus one differential against Paper. Item tracks compare **item counts** before and after accept, cancel, edit and a handler that closes the window or removes the entity.

### Wave 0

| Track | Events | Content and rule | Accepted when |
|---|---:|---|---|
| **C** | 0 | The table above | Contract tests; architect review; every hook silent by default |
| **W1** Types | 0 | Wrappers in the binding and the facade: `ExperienceOrb` (X1), the fish (I4), `Villager`, `WanderingTrader` (I6); states `EndGateway` (A2), `TrialSpawner` (A3). Members may stay unsupported | Each type from `getEntities` or the block and in an event, facade on and off; `getType` unchanged |
| **W2** Mob types | 0 | `Slime`, `MagmaCube`, `Turtle`, `Witch`, `Warden`, `Piglin`, `EnderDragon`, `DragonFireball`, `Sheep`, `Strider`, `Shulker`, `PufferFish`, `ElderGuardian`, `Bat`, `Evoker`, `Illusioner`, `AbstractHorse` (ADR-057 track 5) and `SkeletonHorse`; state `Beacon`. Before wave 3 | As W1 |
| **A0** No contract | 6 | (E) `PlayerRegisterChannelEvent`, `PlayerUnregisterChannelEvent` (already built in `PaperBinding`, only not listed), `InventoryBlockStartEvent` (heard through `FurnaceStartSmeltEvent`), `CartographyItemEvent` (a click on the result, as `SmithItemEvent`), `PlayerHideEntityEvent`, `PlayerShowEntityEvent` (Paper fires them only from the API call) | `FiredEventsTest` and one observation each. Risk: the cartography result, as the click |

### Wave 1: existing sites and what protection plugins use

| Track | Events | List and site | At risk, and the rule | Accepted when |
|---|---:|---|---|---|
| **A1** Input | 11 | (E) `PlayerClientOptionsChangeEvent`, `PlayerChangedMainHandEvent` (site of the locale hook), `BlockDamageAbortEvent` (`handleBlockBreakAction`). `PlayerToggleSneakEvent`, `PlayerToggleSprintEvent`, `PlayerToggleFlightEvent`, `PlayerArmSwingEvent` with `PlayerAnimationEvent`, `PlayerResourcePackStatusEvent`, `PlayerRecipeBookSettingsChangeEvent`, `PlayerUseUnknownEntityEvent` in the packet handlers | No items. A refused flight is sent back to the client | Order and cancel of each; a riding player |
| **A2** Hits and portals | 8 | (E) `ExpBottleEvent`, `WaterBottleSplashEvent`, `EntityPortalReadyEvent`, `EntityPortalExitEvent`, `EntityTeleportEndGatewayEvent`, `PlayerTeleportEndGatewayEvent`. `TargetHitEvent`, `EntityPortalEnterEvent` | Entities in transit: a cancel leaves the entity where it is, once | GriefPrevention and WorldGuard with bottles; an item and a ridden mob through each portal exist once |
| **A3** Spawn and tracking | 8 | (E) `SpawnerSpawnEvent`, `TrialSpawnerSpawnEvent`. (N) `EntityRemoveFromWorldEvent`, `PlayerPostRespawnEvent`, `PlayerUntrackEntityEvent`. `EntityAddToWorldEvent`, `EntityRemoveEvent`, `PlayerTrackEntityEvent`. Also the reason of `CreatureSpawnEvent` | Entities. `added` and `removed` only report. A handler must not change the entity lists being walked: writes from inside are queued **[to verify]** | Reason and spawner against Paper; mod spawner; chunk unload; dimension change; no hang when the handler loads a chunk. **Cause of `EntityRemoveEvent`:** a change of dimension raises no event, as on Paper **[read]**; `KILLED` is `DEATH`, the two unload reasons are `UNLOAD` and `PLAYER_QUIT`; `DISCARDED` is `DISCARD` unless a note says `PICKUP`, `MERGE`, `DESPAWN`, `EXPLODE`, `HIT`, `TRANSFORMATION`, `ENTER_BLOCK`, `OUT_OF_WORLD` or `PLUGIN`. Only sites Eris already has a Mixin at take a note; the rest is a known difference |
| **B1** Signs and leashes | 6 | `PlayerOpenSignEvent` with `PlayerSignOpenEvent` (`SignBlock#openTextEdit`), `PlayerSignCommandPreprocessEvent`, `PlayerLeashEntityEvent`, `EntityUnleashEvent`, `PlayerUnleashEntityEvent` | The lead: exactly one, on the mob, in the hand or on the ground | Lead count; WorldGuard and GriefPrevention |
| **B2** Effects | 2 | `EntityPotionEffectEvent`: result of `canMobEffectBeApplied` and of `onEffectRemoved`, the expiry, plus notes for the cause. `AreaEffectCloudApplyEvent` | None. Effects a mod refused are not asked about | WorldGuard; a mod's effect; a cancelled expiry does not loop |
| **B3** Blast and push | 8 | `ExplosionPrimeEvent`, `FireworkExplodeEvent`, both `EntityKnockbackEvent`, both `EntityKnockbackByEntityEvent`, `EntityPushedByEntityAttackEvent`, `PlayerVelocityEvent` | The entity that explodes. NeoForge's creeper is marked dead before `explode` **[read]**, so each entity is asked before its own first write, never in `Level#explode` | Cancelled creeper, TNT, crystal, wither, cart; a mod's explosion unchanged |
| **B4** Fluids and levels | 5 | (E) `MoistureChangeEvent`, `FluidLevelChangeEvent`. `CauldronLevelChangeEvent`, `SpongeAbsorbEvent`, `SculkBloomEvent` | Bucket and bottle at a cauldron: asked before the hand is changed | Item counts at a cauldron; WorldGuard; allocation test of the fluid tick |
| **B6** Blocks | 9 | (N) `NotePlayEvent`. Both `TNTPrimeEvent`, both `BellRingEvent`, `BellResonateEvent`, `BellRevealRaiderEvent`, `BlockCanBuildEvent`, `BlockBreakProgressUpdateEvent` | TNT block, flint, fire charge: refused before use. A plugin may not allow a placement a mod refused | One prime per TNT for each cause |
| **R1** Command list | 1 | `PlayerCommandSendEvent`, ADR-069 track 2 as designed (`Commands#sendCommands`); it also brings `AsyncPlayerSendCommandsEvent` | None. A hidden command still runs | As ADR-069; EssentialsX and WorldEdit |

### Wave 2: items and experience

| Track | Events | List and site | At risk, and the rule | Accepted when |
|---|---:|---|---|---|
| **I1** Hands, stands, frames, books | 9 | (N) `PlayerSwapHandItemsEvent` (result of `onLivingSwapHandItems`), `PlayerArmorChangeEvent`. `PlayerPickItemEvent`, `PlayerArmorStandManipulateEvent`, `PlayerItemFrameChangeEvent`, `PlayerFlowerPotManipulateEvent`, `PlayerInsertLecternBookEvent`, `PlayerLecternPageChangeEvent`, `PlayerEditBookEvent` | Both hands, stand, frame, pot, lectern. Asked before the exchange; an edited stack is a copy; unedited stacks stay the game's own objects | Item counts; FTB Chunks and Lootr change these classes **[scan]** |
| **I2** Wear and totem | 7 | `PlayerItemDamageEvent` or `EntityDamageItemEvent`, `PlayerItemBreakEvent` (`ItemStack#hurtAndBreak`), `PlayerItemCooldownEvent`, `PlayerShieldDisableEvent`, `EntityResurrectEvent`, `PlayerRiptideEvent` | Tool, totem. As on Paper the totem event also fires, cancelled, for a death without one, and a plugin may lift that. A totem a mod refused stays refused. Busy site: allocation test | Counts and damage; a mod tool with damage code of its own; Tombstone, Artifacts |
| **I3** Shots | 5 | `PlayerLaunchProjectileEvent`, `PlayerElytraBoostEvent`, `PlayerReadyArrowEvent`, `EntityLoadCrossbowEvent`, `ArrowBodyCountChangeEvent` | Ammunition. The refusal of ADR-065 that keeps the stack is reused | Every throwable: cancel, and "do not consume", keep exactly one |
| **I4** Entities and blocks to items | 7 | `PlayerBucketEntityEvent` with `PlayerBucketFishEvent`, `PlayerHarvestBlockEvent`, `PlayerShearBlockEvent`, `EntityDropItemEvent`, `EntityPlaceEvent`, `PlayerNameEntityEvent` | Fish and bucket, stand, boat, cart, crystal, name tag, berries. The bucket is asked before `createFilledResult`. Drops collected by `captureDrops` are death drops and not asked about | Fish and bucket: one or the other, never both or none |
| **I5** Dispensers, vaults | 6 | (E) `BlockPreDispenseEvent`, `BlockFailedDispenseEvent`. `BlockDispenseArmorEvent`, `BlockDispenseLootEvent`, `VaultDisplayItemEvent`, `BlockBreakBlockEvent` | The vault is asked at `resolveItemsToEject`, before the key is used: a cancel keeps the key, on Paper it is lost **[read]**. Armour stays in the dispenser on a cancel | Item counts per block; a mod's dispense behaviour |
| **I7** Crafter, composter, campfire | 6 | (E) `BrewingStartEvent`. `CompostItemEvent`, `EntityCompostItemEvent`, `CampfireStartEvent`, `BlockCookEvent`, `CrafterCraftEvent` | Inputs of a crafter: the value of `assemble` is changed, and an empty one takes nothing **[read]**. Campfire input stays on a cancel | Item counts per block; hoppers into the composter; totals at least 1 |
| **I6** Trades and stations | 6 | `PlayerPurchaseEvent` or `PlayerTradeEvent`, `AnvilDamagedEvent`, `PlayerStonecutterRecipeSelectEvent`, `PlayerLoomPatternSelectEvent`, `PlayerChangeBeaconEffectEvent` | **Payment and result (finding 3).** A shift-click is asked before `moveItemStackTo`, only when the result has room; a click before the slot gives the stack; `onTake` uses that answer. A replaced trade the inputs do not pay counts as a refusal | After track T of ADR-070. Counts for click, shift-click, number key, drop, full inventory, close in the handler; Easy Villagers |
| **X1** Experience | 7 | (N) `PlayerPickupExperienceEvent`. `PlayerExpChangeEvent`, `PlayerLevelChangeEvent`, `PlayerExpCooldownChangeEvent`, `PlayerItemMendEvent`, `ExperienceOrbMergeEvent`, `BlockExpEvent` (furnace, grindstone; not again for a block break) | Experience: none lost or doubled; the mended item | Sum of experience before and after; WorldGuard |
| **B5** Player state | 11 | (N) `PlayerSetSpawnEvent` with `PlayerSpawnChangeEvent`, `PrePlayerAttackEntityEvent`, `PlayerStopUsingItemEvent`. `PlayerBedFailEnterEvent`, `PlayerDeepSleepEvent`, `PlayerStartSpectatingEntityEvent`, `PlayerStopSpectatingEntityEvent`, `PlayerAttackEntityCooldownResetEvent`, `PlayerConnectionCloseEvent`, `PlayerRecipeDiscoverEvent` | None. `PlayerConnectionCloseEvent` is delivered on the server thread | Waystones, Tombstone; bed that explodes; a mod's own bed |

### Wave 3: mobs

No pinned plugin listens to any of these. They are cheap (rare sites, few mods), and need track W2.

| Track | Events | List | At risk, and the rule | Accepted when |
|---|---:|---|---|---|
| **E1** Animals | 9 | `EntityBreedEvent`, `EntityEnterLoveModeEvent`, `EntityFertilizeEggEvent`, `EntityDyeEvent`, `SheepDyeWoolEvent`, `SheepRegrowWoolEvent`, `EntityToggleSitEvent`, `TameableDeathMessageEvent`, `EntityEnterBlockEvent` | Child, food, dye, the bee that enters a hive (in one place only) | Bee and child counts; mod animals; experience |
| **E2** Movement states | 8 | (N) `EndermanAttackPlayerEvent`. `EntityToggleGlideEvent`, `EntityToggleSwimEvent`, `EntityPoseChangeEvent`, `HorseJumpEvent`, `CreeperIgniteEvent`, `PigZombieAngerEvent`, `EndermanEscapeEvent` | None. Glide keeps the elytra of mods | Curios elytra; allocation test for swim and pose |
| **E5** Mob states | 8 | `SkeletonHorseTrapEvent`, `EntitySpellCastEvent`, `BatToggleSleepEvent`, `StriderTemperatureChangeEvent`, `PufferFishStateChangeEvent`, `ShulkerDuplicateEvent`, `ElderGuardianAppearanceEvent`, `WardenAngerChangeEvent` | The new shulker | A refused change is not asked about every tick where Paper does not |
| **E3** Slime, turtle, witch | 12 | `SlimeSplitEvent`, `SlimePathfindEvent` through `SlimeWanderEvent`, `SlimeSwimEvent`, `SlimeChangeDirectionEvent`, `SlimeTargetLivingEntityEvent`; `TurtleGoHomeEvent`, `TurtleStartDiggingEvent`, `TurtleLayEggEvent`; `WitchReadyPotionEvent`, `WitchConsumePotionEvent`, `WitchThrowPotionEvent` | Children of a slime, eggs. Mods still get `MobSplitEvent` with the final list | Supplementaries' slimes; mod slimes with code of their own are not asked |
| **E4** Dragon, piglin, villager | 8 | `EnderDragonChangePhaseEvent`, `EnderDragonFlameEvent`, `EnderDragonShootFireballEvent`, `EnderDragonFireballHitEvent`, `PiglinBarterEvent`, `VillagerAcquireTradeEvent`, `VillagerReplenishTradeEvent`, `VillagerCareerChangeEvent` | Barter: as on Paper the gold is spent, the list is replaced. Trades of mods: an untouched offer stays the game's object | Dragon fight ends; mod professions and trades |
| **E6** Beacon and locks | 4 | `BeaconActivatedEvent`, `BeaconDeactivatedEvent`, `BeaconEffectEvent`, `BlockLockCheckEvent` | A locked container a mod keeps shut stays shut | Allocation test for beacon and lock; Lootr |

### Wave 4: conditional

| Track | Events | List | Condition |
|---|---:|---|---|
| **H1** Physics | 1 | `BlockPhysicsEvent` at `NeighborUpdater#executeUpdate` and Paper's other sites | Needed by WorldGuard, FAWE and ChestShop, so first of this wave. Alone. Every neighbour update of every mod passes here. The payload is built only for a listener; the cost with WorldGuard is measured on the test pack before the merge. Update order unchanged (Create contraptions) |
| **H2** Redstone | 1 | `BlockRedstoneEvent`, about 25 vanilla blocks **[scan]** | Alone. Only vanilla blocks; an unedited value takes the game's own path. A redstone clock and a comparator line equal to official NeoForge tick by tick |
| **H3** Every tick | 9 | (N) `PlayerStatisticIncrementEvent`. `PlayerJumpEvent`, `PlayerFailMoveEvent`, `EntityJumpEvent`, `EntityMoveEvent`, `EntityInsideBlockEvent`, `EntityAirChangeEvent`, `EntityExhaustionEvent`, `PlayerInventorySlotChangeEvent` | Allocation test per hook, idle and listening. Jump and failed moves follow ADR-030 |
| **H4** Before spawn and paths | 4 | `PreCreatureSpawnEvent`, `PreSpawnerSpawnEvent`, `PhantomPreSpawnEvent`, `EntityPathfindEvent` | Asked last, after the game's and the mods' checks passed, to keep the number small; paths only on the server thread |
| **CH** Chat | 5 | (E) `AsyncChatEvent`, `ChatEvent`, `PlayerChatEvent`. `AsyncChatDecorateEvent`, `AsyncChatCommandDecorateEvent` | Choice 3. Paper's order: old events first, their result into `AsyncChatEvent` **[read]**. An unedited message keeps the game's signed path; `ServerChatEvent` of mods first |
| **R2** ADR-069 | 5 | `BlockReceiveGameEvent`, both `PlayerRecipeBookClickEvent`, `PlayerAdvancementDoneEvent`, `PlayerAdvancementCriterionGrantEvent` | The tracks 3 and 5 of ADR-069. Its deferral of the clicks and advancements ends here: the clicks after its recipe list and grid guard, the advancements after an `Advancement` view exists |

## Never or deferred

| Event | Reason |
|---|---|
| `IllegalPacketEvent`, `AsyncPlayerChatPreviewEvent`, `EntityCreatePortalEvent` | No class of the Paper jar names them **[scan]**. Out of the total by choice 1 |
| `PlayerChatTabCompleteEvent` | Only in a private method for text that is no command; clients complete chat by themselves **[to verify]** |
| `PlayerHandshakeEvent` | For proxy forwarding, a non-goal (ARCHITECTURE section 3); on the network thread |
| `PlayerPreLoginEvent` | Deprecated; makes the login wait for the server thread. `AsyncPlayerPreLoginEvent` replaces it |
| `PlayerLinksSendEvent` | In the configuration phase and needs `ServerLinks`, which the binding does not have |
| `PlayerNaturallySpawnCreaturesEvent` | Edits a spawn radius per player, which the game does not have. Emulating it would change mob spawning for mods |
| `DragonEggFormEvent` | Needs `DragonBattle`, which does not exist in the binding |

## Order

1. **C**, **W1** and **A0** at once (C and W1 touch different modules).
2. A1, A2, A3, B1, B2, B3, B4, B6, R1: independent. If hands are short: A2, B1, B2, B4, R1 first, they are what the pinned plugins ask for. W2 beside them.
3. I1 to I5, I7, X1, B5; I6 after track T of ADR-070. H1 may start here, since three pinned plugins use it.
4. E1, E2, E5, E3, E4, E6 as fillers.
5. H2, H3, H4, CH, R2.

- At most four coding tracks at a time, one Gradle test run at a time. Shared files (`PlatformHooks`, `PaperBinding`, `FiredEvents`, `FakeBridge`, `eris.mixins.json`) go to whoever merges second; each track keeps its events in a class of its own, as `RaidEvents` does.
- `Entity`, `LivingEntity`, `Player`, `ServerPlayer`, `Level` and `Block` have Mixins of 6 to 18 mods of the pack each **[scan]**. New Mixins there only wrap a value, with `MixinAudit` and one run of the pack in the nightly regression.
- After C lands, no track edits `bridge-api` without `eris-architect`. A gap is collected and answered as one amendment per wave.

## Consequences

- `bridge-api` gets seven small hook interfaces and fields on `EntitySpawn`, `EntityTeleport`, `PortalTravel`, `PlayerCommand` and `PlayerChat`. It is the largest batch so far; the gain is one review instead of one per track.
- Well over 100 new injectors (an estimate, 164 events need one or share one) stay installed on every server. Each costs a static read when idle, so the allocation test and the idle MSPT budget are checked after each wave, not only at the end.
- The reference hybrids were not read for this ADR. Those that carry CraftBukkit inherit its sites; whether they handle finding 3 is unknown.

## Choices for the owner

Work can start with the defaults.

1. **How to count.** ADR-070 leaves classes Paper never creates out of the total. Default here, for both ADRs: a parent class counts when its listeners are reached through a subclass, and a class nothing can reach leaves the total. That adds three rows of ADR-070 to the fired ones (Destroystokyo's `PrepareGrindstoneEvent`, `PrepareInventoryResultEvent`, and `ServerListPingEvent` once the ping lands). The other way takes the four parents of rule 5 out of the figures above.
2. **Coverage or plugins first.** Default: the order above, where the 53 events of wave 3 and H4, which no pinned plugin uses, come late. The other way stops after wave 2 plus H1, CH and R2 and spends the time on plugin methods.
3. **Chat thread.** Default: the chat events fire on the server thread and say so (`isAsynchronous()` is false), as `AsyncPlayerChatEvent` does today. A slow chat plugin then holds the tick. The other way moves them to a pool, which changes when mods see `ServerChatEvent` and needs an amendment of ADR-009.
4. **Physics and redstone events.** Default: implemented, and paid only by servers whose plugins listen; WorldGuard always does. If the measurement shows a real cost, a switch in `eris.toml` turns them off, and the WorldGuard flags that use them stop working.

## Appendix: where Paper fires them

Generated from the constructor scan of the Paper 1.21.1 build 133 jar, factory methods resolved to their callers **[scan]**. `lambda` and `$` names are Paper's. **+** marks a method that does not exist in the NeoForge sources (Paper added, renamed or inlined it); its place in the game is **[to verify]**. All others exist there by name. Where both Bukkit and Paper have a class of the name, the package is given.

| Track | Site: event (without the suffix `Event`) |
|---|---|
| A0 | `CraftPlayer#addChannel`: PlayerRegisterChannel · `CraftPlayer#removeChannel`: PlayerUnregisterChannel · `ServerGamePacketListenerImpl#handleContainerClick`: CartographyItem · `CraftPlayer#untrackAndHideEntity`: PlayerHideEntity · `CraftPlayer#trackAndShowEntity`: PlayerShowEntity · through a subclass: InventoryBlockStart |
| A1 | `ServerPlayer#updateOptions`: PlayerClientOptionsChange, PlayerChangedMainHand · `ServerPlayerGameMode#handleBlockBreakAction`: BlockDamageAbort · `ServerGamePacketListenerImpl#handlePlayerCommand`, `ServerPlayer#setPlayerInput`: PlayerToggleSneak · `ServerGamePacketListenerImpl#handlePlayerCommand`: PlayerToggleSprint · `ServerGamePacketListenerImpl#handlePlayerAbilities`: PlayerToggleFlight · `ServerGamePacketListenerImpl#handleAnimate`: PlayerArmSwing · through a subclass: PlayerAnimation · `ServerCommonPacketListenerImpl#handleResourcePackResponse`: PlayerResourcePackStatus · `ServerGamePacketListenerImpl#handleRecipeBookChangeSettingsPacket`: PlayerRecipeBookSettingsChange · `ServerGamePacketListenerImpl$4#onAttack`, `#onInteraction`: PlayerUseUnknownEntity |
| A2 | `ThrownExperienceBottle#onHit`: ExpBottle · `ThrownPotion#applyWater`: WaterBottleSplash · `Entity#changeDimension`: EntityPortalExit, EntityTeleportEndGateway · `NetherPortalBlock#getPortalDestination`: EntityPortalReady · `ServerPlayer#changeDimension`: PlayerTeleportEndGateway · `TargetBlock#updateRedstoneOutput`: TargetHit · `EndGatewayBlock#entityInside`, `EndPortalBlock#entityInside`, `NetherPortalBlock#entityInside`: EntityPortalEnter |
| A3 | `BaseSpawner#serverTick`: SpawnerSpawn · `TrialSpawner#spawnMob`: TrialSpawnerSpawn · `ServerLevel$EntityCallbacks#onTrackingEnd`: EntityRemoveFromWorld · `PlayerList#respawn`: PlayerPostRespawn · `Entity#stopSeenByPlayer`: PlayerUntrackEntity · `ServerLevel$EntityCallbacks#onTrackingStart`: EntityAddToWorld · `Entity#setRemoved`: EntityRemove · `ChunkMap$TrackedEntity#updatePlayer`: PlayerTrackEntity |
| B1 | `CraftSign#openSign`, `SignBlock#openTextEdit`: PlayerOpenSign, PlayerSignOpen · `SignBlockEntity#executeClickCommandsIfPresent`: PlayerSignCommandPreprocess · `Entity#interact`, `LeadItem#bindPlayerMobs`, `LeashFenceKnotEntity#interact`: PlayerLeashEntity · `Entity#interact`, `LeashFenceKnotEntity#interact`: PlayerUnleashEntity · `Entity#removeAfterChangingDimensions`, `Leashable#leashTooFarBehaviour`, `#tickLeash`, `Mob#startRiding`, `TamableAnimal#handleLeashAtDistance`: EntityUnleash |
| B2 | `LivingEntity#addEffect`, `#removeAllEffects`, `#removeEffectNoUpdate`, `#tickEffects`: EntityPotionEffect · `AreaEffectCloud#tick`: AreaEffectCloudApply |
| B3 | `Creeper#explodeCreeper`, `EndCrystal#hurt`, `LargeFireball#onHit`, `MinecartTNT#explode`, `PrimedTnt#explode`, `WitherBoss#customServerAiStep`, `WitherSkull#onHit`: ExplosionPrime · `FireworkRocketEntity#inactiveTick+`, `#onHitBlock`, `#onHitEntity`, `#tick`: FireworkExplode · `Explosion#explode`, `LivingEntity#knockback`: EntityKnockback (Bukkit), EntityKnockbackByEntity (Bukkit), EntityKnockback (Paper), EntityKnockbackByEntity (Paper) · `Entity#push`: EntityPushedByEntityAttack · `Player#attack`, `ServerEntity#sendChanges`: PlayerVelocity |
| B4 | `FarmBlock#randomTick`: MoistureChange · `FlowingFluid#tick`: FluidLevelChange · `LayeredCauldronBlock#changeLevel+`: CauldronLevelChange · `SpongeBlock#removeWaterBreadthFirstSearch`: SpongeAbsorb · `SculkSpreader#addCursor`: SculkBloom |
| B6 | `NoteBlock#triggerEvent`: NotePlay · `DispenseItemBehavior$8#execute`, `Explosion#finalizeExplosion`, `FireBlock#trySpread+`, `TntBlock#neighborChanged`, `#onPlace`, `#onProjectileHit`, `#playerWillDestroy`, `#useItemOn`: TNTPrime (Bukkit) · `EnderDragon#checkWalls`, `FireBlock#trySpread+`, `TntBlock#neighborChanged`, `#onPlace`, `#onProjectileHit`, `#useItemOn`, `#wasExploded`: TNTPrime (Paper) · through a subclass: BellRing (Bukkit) · `BellBlock#attemptToRing`: BellRing (Paper) · `BellBlockEntity#makeRaidersGlow`: BellResonate · `BellBlockEntity#glow`: BellRevealRaider · `BlockItem#canPlace`, `StandingAndWallBlockItem#getPlacementState`: BlockCanBuild · `ServerLevel#destroyBlockProgress`: BlockBreakProgressUpdate |
| R1 | `Commands#runSync+`: PlayerCommandSend |
| I1 | `ServerGamePacketListenerImpl#handlePlayerAction`: PlayerSwapHandItems · `LivingEntity#collectEquipmentChanges`: PlayerArmorChange · `ServerGamePacketListenerImpl#handlePickItem`: PlayerPickItem · `ArmorStand#swapItem`: PlayerArmorStandManipulate · `ItemFrame#hurt`, `#interact`: PlayerItemFrameChange · `FlowerPotBlock#useItemOn`, `#useWithoutItem`: PlayerFlowerPotManipulate · `LecternBlock#placeBook`: PlayerInsertLecternBook · `LecternMenu#clickMenuButton`: PlayerLecternPageChange · `ServerGamePacketListenerImpl#signBook`, `#updateBookContents`: PlayerEditBook |
| I2 | `ItemStack#hurtAndBreak`: PlayerItemDamage, EntityDamageItem, PlayerItemBreak · `ServerItemCooldowns#addCooldown+`: PlayerItemCooldown · `Player#disableShield`: PlayerShieldDisable · `LivingEntity#checkTotemDeathProtection`: EntityResurrect · `TridentItem#releaseUsing`: PlayerRiptide |
| I3 | `EggItem#use`, `EnderpearlItem#use`, `ExperienceBottleItem#use`, `FireworkRocketItem#useOn`, `SnowballItem#use`, `ThrowablePotionItem#use`, `TridentItem#releaseUsing`, `WindChargeItem#use`: PlayerLaunchProjectile · `FireworkRocketItem#use`: PlayerElytraBoost · `Player#tryReadyArrow+`: PlayerReadyArrow · `CrossbowItem#releaseUsing`: EntityLoadCrossbow · `LivingEntity#setArrowCount`: ArrowBodyCountChange |
| I4 | `Bucketable#bucketMobPickup`: PlayerBucketEntity, PlayerBucketFish · `CaveVines#use`, `SweetBerryBushBlock#useWithoutItem`: PlayerHarvestBlock · `BeehiveBlock#useItemOn`, `PumpkinBlock#useItemOn`: PlayerShearBlock · `BehaviorUtils#throwItem`, `Cat$CatRelaxOnOwnerGoal#giveMorningGift`, `Entity#spawnAtLocation`, `ItemUtils#onContainerDestroyed (lambda)`, `LivingEntity#createWitherRose`, `Sniffer#dropSeed`: EntityDropItem · `ArmorStandItem#useOn`, `BoatItem#use`, `EndCrystalItem#useOn`, `MinecartItem#useOn`: EntityPlace · `NameTagItem#interactLivingEntity`: PlayerNameEntity |
| I5 | `DispenserBlock#dispenseFrom`, `DropperBlock#dispenseFrom`: BlockPreDispense, BlockFailedDispense · `ArmorItem#dispenseArmor`, `DispenseItemBehavior$16#execute`, `DispenseItemBehavior$3#execute`, `DispenseItemBehavior$4#execute`, `DispenseItemBehavior$5#execute`: BlockDispenseArmor · `TrialSpawner#ejectReward`, `VaultBlockEntity$Server#tryInsertKey`: BlockDispenseLoot · `VaultBlockEntity$Server#cycleDisplayItemFromLootTable`: VaultDisplayItem · `Block#dropResources`: BlockBreakBlock |
| I7 | `BrewingStandBlockEntity#serverTick`: BrewingStart · `ComposterBlock#addItem`: CompostItem, EntityCompostItem · `CampfireBlockEntity#placeFood`: CampfireStart · `CampfireBlockEntity#cookTick`: BlockCook · `CrafterBlock#dispenseFrom`: CrafterCraft |
| I6 | `MerchantResultSlot#onTake`: PlayerPurchase, PlayerTrade · `AnvilMenu#onTake (lambda)`: AnvilDamaged · `StonecutterMenu#clickMenuButton`: PlayerStonecutterRecipeSelect · `LoomMenu#clickMenuButton`: PlayerLoomPatternSelect · `BeaconMenu#updateEffects`: PlayerChangeBeaconEffect |
| X1 | `ExperienceOrb#playerTouch`: PlayerPickupExperience, PlayerExpChange · `ServerPlayer#doTick`: PlayerLevelChange · `CraftPlayer#setExpCooldown`, `ExperienceOrb#playerTouch`: PlayerExpCooldownChange · `CraftPlayer#applyMending`, `ExperienceOrb#repairPlayerItems`: PlayerItemMend · `ExperienceOrb#merge`, `ServerLevel#addEntity`: ExperienceOrbMerge · `AbstractFurnaceBlockEntity#createExperience`, `GrindstoneMenu$4#onTake (lambda)`: BlockExp |
| B5 | `ServerPlayer#setRespawnPosition`: PlayerSetSpawn, PlayerSpawnChange · `Player#attack`: PrePlayerAttackEntity · `LivingEntity#releaseUsingItem`: PlayerStopUsingItem · `BedBlock#useWithoutItem (lambda)`: PlayerBedFailEnter · `Player#tick`: PlayerDeepSleep · `ServerPlayer#setCamera`: PlayerStartSpectatingEntity, PlayerStopSpectatingEntity · `LivingEntity#actuallyHurt`: PlayerAttackEntityCooldownReset · `Connection#handleDisconnection`: PlayerConnectionClose · `ServerRecipeBook#addRecipes`: PlayerRecipeDiscover |
| E1 | `Animal#spawnChildFromBreeding`, `Fox$FoxBreedGoal#breed`, `VillagerMakeLove#breed`: EntityBreed · `Animal#setInLove`: EntityEnterLoveMode · `Frog#spawnChildFromBreeding`, `Sniffer#spawnChildFromBreeding`, `Turtle$TurtleBreedGoal#breed`: EntityFertilizeEgg · `Cat#mobInteract`, `Wolf#mobInteract`: EntityDye · `DyeItem#interactLivingEntity`: SheepDyeWool · `Sheep#ate`: SheepRegrowWool · `Camel#sitDown`, `#standUp`, `#standUpInstantly`, `Fox#setSitting`, `Panda#sit`, `TamableAnimal#setInSittingPose`: EntityToggleSit · `TamableAnimal#die`: TameableDeathMessage · `BeehiveBlockEntity#addOccupant`: EntityEnterBlock |
| E2 | `LivingEntity#travel`, `#updateFallFlying`, `Player#startFallFlying`, `#stopFallFlying`, `#travel`: EntityToggleGlide · `Entity#setSwimming`: EntityToggleSwim · `Entity#setPose`: EntityPoseChange · `AbstractHorse#handleStartJump`: HorseJump · `Creeper#setIgnited+`: CreeperIgnite · `ZombifiedPiglin#startPersistentAngerTimer`: PigZombieAnger · `EnderMan#tryEscape+`: EndermanEscape · `EnderMan#isLookingAtMe`: EndermanAttackPlayer |
| E5 | `SkeletonTrapGoal#tick`: SkeletonHorseTrap · `SpellcasterIllager$SpellcasterUseSpellGoal#tick`: EntitySpellCast · `Bat#customServerAiStep`, `#hurt`: BatToggleSleep · `Strider#tick`: StriderTemperatureChange · `Pufferfish#tick`: PufferFishStateChange · `Shulker#hitByShulkerBullet`: ShulkerDuplicate · `ElderGuardian#customServerAiStep (lambda)`: ElderGuardianAppearance · `Warden#increaseAngerAt`: WardenAngerChange |
| E3 | `Slime#remove`: SlimeSplit · through a subclass: SlimePathfind · `Slime$SlimeKeepOnJumpingGoal#canUse`: SlimeWander · `Slime$SlimeFloatGoal#canUse`: SlimeSwim · `Slime$SlimeRandomDirectionGoal#tick`: SlimeChangeDirection · `Slime$SlimeAttackGoal#canContinueToUse`, `#canUse`: SlimeTargetLivingEntity · `Turtle$TurtleGoHomeGoal#canUse`: TurtleGoHome · `Turtle$TurtleLayEggGoal#tick`: TurtleLayEgg, TurtleStartDigging · `Witch#aiStep`: WitchConsumePotion · `Witch#setDrinkingPotion+`: WitchReadyPotion · `Witch#performRangedAttack`: WitchThrowPotion |
| E4 | `EnderDragonPhaseManager#setPhase`: EnderDragonChangePhase · `DragonSittingFlamingPhase#doServerTick`: EnderDragonFlame · `DragonStrafePlayerPhase#doServerTick`: EnderDragonShootFireball · `DragonFireball#onHit`: EnderDragonFireballHit · `PiglinAi#stopHoldingOffHandItem`: PiglinBarter · `AbstractVillager#addOffersFromItemListings`, `WanderingTrader#updateTrades`: VillagerAcquireTrade · `AssignProfessionFromJobSite#create (lambda)`, `ResetProfession#create (lambda)`: VillagerCareerChange · `Villager#catchUpDemand`, `#restock`: VillagerReplenishTrade |
| E6 | `BeaconBlockEntity#tick`: BeaconActivated · `BeaconBlockEntity#setRemoved`, `#tick`: BeaconDeactivated · `BeaconBlockEntity#applyEffect+`: BeaconEffect · `BaseContainerBlockEntity#canUnlock`: BlockLockCheck |
| H1 | `BushBlock#updateShape`, `CollectingNeighborUpdater$MultiNeighborUpdate#runNext`, `DoublePlantBlock#preventDropFromBottomPart`, `Level#notifyAndUpdatePhysics+`, `NeighborUpdater#executeUpdate`: BlockPhysics |
| H2 | `BasePressurePlateBlock#checkPressed`, `ButtonBlock#checkPressed`, `#useWithoutItem`, `CommandBlock#neighborChanged`, `ComparatorBlock#refreshOutputState`, `ContainerOpenersCounter#decrementOpeners`, `#incrementOpeners`, `DaylightDetectorBlock#updateSignalStrength`, `DetectorRailBlock#checkPressed`, `DiodeBlock#tick`, `DoorBlock#neighborChanged`, `FenceGateBlock#neighborChanged`, `LecternBlock#changePowered`, `LevelHelper#doRedstoneEvent+`, `LeverBlock#useWithoutItem`, `LightningRodBlock#onLightningStrike`, `ObserverBlock#tick`, `PoweredRailBlock#updateState`, `RedStoneWireBlock#calculateCurrentChanges+`, `#updatePowerStrength`, `RedstoneLampBlock#neighborChanged`, `#tick`, `RedstoneTorchBlock#tick`, `RedstoneWireTurbo#calculateCurrentChanges+`, `SculkSensorBlock#activate`, `#deactivate`, `TrapDoorBlock#neighborChanged`, `TripWireHookBlock#calculateState`: BlockRedstone |
| H3 | `ServerGamePacketListenerImpl#handleMovePlayer`: PlayerJump · `ServerGamePacketListenerImpl#fireFailMove+`: PlayerFailMove · `LivingEntity#aiStep`, `Panda#afterSneeze`, `Ravager#aiStep`: EntityJump · `LivingEntity#aiStep`: EntityMove · `entityInside` of 24 blocks: EntityInsideBlock · `Entity#setAirSupply`: EntityAirChange · `Player#causeFoodExhaustion`: EntityExhaustion · `ServerPlayer$2#slotChanged`: PlayerInventorySlotChange · `StatsCounter#increment`: PlayerStatisticIncrement |
| H4 | `EntityType#spawn`, `NaturalSpawner#isValidSpawnPostitionForType`, `SpawnUtil#trySpawnMob`: PreCreatureSpawn · `BaseSpawner#serverTick`: PreSpawnerSpawn · `PhantomSpawner#tick`: PhantomPreSpawn · `PathNavigation#createPath`: EntityPathfind |
| CH | `ChatProcessor#processModern+`: AsyncChat · `ChatProcessor$2#evaluate+`: Chat · `ChatProcessor#process+`: PlayerChat · `ImprovedChatDecorator#decorate (lambda)+`: AsyncChatDecorate, AsyncChatCommandDecorate |
| R2 | `VibrationSystem$Listener#handleGameEvent`: BlockReceiveGame · `ServerGamePacketListenerImpl#handlePlaceRecipe`: PlayerRecipeBookClick (Paper), PlayerRecipeBookClick (Bukkit) · `PlayerAdvancements#award`: PlayerAdvancementDone, PlayerAdvancementCriterionGrant |

## Contracts as landed (track C)

146 hooks, all defaulting to `HookPoint.none()`: input 8, items 22, experience 6, machines 9, combat 8, animals 8, mobs 30, and on the older interfaces player 19, block 20, entity 6, menus 4, projectiles 3, portals 3. `BlockBridge#gameEvents()` answers an empty list. `ping` of ADR-069 is not here. Nothing in the platform or the binding uses any of it yet.

Conventions, as ADR-070: setters clamp a changed value and leave the current one, constructors never clamp, lists are copied and replaced through a setter. Where an event cannot always be refused, the payload has `cancellable()` and `cancelled(true)` changes nothing otherwise (compost, unleash, advancement, attack). Three payloads can start cancelled: `PlayerAttack` (the game would not attack; it stays so, as on Paper), `Resurrect` (no totem) and `EndermanStare`.

Ranges chosen where the table gives none: note 0 to 24, signal 0 to 15, turtle eggs 1 to 4, pick-item target 0 to 8 and source 0 to 35, cooking times 1 or more, amounts, ticks and counts 0 or more.

For `eris-architect` to review, where the table was incomplete:

- **More fields, because a Bukkit event needs them** (read in the API jar 1.21.1): `TntPrime` has two optional causes, Bukkit's and Paper's, because the two events have different sites and constants. `CauldronChange` carries the new state instead of a new level, which the state holds. `MoistureChange`'s state is writable, as a plugin's edit of the event's state is on Paper (confirmed). `EntityNaming`'s entity is writable (`setEntity`). `CookStart` has `recipeTotal` beside `total`, the two times of `BrewingStartEvent`. `BlockBreakBlock` has writable `experience`, inherited from `BlockExpEvent` (confirmed on Paper). `ItemMend` has a read-only `consumedExperience` and no `ratio`: the event's operator methods throw since 1.21. `WaterSplash` carries the affected entities with their intensity.
- **Types chosen:** `SpongeAbsorb` uses `BlockChanges` (positions and states; a plugin can remove and replace, not add). `EntitySpawn#origin()` answers `SpawnSource`, because `EntityOrigin` is ADR-051's. `AdvancementView` (with `Display`) covers Bukkit's `Advancement`; advancement progress is not carried. `LockSound`, `ClientOptions` and `GameEventInfo` are records. Keys and names are strings, see the rulings.
- **Recipes:** `CampfireCook` and `CookStart` (empty for brewing) carry `RecipeInfo.Cooking`, as the furnace payloads, because `CampfireStartEvent` reads its recipe when built; `CrafterCraft` carries the key.
- **Optionals the table did not name:** the player of `canBuild`, `dispenseLoot` and `chatDecorate`.
- **Older payloads:** `PlayerChat`'s component and recipients are empty unless the platform passes them, and its renderer is empty until a plugin sets one. `PortalTravel.throughEndGateway` is a factory with reason `END_GATEWAY`: the binding must not fire `PlayerPortalEvent` for it.
- **Open:** `PlayerInventorySlotChange` gets the raw slot and derives the other. Which other events Paper creates already cancelled was not checked on the server jar.

### Rulings of the architect review

Track C is approved with these changes, which are in `bridge-api`:

- **`Knockback`** has two optional entities instead of `source`: `direct` (the direct entity) and `attacker` (the responsible one). In `LivingEntity#knockback` both are the same; for an explosion they are the exploding entity and the entity of the damage source. There is no `raw`. `vector` is the change of velocity; Bukkit's final knockback is the current velocity plus it, so the binding converts both ways.
- **`BlockBreakBlock#experience` and the writable state of `MoistureChange`** are confirmed on Paper.
- **String values.** Instrument and dye colour are serialized names (`NoteBlockInstrument`, `DyeColor`); pose and spell are enum names of the game (`Pose`, `IllagerSpell`), which have no serialized name; the dragon phase is the enum name of Bukkit's `EnderDragon.Phase`, matched to the game's phase by id; the profession is its registry key. A value with no Bukkit constant means the event is not fired. A written value the platform does not know leaves the game's value.
- **`EndermanStare` and `Resurrect`:** the platform does not ask at all when a mod already refused (`shouldSuppressEnderManAnger`, `onLivingUseTotem`).
- **`HorseJump#power`** is read only: Paper reads only the cancel.
- **`SpawnSource#reason`:** the binding maps a name it does not know to `DEFAULT`.
- **`TntPrime`** requires at least one of its two causes.

**Later amendment, which opens wave 4:** `PlayerChat`'s renderer and its console viewer, and advancement progress.

## Mob data and the gaps of waves 1 and 2 (contract amendment, 2027-01-02)

**Context.** Since track W2 plugins recognise a slime, a sheep or a shulker by its interface, and a member without a contract throws. An exception in a protection listener lifts the protection: WorldGuard asks `Strider#hasSaddle`, GriefPrevention asks `Slime#getSize` on every damage event. Tracks X1, I2, I3 and I6 left further gaps. Evidence: `javap` on the Paper 1.21.1 build 133 server and API jars and the NeoForge 21.1.268 sources; nothing was run.

**Options for the shape.** (a) Methods on `EntityBridge`: every entity would carry every mob. (b) One `part(Class)` lookup: a missing or mistyped part is invisible, and it is a second pattern beside `raider()`. (c) **One small view per mob, reached like `raider()`: chosen.** The platform decides by game class (`EntityTraits`, a `ClassValue`), no entity gets a field, and a view is made only when asked for.

| Gap | Answer |
|---|---|
| Slime size and wander | **Contract** `LivingEntityBridge#slime()`: `SlimeBridge` |
| Sheep colour and fleece | **Contract** `#sheep()`: `SheepBridge` |
| Shulker colour, shell, side | **Contract** `#shulker()`: `ShulkerBridge` |
| Piglin immunity, conversion, hunting, crossbow, dance | **Contract** `#piglin()`: `PiglinBridge`, the brute included |
| Piglin inventory | **Contract** `#carriedInventory()`, for every `InventoryCarrier`. It also closes the villager inventory of W1 |
| Piglin baby | None needed: `age()` and `setAge()` |
| Piglin barter and interest lists | **Refused.** The sets exist only in Paper and need hooks in the piglin's AI. The binding answers empty sets, which is true here, and ignores the writes with a warning |
| Zombie conversion | **Refused** until a `Zombie` type exists. A zombified piglin never converts: the binding answers `false` without a contract |
| Dragon phase, death ticks, boss bar | **Contract** `#enderDragon()`: `EnderDragonBridge` |
| Dragon parts, podium, `DragonBattle` | **Refused.** Parts are hidden from the bridge (they have no identity of their own): `getParts` answers an empty set. The podium is Paper's own field and stays unsupported. `getDragonBattle` answers null, as for a dragon without a fight, until a contract covers the battle with `World#getEnderDragonBattle` |
| Dragon fireball direction | None needed: Paper's direction, acceleration and power are all the velocity (`getAcceleration` reads the delta movement, `setAcceleration` writes it). `velocity()` and `setVelocity()` |
| Dragon fireball yield, incendiary | None needed: Paper never reads them for it. The wrapper keeps them, starting at 1 and true |
| Strider saddle | None needed: the Javadoc of `isSaddled` and `setSaddled` now names it |
| Beacon tier, effects, name, lock | None needed beyond five keys of `WorldBridge#blockEntityData` (ADR-063 Amendment B) |
| Beacon entities in range | None needed: they are players on Paper, from the tier and `entitiesIntersecting`. The range setter is refused: a Paper field with a hook of its own |
| Orb value and count | **Contract** `EntityBridge#experienceOrb()`: `ExperienceOrbBridge` |
| `Player#getExpCooldown`, `setExpCooldown` | **Contract** `PlayerBridge#experienceCooldown()` and setter |
| Close reason | **Contract** `InventoryClose#reason()`, `PlayerBridge#closeInventory(Reason)` |
| Arrows in body | **Contract** `LivingEntityBridge#arrowsInBody()` and setter |
| A recipe edited in place | **Contract** `MerchantPurchase#editOffer`, `#editedOffer`, `#tradeReplaced` |
| `PlayerItemBreakEvent` | **Stays a copy**, see below |
| `CrossbowMeta` | None needed: the item codec (ADR-048 Amendment B) |
| `getHandle()` off the server thread | `nativeHandle` stays `@MainThread`; the new player object is pushed to the wrapper (ADR-009 Amendment J) |

### Rules

1. **Silent defaults, and a neutral answer in the binding.** Every new member has a default that does nothing, so nothing else must change to compile. That hides a missing implementation, so the platform track proves each view present on a real entity in a GameTest. For an empty view the binding answers a neutral value (size 1, white, not sheared, no dye, phase `HOVER`, 0, `false`) and does not throw; the limit on neutral reads below applies to what has no view at all. Writes off the server thread follow class 3 of ADR-009.
2. **Reads answer for a dead or removed entity** while its game object exists, as `primedBy()`: a death, split or merge listener reads the one that is going. The platform reads through `handle()`, not `live()`, which is null for a removed entity. Writes go to `writable()` only.
3. **Values are names.** Colours are serialized `DyeColor` names and phases those of `DragonPhase`, as the rulings above. An unknown name is ignored.

### Semantics that are easy to get wrong

- **Slime.** `setSize` is the game's `setSize(size, isAlive)`. Wander is a field of Paper (`Paper.canWander`), read by its jump, turn, float and attack goals. The platform keeps it as an `@Unique` field, saves it under Paper's key only when false, and lets it act only while plugins run, like the maximum domestication of ADR-057. The goals must test it **before** the early exit of the slime hooks: it holds without a listener.
- **Hunting.** Paper's `isAbleToHunt` answers the field `cannotHunt` and `setIsAbleToHunt` writes it, so on Paper both mean the opposite of their names. `canHunt` is the truth, and the binding follows the names, not the bug: a known difference.
- **Piglin conversion.** `conversionTicks` counts up. The binding keeps Paper's `IllegalStateException` for `getConversionTime` of one that is not converting, and its rule for a negative value (-1, and no immunity).
- **Carried inventory.** `SimpleContainer#stillValid` is always true, so a window over a villager or a piglin would stay open when the mob unloads or changes dimension, and its items could be taken from the old container while the mob saved them too. Paper closes such windows at the unload (`UNLOADED`); NeoForge has no such site. So `PlayerBridge#open` refuses this view, as a horse's: a difference from Paper, where `openInventory(villager.getInventory())` works.
- **Orb.** A count of 0 or less would pay for ever (the game removes the orb at exactly 0), so the platform raises the count to 1 and the value to 0. Paper accepts both. The game saves the value as a short: the platform must keep a larger one over a save without changing what a server without plugins writes.
- **Cooldown.** `setExperienceCooldown` asks the existing `cooldown` hook once with `PLUGIN` and writes the answer. The platform raises it, not the binding.
- **Arrows.** `setArrowsInBody(int)` of Bukkit passes `false` for the event, so most plugin calls ask nobody. The platform then writes the synced value past `setArrowCount`, whose argument hook would ask.
- **Trade edited in place.** On Paper the recipe of the event *is* the merchant's offer. The binding keeps the recipe it gave: `setTrade` with another object is `trade(...)`, a change of the values of the one it gave is `editOffer(...)`, and both may happen. Uses, limits, experience, prices and demand reach the offer also when the event is cancelled, as on Paper, where each setter writes at once; the ingredients only with a purchase that takes the merchant's own offer; the result never, since Bukkit has no setter for it. A mod's offer object stays the same object: its fields are written, it is not replaced.
- **Item break.** Paper hands out the live stack just before the game takes one off it. Giving that away lets a handler raise the count and keep a broken tool, or move the stack so that the one taken off is not the one that broke. A plugin that wants to save the tool has `PlayerItemDamageEvent`, which has the live stack. The copy stays, as `docs/compatibility/known-differences.md` says.

### Close reasons

Told by a note the caller sets and the close takes (rule 4), only while the hook has a subscriber. The first close takes the note away, so a close made by a handler of that close does not inherit it. A deferred close keeps the reason it had.

| Reason | Site in Eris |
|---|---|
| `PLAYER` | `handleContainerClose` |
| `CANT_USE` | The `stillValid` tests of `ServerPlayer#tick` and `Player#tick` |
| `OPEN_NEW` | `ServerPlayer#openMenu`, both branches, and `#openHorseInventory` |
| `DEATH`, `DISCONNECT` | Eris's own closes at the end of `die` and before the logout's save |
| `PLUGIN` | `McPlayer#closeInventory()`, and the close after a cancelled open |
| `TELEPORT` | The binding: as Paper, `Player#teleport` closes an open window after the event is accepted and before the move, unless `RETAIN_OPEN_INVENTORY` is given (which keeps it within one world only) |
| `UNLOADED` | Never given: NeoForge closes no window when the chunk or entity of its container unloads. Where the container checks its block or entity, the player's next tick closes it as `CANT_USE` |
| `UNKNOWN` | Everything else: a mod's `closeContainer`, and the close inside `Player#remove` on a change of dimension or a respawn |

### Who implements what

| Piece | Owner | Needs |
|---|---|---|
| **G1** Mob views, carried inventory, strider saddle, arrows | `neoforge-platform-engineer` | |
| **G2** The wrappers over them | `paper-plugin-engineer` | the contracts; G1 for the differential |
| **G3** Orb, experience cooldown | platform, then binding | |
| **G4** Close reasons, window at a teleport | platform, then binding | |
| **G5** Offer edited in place | platform, then binding | track I6 |
| **G6** Beacon keys and state | platform, then binding | after track E6, same files |
| **G7** `CrossbowMeta` | binding | |
| **G8** Player handle after a respawn | platform, binding, facade | |
| **G9** Slime wander | platform | with track E3, same goals |

G1 with G2 comes first: it stops the exceptions in protection listeners. Until G1 lands G2 already answers the neutral values. Accepted when: each view is present on its entity and on a subclass; a GameTest shows that the carried inventory cannot be opened and that an item put into or taken from it is there once after the mob unloads, loads and dies; every member of the types named above answers in a listener for damage, death and removal; and the differentials of mobs, trades and closes agree with Paper, apart from the differences named here.

**Track G2 as implemented.** Wrappers over the views with the neutral values above when a view is empty. Every read member of the W1 and W2 types, the three fireballs, primed TNT, the zombified piglin, the beacon, end gateway and trial spawner states answers (`MobTypesTest` calls them all, `BlockEntityDataTest` those of the three states; the exceptions are a trial spawner's two configurations, the dragon's podium and the zombified piglin's conversion time, which Paper throws too, and, since the limit on neutral reads below, a villager's profession, type, level and experience and a tropical fish's pattern and colours); the neutral values are listed in `known-differences.md`. A carried inventory without a view has no slot. The dragon fireball keeps its yield and incendiary flag. Not done: writes no contract covers still throw, except those already ignored.

**Reads of entities (follow-up).** Reads that are safe to answer do not throw: the stub generator writes the answers of `NeutralReads` for every entity type that declares the member, so a new type gets them, and `EntityReadsTest` calls every read of every `EntityType` and pins the members that still throw: shared and type-specific ones that wait for their contracts (among them a creeper's charge and igniter, a villager's profession, type, level and experience and a tropical fish's pattern and colours), and the podium.

**Seen at the time of the amendment:** the members of `LargeFireball`, `SmallFireball`, `TNTPrimed` and `PigZombie` and the other members of the W1 and W2 types threw; track G2 and the follow-up above answer their reads, within the limit below.

**The limit on neutral reads.** An invented answer is worse than an exception where a plugin reads and then acts: a member answers neutrally only if a wrong value cannot make a plugin destroy, hand out or unprotect something. Contracts that answer the rest truly are still to be written.

## Track A0 as implemented

Binding only: no Mixin, listener, hook or contract was added, so a server without plugins runs the same code as before.

- `CartographyItemEvent` is built by the click hook for raw slot 2 of a window whose top is a `CartographyInventory` with a result, whatever the click type, as Paper's `handleContainerClick` does. It has the handler list of `InventoryClickEvent`, so cancel and every other rule of the click apply unchanged. Paper resends the window after a craft or smithing click only, not after this one.
- `PlayerHideEntityEvent` and `PlayerShowEntityEvent` follow a change of `canSee` in `hidePlayer`/`showPlayer`, after the packets, as `untrackAndHideEntity` and `trackAndShowEntity`. No change, no event: a repeated call, oneself, a machine player, a viewer who left.
- `PlayerRegisterChannelEvent` and `PlayerUnregisterChannelEvent` were already dispatched; they are now listed.
- `InventoryBlockStartEvent` needed only the listing: a listener subscribes the furnace hook through the shared handler list.
- Open: `hideEntity`/`showEntity` (non-players need a contract: `PlayerBridge#setCanSee` takes a player), and Paper's hidden set per plugin.

## Track W1 as implemented

Binding and facade only; no change to `bridge-api` or the platform. Types checked with `javap` against the API jar and the Paper 1.21.1 build 133 server jar.

- **Types:** `ExperienceOrb`; `Cod`, `Salmon`, `TropicalFish`, `Tadpole` and `PufferFish` (all `Fish`; `PufferFish` is listed under W2 but `PlayerBucketFishEvent` needs it here); `Villager` and `WanderingTrader`; the states `EndGateway` and `TrialSpawner`. Vanilla keys only; `typedEntity` also builds them for a mod's subclass an event demands. Their own members threw at first (track G2 made the reads answer, and the limit on neutral reads made some throw again), except the writes of a villager's profession and type and of a tropical fish's pattern and colours, which are ignored with one warning.
- **Merchant.** A villager or trader answers `getRecipes`, `getRecipe`, `getRecipeCount`, `isTrading` and `getTrader` from the window an online player has open with it; off the server thread they throw. While nobody trades there are no recipes to read (Paper answers them); writes always throw. The recipes are copies: a setter on one does not reach the game (Paper's does).
- **`MerchantInventory#getMerchant()`** never throws: the trader's wrapper, else (a mod's trader, no entity) a read-only merchant over the window.
- **Spawn by class** of the new entity types is still refused, so that `spawn(...).setExperience(...)` leaves no stray orb.
- **Seen by plugins now:** villagers are `InventoryHolder`, `NPC` and `Merchant`; fish are `Fish` (GriefPrevention's bucket rule). `getInventory()` of a villager answers since G2.
- **Open, needs other modules:** a trade accessor on the entity (`bridge-api`), the value of an orb (the contract now exists, ADR-071 G3). `MerchantInventory#getHolder()` stays null (Paper: the trader).

## Track W2 as implemented

Binding and facade only; no change to `bridge-api` or the platform. Parents of each interface checked with `javap` on the API jar, horse behaviour with `javap -c` on Paper 1.21.1 build 133.

- **Types:** `Slime`, `MagmaCube`, `Turtle`, `Witch`, `Warden`, `Piglin`, `EnderDragon`, `DragonFireball`, `Sheep`, `Strider`, `Shulker`, `ElderGuardian`, `Bat`, `Evoker`, `Illusioner`, `SkeletonHorse`; the state `Beacon` (`PufferFish` came with W1). Vanilla keys only; `typedEntity` also builds the living ones for a mod's subclass an event demands. There is no such path yet for a mod's dragon fireball.
- **`AbstractHorse` (ADR-057 track 5 step 4):** the new `EntityShape.ABSTRACT_HORSE`, from the API class for a vanilla key and from `entityKind()` for a mod's, before the category. Members over `HorseBridge`, with Paper's argument checks. The inventory is a `HorseInventory`, `LlamaInventory` or `SaddledHorseInventory` by breed over the bridge's view, which asks the live horse on every call; its holder is the horse. Compared with Paper by `HorseDifferentialTest`, which also takes each type of this track from a spawn, the entity list and the spawn event, with the facade off and on.
- **Witch, evoker, illusioner** keep the raid members (they extend the raider wrapper).
- **Members:** at first those the bridge could not answer threw and some writes were ignored; tracks G1 and G2 (below) give the views and make every read answer. Spawn by class of the new types was refused; ADR-072 section 5 has the rule now.
- **Added after review:** `isSaddled` and `setSaddled` cover the strider, a beacon's custom name is typed block entity data, and baby piglins and a dragon fireball's direction, yield and incendiary are answered. The `Horse`, `Donkey`, `Mule`, `Llama`, `Camel` and `ZombieHorse` interfaces are not given.

## Track B4 as implemented

The five events are fired. Checked against the Paper 1.21.1 build 133 jar (`javap`) and the NeoForge 21.1.268 sources and jars, compared by `LevelChangeDifferentialTest`.

- **Cauldron, buckets.** `@WrapMethod` on the static `CauldronInteraction#fillBucket` and `emptyBucket`, so a mod's own interaction that calls them is asked too. Water and lava there also fire `PlayerBucketEmptyEvent` and `PlayerBucketFillEvent` first, with the clicked face, noted around the `interact` call; a caller of the helpers without a click fires neither. Powder snow in or out fires them too, a deliberate difference from Paper 1.21.1 (build 133), which raises none (owner decision, 2026-12-30; see the ruling below).
- **Ruling: `PlayerBucket` covers cauldrons (`eris-architect`, 2026-12-30, approved).** The contract of ADR-039 said cauldrons do not come through `PlayerHooks#bucket()`; now a click on one does. Only the meaning widens, no signature changes, and the Paper binding, the only subscriber, needs no change.
  - *Why this hook:* Paper raises the same two Bukkit events for both, and claim plugins listen to those. A second hook would make the binding join them again. `CauldronChange` stays separate, because it also covers bottles, washes and the world.
  - *Payload:* `position` and `clicked` are both the cauldron, and `face` is the clicked side. A subscriber must not assume that `position` is the block beside `clicked`.
  - *Order:* `PlayerBucket` first. When it is cancelled, `CauldronChange` is not fired. The same holds when a handler changed the cauldron or the stack in the hand, or the player died or left; nothing moves and the click ends there, answering success.
  - *Cancel:* nothing moves, and the click passes to the default interaction, as on Paper, while a refused `CauldronChange` answers success. A client that also sends the item use is asked again, for the block that use targets. A cancel of powder snow ends the click with success instead: its bucket is a block item, and passing on would place powder snow beside the cauldron.
  - *Scope:* real players only (ADR-016). A mod's interaction that reaches the game's helpers from a click is asked too, whatever its fluid, powder snow included.
  - *Powder snow (owner decision, 2026-12-30; replaces the exclusion of this ruling; contract wording and reported type approved by `eris-architect`, 2026-12-30, with the two conditions below):* Paper raises no bucket event for it, and GriefPrevention 16.18.5 does not listen to `CauldronLevelChangeEvent`, so a stranger can empty a powder snow cauldron in a claim on Paper. Eris departs and raises both bucket events. GriefPrevention's fill check returns without refusing when the clicked block is solid and not waterlogged, and its interaction check of cauldrons lists only the empty, water and lava ones. So for this one event, while it is being handled, `getBlockClicked().getType()` answers `POWDER_SNOW`, the contents being taken. `getBlock()`, the block data, the state and every write are the cauldron's. The side effect: a plugin that logs `getBlockClicked().getType()` records powder snow at the cauldron's position.
  - *Why the reported type is acceptable:* Paper never raises this event, so no plugin can rely on `POWDER_SNOW_CAULDRON` there. `getBlockAt` makes a new wrapper per call, so nested events, `getRelative` and fresh lookups see the cauldron; `finally` ends the override even after an error, so scheduled reads and kept blocks do too. An async read of that one instance during the event may see either answer. It stays in `versions/*/paper` (ARCHITECTURE section 6.2); `bridge-api` describes only the click. Read at the source: GriefPrevention 16.18.5; and, at their current branches rather than a pinned version, WorldGuard (fill does not read the clicked type), CoreProtect (reads `getBlock()`) and Towny (asks about the cauldron's position, with material `POWDER_SNOW`).
  - *Rejected:* an extra `BlockBreakEvent` or `EntityChangeBlockEvent` (every plugin would see an action that did not happen); a false type in `PlayerInteractEvent` (a far more used event, and container trust instead of build trust); waterlogged block data (a larger untruth); the override for GriefPrevention's listener only (dispatch by plugin name, and other plugins with the same check stay open).
  - *Condition 1, done:* the override must not reach Eris's own reads. `ErisBlockState#update` without force compares `block.getType()`, so `getBlockClicked().getState().update()` inside a handler returned false and wrote nothing; it now compares the type that is there. `getType()` also answers the contents only while the block still is a powder snow cauldron, so a handler that changed it reads its own change.
  - *Condition 2, done:* GriefPrevention judges a pour at `getBlockClicked().getRelative(getBlockFace())`, not at the clicked block. A stranger outside who clicks the outer side of a cauldron on the claim's edge could therefore still pour onto powder snow (an empty, water or lava cauldron is refused at the interaction). For a powder snow pour the Paper event carries `BlockFace.SELF`, so that the block judged is the cauldron; `PlayerBucket#face()` stays the clicked side. The same holds for any bucket, water and lava included, that pours into a powder snow cauldron, because it destroys the snow (review finding; approved by `eris-architect`, 2026-12-31). It applies only when the pour goes into the clicked block (`position` equals `clicked`): a bucket that pours beside a snow cauldron keeps its face, or the block that gets the fluid would not be judged. Unlike powder snow, Paper does raise this event for water and lava, with the clicked side.
  - *Hook form:* the one of this track (`@WrapMethod`, `@WrapOperation`), not that of ADR-039 section 1. It runs at the rate of player clicks.
- **Cauldron, bottles and washes.** Their lambdas have different names in the development and the production build, so the question is asked at the `interact` call of `AbstractCauldronBlock#useItemOn`, for the game's own interaction objects with their own conditions. An entry a mod replaced is not asked about.
- **Ask before anything moves.** A refusal answers success and resends block and inventory. It is also a refusal when the handler changed the stack in the hand (object, item, count), the player died or left, or the block changed.
- **World.** Precipitation, drips and the extinguishing of a burning entity wrap the game's writes. NeoForge fills an empty cauldron from a drip in `FluidType#handleCauldronDrip`, water and lava included, so that call is the site there, and mod fluids with drip data are asked too. A machine player is asked with no entity.
- **Farmland.** Both writes of `FarmBlock#randomTick`; drying to dirt stays `BlockFadeEvent`.
- **Fluid level.** Both writes of `FlowingFluid#tick`; a refusal also skips the scheduled tick, the neighbour update and the spread, as on Paper. A mod fluid with its own `tick` is not asked.
- **Sponge.** A read-only run of `breadthFirstTraversal` collects the blocks; after the event the game's own traversal runs, held to that list. As on Paper the sponge becomes wet even when a plugin removed every block. A block the walk only reaches after a change the walk itself caused is left. A mod `BucketPickup` that would give nothing is still listed. One event per absorb: Paper raises further ones from inside its own writes, which wake the sponge again (seen on build 133); the blocks end the same.
- **Sculk.** `addCursors` only (not loading), in the level the catalyst listener notes; not asked when the spreader is full or for world generation. A charge a plugin sets is kept at 1000 or less, what the game can save.
- **Mixins of the test pack on these classes** (read in the jars, not run together): Create and Immersive Engineering (`FlowingFluid#canPassThrough`), Create Crafts & Additions (`canSpreadTo`, `spreadTo`), FTB Chunks (`getSpread`), Farmer's Delight (`FarmBlock#turnToDirt`). None touches a method or call Eris injects on here, and none overwrites or redirects. No mod of the pack injects into the cauldron, sponge or sculk classes.

## Track B1 as implemented

The six events of signs and leashes; no change to `bridge-api`. Sites verified in the Paper 1.21.1 build 133 jar and the NeoForge 21.1.268 sources.

- **Sign editor:** the head of `SignBlock#openTextEdit`, before the player becomes the editor. The cause is noted by `SignItem` (`PLACE`) and `useWithoutItem` (`INTERACT`), else `UNKNOWN`; `PLUGIN` has no source (`Player#openSign` is not implemented). NeoForge opens the editor of a placed sign while the placement is still captured, Paper after `BlockPlaceEvent`: while a plugin listens, the open is held until `CommonHooks#onPlaceItemIntoWorld` accepted the placement, so a handler's block changes are never part of it.
- **Sign commands:** the `performPrefixedCommand` of `executeClickCommandsIfPresent`, with the sign's own command source; the question goes over `PlayerHooks#command` with the sign. When the block has no Bukkit `Sign` state (a mod's, or one an earlier line removed), a plain `PlayerCommandPreprocessEvent` is raised, so no command goes unasked. `PlayerCommand`'s Javadoc still says "command packets only".
- **Leash:** `Entity#interact`, `LeadItem#bindPlayerMobs`, `LeashFenceKnotEntity#interact`. A lead is taken only if the hand still holds the same lead after the handler.
- **Unleash:** `Entity#interact` and the knot (with a player); `Leashable#tickLeash` (holder or entity gone, not cancellable), `Leashable#leashTooFarBehaviour` and `TamableAnimal#handleLeashAtDistance` (`DISTANCE`), `Mob#startRiding` (`UNKNOWN`). While a plugin listens, a click on a knot lets each entity go at once, as Paper does, instead of removing the knot first; a knot that still holds a refused entity stays.
- **Not hooked:** `Entity#removeAfterChangingDimensions`. The game has copied the leash to the new entity by then, so a handler asking for the drop would double the lead, and Paper's path there is not reached by a change of dimension.
- **For `eris-architect`:** `EntityUnleash#cancellable` is false for `UNKNOWN` without a player, but Paper honours a cancel in `Mob#startRiding`.

## Track A2 as implemented

The eight events fire; no change to `bridge-api`. Firing sites checked in the decompiled Paper 1.21.1 build 133 and the NeoForge 21.1.268 sources.

| Event | Site in Eris |
|---|---|
| `TargetHitEvent` | The signal strength in `TargetBlock#updateRedstoneOutput`; the refusal is carried to the stat and the criterion |
| `ExpBottleEvent` | `ThrownExperienceBottle#onHit`: the effect, which the game shows before it rolls the amount, is held back until the experience is awarded |
| `WaterBottleSplashEvent` | Around `applyWater()`; an edited splash answers the values the game's own loops read |
| `EntityPortalEnterEvent` | `entityInside` of the three portal blocks: before the gateway looks at its cooldown, after the shape test of the End portal |
| `EntityPortalReadyEvent` | The `MinecraftServer#getLevel` of `NetherPortalBlock#getPortalDestination` |
| `EntityTeleportEndGatewayEvent`, `EntityPortalExitEvent` | One injector in `Entity#changeDimension`, after `EntityTravelToDimensionEvent` of the mods and before a passenger is taken off |
| `PlayerTeleportEndGatewayEvent` | The existing move gate (ADR-030): `EntityTeleport` now carries the gateway block |

- A redirect to a dimension nobody agreed to is checked again (`isLevelEnabled`, `canChangeDimensions`, `EntityTravelToDimensionEvent`); refused means the entity stays.
- `PortalTravel.throughEndGateway` stays unused: Paper raises no portal event for a gateway.
- `ExpBottle#cancelled` is honoured by the platform (no experience, no effect), but the binding never sets it: Paper ignores a cancel of the event.
- Open: the plain `EntityTeleportEvent` Paper raises for an entity changing dimension outside a gateway; `WaterBottleSplashEvent#setIntensity` above zero only decides whether the entity is hurt.

## Tracks B2 and R1 as implemented

`EntityPotionEffectEvent`, `AreaEffectCloudApplyEvent`, `PlayerCommandSendEvent` and `AsyncPlayerSendCommandsEvent` are fired. No change to `bridge-api`. Checked against the Paper 1.21.1 build 133 jar (`LivingEntity`, `AreaEffectCloud`, `Commands`, `CraftLivingEntity`, the users of `EntityPotionEffectEvent.Cause`) and the NeoForge 21.1.268 sources.

- **Sites.** Additions: the value of `canMobEffectBeApplied` in `addEffect`, before `MobEffectEvent.Added`; the override decides the call of `update`. Removals: the value of `EventHooks#onEffectRemoved` in `removeEffect`, `removeAllEffects` and `removeEffectsCuredBy`, and of `Expired#isCanceled` in `tickEffects`; death: the `clear` of `triggerOnDeathMobEffects` (cancel ignored, as on Paper). `forceAddEffect` raises nothing, as on Paper.
- **Walks.** NeoForge has no queue like Paper's `effectsToProcess`, so a handler that changed effects inside a walk would break the game's iterator (a crash in the clearing and cure loops). Those three walks only note the effect and keep it; the questions and removals follow the walk. A refused expiry leaves the effect at duration 0 and is asked once per tick, as on Paper.
- **Causes** are notes of the callers (rule 4), taken only while a plugin listens: cloud, arrows, splash and drunk potions, food, totem, commands, beacon, conduit, wither rose, melee and projectile hits, enchantments, mobs, conversions, plugin writes. The cures give `MILK`, `TOTEM` and, for honey, `FOOD` with action `REMOVED`.
- **Bridge writes** now match `CraftLivingEntity`: `addEffect` no longer removes the old effect first, so a weaker effect does not replace a stronger one (Bukkit's force flag does nothing since 1.15), and no `REMOVED` event precedes the addition.
- **Respawn copies** (`ServerPlayer#restoreFrom`) ask nobody. Fake players are not asked about.
- **Clouds.** While a plugin listens the game's filters run before the question, on the result of the box search; the game then works on the answer, filtering it again. An entity a plugin adds is therefore not reached, and one that `radiusOnUse` shrank away from is skipped.
- **Command list.** As section 2 of ADR-069: the send is queued once per player with `tell`, labels leave the built copy right before the packet, a resend asked for from inside the event is dropped.


## Track B3 as implemented

The eight events are fired; no change to `bridge-api`. Sites read in the Paper 1.21.1 build 133 jar (`javap`) and the NeoForge 21.1.268 jar.

- **Prime, per entity, before its first own write:** creeper at the `dead` write (refused: alive, swell 0, not ignited); primed TNT at the `discard` of `tick` (refused: removed, no blast, as Paper); TNT minecart at the explosion of `explode` (refused: stays, fuse -1); end crystal at its `remove`, not for explosion damage (refused: stays, `hurt` false); large fireball, wither skull, wither boss at the explosion (refused: only the blast is skipped). `ExplosionEvent.Start` of NeoForge runs later, inside `Level#explode`, so a mod's veto holds. `Level#explode` itself is not hooked.
- **Firework:** the three `explode` calls; a refused rocket is asked again at the next try.
- **Knockback:** the `setDeltaMovement` of `LivingEntity#knockback`, a condition so nothing is boxed. An untouched value is left to the game, so its numbers are exact. The cause and attacker are notes set by the game's callers (`hurt`, `blockedByShield`, `Mob#doHurtTarget`, a goat's ram, `Player#attack`), bound to the target and taken by the knockback as it starts, before a mod's refusal returns; anyone else is `UNKNOWN`. No `@Inject` follows the callers: the first version added 48 B to every hit (measured), this one adds nothing (a knockback 104 B and a hit 2736 B a call after the B2 merge, both with and without the Mixins of this track).
- **Explosion push:** the result of NeoForge's `getExplosionKnockback`, living entities only; it feeds the velocity and a player's packet. `direct` is the exploding entity, `attacker` the damage source's entity or else the same.
- **Attack pushes (`PUSH`):** arrow punch, dragon wings, hoglin throw, ravager, sonic boom, a player's hit on an entity that is not living. Targets whose push does nothing in Paper (frames and paintings, wind charges) are not asked about.
- **Velocity:** the `hurtMarked` tests of `ServerEntity#sendChanges` and `Player#attack`. Refused: nothing is sent and the flag stays, so the game asks again, as Paper. The attack's event shows the velocity from before the hit, as Paper.
- **Binding:** as `callEntityKnockbackEvent`: Bukkit's event first, Paper's second with its result and cancellation; Paper's decides.
- **Priorities:** the Mixins run at the ADR-039 priority, except the creeper's and the TNT's (500), so their hooks are inside the wrappers mods place on the same explosion (Supplementaries wraps a festive creeper's).
- **Players as attackers:** taken with `ownerPlayer`, so the owner of primed TNT who left is not stored again.
- **Tested:** `BlastGameTests`, the knockback budget of `NoPluginAllocationGameTests` (a hit has no standing budget: its warm-up changed the furnace and fluid figures of the other tests in the shared JVM), and `BlastDifferentialTest` (creeper, TNT, crystal, cart, wither, firework, mob and explosion knockback, a player's velocity, attacks on a boat and a cow). `noCombatHookOfEitherTrackIsLeftSilent` keeps the one `CombatHooks` of B2 and B3 (`ErisCombatHooks`, the blasts through `ErisBlastHooks`) complete. Proven to apply only, no test triggers them: the pushes of the dragon, the ravager, the sonic boom and the arrow punch, and the causes of a shield block, a sweep and a goat's ram.

## Track B6 as implemented

The nine events fire; no change to `bridge-api`. Sites checked in the decompiled Paper 1.21.1 build 133 and the NeoForge 21.1.268 sources, compared by `BlockActionDifferentialTest`.

| Event | Site in Eris |
|---|---|
| Both `TNTPrimeEvent` | The `onCaughtFire` calls of `TntBlock` (`onPlace`, `neighborChanged`, `useItemOn`, `onProjectileHit`; `playerWillDestroy` raises Bukkit's only), `Explosion#finalizeExplosion` before `onExplosionHit`, the flint and steel dispenser (`DispenseItemBehavior$8`, Bukkit's only) and `FireBlock#checkBurnOut` after `BlockBurnEvent` |
| Both `BellRingEvent` | Before `BellBlockEntity#onHit` in `BellBlock#attemptToRing` |
| `BellResonateEvent`, `BellRevealRaiderEvent` | The `forEach` of `BellBlockEntity#makeRaidersGlow` |
| `NotePlayEvent` | The `isCanceled` test of `NoteBlockEvent.Play` in `NoteBlock#triggerEvent` (a Mixin, not a listener, so that it comes after every mod) |
| `BlockCanBuildEvent` | The return of `BlockItem#canPlace`; the `isUnobstructed` test of `StandingAndWallBlockItem#getPlacementState` |
| `BlockBreakProgressUpdateEvent` | The head of `ServerLevel#destroyBlockProgress` |

- **One question per prime (rule 2).** The binding raises Bukkit's event, then Paper's; either refusal refuses. A handler that changed the TNT, or the lighter in the hand, counts as a refusal, and a prime of the same TNT asked for from inside the event is dropped, so one block never makes two entities.
- **Explosions.** Paper asks Bukkit's event before the block goes and its own after, where a refusal loses the block; Eris asks both before and keeps it.
- **Lighter.** Paper answers `FAIL` when only its own event refuses, and the game then uses the item on the block; Eris answers `CONSUME` for both, so a refusal costs nothing.
- **Dragon.** Paper's dragon site exists only with CraftBukkit's dragon explosion; this game removes the TNT, so nothing is raised.
- **Not covered:** `EntityChangeBlockEvent` of a burning projectile at TNT (Paper raises it before the prime); explosives and lighters of mods.

## Track A1 as implemented

The eleven events of player input fire; no change to `bridge-api`. Sites verified in the Paper 1.21.1 build 133 jar (`javap`) and the NeoForge 21.1.268 sources.

| Event | Site in Eris |
|---|---|
| `PlayerToggleSneakEvent`, `PlayerToggleSprintEvent` | `handlePlayerCommand`, before `resetLastActionTime`: every packet, a refused one does nothing |
| `PlayerToggleSneakEvent` of a passenger | the sneak write of `ServerPlayer#setPlayerInput`, only when it changes |
| `PlayerToggleFlightEvent` | the write of `Abilities#flying` in `handlePlayerAbilities`, when NeoForge's `mayFly` holds and the value changes; a refusal resends the abilities |
| `PlayerArmSwingEvent`, `PlayerAnimationEvent` | the `swing` call of `handleAnimate`; not asked for a dead or sleeping player, whose swing stays the game's |
| `PlayerClientOptionsChangeEvent`, `PlayerChangedMainHandEvent` | the `updateOptions` call of `handleClientInformation`, before the locale event, and at login right after `getPlayerForLogin` (previous settings: the game's defaults); the hand event carries the hand before the change, as Paper's |
| `PlayerResourcePackStatusEvent` | the end of `handleResourcePackResponse`, play phase only |
| `PlayerRecipeBookSettingsChangeEvent` | before `setBookSetting` |
| `PlayerUseUnknownEntityEvent` | `handleInteract`, after the sneak flag, when no entity has the id |
| `BlockDamageAbortEvent` | the end of the abort branch of `handleBlockBreakAction` |

- A new accessor Mixin reads the entity id of `ServerboundInteractPacket`, which the game does not expose.
- A player's client options are not in `bridge-api`: `getClientOption` (beyond the locale) and `getMainHand` answer from the hook's old settings while the two events run, and stay unsupported outside them. A later amendment can add them.
- Open: `PlayerLocaleChangeEvent` at a login, which Paper's `updateOptions` raises there too (not one of these events); `Player#isSprinting` (no bridge accessor); `Player#getResourcePackStatus` (it would need the answer kept while nobody listens); answers during the configuration phase, which Paper reports.

## Track A3 as implemented

The eight events fire and `CreatureSpawnEvent` has a reason; no change to `bridge-api`. Sites checked in the Paper 1.21.1 build 133 jar (`javap`) and the NeoForge 21.1.268 sources.

| Event | Site in Eris |
|---|---|
| `SpawnerSpawnEvent`, `TrialSpawnerSpawnEvent` | A note around `tryAddFreshEntityWithPassengers` in `BaseSpawner` and `TrialSpawner`, read by the spawn hook (`EntitySpawn#origin`); the binding calls them before the event of the entity's kind, for the root only |
| `EntityAddToWorldEvent` | The tail of `EntityCallbacks#onTrackingStart`, after the origin is set |
| `EntityRemoveFromWorldEvent` | NeoForge `EntityLeaveLevelEvent` |
| `EntityRemoveEvent` | The head of `Entity#setRemoved`, for an entity that is in a world; causes from notes at the discards |
| `PlayerTrackEntityEvent` | Around `ServerEntity#addPairing` in `updatePlayer`; a refused viewer stays in `seenBy`, as on Paper |
| `PlayerUntrackEntityEvent` | NeoForge `PlayerEvent.StopTracking` |
| `PlayerPostRespawnEvent` | NeoForge `PlayerEvent.PlayerRespawnEvent` |

- **Reports are delivered outside the game's walks** (the "[to verify]" of the track table). Plugin writes are not queued; the reports are. `ChunkMap#tick`, `move`, `addEntity`, `removeEntity`, the entity manager's add and its callback count a region, and what happens inside is delivered, in order, when the outermost one ends. Status changes, chunk entity loads, unloads and saves deliver at the next entity manager tick (the head of a save too). A tracking question is queued the same way and the pairing happens after the answer. Deliveries nest 8 deep at most. While a chunk is promoted to full (block entity loads, mods' `ChunkEvent.Load`, its entities) nothing is delivered: the reports wait for the next entity manager tick. A kick of a respawning player from such a handler waits until the game has listed the new player.
- **Causes:** `KILLED` is `DEATH`, `UNLOADED_TO_CHUNK` `UNLOAD`, `UNLOADED_WITH_PLAYER` `PLAYER_QUIT`; a change of dimension raises nothing; players never. A discard is `PICKUP` (item, orb, arrow, mob), `MERGE` (item, orb), `DESPAWN` (item, orb, arrow, mob), `DEATH` (a destroyed item or orb), `EXPLODE` (creeper), `HIT` (projectile), `TRANSFORMATION` (`convertTo`), `ENTER_BLOCK` (hive), `OUT_OF_WORLD`, `PLUGIN`, else `DISCARD`.
- **Spawn reason:** natural, chunk generation, spawner, trial spawner, breeding, jockey, reinforcement, spawn egg, dispenser, command (`/summon`, noted around its addition) and patrol map to Paper's; every other spawn type, and an entity the game gives none, is `DEFAULT`. Only the type `finalizeSpawn` set now counts: NeoForge saves it, so a bee leaving a hive would otherwise report how it was first made.
- **Trackers:** a question whose tracker was dropped while it waited (a chunk that stopped being accessible) is let go, so no ghost is paired.
- **Differences from Paper:** causes Eris does not note are `DISCARD` (TNT, fireworks, falling blocks, pig and villager lightning among them); Paper raises `EntityRemoveEvent` again for a second removal, Eris once; on a chunk unload `EntityRemoveFromWorldEvent` comes before the `UNLOAD` one, and the reports of chunk walks come up to a tick later, with the entity already removed; nothing is reported while the server stops; a mob refused from a spawner still shows the spawner's particles, game event and spawn animation (Paper skips them for a cancelled `SpawnerSpawnEvent`; both then delay the spawner); a trial spawner does not count a mob any spawn event refused (Paper counts one that only `CreatureSpawnEvent` refused); a refused root of a spawner refuses its riders too; `PlayerPostRespawnEvent#isBedSpawn` reads the block at the arrival and not whether the respawn block was missing. Seen in `SpawnTrackDifferentialTest`: for an entity changing dimension, build 133 reported the untrack, the removal and the arrival in the first run, as Eris does, and only the arrival in later runs, where the destination was force-loaded (the fixture changed in other ways too, so the cause is not established); the row is asserted apart. In an earlier run Eris showed the items around a respawning player before `PlayerPostRespawnEvent`, build 133 after it.
- **Not compared with Paper:** `isBedSpawn` true, the causes `EXPLODE`, `TRANSFORMATION`, `ENTER_BLOCK`, `DEATH` of items and orbs, spawner carts, and riders of a spawner's mob.
- **Player wrappers:** `removed` and `untrack` for a leaving player never admit it again; a respawned player's wrapper moves to the new object before it is added.
- **Other hooks inside a promotion (2026-12-31).** A mod that changes the world from `ChunkEvent.Load` reaches 33 more hooks, each seen to hang the server when its handler loads a chunk: block form, flow, ignite, destroy, sponge, TNT prime and bell; damage, explosion, explosion prime and knockback; entity and player death; effect, regain health, combust, convert, creeper power, target and teleport; hanging break, object and vehicle damage, vehicle destroy; game mode; inventory open, close and drop (close is deferred, below); portal creation, weather, world spawn and border size; and the login spawn place, reached only by a player joining from the listener. They ask nothing there (`PromotionGuard`, the counter of the chunk guard). All but the inventory close are skipped, never deferred, so no death record is kept either; a repeat of a player death already being asked about is still noted, or the items would fall twice. Player actions are not affected, none runs inside a promotion. `ChunkPromotionHookGameTests` keeps them. The join and quit reports of such a player are not guarded: no player joins from a chunk load, and a plugin that missed them would lose track of the player. Leash and game rule changes were exercised and not asked synchronously, and `chunk.load` did not fire inside the promotion (unleash and note play are asked synchronously when a tick reaches them, see below).
- **Hooks of a tick or a loot roll (2026-12-31).** A mod that runs a block or entity tick, or rolls a loot table, from `ChunkEvent.Load` reaches more hooks, all asked synchronously inside the promotion: fire spread and burn, growth, fade, leaves decay, fertilize and structure growth, moisture, fluid level, cauldron, sculk bloom, note, piston, dispense, break progress, furnace (burn, start, smelt) and brewing (fuel, brew), hopper move and pickup, loot, item merge and despawn, the shot, hit, splash, lingering splash, water splash, experience bottle, target block and cloud hooks, shear, tame, egg throw, unleash, vehicle collisions, portal enter, firework explosion, fishing lure, bite and failed attempt, block can-build (a dispenser placing a shulker box), world border centre, and a mob's block change, use and form. They are guarded as the others: skipped, the game goes on as without a listener. Evidence: the GameTest without the guards hung for real at the first hook it reached (`block.burn`). The others are inferred: they are asked inside the same promotion, and a probe that waits for a chunk a limited time said they would hang (that probe also reported post-processing hooks as hanging, where the real load returns, so it is no proof on its own). The last four were seen asked inside a promotion and were not timed. `ChunkPromotionHookGameTests` (`PromotionTickActions`) keeps them.
- **Post-processing does not hang (2026-12-31).** `LevelChunk#postProcessGeneration` runs outside the promotion, on the main thread executor: a `flow` or `form` handler asked from it loaded a chunk and returned. It stays unguarded, so protection plugins are asked about world generation flows, and a test keeps that.
- **Not probed:** vehicle tick and movement (`ErisVehicleMoves` fires them from NeoForge's `EntityTickEvent`, which a direct `Entity#tick` does not raise), raid hooks, world border finish, time skip, world save, player velocity (read as asked from the entity tracker and a player's own attack) and plugin commands a mod dispatches from the listener. Portal travel, ready and exit are not guarded, by reasoning and not by a probe: the game itself loads the destination there.
- **Inventory close is deferred, not skipped (2026-12-31).** It cannot be refused and plugin GUIs return or save their items on it. Inside a promotion the payload is built at once and delivered by a server task after it, or earlier by the next close or open, the player's death or logout, or before the plugins are disabled. By then the menu is removed: a container keeps its contents, what a crafting grid or station held is back with the player, so a handler cannot take it from the grid first.
  - **Before a death:** `LivingDeathMixin` delivers the player's waiting closes before `PlayerDeathEvent` is built, so what a handler gives back is in the drops. A death inside the promotion itself, before or after the close, cannot be preceded by it: the close is delivered after, and what the handler then moves from the window to the dead inventory is dropped where the player lies, no more than left the window, the rest of what it adds being discarded (not with `keepInventory` or for a spectator, whose inventory the respawn keeps). `PlayerDeathEvent` has not listed those stacks, and a listener's `keepInventory` answer does not cover them.
  - **A death with a menu open (2026-12-31):** while a plugin listens for the close, `ServerPlayerCloseMixin` closes the menu at the end of `ServerPlayer#die`, after `PlayerDeathEvent` and the drops. Paper 1.21.1 build 133 (`ServerPlayer#die`, read with `javap`) fires `PlayerDeathEvent`, drops its list, closes the menu (reason `DEATH`, not for a cancelled death) and then empties the inventory unless the event keeps it. Eris keeps that order, but what the close handler moves from the window or the cursor to the dead inventory is dropped where the player lies instead of being discarded as on Paper (not with `keepInventory` or for a spectator); `PlayerDeathEvent` has not listed it. No more falls, per item and components, than left the window while the handlers ran (`WindowContents`, result slots not counted): a handler that writes back a saved inventory would otherwise copy what the drops took. What it gives from elsewhere is discarded, as on Paper. What the menu's removal writes into the inventory or takes from the window counts for neither side, also when a handler causes the removal: a menu may write a copy of a stack the drops or a mod already took (Immersive Engineering's maintenance kit). A close that a `PlayerDeathEvent` handler makes itself is as on Paper: what its handler adds to the inventory is cleared with what the list does not name. Inside a promotion this close is deferred like any other. Without a subscriber, on a totem and on a death a mod cancels (`LivingDeathEvent`) the menu is not touched. A plugin cancelling `PlayerDeathEvent` is not supported (ADR-044): the death goes on and the menu closes, where Paper leaves it open. What stays is decided by the `keepInventory` game rule; a plugin's `setKeepInventory(true)` with the rule off is not supported. `DeathCloseGameTests`, `DeathCloseDifferentialTest`.
  - **Not covered:** a close that something else makes after the death took the drops still hands the handler the dead inventory, which the respawn discards (not with `keepInventory`). The close reason is told since piece G4. `WindowContents` takes what left the window as gone: a window over the contents of an item, of which a keep or grave mod or plugin already holds a copy, gives a second copy when a handler empties it (simulated: 5 diamonds become 10).
  - **Bound:** one delivery takes one pass over what waits; a close a handler causes meanwhile waits for the next tick. Deliveries nest 8 deep at most. A logout and a server stop repeat passes until nothing waits, 256 at most, and warn past that.
  - **Limits:** a menu without a container reads as the player's own screen (the view type is read from the player at delivery; fixing it needs a `bridge-api` field); a player that a mod removes within the promotion itself is saved before the close is delivered, so what the handler gives that player is not saved, and what it takes from that player's inventory is still in the save.
- **Open [to verify]:** `/kick` run through `Bukkit.dispatchCommand` from a respawn's add handler does not take the deferral of `Player#kick`. Since ADR-009 amendment I its removal waits for the connection tick, as any kick from a handler does; not tested.
- **Performance:** without a listener the injections count an integer; adding and removing an entity, a section change and `ChunkMap#tick` allocate what they do without the Mixins (`NoPluginAllocationGameTests`).

## Track I5 as implemented

The six events fire; no change to `bridge-api`. Sites read with `javap` in the Paper 1.21.1 build 133 jar and in the NeoForge 21.1.268 sources, compared by `DispenseEventDifferentialTest`, item counts in `DispenseEventGameTests`.

| Event | Site in Eris |
|---|---|
| `BlockPreDispenseEvent` | `DispenserBlock#dispenseFrom`: the value of `getDispenseMethod`, `NOOP` when refused. `DropperBlock#dispenseFrom`: before NeoForge's `dropperInsertHook`, which already moves items |
| `BlockFailedDispenseEvent` | The click (and, in the dispenser, the game event) of an empty dispenser or dropper |
| `BlockDispenseArmorEvent` | The `split` of `ArmorItem#dispenseArmor`, and the saddle, horse armour, chest and brush behaviours (`DispenseItemBehavior$3`, `$4`, `$5`, `$16`) |
| `BlockDispenseLootEvent` | `resolveItemsToEject` in `VaultBlockEntity$Server#tryInsertKey`; `getRandomItems` in `TrialSpawner#ejectReward` |
| `VaultDisplayItemEvent` | The second `setDisplayItem` of `cycleDisplayItemFromLootTable` |
| `BlockBreakBlockEvent` | The source is noted around the `dropResources` of `PistonBaseBlock#moveBlocks` and `WaterFluid#beforeDestroyingBlock`; the drops are asked about in NeoForge's `BlockDropsEvent`, at `LOWEST`, so after every mod |

- **One dispense, one event.** `BlockDispenseArmorEvent` has the handler list of `BlockDispenseEvent`. When a dressing behaviour of the game has someone to dress (tested as the behaviour itself tests, NeoForge's `canEquip` included, and the golem and wither of pumpkins and skulls), the plain event is not raised. A mod's behaviour is left as it is: it raises the plain event, and if it dresses through `ArmorItem#dispenseArmor` the armour event follows, a second question.
- **A handler that changes what was asked about refuses it:** the block, its block entity, the stack in the slot; for a vault also the key in the hand and the player. So a dispenser a handler removed drops its own contents once and dispenses nothing. The same holds for an armour target the handler dressed itself (each site repeats its own test on that entity), so no piece is overwritten.
- **Stacks a plugin writes** are kept saveable: over 99 a loot or drop stack is split (at most 256 pieces), an armour or display item is cut to 99.
- **Vault.** The question comes before the key is used: a cancel keeps it. A list a plugin emptied without cancelling still costs the key and marks the player, as on Paper. A key put in from inside the event does nothing.
- **Armour edit.** As on Paper the edited item goes on the target and the dispenser keeps its own; one with another dispense behaviour is dispensed by that, asking nothing again.
- **Promotion.** Nothing is asked inside a chunk promotion, the older `BlockDispenseEvent` included (`ChunkPromotionHookGameTests`).

Where Eris differs from Paper:

- A refused armour event leaves the piece in the dispenser. Paper's `ArmorItem` behaviour then drops it through the plain behaviour, asking again: a listener that cancels every dispense event also keeps it there (the second event is seen on build 133; the drop is read in its bytecode).
- A cancelled vault loot keeps the key (Paper has used it), so a handler also sees the key still in the hand.
- The item of `BlockPreDispenseEvent` is a copy; on Paper an edit of its amount reaches the slot.
- `BlockBreakBlockEvent` comes after the mods' `BlockDropsEvent` and not after a mod cancelled it. A mod fluid that drops a block through the game's helper from `beforeDestroyingBlock` raises it only if it is `WaterFluid`.
- The mods' own dispensers, vaults and spawners are asked only where they use the game's methods above.
- **Not covered:** `InventoryMoveItemEvent` of a dropper is still asked inside a chunk promotion (older than this track).


## Track I7 as implemented

The six events fire; no change to `bridge-api`. Sites read with `javap` in the Paper 1.21.1 build 133 jar and in the NeoForge 21.1.268 sources, compared by `CookingEventDifferentialTest`, item counts in `CookingEventGameTests`.

| Event | Site in Eris |
|---|---|
| `BrewingStartEvent` | The `fuel > 0` test of `BrewingStandBlockEntity#serverTick`, before the fuel level is taken; the time replaces the 400 written to `brewTime` |
| `CompostItemEvent`, `EntityCompostItemEvent` | `ComposterBlock`: the first `isClientSide` of `useItemOn` (players), the `getValue` of `insertItem` (villagers), and the `getValue` of `addItem`, which hoppers only pass. The answer's "raises" decides the chance `addItem` rolls with |
| `CampfireStartEvent` | A wrap of `CampfireBlockEntity#placeFood`, before the item leaves the hand |
| `BlockCookEvent` | The `isItemEnabled` test of `cookTick`; the result is replaced at its `Containers.dropItemStack` |
| `CrafterCraftEvent` | The value of `assemble` in `CrafterBlock#dispenseFrom` |

- **Recipe of the crafter event.** `CrafterCraft` carries only the key, so `GameBridge#recipes()` now answers `byKey` for crafting recipes (shaped, shapeless, and every other class as a special one). Since ADR-069 track 3 that is the directory of the whole listing, which answers the other types too.
- **A handler that changes what was asked about refuses it:** the block, its block entity, the stack in the hand or in the slot, the crafter's grid, the player gone. A hopper cannot be refused: when its handler removed the composter, the item it had already given up drops there, and no composter is written back. A villager's loop is not asked again about a composter that is gone.
- **Times.** A brew or campfire time a plugin sets is at least 1.
- **Promotion.** Nothing is asked inside a chunk promotion (`ChunkPromotionHookGameTests`).
- **Performance:** without a listener each site reads one volatile field; the per tick sites (`cookTick`, `serverTick`) change a value or an argument. `placeFood` is wrapped, which runs only for an item put on a campfire. The idle brewing stand tick allocates 0 B; the campfire and crafter sites have no allocation measurement.
- **NeoForge's composter handler** reads the block anew at every call and throws on anything but a composter, so a plugin that removed the composter while a hopper or dropper was inserting crashed the server (seen in the differential). The same holds for a handler of `InventoryMoveItemEvent`, with no composting listener. So `ComposterBlock#getContainer` always answers the empty container for a state without a composter level, the case in which the game would throw; a mod's composter subclass keeps its own states.

Where Eris differs from Paper:

- A refused player compost consumes the click: Paper goes on to use the item on the composter, so a block item may be placed there.
- A refused campfire finish lets the other places of the fire go on; Paper leaves the whole tick.
- Not implemented: `BrewingStartEvent#setRecipeBrewTime` is accepted and ignored (`CookStart#recipeTotal` is never read), so the client's progress bar stays on 400 ticks. A brew set to take longer shows a bar that starts late.
- A brew start is asked before the fuel level is taken (rule 1), so a handler sees the level before the decrement, and one that removed the stand or changed its ingredient or bottles costs no fuel. Paper asks after.
- A `BlockCookEvent` without a campfire recipe (the input comes back as it is) is not raised, and neither is `CampfireStartEvent` for an item nothing cooks: the payloads require a recipe (contract gap).
- A handler that removes a brewing stand keeps it removed, and a removed composter stays removed (Paper writes the block back).
- `CrafterCraftEvent#getRecipe()` of a mod's recipe class is a `ComplexRecipe`.
- **Not covered:** `EntityChangeBlockEvent` when an entity fills or empties a composter. A mod's composter, campfire or crafter is asked only where it uses the game's methods above. A machine player is asked with no entity, so it cannot be refused.
- **Not compared with Paper:** villagers at a composter, a campfire of several items, a crafter that feeds a container (GameTests cover the first two).

## Track X1 as implemented

The seven events fire; no change to `bridge-api`. Sites read with `javap` in the Paper 1.21.1 build 133 jar and in the NeoForge 21.1.268 sources, compared by `ExperienceDifferentialTest`, sums of experience and item damage in `ExperienceGameTests`.

| Event | Site in Eris |
|---|---|
| `PlayerPickupExperienceEvent` | NeoForge `PlayerXpEvent.PickupXp`, at `LOWEST`, not after a mod cancelled it |
| `PlayerExpCooldownChangeEvent` | The 2 ticks written to `takeXpDelay` in `ExperienceOrb#playerTouch` |
| `PlayerItemMendEvent` | The `Math.min` of `repairPlayerItems`; and `McPlayer#applyMending`, the path of `Player#giveExp` |
| `PlayerExpChangeEvent` | The argument of `giveExperiencePoints` in `playerTouch`, so before the mods' `XpChange` |
| `PlayerLevelChangeEvent` | The write of `lastRecordedLevel` in `ServerPlayer#doTick` |
| `ExperienceOrbMergeEvent` | The `merge` call of `ExperienceOrb#scanForEntities` |
| `BlockExpEvent` | The award of `AbstractFurnaceBlockEntity#createExperience` when no player takes (a furnace broken, or a take of no items); NeoForge `GrindstoneEvent.OnTakeItem` at `LOWEST` |

- **The appendix is wrong about two sites.** `GrindstoneMenu`'s `onTake` lambda never awards on NeoForge (`CommonHooks#onGrindstoneTake` always answers true), so the NeoForge event is the site. `ServerLevel#addEntity` raises the merge event only for Spigot's `merge-radius.exp`, off by default (-1); Eris has no such merge and raises nothing there.
- **One event per recipe.** A take raises `FurnaceExtractEvent`, a `BlockExpEvent` subclass; only the rest raises the plain one. A block break never does: `BlockBreakEvent` carries its experience (tested with an ore).
- **Respawn.** Paper keeps the player object, and with it the level last reported, so a level lost by dying is reported (`respawn` in build 133). The new object here takes the level of the replaced one at NeoForge's `PlayerEvent.Clone`.
- **No experience lost or doubled.** A refused mend, one edited to 0, or an item the handler took away leaves all the points to the player. An edit is capped at the item's damage (more would overflow the cost); with nothing to restore (a mod's repair ratio of 0, not tested) an edit is ignored, where the game would divide by zero. A smaller edit is paid in part and the game asks again for the rest, as on Paper. An edit that costs nothing ends the mend after that item, and one orb asks at most 64 times: the game mends again one call deeper for each, which would overflow the stack on a tool of large maximum damage (Paper does). A window closed in the grindstone's `BlockExpEvent` does not give back the inputs the take is consuming. An orb a merge handler removed is not merged, nor one listed after it.
- **Promotion:** only the furnace's `BlockExpEvent` is reachable from `ChunkEvent.Load`; it is skipped there (`ChunkPromotionHookGameTests`).
- **Real players only** (ADR-016).
- **Cost:** without a listener each Mixin reads one static field. The six handlers of `ExperienceOrb` (cooldown, gain, mend, the two around a refusal, merge) allocate 0 B over 100 000 calls (`NoPluginAllocationGameTests#experienceHooksAllocateNothingWithoutPlugins`); the refusal of a mend is a static flag. The level hook runs only on a tick with a change, and its operation boxes there.

Where Eris differs from Paper:

- After a partial mend Paper's `PlayerExpChangeEvent` names, and pays, the orb's whole value; Eris names and pays what the repair left.
- A repair edited to 0 keeps the points; Paper loses them. In `giveExp` an edited repair is charged in proportion; Paper charges the figure computed before the event.
- A negative `PlayerExpChangeEvent#setAmount` gives 0 (the contract keeps amounts at 0 or more); Paper takes experience away.
- Mods' repair ratio (`getXpRepairRatio`) applies, as on NeoForge.
- `PlayerExpChangeEvent` comes before the mods' `XpChange`, which can still change or refuse the gain.

The two gaps this track left (the orb's value and count, and the player's cooldown) are closed by piece G3 below.


## Track I1 as implemented

The nine events fire; no change to `bridge-api`. Sites read with `javap` in the Paper 1.21.1 build 133 jar and in the NeoForge 21.1.268 sources, compared by `HandItemDifferentialTest`, item counts in `HandItemGameTests`.

| Event | Site in Eris |
|---|---|
| `PlayerSwapHandItemsEvent` | The value of `CommonHooks#onLivingSwapHandItems` in `handlePlayerAction`: asked with what the mods left, not at all when one cancelled |
| `PlayerArmorChangeEvent` | NeoForge's `LivingEquipmentChangeEvent`, filtered to real players and the four armour slots |
| `PlayerPickItemEvent` | `Inventory#pickSlot` in `handlePickItem` |
| `PlayerArmorStandManipulateEvent` | `ArmorStand#swapItem`, after the disabled slots |
| `PlayerItemFrameChangeEvent` | `ItemFrame#interact` before the item is put in or turned, `ItemFrame#hurt` before `dropItem` (after the damage event) |
| `PlayerFlowerPotManipulateEvent` | `FlowerPotBlock#useItemOn` before `setBlock`, `#useWithoutItem` before `addItem` |
| `PlayerInsertLecternBookEvent` | `LecternBlock#placeBook` |
| `PlayerLecternPageChangeEvent` | The `setData` of the previous and next buttons of `LecternMenu#clickMenuButton` |
| `PlayerEditBookEvent` | The component write of `updateBookContents` and the slot write of `signBook` |

- **Ask, then look again.** Each exchange is asked before it happens; afterwards the player, the stacks, the block, the stand or frame and the menu are looked at again, and a change counts as a refusal. An unchanged stack stays the game's own object; an edited one is a new copy, and the stack it replaces is gone.
- Differences from Paper: a handler that itself changes what is asked about refuses the exchange; a refused pick resends the held slot and an impossible slot is left to the game; a refused page returns the click as handled; machine players are not asked; a mod's lectern menu without a block entity and a mod's armour stand with its own entity type raise nothing; an edited book replaces the stack in the slot.
- A player who died or really left gets a result that consumes the click, also where a plain refusal answers PASS (the pot), so that the game does not go on to use the held item. A frame edited on a turn or a removal first takes the old framed map's marker off its map.
- The `Lectern` of the page event is made for the event, with the book and the page before the turn. Outside events `Block#getState` of a lectern is not a `Lectern` yet, and `ItemFrame#getRotation` is not implemented.

## Track B5 as implemented

The eleven events fire; no change to `bridge-api`. Sites read with `javap` in the Paper 1.21.1 build 133 jar and in the NeoForge 21.1.268 sources; compared by `PlayerMomentDifferentialTest`, and tested in `PlayerMomentGameTests`.

| Event | Site in Eris |
|---|---|
| `PlayerSetSpawnEvent`, `PlayerSpawnChangeEvent` | NeoForge's `onPlayerSpawnSet` in `ServerPlayer#setRespawnPosition`, after the mods; for a point whose bed or anchor is gone, `PlayerList#respawn` right after `PlayerRespawnPositionEvent`. Causes are notes of `startSleepInBed`, the anchor, `/spawnpoint` and the plugin call |
| `PrePlayerAttackEntityEvent` | The `isAttackable` and `skipAttackInteraction` calls of `Player#attack`, each evaluated once |
| `PlayerAttackEntityCooldownResetEvent` | The `resetAttackStrengthTicker` at the end of `Player#attack`, where NeoForge moved it, for a direct hit that landed on a living entity |
| `PlayerStopUsingItemEvent` | NeoForge `LivingEntityUseItemEvent.Stop`, at `LOWEST`, also when a mod cancelled it |
| `PlayerBedFailEnterEvent` | The `startSleepInBed` call of `BedBlock#useWithoutItem`; and before the `removeBlock` of a bed that explodes |
| `PlayerDeepSleepEvent` | The read of `sleepCounter` in `Player#tick`, when it reaches 100; a value handler, 0 B without a listener |
| `PlayerStartSpectatingEntityEvent`, `PlayerStopSpectatingEntityEvent` | Around `ServerPlayer#setCamera`; a refusal leaves the camera and sends nothing |
| `PlayerConnectionCloseEvent` | After `onDisconnect` in `Connection#handleDisconnection`: configuration, play, and a login past authentication |
| `PlayerRecipeDiscoverEvent` | The `isSpecial` test of `ServerRecipeBook#addRecipes` |

- **The appendix is wrong about three sites.** NeoForge has no reset in `LivingEntity#actuallyHurt` (Paper's own change), explodes a bed before any sleep is tried, and drops a lost respawn point without calling `setRespawnPosition`.
- **The respawn copy is not a change.** NeoForge builds a new player object and copies the point to it; `copyRespawnPosition` asks nobody.
- **Order with mods.** A mod that cancels NeoForge's `PlayerSetSpawnEvent` or `AttackEntityEvent`, or takes the click with `onLeftClickEntity`, wins: the plugins are not asked.
- **Test pack, jars scanned only:** Sophisticated Backpacks listens to NeoForge's `PlayerSetSpawnEvent` and can cancel it (sleeping bag); Twilight Forest, and the Infiniverse library inside Ars Nouveau, call `setRespawnPosition` (cause `UNKNOWN`). Tombstone only reads the point; Waystones does neither. Nothing was run with them.
- **What a handler does to the player at a respawn stays,** in `PlayerRespawnEvent` and in the event of a lost point, which is asked before the new player is built. The handlers see the old player. Where the game copies the inventory (End return, `keepInventory`, spectator) their edits stay in it. Where it does not, they are taken out again before `restoreFrom`, so the game and the mods find what they would find without plugins, and only what the handlers gained, counted by item, is given to the new player after NeoForge's `PlayerRespawnEvent` (`RespawnChanges`). Replaying an edit over what a mod had meanwhile moved or changed duplicated it. Experience, health, food and effects follow `restoreFrom`, which matches what Paper's `reset` leaves. A respawn point set inside that handler is kept only when the event is cancelled: otherwise the event's own location is written over it, as on Paper.
- A handler of `PlayerStopUsingItemEvent` that kicks the player does not stop the release: see ADR-009 amendment I.

Where Eris differs from Paper:

- A refused spawn point still plays the anchor's sound and is still counted by `/spawnpoint`: NeoForge's method answers nothing (the same as a mod's refusal).
- The cooldown event is raised for the direct target of a melee hit only; Paper raises it for every entity a player damages, sweep victims and the player's projectiles included.
- `PlayerStopUsingItemEvent` carries a copy of the item.
- An exploding bed raises no `PlayerBedEnterEvent` before the fail event. A mod's bed that does not go through `BedBlock#useWithoutItem` raises neither bed fail event.
- A connection inside the process has the loopback address. As on Paper, nothing is raised for a status ping or a login that closes before authentication.
- For a target of several parts, `PrePlayerAttackEntityEvent` names the parent; Paper names the part that was hit.
- `Player#setSpectatorTarget` is still not implemented.

## Track I2 as implemented

The seven events fire; no change to `bridge-api`. Sites read with `javap` in the Paper 1.21.1 build 133 jar and in the NeoForge 21.1.268 sources, compared by `WearDifferentialTest`, counts and damage in `WearGameTests`.

| Event | Site in Eris |
|---|---|
| `PlayerItemDamageEvent`, `EntityDamageItemEvent` | The result of `processDurabilityChange` in `ItemStack#hurtAndBreak`: after `IItemExtension#damageItem`, the creative check and Unbreaking, as Paper's place after Unbreaking |
| `PlayerItemBreakEvent` | Before the `shrink` of the same method |
| `PlayerItemCooldownEvent` | `ItemCooldowns#addCooldown` of a player's cooldowns |
| `PlayerShieldDisableEvent` | The `disableShield()` call of `Player#blockUsingShield`, where the attacker is known |
| `PlayerRiptideEvent` | The `push` of `TridentItem#releaseUsing` |
| `EntityResurrectEvent` | NeoForge's `onLivingUseTotem` for a totem; the end of `checkTotemDeathProtection` for a death without one |

- **One totem.** The question comes before the totem is consumed. Paper asks once: after a refusal the other hand is not looked at, and NeoForge's `LivingUseTotemEvent` is not raised for it. A totem a mod refused is not asked about, and with every totem refused by mods no event is raised at all. A lifted death without a totem revives as a totem does, without statistic, criterion or game event.
- **Items.** A refused damage never breaks the item; an edited one may. A handler that emptied or replaced the item leaves nothing to damage (Paper's `setType` would damage the new type).
- **Client.** As on Paper the inventory is sent again after a refused or edited damage. A refused cooldown also sends the client the ticks left of the older one, or 0, because the client starts some cooldowns itself (Paper sends nothing).
- **A player who leaves.** These hooks have no guard of their own for a player who is kicked or quitting: wear and resurrect events are raised during a quit, as on Paper, and damage or death from a quit handler takes its normal course. A kick from a handler removes the player after the action (ADR-009, amendment I); `WearKickGameTests` follows the items through the save, a new join and a respawn.
- **Machine players** are not asked about (ADR-016); mobs are, through `EntityDamageItemEvent` and `EntityResurrectEvent`.
- **Cost:** without a listener each Mixin reads one static field; `ItemStack#hurtAndBreak` allocates 536 B a call both with and without `ItemStackWearMixin`, and 856 B with an empty listener (`NoPluginAllocationGameTests#wearAllocatesNothingExtra`).

Where Eris differs from Paper:

- A mod item that takes its damage itself is asked only about what reaches the game's code, and `originalDamage` is that figure.
- A trident or ender pearl that a handler broke, emptied or took out of the inventory is not thrown (an emptied one would fly with an empty stack, a moved one would stay beside the thrown one). A pearl is then not consumed either. A cooldown handler that puts the same item in the same number back into the hand, to edit it, does not stop the throw: the pearl is used up from that stack.
- A thrown trident wears before it is launched here, so `PlayerItemDamageEvent` is raised for a throw that is then refused (the durability is restored). Paper raises it only after a successful throw.
- `PlayerItemBreakEvent#getBrokenItem` is a copy (the contract carries a snapshot).
- The cooldown of a disabled shield goes to the item in use, as NeoForge does for a mod's shield; Paper always gives it to `SHIELD`.
- A mod that saves an entity by its own injection (the chorus totem of Artifacts 13.2.5, read) raises no `EntityResurrectEvent`.

## Track I4 as implemented

The seven events fire; no change to `bridge-api`. Sites read with `javap` in the Paper 1.21.1 build 133 jar and in the NeoForge 21.1.268 sources (a scan of the jar finds no site outside the appendix), compared by `ItemUseDifferentialTest`, item counts in `ItemUseGameTests`.

| Event | Site in Eris |
|---|---|
| `PlayerBucketEntityEvent`, `PlayerBucketFishEvent` | The `saveToBucketTag` of `Bucketable#bucketMobPickup`, before `createFilledResult`; the pickup sound waits for the answer |
| `PlayerHarvestBlockEvent` | The `popResource` of `CaveVines#use` and of `SweetBerryBushBlock#useWithoutItem` |
| `PlayerShearBlockEvent` | The shears test of `PumpkinBlock#useItemOn` and `BeehiveBlock#useItemOn` |
| `PlayerNameEntityEvent` | The `isAlive` test of `NameTagItem#interactLivingEntity` |
| `EntityPlaceEvent` | Before the entity joins in `ArmorStandItem`, `BoatItem`, `EndCrystalItem` and `MinecartItem` |
| `EntityDropItemEvent` | The `addFreshEntity` of `Entity#spawnAtLocation`, `BehaviorUtils#throwItem`, `Cat$CatRelaxOnOwnerGoal#giveMorningGift`, `Sniffer#dropSeed`, `LivingEntity#createWitherRose` and `ItemUtils#onContainerDestroyed` |

- **Death drops** are collected by `captureDrops` before `spawnAtLocation` adds anything, so they are not asked about.
- **A refusal keeps one side.** A bucket keeps the water bucket and the entity; a placement and a name tag keep the item; a refused harvest or shear leaves the block, the tool and its durability.
- **A handler that changes what was asked about refuses it:** the entity removed, the block changed, the stack in the hand replaced or its count changed, the player gone.
- **A refused name tag is offered twice** by the game (`Mob#interact`, then `Player#interactOn`), so a handler can be asked twice, as on Paper. A tag a handler took out of the hand is refused the second time without asking. In creative the second offer is a copy, so there the handler is asked again; nothing is consumed.
- **A handler that kills** the player (or one who really left) refuses the action, and the use answers `CONSUME` instead of Paper's `FAIL`, `PASS` or `SKIP_DEFAULT_BLOCK_INTERACTION`: `ServerPlayerGameMode` would go on to use the held stack after the inventory was saved or dropped. A refused harvest already answers `SUCCESS`.
- **Eris's own give-back** of a player's stack (`ItemUseMixinSupport#dropUnasked`) asks nobody: a refusal would lose it.
- **Promotion.** Nothing is asked inside a chunk promotion (`ChunkPromotionHookGameTests`). That includes the older `PlayerInteractEntityEvent` hook (`ErisGameplayHooks#fireEntityInteract`), which hung the server when a mod had a player use an entity there.
- **Performance:** without a listener each site reads one volatile field. The drop condition, the only site not tied to a player's use, allocates 0 B (`NoPluginAllocationGameTests#entityDropHookAllocatesNothingWithoutPlugins`).

Where Eris differs from Paper:

- A refused drop still answers the item entity to the caller of `spawnAtLocation`, outside the world; Paper answers null. The dropper's stack is gone in both.
- A mod that calls `spawnAtLocation` is asked about too, and one that captures an entity's drops for itself is not.
- A bucket edited to nothing refuses the catch.
- A drop made while 8 drop events are already on the stack is not asked about.
- A machine player raises none of these (ADR-016), except `EntityDropItemEvent` for an item it drops itself as an entity. Item frames and paintings override the drop and raise no `EntityDropItemEvent`, as on Paper.
- **Not covered:** `EntityChangeBlockEvent` when a player picks glow berries from cave vines; Paper asks it before `PlayerHarvestBlockEvent`.
- **Not compared with Paper:** the drops of villagers, cats, sniffers, wither roses and destroyed containers.
- **Not covered:** a mod's own bucket, shears site, placement or drop that does not go through the methods above.

## Track I3 as implemented

The five events fire; no change to `bridge-api`. Sites read with `javap` in the Paper 1.21.1 build 133 jar and in the NeoForge 21.1.268 sources, compared by `ShotDifferentialTest`, ammunition counts in `ShotGameTests`.

| Event | Site in Eris |
|---|---|
| `PlayerLaunchProjectileEvent` | Inside the ADR-065 refusal wraps of `addFreshEntity`: the thrown items' `use` (not the eye of ender, as on Paper), `FireworkRocketItem#useOn`, `TridentItem#releaseUsing`. Before `ProjectileLaunchEvent`; a refusal takes the existing refusal branch, so there is one refusal and one correction of the client |
| `PlayerElytraBoostEvent` | The same wrap in `FireworkRocketItem#use`; the boost raises no launch event |
| `PlayerReadyArrowEvent` | `Player#getProjectile`: both of its predicates, and the stack NeoForge's `LivingGetProjectileEvent` answers when it is another one. Not the creative fallback arrow |
| `EntityLoadCrossbowEvent` | The `tryLoadProjectiles` call of `CrossbowItem#releaseUsing`, players and mobs, before any arrow is looked up. "Do not consume" makes `ProjectileWeaponItem#draw` take an intangible copy |
| `ArrowBodyCountChangeEvent` | The argument of `LivingEntity#setArrowCount`; with `reset`, NeoForge's `PlayerEvent.Clone` after a death, which applies the answer to the new body |

- **Ammunition.** A cancel and "do not consume" each leave the stack as it was and send a real player the inventory again; an accepted launch uses what the game uses, nothing in creative. The lookup of an arrow only reads: mods may call it as often as they like, and a lookup made from inside the handler is not asked about.
- **A handler that takes away what was asked about refuses it:** the projectile removed; the thrower dead or removed (the click is then consumed, nothing is spawned or used and no further question is asked); the item to be used up no longer in that hand; the crossbow gone or already charged; the weapon emptied or out of the hand it was in when the lookup of an arrow began; the chosen arrow moved. A trident is asked about before its durability is taken, and durability a handler writes stays.
- **Kicks.** A kick is not a cancel: with the removal of ADR-009 amendment I the launch completes and the player is removed afterwards. `hasDisconnected` only ever refuses a launch or a shot, since it is also true while a quit is being handled.
- **Cooldowns.** A refused pearl or wind charge loses the game's cooldown, not one a handler set. A thrown trident carries the stack as the handler left it.
- **Kept trident.** The throw takes neither durability nor the trident, and the thrown one cannot be picked up; a saved mark keeps Loyalty from giving it back as a second one.
- **Machine players** are asked about none of it (ADR-016). Nothing is asked inside a chunk promotion.
- **Cost** without a listener: each site reads one volatile field; the arrow lookup and the arrow count allocate nothing (`NoPluginAllocationGameTests#shotHooksAllocateNothingWithoutPlugins`).

Where Eris differs from Paper:

- A kept trident (`setShouldConsume(false)`) can be picked up on Paper, which then leaves the thrower with two.
- A handler that moves the thrown stack refuses the launch; Paper throws anyway.
- A refused throw is still heard: the game plays the sound before it adds the projectile.
- A cooldown a handler sets during an accepted pearl throw stays; Paper writes the pearl's own 20 ticks over it.
- The fishing rod and a riptide throw raise no launch event, on Paper too: Paper has no such site in `FishingRodItem`, and a riptide throws no projectile.
- A trident loses durability before the event and gets it back on a refusal or a keep; Paper takes it afterwards, so `PlayerItemDamageEvent` comes in the other order.
- `PlayerReadyArrowEvent` comes once per lookup and per stack tested; how often the game and mods look differs. A weapon of a mod that searches the inventory itself asks nobody.
- Only what uses the game's methods above is asked: a mod's throwable, crossbow or quiver with its own code is not.

**Gaps for `eris-architect`:** `LivingEntity#getArrowsInBody` and `setArrowsInBody` stay unsupported (nothing on `LivingEntityBridge` carries the count), so a handler reads it only from the event. `getItemMeta()` of a crossbow is not a `CrossbowMeta` (seen in the differential), so a handler of the load event cannot read the charged projectiles; the differential counts them by shooting.

## Track I6 as implemented

The six events fire; no change to `bridge-api`. Sites read with `javap` in the Paper 1.21.1 build 133 jar and in the NeoForge 21.1.268 sources; compared by `TradeStationDifferentialTest`, item, use and level counts in `PurchaseGameTests` and `StationChoiceGameTests`.

| Event | Site in Eris |
|---|---|
| `PlayerTradeEvent`, `PlayerPurchaseEvent` | `MerchantResultSlot#remove` (click, drop, bundle), the `mayPickup` call of `doClick` for a number or offhand key into an empty slot, and the `moveItemStackTo` of `MerchantMenu#quickMoveStack` when the result has room; `onTake` pays what was answered |
| `AnvilDamagedEvent` | `AnvilBlock#damage` in the block lambda of `AnvilMenu#onTake`, after the game's own roll |
| `PlayerStonecutterRecipeSelectEvent`, `PlayerLoomPatternSelectEvent` | `clickMenuButton`, before the index is set |
| `PlayerChangeBeaconEffectEvent` | `BeaconMenu#updateEffects`, before the payment is taken |

- **One question per trade.** A shift-click asks again for each trade, as Paper does (its `onTake` inside the `while` of `doClick`). `Slot#mayPickup` never asks.
- **Payment and result.** The question comes before the slot gives anything. Afterwards the menu, the player, the villager, the result, the cursor, the target slot and the offer are looked at again, and the payments must pay the offer; else nothing moves and the window is resent.
- **Counting.** `setIncreaseTradeUses(false)` skips `MerchantOffer#increaseUses` of the offer being taken, on any merchant; `setRewardExp(false)` skips `rewardTradeXp` of a villager or wandering trader, so no experience and no villager experience, as Paper. `TradeWithVillagerEvent` and the advancement trigger run either way.
- **Replaced trade.** An untouched trade is the merchant's own offer. A replaced one is a new offer: it is paid and counted, the result handed out is still the one shown, and the merchant's uses do not move (as Paper).
- **Anvil result into a bundle.** The event is raised while the bundle takes the result; where a handler closes or replaces the window there, the result goes to the player's inventory. Paper loses it.
- **Anvil.** Levels and inputs are taken first. A cancel leaves the block and plays no sound. A block the handler changed, and a player the handler killed, leave the anvil alone. A kick is not a cancel (ADR-009): the use goes on.
- **Cost:** without a listener each Mixin reads one static field; no payload is built.
- **Test pack (by reading the jars, not run).** No mod has a Mixin or subclass on `MerchantMenu` or `MerchantResultSlot`. Easy Villagers: its trader block opens the vanilla menu for a villager that is in no level, so it is asked; its auto trader takes offers itself, opens no menu and is not asked. Anvil menus of Mekanism, FTB Essentials, Occultism and Sophisticated Backpacks are subclasses and are not asked. AE2 (`AnvilMenu#createResult`), Deeper and Darker (`stillValid`) and Moonlight (`LoomMenu#quickMoveStack`) mix into other methods than these hooks. Supplementaries' red merchant is a mod's `AbstractVillager`; Tombstone has a `MerchantOffer` subclass, which stays the offer unless a plugin replaces it.

Where Eris differs from Paper:

- A replaced trade the payments do not pay is a refusal (Paper hands out the result for free).
- A handler that closes the window refuses the trade; Paper gives the result free, with the payment back.
- `PlayerPurchaseEvent` is raised for every merchant that is no `AbstractVillager` and uses the vanilla menu (a mod's); Paper raises it only for a plugin's own merchant. Its `setRewardExp` cannot take away a mod merchant's own reward.
- A take that no player click makes (a mod calling `onTake` directly) is not asked; machine players are not asked.
- A handler that closes the window, removes the villager, kills the player, moves something onto the cursor or the target slot, uses up the stock, or changes the payments so that another offer is active, refuses the trade. Any `setItem` on a payment slot refuses it, also a refill with the same item: the game computes the result anew.
- A stonecutter or loom key the menu does not offer leaves the player's pick (Paper's loom applies it anyway); the window is resent. A cancelled stonecutter pick leaves the old index (Paper sets the new one).
- A stonecutter recipe of a mod's own type is shown as a `StonecuttingRecipe` with its key, result and the input in the window.
- The beacon's secondary effect is shown as the client sent it; Paper first drops an impossible one.
- Anvils, stonecutters, looms, beacons and merchant menus of mods, subclasses of the vanilla ones included, are not asked.

## Track G1 as implemented

The platform side of the mob views: `slime()`, `sheep()`, `shulker()`, `piglin()`, `enderDragon()`, `carriedInventory()`, `arrowsInBody()` and `setArrowsInBody`.

- `EntityTraits` decides each view by game class; `InventoryCarrier` is the interface, so a mod mob that implements it is covered.
- Reads go through `handle()` and answer for a removed entity; writes go through `writable()`. The carried inventory is the exception: it reads through `live()`, so a mob that is gone shows and takes nothing.
- `carriedInventory()` is the raw `SimpleContainer` of the live mob, keyed by the mob's UUID. `set`, and a live stack that changes its item, throw for a dead mob. `PlayerBridge#open` refuses it.
- `setArrowsInBody(n, false)` writes the synced value past `setArrowCount`.
- Accessors only, nothing injected: `LivingEntityAccess` (arrow count), `AbstractPiglinAccess`, `PiglinAccess`, `ShulkerAccess`, `EndDragonFightAccess`. No cost without plugins.
- The dragon's phase is the Bukkit name at the game's phase id; the hover phase is `HOVER` (which the neutral value of the binding uses too).
- `isSaddled` answers for a pig and a strider only, also once removed. It is not the game's `Saddleable`, which a horse is too.
- Not here: slime wander (piece G9).

## Track E2 as implemented

The eight events fire; no change to `bridge-api`. Sites read with `javap` in the Paper 1.21.1 build 133 jar and in the NeoForge 21.1.268 sources, compared by `MobMovementDifferentialTest`, checks in `MobMovementGameTests`. The pack has no elytra mod: `TestModGlider`, an item that glides through NeoForge's `canElytraFly` and `elytraFlightTick`, stands in for the accepted "Curios elytra". The platform hooks are in `ErisMobMovementHooks`, behind the delegator `ErisMobHooks` that the other `MobHooks` tracks extend.

| Event | Site in Eris |
|---|---|
| `EntityToggleGlideEvent` | The flag write of `LivingEntity#updateFallFlying` and `#travel` and of `Player#travel`; `Player#startFallFlying` and `#stopFallFlying` |
| `EntityToggleSwimEvent` | The flag write of `Entity#setSwimming`, living entities only |
| `EntityPoseChangeEvent` | The data write of `Entity#setPose`. A game pose without a Bukkit constant raises nothing |
| `HorseJumpEvent` | `AbstractHorse#handleStartJump` (camels override it and raise none, as on Paper) |
| `CreeperIgniteEvent` | The flag write of `Creeper#ignite` |
| `PigZombieAngerEvent` | The anger time write of `ZombifiedPiglin#startPersistentAngerTimer` |
| `EndermanAttackPlayerEvent` | The last return of `EnderMan#isLookingAtMe`, starting cancelled when the game would not take the look |
| `EndermanEscapeEvent` | `EnderMan#customServerAiStep` (`RUNAWAY`), the teleport tries of `#hurt` (`INDIRECT`, one question), the tick of the look goal (`STARE`). Paper has no site for the other two reasons |

- **Glide.** The question is about the value the game and the mods computed, so NeoForge's `canElytraFly` decides first and nobody is made to glide. A refused write is skipped: nothing is sent to the client. A refused start sets and clears the flag, as Paper, to correct the client. A refused stop is asked again each tick the game still wants it, as on Paper.
- **Iterations.** The goal that looks for a staring player asks inside a walk of the level's player list, so while a plugin listens it walks a copy, and takes no player who left the level: a handler that sent one to another world stopped the server otherwise. No other question of this track is asked inside a walk of a live list: entities tick over a list that is copied when changed, passengers are an immutable list, the piglins that alert or refresh each other are collected first, and no event changes the goals of a mob.
- **Anger.** A refusal forgets the target and stops the retaliation goal, as Paper, so it is not asked every tick; a neighbour that is still angry may alert the piglin again, which asks again (only a group refused as a whole is tested). `PigZombieAngerEvent` has no target setter: only the new anger is writable.
- **Cost** without a listener: the three per tick sites read one volatile field and wrap only the write; with a listener and no change they compare a flag or the pose. Neither allocates (`NoPluginAllocationGameTests#movementStateHooksAllocateNothing`).
- **Promotion.** Nothing is asked inside a chunk promotion, nor for an entity that is not in its level yet (`ChunkPromotionHookGameTests`).

Where Eris differs from Paper:

- A refused ignition by hand wears and consumes nothing (rule 1); Paper wears the flint and steel and uses up the fire charge. A lit creeper that is loaded is not asked about.
- A client that could not start a glide and does not glide raises nothing (Paper raises `false`).
- A mod that sets the gliding flag again every tick after the game cleared it makes the event repeat while a plugin listens.
- Swim, pose and the other events are not raised for an entity outside its level (Paper raises the pose of a new entity that is not generated by worldgen).
- `EndermanAttackPlayerEvent` is not asked after a mod's `EnderManAngerEvent` refusal or an ender mask (Paper raises it cancelled for a carved pumpkin), nor for machine players (ADR-016).
- `Entity#getPose` and `Creeper#setIgnited` are not implemented; `isIgnited` answers `false`, and `getIgniter` throws.

## Track E1 as implemented

The nine events fire; no change to `bridge-api`. Sites read with `javap` in the Paper 1.21.1 build 133 jar and in the NeoForge 21.1.268 sources; item, child, experience and bee counts in `AnimalGameTests`, compared by `AnimalDifferentialTest`.

| Event | Site in Eris |
|---|---|
| `EntityEnterLoveModeEvent` | `Animal#setInLove`; for a feeding, before the food is used: `Animal#mobInteract`, `Panda#mobInteract`, and the condition of the love branch of `handleEating` of horses, llamas and camels |
| `EntityBreedEvent` | Before `finalizeSpawnChildFromBreeding` in `Animal#spawnChildFromBreeding`, `FoxBreedGoal#breed`, and the child made by `VillagerMakeLove#breed`. After NeoForge's `BabyEntitySpawnEvent` |
| `EntityFertilizeEggEvent` | `Frog` and `Sniffer#spawnChildFromBreeding`, `TurtleBreedGoal#breed` |
| `EntityDyeEvent`, `SheepDyeWoolEvent` | `Cat` and `Wolf#mobInteract`, `DyeItem#interactLivingEntity`. The wool event extends the other and shares its listeners, so one event object |
| `SheepRegrowWoolEvent` | `Sheep#ate` |
| `EntityToggleSitEvent` | `setInSittingPose`, `Fox#setSitting`, `Panda#sit` on every call, as Paper; the camel's three methods on a change. Not while saved data is read, and not for an entity that is in no level |
| `TameableDeathMessageEvent` | The message to the owner in `TamableAnimal#die` |
| `EntityEnterBlockEvent` | `BeehiveBlockEntity#addOccupant` |

- **Refusals cost nothing.** Food and dye stay in the hand and the client is sent its inventory. A refused birth leaves the parents in love, as on Paper; a refused clutch ends their love, as on Paper. A refused bee stays in the world and stays out for 400 ticks.
- **Experience** of a birth is the event's; 0 gives no orb.
- **A handler that removes the child** refuses the birth like a cancel (Paper resets the parents and drops the experience). One that removes a parent does not: the child is born and the experience dropped.
- **Spawn refused afterwards.** A cancelled `CreatureSpawnEvent` after an accepted birth leaves the parents on cooldown and the experience dropped, as on Paper.
- **A kick is not a cancel** (ADR-009): the feeding or dyeing completes. A handler that kills the player refuses it.
- **Machine players** are asked about neither love nor dye (ADR-040).
- **Spawn reason.** A bred child now says `BREEDING`.
- **Mods.** NeoForge's event is posted first and a mod's cancel asks nothing. The child is the one the mod left.
- **Cost** without a listener: each site reads one volatile field.

## Piece G3 as implemented

`ExperienceOrb#getExperience`, `setExperience`, `getCount`, `setCount` and `Player#getExpCooldown`, `setExpCooldown` answer; compared by `ExperienceDifferentialTest`.

- The orb view reads a removed orb and writes only a live one. A value below 0 is taken as 0 and a count below 1 as 1: the game removes an orb at exactly 0.
- **A large value over a save.** The game writes `Value` as a short. Only an orb a plugin wrote also writes `ErisValue`, and only above 32767, with `Value` then 32767; on load it counts only while `Value` still is 32767, so `/data merge` wins. A merge carries the mark over. An orb no plugin wrote saves exactly as on NeoForge, and a value a mod or a command set is cut as before. A Paper world's integer `Value` is read as NeoForge reads it.
- **Cooldown.** The platform asks `PlayerExpCooldownChangeEvent` with reason `PLUGIN` once and writes the answer, never below 0; without a listener it writes the ticks given.
- **Merge.** An orb pair with different values, one of them written by a plugin (a handler of the merge event included), is not merged: the count of one would be paid with the value of the other. Paper merges it. Pairs a mod merges unequal are left alone.

## Piece G5 as implemented

A recipe of `PlayerPurchaseEvent` or `PlayerTradeEvent` changed in place changes the merchant's own offer, as on Paper, and `setTrade` with another object replaces the trade of that purchase, also with equal values; a handler may do both. Compared by the `edit-` cases of `TradeStationDifferentialTest`.

- The offer stays the same object (`MerchantOfferAccess`, accessors only), and only the fields the handler changed are written, so a use counted meanwhile is not undone.
- Uses, limits, experience, prices and demand are written right after the event, also when the purchase is cancelled or refused. The ingredients are written only where the purchase takes the merchant's own offer, and put back when the payments do not pay them; an unchanged ingredient keeps its cost object, a mod's test included. The result cannot be written.
- After a refusal with an edit the window's result is computed again, so that no result stays that the payments no longer cover.

Where Eris differs from Paper:

- An edit that leaves the offer out of stock (`setUses` up to the limit) refuses this purchase, as a handler using up the stock already did. Paper makes the trade.
- An edited price the payments do not pay is a refusal with the ingredients unchanged.

## Piece G4 as implemented

`InventoryCloseEvent#getReason` answers `PLAYER`, `CANT_USE`, `OPEN_NEW`, `DEATH`, `DISCONNECT`, `PLUGIN` and `TELEPORT` from the sites of the table above, and `UNKNOWN` for every other close. A plugin may give any reason to `closeInventory(Reason)`. Compared by the `reason` cases of `DeathCloseDifferentialTest`, all equal but two, read with `javap` from Paper 1.21.1 build 133:

- **A chest removed under a plugin's window.** `CraftHumanEntity#openInventory` sets `AbstractContainerMenu#checkReachable` to false on the menu it opened, so `stillValid` answers true and Paper does not close it. Eris opens a plain menu over the container and keeps the game's test: the next tick closes it as `CANT_USE`. Copying Paper would leave a window over a block entity that is gone or unloaded, where what a player puts in is lost and what it shows may already be saved. Paper closes the viewers of an unloading chunk itself (`ServerLevel#unload`, reason `UNLOADED`); Eris relies on the test.
- **A dropped client.** Paper's `ServerPlayer#isImmobile` also answers true once the connection is disconnected, and `ServerPlayer#tick` closes an immobile player's menu as `CANT_USE`. So Paper says `CANT_USE` or, when `PlayerList#remove` comes first, `DISCONNECT`. Eris says `DISCONNECT`.

- **The note.** One server-thread slot in `InventoryMixinSupport`, naming the player, set around one close call and restored when it returns or throws. `ServerPlayerCloseMixin` takes it before anything else, so a close made by a handler has its own note or none, and a deferred close carries the reason it was built with. Without a close listener the sites call the game as before.
- **Teleport.** `Player#teleport` of a plugin closes an open window, never the own screen, after `PlayerTeleportEvent` accepted it and before the move, whether or not a plugin listens for the close. `RETAIN_OPEN_INVENTORY` keeps it within the same world; on the way to another world the game's own change of dimension closes it (`Player#remove`, reason `UNKNOWN`). A move the platform then refuses (a plugin or a mod refused the dismount, a mod vetoed the dimension travel, the close handler killed or removed the player) leaves the window closed. A menu that throws while it is removed is dropped and the teleport goes on, as at a death or a logout. Teleports of the game and of mods close nothing they did not close before.
- **Teleport inside `InventoryOpenEvent`.** The window being opened stays, as on Paper, which asks before it is open. To another world the change of dimension still closes it. A handler that has already closed the window and cancels raises no second close.
