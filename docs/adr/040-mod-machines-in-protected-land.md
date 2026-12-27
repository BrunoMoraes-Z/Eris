# ADR-040: Mod machines in plugin-protected land, and a command that lists them

- Status: Accepted; the owner approved the implementation. Design by `eris-architect`. Contracts landed; M1, M2 and M2b implemented. The sender and gate of section 6, item 4 (M2d, M2e) were approved by the owner and implemented on 2026-12-27 and, like every machine object plugins see, take effect with M7. The defaults under "Owner questions" were not confirmed one by one
- Date: 2026-12-22, revised 2026-12-26 (a player's own action through a fake player, section 3a; reconciled with `main`; smaller tracks), 2026-12-27 (section 6: an operator's machine keeps his command level, commands of mod blocks are logged; then the sender of a plugin command, formerly Amendment A)
- Supersedes: ADR-016 (its default `SKIP` and its `ActorPolicy` API, which was never built). The bullet "player-driven hooks fire for real players only" of ADR-039 section 7 and its owner question 2 are superseded too; its world-driven rule stays. ADR-043 section 8, ADR-045 section 2, ADR-050, ADR-052 and ADR-062 keep their silence for a `FakePlayer` (section 4)
- Relates to: ADR-008, ADR-014 (permissions), ADR-022 (block hooks), ADR-023 (command names), ADR-028 and ADR-031 (veto and finality), ADR-032 (`eris.toml`), ADR-039 (fire, buckets, hangings), ADR-042 (listener registry)
- Evidence: **[verified]** read in the NeoForge 21.1.268 sources, in the bytecode of the pinned GriefPrevention 16.18.5, WorldGuard 7.0.12 and EssentialsX 2.21.0 jars, in the jars of ATM10 8.8 (468 jars), or, for Ars Nouveau, in the bytecode of `ars_nouveau-1.21.1-5.14.0.jar` of the test pack (SHA-256 equal to `mods.txt`). **[inferred]** follows from that and was not run. **[to verify]** is for the implementer. Behaviour is described, not copied (ADR-011).

## Context

Player-driven hooks skip NeoForge's `FakePlayer`, so GriefPrevention (GP) and WorldGuard (WG) are never asked, and a neighbour's machine at the border breaks and places blocks inside a claim.

The owner decided:

1. A machine that carries its owner's identity acts with that player's rights in the claim (as FTB Chunks does by default).
2. A machine with no known owner is refused in protected land. The claim owner may allow it knowingly.
3. A command lists the fake players of the installed mods.
4. Item pipes stay as they are: they have no actor.
5. A machine that an operator placed may run commands with his permission, and every command run by a mod block is logged. (Decided 2026-12-27. It reverses "a machine gains no rights through commands".)

Reported on 2026-12-26: Ars Nouveau acts through a `FakePlayer` with the caster's UUID. When a player casts, that is his own action and must be judged with his rights.

## Facts

### How mods identify their machines **[verified]**

61 of the 468 jars create a fake player, nested jars included (97 mention the class).

| Mod | UUID | Name | Set by |
|---|---|---|---|
| Create, deployer | the owner's, `9e2faded-cafe-4ec2-c314-dad129ae971d` without one | the owner's last known name, or `Deployer` | placing |
| Create, plough | `9e2faded-eeee-4ec2-c314-dad129ae971d` always | `Plough` | constant |
| Mekanism | the owner's, or a constant. **One object is reused for all machines and changes identity per action** | the owner's name, or `[Mekanism]` | placing |
| AE2 | the owner's, or a constant | `[AE2]` in both cases | placing |
| Just Dire Things | the owner's, or a constant | `[JustDiresFakePlayer]` in both cases | placing |
| Modular Routers, CC: Tweaked, PneumaticCraft drones | the owner's | the owner's name | placing |
| Industrial Foregoing | `d28b7061-fb92-4064-90fb-7e02b95a72a5` always | `[IF]` | constant |
| Immersive Engineering | constant | `[ImmersiveEngineering]` | constant |
| Integrated Tunnels and Integrated Crafting | **the same constant for both** | two names | constant |
| Ender IO farming station | the owner's, or a **random one per machine** | `enderio:farm:<position>` | placing |
| Ars Nouveau, turrets and runes | the UUID of the player who **wrote the spell** into the block, not of who placed it; `7400926d-1007-4e53-880f-b43e67f2bf29` without one | empty, or `Ars_Nouveau` | clicking the block with a spell |
| about 15 mods, among them Actually Additions, Occultism and EvilCraft | NeoForge's `41c82c87-7afb-4024-ba57-13d2c99cae77` | `[Minecraft]` | constant |

Create's deployer does keep an owner field, but `getUUID()` and the profile both answer the owner when there is one, so nothing special is needed for it. No mod read keeps an owner that its fake player hides, except as said for Mekanism.

### A fake player can be the tool of a player who is acting **[verified]**

Ars Nouveau takes a fake player in two ways. `getOrFakePlayer(level, caster)` returns the caster himself when he is a player. `getPlayer(level, uuid)` always returns a fake one: `FakePlayerFactory.get(level, new GameProfile(uuid, ""))`, a plain `FakePlayer` with an empty name.

| Glyph, cast by hand | Who the event names | Today |
|---|---|---|
| Place Block | a fake player with the caster's UUID. The mod posts `EntityPlaceEvent` itself, **before** it takes the item or places anything, then calls `BlockItem#place` without a player, which posts nothing | nobody is asked |
| Cut | a fake player with the caster's UUID; it calls `BlockState#useItemOn` (no event) and `ItemStack#useOn` (place event if a block changes) | nobody is asked |
| Break, Exchange | **two** `BreakEvent`s per block: the caster himself, then a fake player with his UUID and his last known name | the first is asked |
| Redstone, Fell, Smelt, Grow, Ignite, Interact, Light, Rune, Phantom Block, Intangible, Conjure Water, Harvest | the caster himself, in at least one check | asked |
| Animate, Cold Snap, Crush, Evaporate, Freeze, Rotate, Prestidigitation, Wololo | no break or place event in the class | cannot be asked (section 5) |

