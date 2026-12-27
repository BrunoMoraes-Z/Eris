# platform (Minecraft 1.21.1, NeoForge 21.1.268)

The part of Eris that runs inside the game, loaded by FML next to the user's mods. Package
`dev.brms.eris.mc1211.platform`. Only this module imports Minecraft and NeoForge classes; it never
references a Paper class (the plugin layer is reached through `PluginBinding`, ADR-007).

An Eris server without plugins must be indistinguishable from official NeoForge, in logs and in
tick cost: with no jar in `plugins/` the platform logs one line at common setup, registers
`/eris`, and does one directory check at `ServerAboutToStart`.

## Contents

| Class | Role |
|---|---|
| `ErisPlatform` | `@Mod` entry point: `/eris` registration, lifecycle listeners |
| `PluginService` | Plugin lifecycle: layer extraction, `ServiceLoader`, start at `ServerAboutToStart`, stop at `ServerStopping` |
| `ErisCommand` | `/eris version`, `/eris plugins`, `/eris status` |
| `bridge/ErisGameBridge` | `GameBridge` for 1.21.1: players, console, text, commands, ticks, hooks |
| `bridge/PermissionService`, `bridge/McPermissions` | Permission registry, always installed; mods register through `eris-permission-api` (docs/PERMISSION-MODS.md) |
| `mixin/*`, `MixinAudit`, `PlatformHooks` | Mixin policy, proof that Mixins were applied |

## Hook call-site rule

Every hook the platform fires has the same shape, so a server without plugins pays one volatile
read and allocates nothing:

```java
if (hook.hasSubscribers()) {      // one volatile read
    Event event = new Event(...); // allocation only when someone listens
    hook.fire(event);             // never throws: handler failures are logged and isolated
}
```

Never build the event before the check. `SimpleHookPoint` (`bridge-api`) implements both calls.
NeoForge listeners are registered when the bridge is created, which happens only when `plugins/`
holds a jar. `ServerTickEvent.Pre` is registered on the first tick subscription.

## Hybrid events (ADR-008)

| Hook | NeoForge source | Notes |
|---|---|---|
| join | `PlayerLoggedInEvent` | main thread, after the player is in the world |
| quit | `PlayerLoggedOutEvent` | fires before removal from the player list; the bridge wrapper is dropped after the hook |
| chat | `ServerChatEvent`, `EventPriority.LOW`, not received when a mod cancelled it | main thread (`handleChat` goes through `server.execute`); `setCanceled`, and `setMessage` only when the text changed |

## Player movement (ADR-030)

Plugins decide player movement after every mod. Three gates, each a no-op while
`PlatformHooks.MOVE` / `TELEPORT` are off (no plugin subscribed):

| Gate | Where | Decides |
|---|---|---|
| move hook | `@Inject` in `ServerGamePacketListenerImpl#handleMovePlayer`, after the second `absMoveTo` | Paper's `PlayerMoveEvent` threshold (`MoveThreshold`); cancel puts the player back, a changed `to` becomes a PLUGIN teleport |
| G1 | `@WrapMethod` on `ServerGamePacketListenerImpl#teleport(DDDFFSet)` | every same-level move (`/tp`, chorus fruit, mod `teleportTo`, ...) |
| G2 | `@WrapOperation` on the `CommonHooks.onTravelToDimension` call inside `ServerPlayer#changeDimension` (plus `@WrapOperation`, `require = 2`, on its two `connection.teleport` calls) | every cross-level move and the ender pearl, decided after NeoForge's `EntityTravelToDimensionEvent` |

The gates are the outermost wrappers (Mixin priority `MoveMixinPriority.VALUE`; MixinExtras nests a
higher priority further out, verified by `MoveGameTests#gateWrapsOutsideModWrappers`). Exempt:
vanilla corrections (moved wrongly/too quickly, accept-teleport resend), join, respawn, Eris's own
resync and bridge teleports, fake players. The LOW `EntityTeleportEvent` listener only records the
cause for players. The coordination state lives in `MoveSupport` (main thread).

## Plugin messaging (ADR-037)

