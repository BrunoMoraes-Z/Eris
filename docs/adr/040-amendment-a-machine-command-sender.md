# ADR-040 Amendment A: Who a plugin sees when a mod machine runs its command

- Status: Accepted as a design by `eris-architect`; nothing is implemented. Must land before track M7 switches machine actors on
- Date: 2026-12-27
- Amends: ADR-040 section 6 item 4 and what depends on it. ADR-040 lives on `feature/machine-actors`; fold this file into it when both are on `main`, and use the replacement texts below
- Unchanged: owner decision 5 (an operator's machine may run commands, and every command is logged), the operator rule of section 6 items 1 to 3, the log of items 6 to 10
- Relates to: ADR-014 (permissions), ADR-023 (command names), ADR-034 (command senders)
- Evidence: **[observed]** in a run of `MachineActorPluginsTest`, as recorded on `feature/machine-actors`. **[read]** in the bytecode of the pinned EssentialsX 2.21.0, WorldEdit 7.3.9, WorldGuard 7.0.12 and LuckPerms 5.5.96, or in Eris's sources on that branch; not run

## Context

Item 4 gives a plugin command a machine object that is a `Player` with the owner's UUID (`ErisMachineSender`). When a machine ran EssentialsX's `/ping` with it, EssentialsX kept that object as the record of the online owner, and later teleports and messages to him did nothing **[observed]**.

The cause is the type, not a member of the view. EssentialsX tests `sender instanceof Player`, looks up the record by UUID and calls `User.update(player)` when the object differs from the one it holds **[read]**. Any plugin that caches players by UUID can do the same. **So the sender must not be a `Player`.**

That removes a protection as well, because plugins trust a sender that is no player:

| Plugin | A sender that is no `Player` **[read]** |
|---|---|
| EssentialsX | no permission is asked at all; its `plugin.yml` declares no command permission, so Bukkit's own test passes too |
| WorldEdit | holds every permission. The exception is a `BlockCommandSender` with command block support on, which is asked |
| WorldGuard | holds every permission if `isOp()` |
| LuckPerms | `hasPermission` is asked. It is the console only if it is a `ConsoleCommandSender`; its action log shows any other sender as `Console`, with the console's UUID |

With the type changed and nothing else, the machine of any player could run `/eco give`. Eris must therefore decide by itself, before the plugin's code runs.

## Options

1. **A `Player` with another, derived UUID.** Rejected: EssentialsX and others would create a user record for a player who does not exist, and a plugin that maps names to UUIDs would mix it up with the owner.
2. **The owner's real `Player`.** Rejected: `/home` would move him, the answer would change when he logs out, and a stolen machine would act on his person.
3. **`ConsoleCommandSender`.** Rejected: it claims to be the console, so commands that only the console may run would open (LuckPerms and others test the type).
4. **`BlockCommandSender`.** Rejected: its block is expected to be a command block (WorldEdit's session checks the type **[read]**, and others cast the block state), and a contraption has no block at its position. It would let WorldEdit use the position, which is not worth that.
5. **Special treatment of EssentialsX, or no plugin commands for machines.** Rejected: the first leaves every other plugin that caches players, the second contradicts owner decision 5.
6. **A plain `CommandSender` behind a gate of Eris's own.** Chosen. Plugins must cope with a plain sender already: Paper's `Bukkit.createCommandSender` makes one (ADR-034).

## Decision

### Replacement for section 6, item 4

4. **Plugin commands.** This covers every command of the Bukkit command map. It applies from M7 on every server with plugins, whether or not a protection plugin is present.

   **a. The gate.** A machine may run such a command only if, at that moment, both hold:
   - `PermissionsBridge#isOp` for the UUID of its identity;
   - its command source has at least level 2, the level Eris asks of other senders that are no players. A mod or a sign may lower the level of a source, and an entry of level 1 in `ops.json` must not become the authority of a console.

   Anybody else's machine runs **no** plugin command, not even one open to everyone: EssentialsX does not tell Eris which those are, and it would not ask. For the machine such a command does not exist, so nothing is logged (item 7). Commands of the game and of mods stay with the game's own rule (item 1).

   **b. Where it is asked.** A failure of the gate refuses.

   | Place | Why |
   |---|---|
   | `ErisCommandMap`'s handler, `testPermissionSilent`, before its `try` | hides the command. Its `catch` answers true, which is right for a plugin's bug and wrong for the gate |
   | the same handler, `execute` | the decision that counts |
   | the same handler, `complete` | answers nothing without asking the plugin |
   | `ErisServer#dispatchCommand`, `#dispatchToGame` and the command map's own `dispatch` | a plugin may run another command as this sender, or keep it and use it after `/deop` |

   **c. The sender.** `ErisMachineCommandSender implements CommandSender` and nothing else: no `Player`, `Entity`, `ConsoleCommandSender` or `BlockCommandSender`. It is made for one command, never stored by Eris, and equal only to itself. It replaces `ErisMachineSender`.

   | Member | Answer |
   |---|---|
   | `getName`, `name` | `#` plus the owner's last known name, `#Steve`; a shared identity already starts with `#`. No player can have that name, so `Bukkit.getPlayer(sender.getName())` does not find the owner, and a ban names the machine as its author |
   | `isOp` | the gate, asked at each call |
   | `hasPermission` | the node's default for that status; for an unregistered node, the status itself. No provider and no attachment is asked |
   | `isPermissionSet` | false |
   | `addAttachment` and the rest | an attachment without effect; `setOp` throws, as for a command block |
   | `sendMessage`, `spigot()` | dropped |

   **d. Commands it dispatches** run with the source of the machine's own command: same entity, level, world and position. The platform's `sender(source)` returns for a machine an object made for that command which keeps the source; today's `McMachine#commandSource` builds a new one at the operator's full level, so a sign's level 2 would become level 4. This object's `hasPermission` answers for level 2 and gives the gate its second condition. The object that events use is another one and still answers false.

   **e. `ACTING`** (section 3a) is not a machine here: the sender is the player himself, with his own permissions.

   **f. The log.** The line of item 7 is written when the machine runs the command. A game or mod command that the plugin then dispatches as this sender has the machine's source, passes `CommandEvent` and gets its own line. A **plugin** command dispatched that way goes straight to the command map without that event; the outer line stands for it, as it does for everything else the plugin does.

   No `bridge-api` change: `PlayerBridge#machine()`, `CommandSenderBridge#hasPermission` and `PermissionsBridge#isOp` are enough.

### Replacement in section 3, "Elsewhere"

> **Elsewhere** (damager, shooter, TNT source) plugins get the same object instead of the owner, within the rule for M7 below; a command sender is no `Player` at all (section 6, item 4). `getKiller()` answers null for a machine.

### Rule for M7

**A plugin outside `protection-plugins` never receives a `Player` that carries a real player's UUID and is not that player's own object.** The command was one way to break it. EssentialsX also calls `getUser` with the shooter of a projectile that hits a player **[read]**, so a machine's arrow could do the same as `/ping` did: section 4 hides a machine that is the damager, but there the damager is the arrow. M6 must cover the shooter and the source of primed TNT in every event an unlisted plugin gets, and M7 is not switched on before a test shows it.

## Tracks

M2c as landed is superseded. Its row becomes:

| Track | Owner | Content | Needs |
|---|---|---|---|
| **M2d** Command source of a machine | `neoforge-platform-engineer` | item 4d: the object made for one command in `ErisGameBridge#sender` | M2b |
| **M2e** Sender and gate | `paper-plugin-engineer` | items 4a to 4c: the new sender, the gate at each place, a branch in `ErisServer#toBridge`; `ErisMachineSender` goes away and `ErisMachinePlayer` never dispatches | M2d |

M6 also needs the rule above, and M7 also needs M2e.

In "Merging M1 to M6 before M7" the last sentence becomes:

> The view of the first design did the same when a machine ran an EssentialsX command (`MachineActorPluginsTest`); Amendment A replaces it, and M7 needs tracks M2d and M2e.

### Tests (replace those of M2c)

- **M2d GameTest:** a sign clicked by an operator's machine gives a source of level 2, and a command dispatched from it has level 2, not 4, with the same world and position; two commands of one machine never share an object; the object of an event still answers false.
- **M2e unit (fake bridge):** the sender is none of the four types; its name is never a valid player name; an operator's machine runs a command without a declared permission, while a non-operator's, a shared one and one with a source of level 1 do not, and **the plugin's code is not called**; a gate that throws refuses at each place; after `/deop` a kept sender dispatches nothing; a provider's grant and denial change nothing; `ACTING` gives the player's own object.
- **System, `MachineActorPluginsTest` with the switch on:** the owner is online and his machine runs `/ping`: the command runs, one log line, and EssentialsX's record of the owner is still his own object, so a teleport and a message reach him. The same with an arrow his machine shoots at a player. A non-operator's machine runs `/eco give`: refused, no balance changes.

## Consequences

- Commands that need a player (`/home`, GriefPrevention's `/trust`) answer the machine as they answer a command block. Commands that name their target work.
- **Plugins treat an operator's machine like the console.** Denials in LuckPerms, nodes that are false by default and the owner's jail or cooldown in EssentialsX do not stop it. That widens the accepted risk of a moved machine (section 6), so the README advice stands: operators should not leave machines outside claims.
- Machines of other players lose plugin commands they can run today in their owner's name. That goes into the release notes with M7.
- LuckPerms' action log shows `Console` as the author of what a machine changed. Eris's own log line has the owner's name and UUID.
- To check at the source before M2e: how a plugin command that the gate hides is reported to the machine's source, and that no Bukkit call in the command map casts the sender.

## Compared with the reference projects

Arclight hands plugins an ordinary `CraftPlayer` for a fake player (ADR-040, "What the other hybrids do"), which is the defect described here. Avoided for that reason. Nothing is adopted.