So the report holds for Place Block and Cut and for the second check of Break and Exchange; most other glyphs already name the real caster. From a turret or a rune the caster is itself a fake player, so there **every** check names one. A sensitive rune is an exception: it uses the real player object of its writer when he is online.

A prism only turns the projectile; the caster and the owner stay.

**The object cannot tell the two cases apart.** `FakePlayerFactory` caches by level and profile, and a turret uses the same profile (UUID, empty name) as a hand-cast Place Block: both get the *same* `FakePlayer` object. Class, name and UUID are equal. Only what is happening around the event differs: the projectile of a player has the real player as its owner, that of a turret has the fake one.

### Can a player give a machine someone else's identity? **[verified]**

Not by typing a name or a UUID: in every mod read, the owner is written when a player places the machine, from that player. But **a machine can be moved with its owner inside it**:

- Mekanism's cardboard box restores the whole block entity and does not call `setPlacedBy`. Its blacklist tag holds no machine, and ATM10 does not change it.
- Create's minecart contraption can be picked up with a wrench by any player (`survivalContraptionPickup = true` in ATM10) and keeps the deployer's `Owner`.
- Anybody who can open a machine outside a claim can also choose what it holds.

So a machine of a player, or of an operator, that stands outside a claim can be taken and used by somebody else. Schematics do not carry the owner.

### What an operator's identity gives a machine **[verified]**

The game asks the operator list by the profile's UUID, so such a machine passes spawn protection and has the operator's level as a command source. It can run commands: a deployer that right-clicks a sign with a command runs it with the machine as the player. No class in ATM10 was found that runs commands in the name of its own fake player. CC: Tweaked's command computer uses no fake player: its source has no entity, a `CommandSource` class of the mod and the mod's own permission level (read in 1.120.2).

### What the plugins do **[verified]**

- **GP** decides by UUID (`claim.checkPermission`), then by permission nodes in the trust list. It sends its message to the player object and keeps an in-memory record per UUID.
  - `/trust [IF]` **does not trust the machine**: text in brackets is a permission node, so it trusts every player who holds the permission `IF`.
  - `/trust <name>` finds online players and the players of the last days, never a machine. `/trust <uuid>` works.
  - If the server has no name for that UUID, GP saves the trust and then fails with a null pointer.
  - A chest placed in unclaimed land by a UUID with no claims and with `griefprevention.createclaims` (default true) **creates a claim** for that UUID.
- **WG** decides by UUID and by group. `/rg addmember <region> <uuid>` works. A name goes to a lookup that includes Mojang's service, so `Plough` could add a real account of that name.
  - **WG lets fake players build everywhere by default** (`regions.fake-player-build-override: true`). It recognises them by `NPC` metadata, by the `[Minecraft]` UUID, and by a name in brackets. That covers `[IF]`, and also every AE2 and Just Dire Things machine whoever owns it.
  - It grants its bypass permission only to a player that is online.
- **EssentialsX** points its record of a UUID at the last `Player` object it was given. A machine with the owner's UUID would replace the online owner in that record, and `/home` would then act on the machine.
- **LuckPerms** replaces the permissions of online players only (ADR-014 Amendment E); an offline owner would have none.

### An existing defect (still on `main`, 2026-12-26)

`ErisGameBridge.wrap`, `ErisObjects.player`, `isOnline`, permissions and metadata are keyed by UUID **[verified]**. A `FakePlayer` that reaches them today, as the attacker in a damage event, as a killer or as a command source, either becomes the online owner's `Player`, or is stored under the owner's UUID. `ownerPlayer` (primed TNT) and `ErisObjects#detached`, both newer than this ADR, have the same flaw: a detached wrapper still answers `isOnline`, permissions and equality by UUID.

### What the other hybrids do **[verified]**

- **Youer** skips `FakePlayer` in its break and place events, and by default drops every `PlayerEvent` of one: the same hole.
- **Arclight** hands plugins an ordinary `CraftPlayer`. Its reports include a server crash from Mekanism's miner (#80) and a crash from a deployer with a bucket (#1951), because Create passes a wrapped level (in Create 6.0.10 its class is not even a `ServerLevel`).
- Adopted: nothing. Avoided: a machine as an ordinary player, and casting the level a mod passes.

## Options

1. Treat a machine as a normal player towards every plugin. Rejected: EssentialsX's records, claims created for machines, chat spam, and auto-pickup or job plugins that duplicate items.
2. ADR-016's `ActorPolicy` API. Rejected: no existing plugin would use it, so nothing would be protected.
3. Eris judges claims itself. Rejected: it does not know them.
4. **Ask only protection plugins, with a separate `Player` object that has the identity and nothing else.** Chosen.

## Decision

### 1. When machines are asked about

- The binding calls `MachineBridge#ask(true)` while a plugin of `[machines] protection-plugins` is enabled. Otherwise the platform skips machines exactly as today: servers without claim plugins and mods-only servers do not change.
- A machine's event goes **only to the listeners of those plugins**, damage aside (section 4). Events those plugins fire themselves (GP's permission check) go to everybody.
- The default list holds the plugins tested with real mods: GriefPrevention and WorldGuard. An operator can add others.
- Land the plugin does not protect stays free. Where a plugin is set to forbid all building outside claims, it forbids machines there too.

### 2. The identity

Taken from `getUUID()` and the profile **at the moment the machine acts**, never cached by UUID.