`Player#sendPluginMessage` and the incoming channels of `Messenger` work as on Paper. NeoForge
decodes an unregistered channel into a `DiscardedPayload` that keeps no bytes, so the platform has
its own `ErisRawPayload`, never registered with NeoForge. A mod wins a channel however it registers
its codec (ADR-037 amendment B): outbound, Eris acts only on its own payload class; inbound, only
where the game would discard the message. It serves PLAY only, a channel a plugin listens on, and
sends only on a channel the client announced in `minecraft:register` and no mod answers for. The
client's brand (`minecraft:brand`) can be listened for, as on Paper.

| Mixin | Target | What it does |
|---|---|---|
| `CustomPayloadCodecMixin` | `CustomPacketPayload$1` | `@WrapWithCondition` on the `writeCap` call of `encode`: an `ErisRawPayload` writes itself; `@ModifyExpressionValue` on the discard fallback of `findCodec`: the raw codec for a free channel |
| `NetworkRegistryMixin` | `NetworkRegistry` | `@WrapWithCondition` on the "No registration" WARN of `getCodec` (`require = 0`), skipped for an id plugins use; tail of `register` records the mod channels; `@ModifyExpressionValue` on the `addAll` and `removeAll` of `onMinecraftRegister` and `onMinecraftUnregister` tracks each client's channels |
| `ServerCommonPacketListenerImplPayloadMixin` | `ServerCommonPacketListenerImpl#handleCustomPayload` | `@ModifyExpressionValue` on the `isModdedPayload` call: a raw payload is queued to the server thread and does not reach NeoForge's modded branch, which would disconnect the player; the brand is observed |

Register events come from one place, `PluginChannels#reconcile`, on the server thread after the
join: at most 128 per run, and a register and unregister of one channel between two runs cancel out
(Paper fires both). Eris adds no channel limit of its own: NeoForge's `maxAdhocChannelLimit` is the
bound. An inbound message over 32767 bytes is dropped with one WARN per player and channel, never a
disconnect. `PlatformHooks.MESSAGING` is on only while plugins run; without plugins the hooks return
on that read, or on a type test for the encode, and add no allocation
(`NoPluginAllocationGameTests`).

## Hoppers (ADR-039)

`InventoryHooks#moveItem` and `#pickupItem`, decided at the action site. Each switch of
`HopperMixinSupport` is on only while a plugin listens.

| Mixin | Target | What it asks about |
|---|---|---|
| `VanillaInventoryCodeHooksMixin` | `insertStack`, `lambda$extractHook$0` | pushes into and pulls from an item handler |
| `HopperBlockEntityMixin` | `tryMoveInItem`, `suckInItems`, `entityInside`, `tryMoveItems` | moves between plain containers; item entities |
| `MinecartHopperMixin` | `suckInItems` | the cart's own search for items beside it |

Eris holds and copies no item: a refusal takes the game's branch for a target that does not take
it. `HopperGameTests` checks conservation every tick over 10 000 questions with random refusals.

## Minecarts (ADR-057 section 8)

`EntityBridge#minecart()` (`McMinecart`) is present for every `AbstractMinecart`. Paper's four
movement settings live in a holder on the cart that only a plugin creates, so without plugins each
hook of `AbstractMinecartMixin` is one null check. NeoForge's rail cap, air speeds and air drag are
never written: mods own them.

| Injection on `AbstractMinecart` | What the setting does |
|---|---|
| `getMaxSpeedWithRail`, `getRailMaxSpeed` | `maxSpeed` scales the rail's limit; the cart's cap still applies |
| `getMaxSpeed` return | `maxSpeed` scales the ground and air limit |
| `applyNaturalSlowdown`, `isVehicle` | `slowWhenEmpty(false)` |
| `comeOffTrack`, first and second `Vec3#scale` | derailed and flying vectors; a mod's air drag wins |

Both vectors, and `EntityBridge#setVelocity`, hold the Y movement within the height of the level:
the block collision scan covers the whole movement. The furnace cart ignores `maxSpeed`. `MinecartGameTests` covers the speeds, both vectors and a cart
that replaces the movement methods.

## Hangings and object damage (ADR-039)

`EntityHooks#hangingPlace`, `#hangingBreak` and `#objectDamage`, decided at the action site. Each
switch of `HangingMixinSupport` is on only while a plugin listens.

