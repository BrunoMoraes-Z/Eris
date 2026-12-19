# ADR-002: NeoForge runs in the bootstrap's process

- Status: **accepted** (process model, installer, mechanism direction) · **to confirm in the F1 spike** (mechanism details, platform entry)
- Date: 2026-12-19

## Context

Eris is a single jar (`java -jar eris-<mc>-<version>.jar`). Official NeoForge starts through `run.sh`/`run.bat`, which pass the JVM an argument file (`unix_args.txt`/`win_args.txt`) with a module path, `--add-opens`/`--add-exports`, system properties and `BootstrapLauncher` as the main class. The Eris bootstrap has to reproduce that and also register the Eris platform with FML.

## Decision

### Process model

The server runs **in the same JVM and the same process** as the bootstrap: one PID, direct stdin/stdout and signals, no second JVM and no duplicated memory. This is the model of the hybrid reference servers.

The **NeoForge installer** is the single exception: it runs once, on first install or repair, in a **short-lived child process**. `SimpleInstaller.main` calls `System.exit(1)` on failure, so running it in-process would let an installer failure kill the bootstrap. Arclight does the same. The server itself never runs in a child process.

### Launch mechanism

1. The bootstrap jar has its own `Main-Class` and a `Launcher-Agent-Class` (for `Instrumentation`).
2. The installer's `unix_args.txt` is captured at build time and embedded; the bootstrap replays it.
3. The 8 module-path jars (BootstrapLauncher, securejarhandler, ASM, JarJarFileSystems) are grafted into the boot module layer by **one isolated class** in `versions/<mc>/boot`. It is reimplemented from behaviour, not copied, and has a canary test per JDK version.
4. `--add-opens`/`--add-exports` are applied with `Instrumentation.redefineModule` (public API), not `Module.implAddOpens`.
5. System properties from the argument file are set, then `cpw.mods.bootstraplauncher.BootstrapLauncher.main(args)` is called in the same process.
6. **Forbidden:** reflection or `Unsafe` on ModLauncher, FML, Mixin, Brigadier or `JarContents` internals.

### Platform entry (proposed)

The platform is an ordinary mod jar extracted to `.eris/runtime/maven/` and loaded with FML's public `--fml.mavenRoots`/`--fml.mods` arguments (plus `--fml.mixinConfig` if needed). It stays out of `mods/` and needs no custom locator. Boot-layer services (`ILaunchPluginService`, `IModFileCandidateLocator`) are only added if a requirement proves they are needed, via `legacyClassPath`.

## Evidence (investigated 2026-12-19)

- **Arclight** (branch `FeudalKings`, NeoForge 21.1.264): `Main-Class io.izzel.arclight.server.Launcher`, no agent. It parses `unix_args.txt`, grafts the module-path jars into `ModuleLayer.boot()` through `IMPL_LOOKUP`, opens packages with `implAddOpens`, sets the properties and calls `BootstrapLauncher` by reflection in the same process. The installer runs as `java -jar installer --installServer` in a child process. The platform is a regular mod added by an `IModFileCandidateLocator` in the boot layer, followed by extensive reflection/`Unsafe` on `LaunchPluginHandler`, `ModuleClassLoader`, `JarContentsImpl` and Brigadier's `CommandNode`. That last part is what Eris refuses to copy.
- **Youer** (MohistMC, NeoForge 21.1.268, a source-patched fork): `Main-Class` plus `Launcher-Agent-Class` (used only for `appendToSystemClassLoaderSearch`). It reads `unix_args.txt` embedded at build time, grafts modules with the same technique and calls `BootstrapLauncher.main` (`Main.java`, line 110). A comment in its module manager records that the graft broke on a JDK 27 hashing change.
- **Mohist** 1.21.1 runs on Forge 52, not NeoForge, so it is out of scope.
- **BootstrapLauncher 2.0.2**: `public static void main(String...)` can be called programmatically. It resolves against `ModuleLayer.boot().configuration()` and throws if a module already in the boot layer comes from a different path.
- **securejarhandler 3.0.8**: `SecureJarVerifier` requires `cpw.mods.securejarhandler` in the boot layer with `java.util.jar` opened and `sun.security.util` exported; `JarContentsImpl` obtains its file-system provider from `FileSystemProvider.installedProviders()`. Hence the graft.
- **FML 4.0.45**: `MavenDirectoryLocator` with `--fml.mavenRoots`/`--fml.mods` is built in; configs from `--fml.mixinConfig` register **after** mod configs (`FMLLoader.completeScan`). Mixin ordering against mods must therefore come from `priority`, not registration order.
- **Installer 21.1.268** (`SimpleInstaller`, 3.0.48): `--installServer`, `--offline`, `--debug`, `--skip-hash-check`, `--mirror`. The profile's 10 processors declare no outputs, so the installer neither validates nor caches them; Eris must measure reference hashes at build time.