- **Owned:** the UUID is in NeoForge's `UsernameCache` (every player who ever joined). Name: that player's last known name, not the mod's.
- **Acting:** the online player himself, only with the proof of section 3a.
- **Shared:** any other. Name: `#` plus the mod's name made plain (`#IF`, `#AE2`); where the profile name is empty, as with Ars Nouveau, the platform passes the mod id. A real player cannot have such a name, and it has no brackets.
- **`[Minecraft]`** is shown to plugins under another fixed UUID, `9eaf227d-b3fc-319f-bbee-0e1ba1a26023`. Without this and the two name rules, WG's default setting would let these machines through.
- For owned and shared identities rights come from the UUID only, so taking one for the other can never give a right. Acting gives rights and therefore needs proof.
- `UsernameCache` is filled at login, so the owner being offline changes nothing. An owner it does not know is shown as shared, but his UUID still finds his claim.

**Consequence for WG:** `fake-player-build-override` no longer has any effect on machines. `exempt-mods` replaces it.

### 3. The `Player` that protection plugins see

A separate class, made per action or reused while the identity is unchanged, never in the player cache, never attached to permissions.

| Member | Answer | Why |
|---|---|---|
| `getUniqueId`, `getName` | section 2 | the claim's trust list |
| `isOnline` | false | closes WG's bypass, also when the owner is online |
| `isOp`, `hasPermission`, `isPermissionSet` | false for every node | no wildcard and no operator right passes to a machine; GP creates no claim for one; the answer does not depend on the owner being online |
| `sendMessage`, titles, sounds, block changes | dropped, also for an online owner | no chat spam |
| `getInventory` and items | copies; writes are ignored and `addItem` returns everything | a plugin cannot take or duplicate the machine's items |
| metadata | its own store; never `NPC` | WG lets `NPC` through |
| `equals` | the same machine object only; never equal to the owner, in both directions | |
| teleport, kick, game mode, other changes | ignored, with one log line per plugin at `FINE` | |

Price of `hasPermission = false`: trust given to a permission or a group (GP `[node]`, WG `g:group`) does not reach the machines of its members. They are trusted by UUID. GP's `/ignoreclaims` is stored per UUID, so while an administrator has it on, his machines ignore claims as well.

**Elsewhere** (damager, shooter, TNT source) plugins get the same object instead of the owner, within the rule for M7 under "Tracks"; a command sender is no `Player` at all (section 6, item 4). `getKiller()` answers null for a machine.

### 3a. A player's own action through a fake player

A fake player whose UUID is a real player's is **owned** unless the platform can prove that this player is acting now. Any of these proves it, and only for the same UUID and a player who is in the player list:

1. **His projectile is ticking.** NeoForge's `EntityTickEvent.Pre` and `Post` bracket the tick; `Projectile#getOwner` must be a real player, not a `FakePlayer`. This covers spells that fly, through prisms too. The listener exists only while plugins are asked; the owner is read only when a fake player acts.
2. **He is clicking.** `ServerPlayerGameMode#useItem` and `#useItemOn` and `Player#interactOn` are on the stack for the real player (`@WrapMethod` with `finally`, restoring the outer one). This covers touch and self spells.

Then the listed plugins get **the player's own `Player` object**: permissions, groups, operator bypass and the refusal message all work, as if he had used his hand. The rest stays as for a machine: only the listed plugins are asked and only a refusal is applied, because the mod often asked with the real player too and other plugins would count the action twice.

3. **The same break was just allowed.** The last allowed break is remembered (UUID, world, position, state, tick), whether the player or his fake player asked. A fake player with that UUID breaking the same block in the same tick gets that answer without a new event. Without this rule Break and Exchange would get worse than today: the first check lets in an operator, or a member through a WorldGuard group, and the second, judged by UUID alone, would refuse him.

Everything else is owned: spells that act after a delay, and casts from a mod's own packet (Ars Nouveau's quick cast) unless they fly. The player then has the rights his UUID has. He loses only rights that come from a permission, a group or operator status, so the error is always a refusal and never an extra right.

**When that player is offline** nothing can be his own action. His spell still in the air, his turret and his machines are owned: judged by his UUID under his last known name, with no permission and no message.

*Known edge:* a turret's projectile that is saved with its chunk and loaded again finds its owner by UUID. If that is an online player it counts as his. It gives him only his own rights.

Rejected: telling them apart by the class, name or object (impossible, see the facts); giving owned machines their online owner's permissions (an operator's stolen machine would bypass every claim, and the answer would change when he logs out); walking the call stack (slow, and tied to one mod).

### 4. What is asked, and what a refusal does

**Only the refusal is applied.** Experience, drops and item edits are ignored, and no `BlockDropItemEvent` fires: many mods post these events as a question and then act on their own.

| Action | Hook | Refusal, in the game's own terms | Track |
|---|---|---|---|
| break | `BreakEvent` | block and tool untouched | M4 |
| place | `EntityPlaceEvent` | the game restores the blocks and the stack; `EntityMultiPlaceEvent` too | M5 |
| left or right click, use item, click on entity | `PlayerInteractEvent` family | the event is cancelled, both halves denied | M5 |
| damage | `LivingIncomingDamageEvent` | no damage; see below | M6 |
| bucket, lighter, fire charge, hanging | ADR-039 hooks | the game's own "no"; nothing is used up | M9 |
| join, chat, move, inventory, pickup, sign text, consume, beds, fishing, typed commands, vehicles as rider, mob targets | not asked | | |
| shearing | not asked as such; a machine that clicks the animal is asked for the click | | |

A machine's event that a mod already cancelled is not shown to anyone. A machine's break leaves no pending outcome for the drops hook (`ErisBlockHooks`).

**Damage** is world-driven, so every plugin keeps hearing of it, on every server. Listed plugins get the hit with the machine as damager, and can refuse it. All others get a plain `EntityDamageEvent` with no damager, whose edits apply as today. That is the one change for servers without a claim plugin: today those plugins are shown the owner, or nothing usable, as the damager (the defect above).