| Mixin | Target | What it asks about |
|---|---|---|
| `HangingEntityItemMixin` | `useOn` | a real player hanging a painting or a frame |
| `BlockAttachedEntityMixin` | `hurt`, `tick`, `move` | paintings, frames, leash knots and mod subclasses breaking |
| `ItemFrameMixin` | `hurt` | a hit that knocks the item out of a frame |
| `EndCrystalMixin`, `ArmorStandMixin` | `hurt` | damage to a crystal or a stand |

`push` is left as the game has it: nothing in the game calls it on a hanging entity, so only a
mod's own call breaks one without an event.

## Vehicles (ADR-062)

| Mixin | Target | What it asks about |
|---|---|---|
| `VehicleEntityMixin` | `hurt` | damage to a boat, a minecart or a mod's vehicle (the amount can be edited), and its break by a hit |
| `BoatMixin` | `checkFallDamage` | a boat breaking because it fell |

A vehicle a handler removes, or sends to another dimension, is treated as refused: the game would
otherwise drop it, and a container's contents, a second time. A mod vehicle that replaces `hurt`
or `destroy` without calling the game's own fires nothing for what it does itself.

## Projectiles (ADR-065)

`EntityHooks#projectiles()`. Each switch of `ProjectileMixinSupport` is on only while a plugin
listens to its hook.

| Mixin | Target | What it asks about |
|---|---|---|
| `ProjectileImpactEventMixin`, `ProjectileHitMixin`, `AbstractArrowHitMixin` | `EventHooks#onProjectileImpact`, `Projectile#onHitBlock`, the arrow's ignore list | a hit; a refused block hit only skips the block's reaction |
| `ProjectileWeaponRefusalMixin`, `AbstractSkeletonShotMixin`, `IllusionerShotMixin` | `shoot`, `performRangedAttack` | a shot of a bow or crossbow |
| `ThrownPotionMixin` | `onHit`, `applySplash`, `makeAreaOfEffectCloud` | splash and lingering potions |

Gaps: a mod bow that overrides `shoot` or adds its own arrow fires only the launch event; a water
bottle fires no splash.

## Portals (ADR-064)

`WorldHooks#portals()`. `PortalMixinSupport` is on while a plugin listens to travel or creation.

| Mixin | Target | What it asks about |
|---|---|---|
| `NetherPortalBlockMixin`, `PortalForcerMixin` | `getPortalDestination`, `createPortal` | nether travel; the portal built on the other side |
| `EndPortalBlockMixin` | `getPortalDestination` | the End platform and End travel |
| `PortalFireEventMixin` | `EventHooks#onTrySpawnPortal` | a frame lit by fire |
| `EntityPortalMixin` | `Entity#handlePortal` | a mod's portal to another dimension; notes the cause of the teleport that follows any portal |

## Entities that change blocks (ADR-045)

`EntityHooks#entityWorld()`: `changeBlock`, `useBlock` and `formBlock`, decided at the action site.
Each switch of `EntityWorldMixinSupport` is on only while a plugin listens; a `FakePlayer` never
reaches one. Mobs, farmland and turtle eggs only so far; projectiles, falling blocks and boats are
ADR-045 M2.

| Mixin | Target | What it asks about |
|---|---|---|
| `EntityDestroyBlockMixin` | return of `EventHooks#onEntityDestroyBlock` | the wither and mod mobs that ask NeoForge |
| `EndermanTakeBlockMixin`, `EndermanLeaveBlockMixin` | the two goals of `EnderMan` | taking and putting down |
| `BreakDoorGoalMixin` | `tick` | a door about to break |
| `FarmlandTrampleMixin` | return of `CommonHooks#onFarmlandTrample` | the use, then the change |
| `RavagerMixin`, `RavagerCropMixin` | `Ravager#aiStep`, `CropBlock#entityInside` | leaves and crops |
| `SilverfishWakeUpMixin`, `SilverfishMergeMixin` | the two goals of `Silverfish` | waking friends and hiding |
| `RabbitRaidGardenMixin`, `EatBlockGoalMixin`, `FoxEatBerriesMixin` | their goals | carrots, grass, berries |
| `HarvestFarmlandMixin` | `tick` | a villager harvesting and planting |
| `TurtleEggMixin`, `RemoveBlockGoalMixin` | `destroyEgg`, `tick` | eggs trampled or stamped away (a use) |
| `SnowGolemMixin`, `WitherRoseMixin` | `aiStep`, `createWitherRose` | snow trail, wither rose |
| `ReplaceDiskMixin`, `ReplaceBlockMixin` | `apply` | frost walker and other enchantment blocks |
## Game mode, food and health (ADR-043)

