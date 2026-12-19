# eris-permission-api

The public API for mods that manage permissions on an Eris server (ADR-014, Amendment A). JDK plus
`bridge-api` only: no Minecraft, NeoForge or Paper types, so it never breaks with a game update.

See `docs/PERMISSION-MODS.md` for how to depend on it and a complete example.

Stability promise: `ErisPermissions` and the `dev.brms.eris.bridge` types `PermissionProvider`,
`Tri`, `ProviderKind` and `Subscription` keep their signatures within a major version.