**Finality.** Mekanism, Industrial Foregoing and Just Dire Things post `BreakEvent` themselves. As ADR-031 records, no wrap follows such an event, so a mod at `LOWEST` could undo the refusal there; it is final only for events posted through NeoForge's own methods. M4 and M5 must not leave unused records in `FinalVerdicts` for these events.

**World.** Always the event's. Industrial Foregoing keeps one fake player per UUID for all dimensions, so the player's own level can be wrong.

What real machines do when refused **[verified in their code, not run]**:

| Machine | Event it posts | After a refusal |
|---|---|---|
| Create deployer | click, break, place, entity click | does nothing, tries again on its next cycle |
| Create deployer on a contraption, **schematic mode** | place, *after* it took the item from storage | **the item is lost**: Create does not give it back. The same happens with any protection mod |
| Create plough | place (tilling) | the ground stays |
| Mekanism digital miner | break | skips the block, **and asks for every refused block again on each attempt, all in one tick** |
| Industrial Foregoing breaker | break | moves on to the next position |
| Industrial Foregoing placer | break, **for its own block**, then place | stops; inside a claim it needs trust even though it only places |
| Just Dire Things breaker and placer | place, as a probe one block lower, once per chunk; then break | tries again |
| Ars Nouveau turret, Place Block | place, as a probe: the event shows the block that is there now, not the new one | nothing is placed, **the item is not taken** |
| Ars Nouveau turret, Break | break, twice | the block stays; the source for the spell is already spent |
| CC: Tweaked turtle, Modular Routers | break and click through the game's own methods | the command or module fails |

**Bounds.** The miner walks its whole area in one tick when everything is refused, so a neighbour could stall the server on purpose. Two limits, both for refusals only:

- *Memo, breaks only:* a refused break is remembered per identity, world, position and block state for 200 ticks and answered without a new event. It must outlast the miner's pause between attempts. At most 16384 entries, oldest dropped. After `/trust` a miner may take ten seconds to resume; the command says so. Other actions are not remembered: a plugin's answer can depend on the item or the entity.
- *Limit:* after 50 refusals by one identity in one tick, further asks by it in that tick are refused without asking and without being remembered. Answers from the memo do not count, so each attempt gets further. Allowed actions never count.

**A plugin that throws** on a machine's event: one WARN that names the plugin; the game's own answer stands unless another listener refused (fail open, as in ADR-039). The number of failures is shown in `/eris status`. It does not count towards disabling the plugin (ADR-041 does the same for completers): ten failures in a minute do that today, and one machine could otherwise switch WorldGuard off for the whole server.

### 5. Machines that cannot be asked about

**State this in the README.** The machine posts no event, or names nobody:

| Machine | Why | Plan |
|---|---|---|
| **Create drills, saws, harvesters** and contraptions that break blocks | Create passes no player | gap; owner question 1 |
| **AE2 annihilation plane** | only asks `Level#mayInteract` with its fake player | M10 |
| **AE2 formation plane** | calls the item directly, past NeoForge's place event | M10 |
| **Ars Nouveau** Animate, Cold Snap, Crush, Evaporate, Freeze, Rotate, Prestidigitation, Wololo, also by hand | the glyph asks nobody | gap, as on official NeoForge with FTB Chunks |
| pipes, conveyors, item handlers | no actor | owner decision 4 |
| fluids and fire a machine starts | judged where they spread (ADR-039) | |

M10: `@ModifyReturnValue` on `ServerLevel#mayInteract`, and a check in `BlockItem#place` when no NeoForge place event is under way. Both act only for a fake player **of the mod `ae2`** and only while plugins are asked. Many mods call `mayInteract` before clicks and placements too, where the question "may it break" would refuse a machine that only has access trust.

### 6. Commands and operators

Revised on 2026-12-27 by owner decision 5: a machine an operator placed may run commands with his permission, and commands run by mod blocks are logged. This replaces the level 0 rule of M2 (commit `b7958248`).

**Permission**