`PlayerHooks#gameModeChange`, `#foodChange` and `EntityHooks#regainHealth`, decided after every mod
had its say; a change a mod cancelled fires nothing. Each switch of `PlayerStateMixinSupport` is on
only while a plugin listens. Causes come from a one-record note written before the call, which the NeoForge event claims at its
construction.

| Mixin | Target | What it asks about |
|---|---|---|
| `CommonHooksGameModeMixin` | `CommonHooks#onChangeGameType` | a real player's game mode change |
| `GameModeCommandMixin`, `DefaultGameModeCommandMixin`, `ServerGamePacketListenerImplHardcoreMixin` | `setGameMode` calls | the cause only |
| `PlayerFoodMixin`, `CakeBlockMixin`, `SaturationMobEffectMixin` | `FoodData#eat` calls | a meal |
| `FoodDataMixin` | `FoodData#tick` | the point exhaustion takes; the cause `SATIATED` |
| `EventHooksHealMixin` | `EventHooks#onLivingHeal` | every heal of a living entity in the world |
| `PlayerFoodMixin`, `RegenerationMobEffectMixin`, `HealOrHarmMobEffectMixin`, `WitherBossMixin`, `WitherSkullMixin` | `heal` calls | the cause only |

Mods that write `FoodData` or health directly are not covered.

## Item entities (ADR-044)

`EntityHooks#spawn` also carries items (`EntitySpawn#item`); `#itemMerge` and `#itemDespawn` are
decided at the action site. Each switch of `ItemMixinSupport` is on only while a plugin listens.

| Mixin | Target | What it does |
|---|---|---|
| `ItemEntityMixin` | `tryToMerge`, `tick` | asks before two items merge and before one despawns |
| `ServerLevelTravelMixin` | `addDuringTeleport` | notes a traveller, which is no spawn |

After an allowed merge both entities and both stacks are compared again, so a listener that touched
one cannot make items vanish. The spawn hook sees no loaded entity, no traveller between
dimensions, no empty item entity and no item entity that NeoForge replaced with the item's own.
`ItemHookGameTests` counts the items.

`EntityHooks#death` fires once for each death of anything but a real player, with the drops the game is about to add
(`ErisDeathHooks`): `LivingDeathEvent` only records the death, and the event fires from
`LivingDropsMixin` (the result of `CommonHooks#onLivingDrops`, after every `LivingDropsEvent`
listener), or at the end of the tick for a death that drops nothing. Removals and replacements act on
the game's own item entities, and every edited stack is built before any of them changes.
`DeathHookGameTests` counts the items.

`EntityHooks#playerDeath` fires from `LivingDeathMixin` (the result of `CommonHooks#onLivingDeath`,
so no mod can still prevent the death), with the inventory full. `ErisPlayerDeathHook` then brings
the inventory into line with the plugins' answer (`PlayerDeathPlan`, the table of ADR-044 section 4a)
and the game drops it as always; only what the inventory cannot carry is dropped by Eris.
`PlayerDeathGameTests` counts the items in the world, the inventory and a plugin's store.

## Login place, latency and respawn (ADR-067)

`PlayerListLoginMixin` replaces the level local of `placeNewPlayer` when a plugin moves a login to
another world (`ErisLoginPlace`), so the login packet, the game rules, the saved vehicle and
`addNewPlayer` all see the new one. `PlayerBridge#latency` reads the connection and works off the
main thread. `PlayerBridge#respawn` calls `PlayerList#respawn` and assigns the new player to the
connection; `ServerPlayerLifeMixin` delays it while `ServerPlayer#die` runs, and `PlayerListLoginMixin` notes a player that is leaving, for whom it is refused. `LoginPlaceGameTests`
counts the items across a respawn and a relocated login with a saved vehicle.

