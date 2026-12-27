# Integrating a permission mod

Audience: authors of mods that manage permissions (a custom "areas permissions" mod with its own
groups, a rank mod). Background and decisions: [ADR-014](adr/014-permission-bridge.md), Amendment A.

Eris runs the permission questions about plugin nodes (and, where Eris can intercept them, about
commands) through one bridge. A mod joins it in one of two ways. Either is enough.

## 1. The standard NeoForge `PermissionAPI`

Install an `IPermissionHandler` as usual. Eris registers a boolean `PermissionNode` for every plugin
permission in `PermissionGatherEvent.Nodes`, so your handler is asked for them. Limitation: a
`PermissionAPI` handler always returns a value, never "no opinion". For nodes Eris registered, an
answer equal to the node's default resolver value counts as no opinion, and only a different value
is an explicit grant or denial. To express an explicit deny reliably, use the Eris API below.

## 2. The Eris permission API (any mod, no registration of nodes)

Artifact: `dev.brms:eris-permission-api:<version>` (Java 21, JDK plus `bridge-api` only). Package
`dev.brms.eris.api.permission`. Stable surface: `ErisPermissions` (`get`, `addProvider`, `invalidate`, `addInvalidationListener`, `providers`; the last two are meant for the platform), and `PermissionProvider`, `Tri`,
`ProviderKind`, `Subscription` from `dev.brms.eris.bridge`. They keep their signatures within a major
version.

```java
Subscription registration = ErisPermissions.get().addProvider((subject, node) -> {
    // Answer from your groups. TRUE grants, FALSE denies, UNDEFINED means "not my business".
    return groups.of(subject).has(node) ? Tri.TRUE : Tri.UNDEFINED;
});
```

Rules for a provider: thread-safe (it can be asked from any thread, including plugin threads),
fast, never throws (a throwing provider is skipped and reported once), `subject` is a player UUID
that may be offline. The registry is static and server independent: register from your mod
constructor or later; it survives `/reload`. Providers are asked in registration order and the first
defined answer wins. On every node, plugin-owned or mod-owned, an explicit answer of the plugin side
comes before yours (`PermissionOrder`); an explicit `FALSE` beats operator status.

Node names are strings and are stable data (they will appear in your group files): plugin nodes are
used as the plugin wrote them, case-insensitively (`essentials.fly`).

### Next to a permission plugin such as LuckPerms

A permission plugin governs (ADR-014, Amendment D.8). The first defined answer wins, on
plugin-owned, unregistered and mod-owned nodes, commands included:

1. explicit plugin answer;
2. your mod;
3. the default (the `plugin.yml` default, your node's own default, or the command's requirement);
4. operator status.

While `plugins/` holds a plugin, the default of a vanilla command is Paper's and not the command's
requirement (ADR-014, Amendment F): `help`, `me`, `msg`, `teammsg` and `trigger` are open to
everybody, every other vanilla command to operators. So a non-operator loses `/list` and `/random`,
and every operator gets every vanilla command, `/op` and `/stop` included, whatever level
`ops.json` or `op-permission-level` gives. Your explicit answer on `command.<name>` or
`minecraft.command.<name>` still comes first. Mod commands, command blocks, functions, signs and
servers without plugins are unchanged.

This holds for commands and `Player#hasPermission`. A direct `PermissionAPI.getPermission` call reaches
the plugin only when the operator sets `permissionHandler = "eris:bridge"` (`config/neoforge-server.toml`);
with any other handler that handler alone answers. With `eris:bridge`, only an explicit provider answer
overrides the wrapped handler. A `command.*` node with no opinion answers as under the default handler
(false). That handler never gives a fake player a provider answer, and neither does the gate of a command
(ADR-040 section 6): no provider is asked for a mod machine, and only the operator list gives it a level.
A plugin command's own permission check still asks by UUID until protection plugins are asked about
machines, so what a provider grants the owner counts there for his machine. With a permission plugin such as LuckPerms and the
default handler, Eris says so in one INFO line at start. So when a LuckPerms entry and your group file disagree, LuckPerms wins, and that includes its
wildcards: a `*` granted there overrides your denials. Where the plugin has no entry, your mod
decides. A default from `plugin.yml` is never an explicit answer, so your mod can override it. A
plugin's explicit entry equal to that default cannot be told from it, so your mod overrides that
too. Answer `UNDEFINED` whenever you have no entry: any other answer replaces the default.

### Depending on it

Gradle: compile against the API, never bundle it. At runtime the Eris platform mod already contains
the classes.

```groovy
dependencies {
    compileOnly 'dev.brms:eris-permission-api:<version>'
}
```

Declare an optional dependency on the `eris` mod so FML loads Eris first:

```toml
[[dependencies.yourmod]]
modId = "eris"
type = "optional"
versionRange = "[0.1,)"
ordering = "AFTER"
side = "SERVER"
```

and guard the registration with `ModList.get().isLoaded("eris")` in a class that only the guarded
branch loads. Publication: until a release repository exists the artifact is published to the local
Maven repository only (`./gradlew :eris-permission-api:publishToMavenLocal`); it is not
jar-in-jar material, because two copies of `Tri` would not match.

### Command permissions

Every command node of the server (vanilla, mods, plugins, `/eris`) is an Eris node whose name is
`command.<path>`: the dot-joined node names from the root, lower-cased, `*` spelled `all`, the same
scheme as FTB Ranks (`command.gamemode`, `command.tp`, `command.mymod.reload`, an argument node
contributes its argument name). Plugin commands are `command.<label>`. Ask your groups for these
names in the provider above: `TRUE` lets the player use the command even when its own requirement
says no (`hasPermission(2)`), `FALSE` hides and blocks it even for an operator, `UNDEFINED` leaves
the command's own requirement in charge. The answer is used by parsing and execution, by tab
completion and by the command tree the client receives. Only players are subjects: the console,
RCON, command blocks and functions keep the command's own requirement.

Mechanism and limits (ADR-014, Amendment A.8): Eris replaces the server's Brigadier dispatcher with
a subclass whose nodes are converted whenever they are inserted (`register`, `getRoot().addChild`,
at any depth, same-name merges included). Not covered: reflection on Brigadier's private maps,
custom `CommandNode` subclasses (kept as they are and counted), and permission checks that a command
does inside its own body. `/eris status` prints how many nodes are not Eris nodes; `0` is the goal.
Call `ErisPermissions.get().invalidate(uuid)` when a player's answers change, so Eris resends the
command tree to that player (coalesced per tick); after `/reload` Eris resends it to everybody.
The `PermissionAPI` route also sees these nodes: Eris registers every `command.<path>` as a boolean
node. A `PermissionAPI` handler can grant a command but cannot deny it (its default `false` is read as
no opinion because a handler cannot say "unset"); use the Eris provider API to deny. Plugin
command nodes (`command.<label>`) are MOD-owned; as on every node, plugin providers are asked first
and mod providers are asked when they have no opinion (tested).

Kill switch: start the server with `-Deris.command-nodes=false` to keep the stock dispatcher (no
conversion, no grant or deny of commands; the rest of the permission bridge is unaffected). There
is no `eris.toml` key for it yet; the setting moves there when it exists.

### FTB Ranks

FTB Ranks has an optional built-in adapter (`FtbRanksProvider`, active only when `ftbranks` is
loaded). It is a convenience; nothing generic depends on it, and a mod that adopts this API needs no
adapter. A cold offline build needs `https://maven.ftb.dev/releases` for that `compileOnly`
dependency.