1. **The game's own rule decides, with or without plugins.** `EntityCommandSourceMixin` is removed and nothing takes its place. `ServerPlayer#getPermissionLevel` looks up the machine's UUID in the operator list each time a command source is built, so status is checked **when the command runs**, not when the machine was placed: `/deop` stops the machine at once, and the owner may be offline **[verified]**.
2. **Level:** the one the operator has in `ops.json`. Only a machine that carries its owner's UUID can have it. One with a shared identity (`[IF]`, `[Minecraft]`) has level 0 even if an operator placed it, because nothing tells who did. A command sign keeps its fixed level 2 and a command computer the level its mod gives it.
3. The command gate still asks no permission provider for a fake player (`CommandPermissions#decide`). "Operator" means the operator list: a grant or a wildcard in LuckPerms gives a machine nothing, and a denial there takes nothing from it.
4. **Plugin commands.** This covers every command of the Bukkit command map. It applies from M7 on every server with plugins, whether or not a protection plugin is present.

   **Why the sender is no `Player`.** The first design gave a command a `Player` with the owner's UUID. When a machine ran EssentialsX's `/ping` with it, EssentialsX kept that object as the record of the online owner, and later teleports and messages to him did nothing **[observed]**. EssentialsX tests `sender instanceof Player`, looks up the record by UUID and calls `User.update(player)` when the object differs from the one it holds; any plugin that caches players by UUID can do the same. Without the type, the protection that came with it is gone too, because plugins trust a sender that is no player **[read in the bytecode of the pinned jars]**:

   | Plugin | A sender that is no `Player` |
   |---|---|
   | EssentialsX | no permission is asked at all; its `plugin.yml` declares no command permission, so Bukkit's own test passes too |
   | WorldEdit | holds every permission. The exception is a `BlockCommandSender` with command block support on, which is asked |
   | WorldGuard | holds every permission if `isOp()` |
   | LuckPerms | `hasPermission` is asked. It is the console only if it is a `ConsoleCommandSender`; its action log shows any other sender as `Console` |

   So with the type changed and nothing else, the machine of any player could run `/eco give`. Eris therefore decides by itself, before the plugin's code runs.

   Rejected: a `Player` with another, derived UUID (plugins would create records for a player who does not exist); the owner's real `Player` (`/home` would move him, the answer would change when he logs out, a stolen machine would act on his person); `ConsoleCommandSender` (commands only the console may run would open); `BlockCommandSender` (its block is expected to be a command block); special treatment of EssentialsX, or no plugin commands for machines (the first leaves every other plugin that caches players, the second contradicts owner decision 5).

   **a. The gate.** A machine may run such a command only if, at that moment, both hold:
   - `PermissionsBridge#isOp` for the UUID of its identity;
   - its command source has at least level 2, the level Eris asks of other senders that are no players. A mod or a sign may lower the level of a source, and an entry of level 1 in `ops.json` must not become the authority of a console.

   Anybody else's machine runs **no** plugin command, not even one open to everyone: EssentialsX does not tell Eris which those are, and it would not ask. For the machine such a command does not exist, so nothing is logged (item 7); the source is told what it is told about any unknown command, which for a fake player and a sign is nothing. Commands of the game and of mods stay with the game's own rule (item 1).

   **b. Where it is asked.** A failure of the gate refuses. Eris has three command handlers (`plugin.yml` commands, commands put in the map at run time and the built-ins, aliases of `[commands.aliases]`), and `MachineGate` wraps all three:

   | Place | Why |
   |---|---|
   | each handler's `testPermissionSilent`, before its `try` | hides the command. Its `catch` answers true, which is right for a plugin's bug and wrong for the gate |
   | each handler's `execute` | the decision that counts |
   | each handler's `complete` | answers nothing without asking the plugin |
   | `ErisServer#dispatchCommand`, `#dispatchToGame` and the command map's own `dispatch` | a plugin may run another command as this sender, or keep it and use it after `/deop`. The `Player` of a machine that events hand out dispatches nothing, and a proxy with a refused side is refused |

   **c. The sender.** `ErisMachineCommandSender implements CommandSender` and nothing else: no `Player`, `Entity`, `ConsoleCommandSender` or `BlockCommandSender`. It is made for one command, never stored by Eris, and equal only to itself.

   | Member | Answer |
   |---|---|
   | `getName`, `name` | `#` plus the owner's last known name, `#Steve`; a shared identity already starts with `#`. No player can have that name, so `Bukkit.getPlayer(sender.getName())` does not find the owner, and a ban names the machine as its author |
   | `isOp` | the gate, asked at each call |
   | `hasPermission` | the node's default for that status; for an unregistered node, the status itself. No provider and no attachment is asked |
   | `isPermissionSet` | false |
   | `addAttachment` and the rest | an attachment without effect; `setOp` throws, as for a command block |
   | `sendMessage`, `spigot()` | dropped |

   **d. Commands it dispatches** run with the source of the machine's own command: same entity, level, world and position. The platform's `sender(source)` returns for a machine an object made for that command which keeps the source; its `hasPermission` answers for level 2 and gives the gate its second condition. The object that events use is another one: it answers false and runs no command.

   **e. `ACTING`** (section 3a) is not a machine here: the sender is the player himself, with his own permissions.

   **f. The log.** The line of item 7 is written when the machine runs the command. A game or mod command that the plugin then dispatches as this sender has the machine's source, passes `CommandEvent` and gets its own line. A **plugin** command dispatched that way goes straight to the command map without that event; the outer line stands for it, as it does for everything else the plugin does.

   The object that protection plugins get in events does **not** change (section 3): an operator's machine is still refused in a foreign claim. No `bridge-api` change.
5. Spawn protection, and mods that ask the operator list themselves, stay as on official NeoForge.

**Log**

6. **What counts.** A command that reaches `Commands#performCommand`, parses, and was not cancelled, when its source is one of:
   - a source whose entity is a `FakePlayer` (a deployer that clicks a command sign included);
   - a source with no entity whose `CommandSource` is `CommandSource.NULL` or an object of a class from outside Minecraft, NeoForge and Eris. CC: Tweaked's command computer is this case **[verified]**; the game itself never gets here with `NULL` and no entity **[verified]**.

   Not logged: vanilla command blocks, players, a player's click on a sign, the console, RCON, functions, and mod entities other than fake players. `/function` and `/execute ... run` are one line, the command as given.
7. **Hook:** a NeoForge `CommandEvent` listener at `LOWEST`, without cancelled events, no Mixin. It skips the command when `Commands.getParseException` answers something, which includes a command the source may not use. The event comes before the execution, so a line says that the command was run, not that it succeeded.
8. **Where:** the server log (console and `latest.log`), logger `eris`, `INFO`. No file of its own and no setting.

   ```
   Mod block ran a command: /time set day | Steve (069a79f4-44e9-4726-a5be-fca90e38aaf5) | level 4 | minecraft:overworld 120 64 -35
   Mod block ran a command: /say hi | @ (dan200.computercraft.shared.computer.apis.CommandAPI$OutputReceiver) | level 2 | minecraft:overworld 8 70 12
   Mod block repeated a command 1199 times in 60 s: /time set day | Steve (069a79f4-...) | minecraft:overworld 120 64 -35
   Mod block commands not shown: 1140 in 60 s from Steve (069a79f4-...), last: /setblock 1 64 9 stone
   ```

   Name and UUID are those of section 2; without a fake player, the source's text name and the class of its `CommandSource`. World and position are the source's, `?` for a world that is null. The full arguments are written on purpose. Control characters and the colour code sign become `?` and a command is cut at 256 characters, because players choose these texts.
