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
`dev.brms.eris.api.permission`. Stable surface: `ErisPermissions`, and `PermissionProvider`, `Tri`,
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
defined answer wins. Plugin-owned nodes ask the plugin side first, mod-owned nodes ask mods first
(`PermissionOrder`); an explicit `FALSE` beats operator status.

Node names are strings and are stable data (they will appear in your group files): plugin nodes are
used as the plugin wrote them, case-insensitively (`essentials.fly`).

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

### Not provided yet

Command permissions (`command.<path>` nodes) need a hook in Brigadier, which Mixin cannot reach on
NeoForge 21.1.268 (ADR-014, Amendment B). Until it is decided, a mod provider manages plugin nodes
and any node a plugin asks about, not vanilla or mod command requirements.

### FTB Ranks

FTB Ranks has an optional built-in adapter (`FtbRanksProvider`, active only when `ftbranks` is
loaded). It is a convenience; nothing generic depends on it, and a mod that adopts this API needs no
adapter. A cold offline build needs `https://maven.ftb.dev/releases` for that `compileOnly`
dependency.