## A plugin's cancel is final (ADR-031)

A plugin's cancel or deny survives every NeoForge listener that runs after the bridge. The bridge
listener (priority `LOW`) records its verdict in `FinalVerdicts`, a ring of 8 preallocated
identity-keyed slots (main thread only). A `@WrapOperation` on the `IEventBus.post(Event)` call
inside the NeoForge hook method reads it back after every listener ran, re-applies the cancel (or
the `useBlock`/`useItem`/pickup deny, or the emptied explosion list) and sends the client resync of
the ADR table. With no verdict recorded the whole cost is one `int` read (`FinalVerdicts.pending`).

| Mixin | Target | Hook methods |
|---|---|---|
| `FinalVetoCommonHooksMixin` | `CommonHooks` | `fireBlockBreak`, `handleBlockDrops`, `onServerChatSubmittedEvent`, `onEntityIncomingDamage`, `onRightClickBlock`, `onLeftClickBlock`, `onItemRightClick`, `onInteractEntity`, `onInteractEntityAt(Vec3)`, `onPlayerTossEvent` |
| `FinalVetoEventHooksMixin` | `EventHooks` | `onBlockPlace`, `onMultiBlockPlace`, the five non-player teleport hooks, `onPistonMovePre`, `onExplosionDetonate`, `fireItemPickupPre` |
| `FinalVetoEntitySectionMixin` | `PersistentEntitySectionManager#addEntity` | the inline `EntityJoinLevelEvent` post |
| `ServerPlayerGameModeDestroyMixin` | `ServerPlayerGameMode#destroyBlock` | `@ModifyReturnValue` at `RETURN` (`require = 1`, no allocation): tells the bridge a player's break finished, so `BlockDropItemEvent` also fires for a creative or wrong-tool break (ADR-031 Amendment B) |
| `EntityPluginDataMixin` | `Entity#saveWithoutId`, `Entity#load` | `@ModifyReturnValue` and `@Inject` at `TAIL` (`require = 1`, not behind the active check): plugin data under `BukkitValues` (ADR-019) |
| `EntityTrackingOriginMixin` | `ServerLevel$EntityCallbacks#onTrackingStart` | `@Inject` at `TAIL` (`require = 1`, returns at once without plugins): the entity origin, saved as `Paper.Origin` (ADR-051) |

`[plugins.veto]` of `eris.toml` (`VetoSettings`, read once when the plugins start) switches a group
off; movement has no switch. A value a plugin edited is final too (ADR-031 Amendment A): the
bridge listener records it in the preallocated value slots of `FinalVerdicts` only when it differs
from the value the plugin was given, and the same wraps re-apply it before the cancel bits (damage
amount, chat text, explosion blocks, non-player teleport destination, break experience). A mod's
zeroed damage amount keeps its veto and `LivingDamageEvent.Pre` and reduction modifiers keep the
last word on the amount. `[plugins.veto.values]` (`blocks`, `interact`, `entities`, `damage`,
`chat`, `world`, default true) switches each value off independently of the cancel keys. Drop
contents (ADR-031 Amendment B) are covered: a plugin's `BlockDropItemEvent` removals, replaced
stacks and additions survive a later mod, while drops a mod added stay. A plugin `ALLOW` of an
interaction needs no verdict: the game reads `!= FALSE`, so the `interact` value key has no effect
and a mod's explicit deny wins. `setDropItems(false)` keeps the cancel of `BlockDropsEvent` and the
wrap pops the experience (`POP_XP`), as Paper does. Mob target (row 20) has no bridged plugin event, so there is nothing
to wrap. A cancelled item toss gives the stack back to the player when a plugin cancelled it,
whatever the switch says. A mod that fires an event itself, without the hook method, is bridged but
not final.

## Commands

See ARCHITECTURE 8.1 (`RegisterCommandsEvent` timing and dynamic registration).

## Tests

- `./gradlew :versions:mc-1.21.1:platform:runGameTestServer` boots a real server with the `hello`
  and `failing` fixture plugins in `run/gametest/plugins` and checks: plugin states, layer
  isolation, a plugin command through the dispatcher, `/eris plugins`, a joining mock player.