9. **Volume.** Windows of 1200 ticks, starting with the first command:
   - The same actor (UUID or class), world, block position and command is written once, at once; repeats are counted and give one line at the end of the window.
   - An actor gets at most 60 different commands per window; the rest are counted and give one "not shown" line with the last command. This catches a machine whose arguments change every tick.
   - At most 512 entries in total. When the table is full, new ones go into one "not shown" line for "other machines".
   - Everything pending is written when the plugin runtime closes. So every command is either written or counted.
10. **Without plugins** neither the listener nor its table exists: it is registered with the bridge and removed with it. No new output, and commands behave exactly as on official NeoForge.

**Not seen by the log:** a mod that calls Brigadier's dispatcher directly (no event), and a mod block that runs commands as the server itself (it looks like the console). A mod that has no block but uses its own source, such as a chat bridge, is logged too.

**Accepted risk:** a machine moved with its owner inside (see the facts) keeps an operator's command rights as well. No class in ATM10 was found that runs commands in the name of its own fake player, and official NeoForge has the same rule. Advice for the README: operators should not leave machines outside claims.

### 7. The list

`/eris fakeplayers [mod]`, open to every player, 10 lines per page.

```
Industrial Foregoing   #IF   d28b7061-...   SHARED by every machine of this mod  [copy] [trust]
Create (deployer)      acts as the player who placed it: trust that player
Warning: trusting a SHARED identity lets anyone's machine of that mod into your claim.
```

- `[trust]` **suggests** the command with the **UUID**: `/trust <uuid>` with GP, `/rg addmember <region> <uuid>` with WG. A line says that names do not work there. For `[Minecraft]` it also shows the original UUID, which FTB Chunks needs.
- Two mods with one UUID (Integrated Tunnels and Integrated Crafting) are one entry with both names.
- An identity that changes per machine is listed as "different for every machine: place it again so that it has an owner".
- No player is listed: "acts as its owner" is one line per mod.

**Sources,** without ever creating a mod's object:

1. **Seen:** an `@Inject` at the return of NeoForge's `FakePlayer` constructor. NeoForge's construction event fires before the profile is set, so it cannot be used. The identity is recorded again when a machine is asked about: Mekanism builds its object with its constant identity and puts the owner in later, and must appear as "acts as the player who placed it" as well. The mod is the one that owns the class; for the plain class it is the first mod on the call stack, looked up once per construction. It exits at once without plugins.
2. **Known:** a small data table shipped with Eris (mod id, name, UUID) for constants read in the jars, shown only when the mod is installed. It lets a claim owner trust a machine before it first acts.
3. **Announced:** classes that extend `FakePlayer` in FML's own scan data **[to verify: `ModList#getAllScanData`]**. Shown as "has not acted yet".

Seen identities are kept in `<server>/.eris/machines.tsv`, written off the server thread at most once a minute and at stop. At most 512 rows. More than three UUIDs for one mod and name become the "different for every machine" line. A mod that uses the factory with an identity another mod created first is not told apart (for example `[Minecraft]`).

`OfflinePlayerDirectory` answers the name of a listed UUID, so GP's `/trust <uuid>` completes and confirms.

**Alias `/fake_players`:** added when the server has started, and again after `/reload`, only when nothing else has the label. A plugin that registers it later gets it, although Eris is a mod and ADR-023 would keep a mod's label.

### 8. Settings

| `eris.toml` | Type | Default | Meaning |
|---|---|---|---|
| `[machines] protection-plugins` | array of string | `["GriefPrevention", "WorldGuard"]` | Asked about mod machines. Empty: nobody is asked, as before |
| `[machines] exempt-mods` | array of string | `[]` | Mod ids whose machines are never judged. `neoforge` is `[Minecraft]` |

Read once at start. The keys are added with their readers (ADR-032).

### 9. Cost

| Case | Budget |
|---|---|
| player-driven hook, no subscriber | as today: one volatile read, 0 B |
| machine, nobody asked | one more volatile read and an `instanceof`, 0 B |
| machine refused from the memo or by the limit | 200 ns, 0 B |
| machine asked, Eris's share | 3 us, 1.5 KB |
| machine asked, with the real GP and WG | 25 us; 200 actions per tick at most +5 ms |
| construction of a fake player | 5 us, plugins present only |
| proof of section 3a, per entity tick, only while plugins are asked | 20 ns, 0 B |
| proof of section 3a, per click of a real player | one volatile read, 0 B when nobody is asked |
| command log, a command of anybody else | 50 ns, 0 B, plugins present only |
| command log, a repeated command | 1 us, 0.5 KB, no output |

**Provisional: nothing was measured.** The first accepted run is the baseline, and twice the baseline blocks a merge (as ADR-030). The worst case to measure is a digital miner with an inverted filter whose whole area is refused: at most +5 ms in any tick.

### 10. Contracts (landed with this ADR)

- `MachineIdentity`: kind (`ACTING`, `OWNED`, `SHARED`), mod id, UUID and name, with the naming rules of section 2. `ACTING` was added on 2026-12-26.
- `PlayerBridge#machine()`: empty for a player.
- `GameBridge#machines()` and `MachineBridge#ask(boolean)`.

All additions are default methods and import only `java.*`, so the rules of ARCHITECTURE 6.2 hold. The default of `GameBridge#machines()` goes away when the platform implements it, as `bossBars()` has none. No bootstrap port and no `ReleaseManifest` change. `MachineIdentityTest` and `ThreadContractTest` cover them.

## Tracks

**Rule for M7: a plugin outside `protection-plugins` never receives a `Player` that carries a real player's UUID and is not that player's own object.** The command was one way to break it. EssentialsX also calls `getUser` with the shooter of a projectile that hits a player **[read]**, so a machine's arrow could do the same as `/ping` did: section 4 hides a machine that is the damager, but there the damager is the arrow. M6 must cover the shooter and the source of primed TNT in every event an unlisted plugin gets, and M7 is not switched on before a test shows it.