## Consequences

- The coupling lives in `versions/<mc>/boot` and is redone on every port; 26.1 needs a fresh investigation.
- Required system test: with `--eris-no-platform`, the effective arguments and boot logs match the official `run.sh`.
- The requirement "Eris Mixins load before mods" becomes "Eris Mixins use an explicit `priority` and non-invasive wrapping".
- The bootstrap runs on the Java version the game requires (21 for 1.21.1).

## F1 spike findings (2026-12-19)

Implemented in `versions/mc-1.21.1/boot` (`BootLayerGraft`, `ModuleAccess`, `NeoForgeServerLauncher`, `BootAgent`).

1. **No public-API alternative.** Loading the 8 jars into a separate layer (`defineModulesWithOneLoader`, parent boot) and calling `BootstrapLauncher.main` from it fails with `Couldn't find UnionFileSystemProvider`: `FileSystemProvider.installedProviders()` only sees providers registered with the system class loader. Even past that, `BootstrapLauncher.run` resolves the game layer against `ModuleLayer.boot()` (`Configuration.resolveAndBind` and `ModuleLayer.defineModules` with the boot layer as sole parent), so modlauncher could not find `cpw.mods.securejarhandler` and ASM. `Instrumentation.appendToSystemClassLoaderSearch` only adds to the class path. The remaining public route is reimplementing `BootstrapLauncher`, which breaks parity and is rejected.
2. **Minimal graft** (one class, `BootLayerGraft`): (a) `redefineModule` opens `java.lang` and `jdk.internal.loader` of `java.base` to the boot jar's module; (b) resolve the jars against the boot configuration and define the `Module` objects with the public `ModuleLayer.defineModules` on an auxiliary layer mapped to the application loader (this also registers their services with that loader); (c) call `BuiltinClassLoader.loadModule(ModuleReference)` on the application loader; (d) build one flat `Configuration` (boot modules plus grafted ones) and set the boot layer's `cf` and `nameToModule` to it, clearing the caches `allLayers`, `modules` and `servicesCatalog`. Reflection touches only those JDK members. Verified: JDK 21.0.5, 23 and 25 reach the server's EULA check with the same output as the official launch; JDK 25 additionally prints securejarhandler's own `sun.misc.Unsafe::objectFieldOffset` warning. JDK 26+ warns on reflective mutation of final fields (JEP 500); the canary on 24 and EA is still open.
3. **`redefineModule` on grafted modules** works: the `--add-opens java.base/java.util.jar=cpw.mods.securejarhandler` and `--add-exports` directives are applied through it with no warnings.
4. **Argument file at runtime, not at build time.** F1b reads the installed `libraries/net/neoforged/neoforge/<version>/unix_args.txt` (`win_args.txt` on Windows) after the installer ran, instead of an embedded copy. This is acceptable because the prepare step records its hash in the lock (F1a); step 2 of "Launch mechanism" is relaxed accordingly.
5. **JVM options that cannot be replayed in-process:** `user_jvm_args.txt` (heap and GC flags). `-Djava.net.preferIPv6Addresses=system` is set as a runtime property and only takes effect if `InetAddress` is not yet initialised (the bootstrap must set it first or avoid network classes before launch).
6. The working directory must be the server directory; the launcher fails with a clear message otherwise.
7. FML runs mod discovery before the EULA check, so the proof stops after discovery and Mixin initialisation but before world loading.

## Still to confirm

1. Whether any public-API alternative to the graft works (expected: no); record the failure.
2. Minimal graft; canary on JDK 21, 24, 25 and EA; `Unsafe` warnings on JDK 24+.
3. `redefineModule` on grafted modules without warnings.
4. Platform entry through `--fml.mavenRoots`/`--fml.mods`: out of `mods/`, mod list and crash reports, `[[mixins]]` and `priority`.
5. Determinism of installer output; `--offline` with a pre-filled cache.