`ask` stays off until M7 (the platform's `machines()` keeps the default), so M1 to M6 can merge one by one without half a behaviour on a server. Paper half first in M1: a machine object that reaches today's binding would be looked up by UUID.

| Track | Owner | Content | Needs |
|---|---|---|---|
| **M1a** Machine in the binding | `paper-plugin-engineer` | `PlayerBridge#machine()` branch before every lookup by UUID in `ErisObjects.player`, `sender`, `entity`; a minimal offline `Player` without permissions, metadata or equality with the owner; `ACTING` answers the online player | nothing |
| **M1b** Machine in the bridge | `neoforge-platform-engineer` | `McMachine` (its own class; `McPlayer` resolves by UUID and would act on the owner) and its branch in `wrap`, `ownerPlayer`, `entity`, `sender`, killers | M1a |
| **M2** Commands | `neoforge-platform-engineer` | section 6, item 3 (its level 0 rule is replaced by M2b) | M1b |
| **M2b** Operator level and log | `neoforge-platform-engineer` | section 6, items 1, 2 and 6 to 10: delete `EntityCommandSourceMixin`, its entry in `eris.mixins.json` and its sentence in `docs/PORTING.md`; rewrite the operator test of `MachineCommandGameTests` | M2 |
| **M2d** Command source of a machine | `neoforge-platform-engineer` | section 6, item 4d: the object made for one command in `ErisGameBridge#sender` | M2b |
| **M2e** Sender and gate | `paper-plugin-engineer` | section 6, items 4a to 4c: the sender, the gate at each place, a branch in `ErisServer#toBridge`; the `Player` of a machine never dispatches | M2d |
| **M3a** Machine `Player` | `paper-plugin-engineer` | the whole table of section 3 | M1a |
| **M3b** Delivery | `paper-plugin-engineer` | listed plugins only, in `ErisPluginManager#dispatch` over the `HandlerList` (ADR-042; `EventBus` no longer dispatches); failure rule; `protection-plugins`; calls `ask` on enable and disable | M3a |
| **M4** Asking, breaks | `neoforge-platform-engineer` | identity capture, break, memo, limit, rule 3 of section 3a, `exempt-mods` | M1b |
| **M5** Place, click, entity click | `neoforge-platform-engineer` | section 4 | M4 |
| **M6** Damage | `neoforge-platform-engineer`, then `paper-plugin-engineer` for the event of the other plugins | section 4, damage, and the rule for M7 below | M3b, M4 |
| **M7** Own actions, switch on | `neoforge-platform-engineer` | rules 1 and 2 of section 3a; the platform implements `machines()` | M2e, M3b, M5, M6 |
| **M8a** Seen identities | `neoforge-platform-engineer` | constructor hook, known table, `machines.tsv` | M4 |
| **M8b** Command | `neoforge-platform-engineer` | `/eris fakeplayers`, alias, names in the offline directory, FTB Ranks' node count in the test pack | M8a |
| **M9** Buckets, lighters, hangings | `neoforge-platform-engineer` | ADR-039's hooks for machines. The level is `player.serverLevel()`, never the one the mod passes. The powder snow rule must cover machines, or a refusal costs the bucket | M7 |
| **M10** AE2 planes | `neoforge-platform-engineer` | section 5 | M7 |
| **M11** Real mods | `stability-perf-engineer` | below, and the load test | M7, M8b |

**Merging M1 to M6 before M7.** Until M7 switches it on (`ErisGameBridge#machineActors`), events keep giving plugins the player object they gave before for a fake player: its UUID, its name, the wrapper of the owner when he is online, `killer()` and the shooter of a projectile. The same holds for the sender of a command the machine runs, so the sender and the gate of section 6, item 4 wait for the switch as well: until M7 the machine of a player who is no operator still runs plugin commands in its owner's name; only the command log uses the machine object. This is why M1 to M6 can merge one by one: the machine object in events, without the delivery of M3b, made WorldGuard refuse shared identities that it lets through today and made EssentialsX keep a machine in the place of its online owner. The view of the first design did the same when a machine ran an EssentialsX command (`MachineActorPluginsTest`); section 6, item 4 replaces it, and M7 needs tracks M2d and M2e. The one exception active before M7 is command permissions (section 6, item 3): the operator list decides them and no provider is asked, so a permission a plugin grants or denies the owner no longer applies to what the game checks for his machine.

`eris-reviewer` reviews each. M7 and M8b belong in the same release: M7 starts refusing machines and M8b shows what to trust.

### Tests

- **M1a, M3a, M3b unit (fake bridge):** an owned machine with its owner online is never his object, not equal in either direction, offline and without permissions; every row of section 3; `ACTING` is the online object; a listener of an unlisted plugin is not called; a thrower neither refuses nor trips and logs once; `ask` follows enable, disable and an empty list.
- **M1b, M2 GameTest:** a fake player with an online player's UUID attacks, kills, primes TNT, shoots and runs a command: plugins never get that player's object; every `PlayerBridge` method called by reflection on the machine leaves the owner unchanged; an offline owner who joins afterwards gets his own object; one object that changes identity between two actions (Mekanism's form); an empty profile name; a provider that grants everything to the owner grants the machine nothing; official behaviour without plugins.
- **M2b GameTest:** an operator's machine runs `/setblock`, also with the owner offline; after `/deop` the next command is refused; a non-operator's and a shared machine are refused; a grant in a provider changes nothing. Log: one line for a fake player, a sign clicked by one, a mod `CommandSource` and `NULL` without an entity; none for a player, his sign click, a command block, the console, a refused or a cancelled command; 1200 equal commands give two lines, 1200 different ones 61; a full table, a line break in the command, a null world, and pending counts written at close; no listener without plugins.
- **M2d GameTest:** a sign clicked by an operator's machine gives a source of level 2, and a command dispatched from it has level 2, not 4, with the same world and position; two commands of one machine never share an object; the object of an event answers false and runs no command.
- **M2e unit (fake bridge):** the sender is none of the four types; its name is never a valid player name; an operator's machine runs a command without a declared permission, while a non-operator's, a shared one and one with a source of level 1 do not, and the plugin's code is not called, for each of the three handlers; a gate that fails refuses; after `/deop` a kept sender dispatches nothing; a provider's grant and denial change nothing; `ACTING` gives the player's own object.
- **System, `MachineActorPluginsTest` with the switch on:** real EssentialsX, WorldEdit and LuckPerms: a non-operator's machine with a source of level 2 and a shared one change no balance, block or permission; an operator's does all three; the record of the online owner stays his own object. **With M6:** the same for an arrow his machine shoots at a player.
- **M4 to M6 GameTest:** each action refused and allowed, with block, tool and stack compared; edits ignored; a `LOWEST` mod cannot undo the refusal of an event posted through NeoForge's methods, and an event a mod posts itself leaves no record behind; both bounds, the memo's expiry and a changed block state; an allowed action is never limited; an exempt mod is not asked; 10 000 refused placements lose no item; a double break asks once, and not when the UUID, position, state or tick differs.
- **M7 GameTest:** with `FakePlayerFactory.get(level, new GameProfile(uuid, ""))` in all cases: from the tick of the player's projectile and from his click, `ACTING`; from the tick of a projectile owned by the fake player, from a block entity, one tick later, for another UUID and after he left, not; a click that throws and a cancelled entity tick leave nothing behind; `MixinAudit` for each Mixin; no listener and 0 B while nobody is asked.
- **M8:** the table against the real jars of the test pack (each UUID or its seed is in the class file); restart; the caps; two mods with one UUID; alias against a mod, a plugin and `/reload`.
- **M9, M10 GameTest:** refused and allowed, nothing used up; `mayInteract` changes for `ae2` only.
- **M11 system, real plugins and mods** of the test pack (`testkit/testpack`; it has Create, Mekanism, AE2, Industrial Foregoing, Modular Routers and Ars Nouveau). Two players, a claim, a machine on each side of its border:

| Step | Expected |
|---|---|
| the claim owner's deployer and miner, owner offline | work |
| a neighbour's, owned | refused; work after `/trust <player>` |
| Industrial Foregoing breaker | refused; works after the `/trust <uuid>` that the command suggests; the message names `#IF` |
| the same with a WG region and WG's default configuration | refused; works after `/rg addmember` |
| the operator's deployer in a foreign claim and region | refused |
| a member through a WG group casts Place Block and Break by hand | works; his turret is refused until he is trusted by UUID |
| a stranger casts Place Block and Break into the claim | refused, item kept, he sees the plugin's message |
| a turret written by the claim owner, owner offline | works |
| the neighbour's machine moved with a cardboard box | acts as before the move (documented) |
| unclaimed land | asked and allowed; GP creates no claim |
| a server without claim plugins | works, nobody asked |
| chat and log during 1000 refusals | nothing in chat, no WARN |

  Paper cannot run this, so there is no differential.

## Consequences

- **Machines without an owner stop working inside their own user's claim** until he trusts them, Industrial Foregoing above all. That follows from decision 2 and must be in the release notes and README.
- Item loss with a contraption deployer in schematic mode, see section 4.
- Plugins that log or count block changes do not see machines (as today).
- With plugins, the server log shows the commands of mod blocks with their full arguments.
- From M7: commands that need a player (`/home`, GriefPrevention's `/trust`) answer the machine as they answer a command block. Commands that name their target work.
- From M7: **plugins treat an operator's machine like the console.** Denials in LuckPerms, nodes that are false by default and the owner's jail or cooldown in EssentialsX do not stop it. That widens the accepted risk of a moved machine (section 6): operators should not leave machines outside claims.
- From M7: machines of other players lose plugin commands they can run today in their owner's name. That goes into the release notes.
- From M7: LuckPerms' action log shows `Console` as the author of what a machine changed. Eris's own log line has the owner's name and UUID.
- Small Mixins (fake player constructor, three for clicks, two for AE2), listed for `docs/PORTING.md`.

## Owner questions (defaults applied)

1. **Create drills and saws** give no player at all, so they still break blocks across a border. Default: leave them, say so in the README, and study a Create-specific hook after M11. It would treat them like a shared identity and refuse them in every claim, the owner's own included, until trusted.
2. **A stolen machine keeps its owner's rights** in that owner's claim (cardboard box, minecart contraption). Default: accept, as FTB Chunks does, and advise against leaving machines outside claims. A pack can add machines to the tag `mekanism:cardboard_blacklist` and set `survivalContraptionPickup = false`. The alternative, refusing owned machines too, contradicts decision 1.
3. **An operator's machine and commands.** Answered on 2026-12-27: it keeps the operator's level, and commands of mod blocks are logged (section 6).
4. **Other claim plugins** (Lands, Towny, Residence and so on) are not asked until the operator adds them to `protection-plugins`, because none was tested. Default: keep, and say so in the README. Eris could also name likely ones in the default list untested.
5. **A protection plugin that fails** on a machine's event lets the machine through, with a WARN. Default: keep, because refusing would stop every machine on the server when a plugin has a bug. The price is that protection against machines is then silently gone except for that line and `/eris status`.
6. **An Ars Nouveau turret or rune** acts for whoever last wrote a spell into it, not for who placed it: the mod stores nobody else. Default: accept; that player chose what it does.
7. **A cast the platform cannot trace** (delayed spells, quick cast of a touch spell) has the player's UUID rights but not those of his groups or operator status. Default: accept, because the error is a refusal. A hook for Ars Nouveau's own events could close it later.
8. **A server without GriefPrevention or WorldGuard** asks nobody by default, so nothing changes there. FTB Chunks judges fake players itself.
