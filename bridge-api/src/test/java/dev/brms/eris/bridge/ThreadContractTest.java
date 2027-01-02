// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Every method of every bridge interface must declare its thread contract. */
class ThreadContractTest {

    /** Every interface of the package, found on disk so a new bridge type cannot be forgotten. */
    private static final List<Class<?>> TYPES = bridgeInterfaces();

    private static List<Class<?>> bridgeInterfaces() {
        try {
            Path location =
                    Path.of(
                            GameBridge.class
                                    .getProtectionDomain()
                                    .getCodeSource()
                                    .getLocation()
                                    .toURI());
            if (Files.isDirectory(location)) {
                return interfacesIn(location.resolve("dev/brms/eris/bridge"));
            }
            // bridge-api on the class path as a jar: read the package out of the archive.
            try (java.nio.file.FileSystem jar = java.nio.file.FileSystems.newFileSystem(location)) {
                return interfacesIn(jar.getPath("dev/brms/eris/bridge"));
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<Class<?>> interfacesIn(Path dir) throws java.io.IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString())
                    .filter(n -> n.endsWith(".class") && !n.contains("$"))
                    .map(n -> n.substring(0, n.length() - ".class".length()))
                    .map(ThreadContractTest::load)
                    .filter(Class::isInterface)
                    .filter(c -> !c.isAnnotation())
                    .sorted(java.util.Comparator.comparing(Class::getName))
                    .collect(Collectors.toList());
        }
    }

    private static Class<?> load(String simpleName) {
        try {
            return Class.forName("dev.brms.eris.bridge." + simpleName);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void scanFindsTheM2Types() {
        assertThat(TYPES)
                .contains(
                        WorldBridge.class,
                        WorldDirectory.class,
                        ChunkBridge.class,
                        EntityBridge.class,
                        LivingEntityBridge.class,
                        WorldHooks.class,
                        WorldLifecycle.class,
                        EntityHooks.class,
                        PlayerBridge.class);
    }

    @Test
    void blockTypesAreInTheScanAndTheirContractsAreDeclared() throws Exception {
        assertThat(TYPES).contains(BlockBridge.class, BlockHooks.class, WorldBorderBridge.class);
        // Paper reads blocks from any thread (build 133): the three reads are any-thread.
        for (String name : List.of("blockState", "hasBlockEntity")) {
            assertThat(
                            WorldBridge.class
                                    .getMethod(name, int.class, int.class, int.class)
                                    .isAnnotationPresent(AnyThread.class))
                    .as("WorldBridge." + name)
                    .isTrue();
        }
        assertThat(
                        WorldBridge.class
                                .getMethod("highestBlockY", int.class, int.class, String.class)
                                .isAnnotationPresent(AnyThread.class))
                .isTrue();
        // Writes stay on the server thread.
        assertThat(
                        WorldBridge.class
                                .getMethod(
                                        "setBlockState",
                                        int.class,
                                        int.class,
                                        int.class,
                                        String.class,
                                        boolean.class)
                                .isAnnotationPresent(MainThread.class))
                .isTrue();
        for (Method method : WorldBorderBridge.class.getDeclaredMethods()) {
            if (method.getName().startsWith("set")) {
                assertThat(method.isAnnotationPresent(MainThread.class))
                        .as("WorldBorderBridge." + method.getName())
                        .isTrue();
            }
        }
        // The registry facts are frozen once the server runs.
        assertThat(
                        BlockBridge.class
                                .getMethod("type", String.class)
                                .isAnnotationPresent(AnyThread.class))
                .isTrue();
        assertThat(
                        BlockBridge.class
                                .getMethod("parseState", String.class)
                                .isAnnotationPresent(AnyThread.class))
                .isTrue();
        assertThat(BlockHooks.class.getMethod("breakBlock").isAnnotationPresent(AnyThread.class))
                .isTrue();
        assertThat(BlockHooks.class.getMethod("placeBlock").isAnnotationPresent(AnyThread.class))
                .isTrue();
        // Equipment encodes components: main thread on purpose.
        assertThat(
                        LivingEntityBridge.class
                                .getMethod("equipment", EquipmentSlotKind.class)
                                .isAnnotationPresent(MainThread.class))
                .isTrue();
    }

    @Test
    void gameObjectHandlesAreMainThread() throws Exception {
        for (Class<?> type :
                List.of(
                        EntityBridge.class,
                        ChunkBridge.class,
                        WorldBridge.class,
                        PlayerBridge.class)) {
            assertThat(type.getMethod("nativeHandle").isAnnotationPresent(MainThread.class))
                    .as(type.getSimpleName() + ".nativeHandle")
                    .isTrue();
        }
    }

    @Test
    void asyncEntryPointsAreAnyThread() throws Exception {
        assertThat(
                        WorldBridge.class
                                .getMethod(
                                        "chunkAsync",
                                        int.class,
                                        int.class,
                                        boolean.class,
                                        boolean.class)
                                .isAnnotationPresent(AnyThread.class))
                .isTrue();
        assertThat(
                        EntityBridge.class
                                .getMethod("teleportAsync", TeleportRequest.class)
                                .isAnnotationPresent(AnyThread.class))
                .isTrue();
        assertThat(
                        EntityBridge.class
                                .getMethod("teleport", TeleportRequest.class)
                                .isAnnotationPresent(MainThread.class))
                .isTrue();
    }

    @Test
    void mutatorsOfWorldsEntitiesAndPlayersAreMainThread() {
        for (Class<?> type :
                List.of(
                        WorldBridge.class,
                        EntityBridge.class,
                        LivingEntityBridge.class,
                        PlayerBridge.class)) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.getName().startsWith("set")
                        || method.getName().equals("remove")
                        || method.getName().equals("kick")) {
                    assertThat(method.isAnnotationPresent(MainThread.class))
                            .as(type.getSimpleName() + "." + method.getName())
                            .isTrue();
                }
            }
        }
    }

    @Test
    void theUnboundedDayTimeIsAnyThreadToReadAndMainThreadToWrite() throws Exception {
        assertThat(WorldBridge.class.getMethod("dayTimeTotal").isAnnotationPresent(AnyThread.class))
                .isTrue();
        assertThat(
                        WorldBridge.class
                                .getMethod("dayTimeTotal", long.class)
                                .isAnnotationPresent(MainThread.class))
                .isTrue();
    }

    @Test
    void readsPaperDoesNotGuardAreRacySnapshotsNotMainThreadOnly() throws Exception {
        for (String name : List.of("players", "entities", "loadedChunks")) {
            assertThat(WorldBridge.class.getMethod(name).isAnnotationPresent(AnyThread.class))
                    .as("WorldBridge." + name)
                    .isTrue();
        }
        assertThat(ChunkBridge.class.getMethod("entities").isAnnotationPresent(AnyThread.class))
                .isTrue();
        // Paper reads the tile entities of a chunk from any thread, as it reads blocks (ADR-022).
        assertThat(
                        ChunkBridge.class
                                .getMethod("blockEntities")
                                .isAnnotationPresent(AnyThread.class))
                .isTrue();
        // Breaking a block is a write.
        assertThat(
                        WorldBridge.class
                                .getMethod(
                                        "breakNaturally",
                                        int.class,
                                        int.class,
                                        int.class,
                                        ItemSnapshot.class,
                                        boolean.class,
                                        boolean.class)
                                .isAnnotationPresent(MainThread.class))
                .isTrue();
        assertThat(EntityBridge.class.getMethod("passengers").isAnnotationPresent(AnyThread.class))
                .isTrue();
    }

    @Test
    void aChunkCaptureIsMadeAndReadFromAnyThread() throws Exception {
        assertThat(TYPES).contains(ChunkCapture.class);
        assertThat(ChunkCapture.class.isAnnotationPresent(AnyThread.class)).isTrue();
        assertThat(
                        ChunkBridge.class
                                .getMethod("capture", boolean.class, boolean.class, boolean.class)
                                .isAnnotationPresent(AnyThread.class))
                .isTrue();
        // A capture holds copies: nothing on it may hand out a live game object.
        for (Method method : ChunkCapture.class.getDeclaredMethods()) {
            assertThat(
                            method.getReturnType().isPrimitive()
                                    || method.getReturnType() == String.class)
                    .as("ChunkCapture." + method.getName())
                    .isTrue();
        }
        for (String name : List.of("blockLoot", "biome", "blockPersistentData")) {
            assertThat(
                            WorldBridge.class
                                    .getMethod(name, int.class, int.class, int.class)
                                    .isAnnotationPresent(AnyThread.class))
                    .as("WorldBridge." + name)
                    .isTrue();
        }
    }

    @Test
    void asyncFuturesAreOnlyReturnedByAnyThreadMethods() {
        for (Class<?> type : TYPES) {
            for (Method method : type.getDeclaredMethods()) {
                if (java.util.concurrent.CompletableFuture.class.isAssignableFrom(
                        method.getReturnType())) {
                    assertThat(method.isAnnotationPresent(AnyThread.class))
                            .as(type.getSimpleName() + "." + method.getName())
                            .isTrue();
                }
            }
        }
    }

    @Test
    void permissionChecksAreAnyThreadAndMutationsAreMainThread() throws Exception {
        assertThat(
                        PermissionsBridge.class
                                .getMethod("check", java.util.UUID.class, String.class)
                                .isAnnotationPresent(AnyThread.class))
                .isTrue();
        assertThat(
                        PermissionsBridge.class
                                .getMethod("checkExplicit", java.util.UUID.class, String.class)
                                .isAnnotationPresent(AnyThread.class))
                .isTrue();
        assertThat(PermissionProvider.class.isAnnotationPresent(AnyThread.class)).isTrue();
        assertThat(
                        PermissionsBridge.class
                                .getMethod("registerNode", PermissionNodeSpec.class)
                                .isAnnotationPresent(MainThread.class))
                .isTrue();
    }

    @Test
    void liveStacksAreReadOnAnyThreadAndWrittenOnTheMainThread() throws Exception {
        assertThat(TYPES).contains(LiveStack.class);
        for (String name : List.of("typeKey", "count", "get")) {
            assertThat(LiveStack.class.getMethod(name).isAnnotationPresent(AnyThread.class))
                    .as("LiveStack." + name)
                    .isTrue();
        }
        for (Method method :
                List.of(
                        LiveStack.class.getMethod("setCount", int.class),
                        LiveStack.class.getMethod("set", ItemSnapshot.class),
                        LiveStack.class.getMethod("detach"))) {
            assertThat(method.isAnnotationPresent(MainThread.class)).as(method.getName()).isTrue();
        }
        // No default: a container that forgets them must not compile (ADR-049).
        for (String name : List.of("live", "peekLive")) {
            Method method = InventoryBridge.class.getMethod(name, int.class);
            assertThat(method.isAnnotationPresent(MainThread.class)).as(name).isTrue();
            assertThat(method.isDefault()).as(name).isFalse();
        }
    }

    /** ADR-051: these change or search the live world, and their names do not say so. */
    @Test
    void theEntityCallsOfAdr051AreMainThreadExceptTheRacyReads() throws Exception {
        for (Method method :
                List.of(
                        WorldBridge.class.getMethod(
                                "entitiesIntersecting", Vec3d.class, Vec3d.class),
                        WorldBridge.class.getMethod(
                                "createEntity", LocationRecord.class, String.class, boolean.class),
                        WorldBridge.class.getMethod("addEntity", EntityBridge.class),
                        EntityBridge.class.getMethod(
                                "startRiding", EntityBridge.class, boolean.class),
                        EntityBridge.class.getMethod("stopRiding"),
                        EntityBridge.class.getMethod("loot"))) {
            assertThat(method.isAnnotationPresent(MainThread.class)).as(method.getName()).isTrue();
        }
        for (Method method :
                List.of(
                        EntityBridge.class.getMethod("isInWorld"),
                        EntityBridge.class.getMethod("origin"),
                        LivingEntityBridge.class.getMethod("age"))) {
            assertThat(method.isAnnotationPresent(AnyThread.class)).as(method.getName()).isTrue();
        }
    }

    /** ADR-057 section 8: settings are racy to read; a horse's container belongs to the tick. */
    @Test
    void minecartsAndHorsesAreReadOnAnyThreadAndWrittenOnTheMainThread() throws Exception {
        assertThat(TYPES).contains(MinecartBridge.class, HorseBridge.class);
        for (Class<?> type : List.of(MinecartBridge.class, HorseBridge.class)) {
            for (Method method : type.getDeclaredMethods()) {
                boolean mainThread =
                        method.getReturnType() == void.class
                                || method.getName().equals("inventory");
                assertThat(method.isAnnotationPresent(MainThread.class))
                        .as(type.getSimpleName() + "." + method.getName())
                        .isEqualTo(mainThread);
            }
        }
        for (String name : List.of("minecart", "horse")) {
            assertThat(EntityBridge.class.getMethod(name).isAnnotationPresent(AnyThread.class))
                    .as("EntityBridge." + name)
                    .isTrue();
        }
    }

    @Test
    void everyMethodDeclaresAThreadContract() {
        for (Class<?> type : TYPES) {
            boolean typeLevel =
                    type.isAnnotationPresent(MainThread.class)
                            || type.isAnnotationPresent(AnyThread.class);
            for (Method method : type.getDeclaredMethods()) {
                if (method.isSynthetic()) {
                    continue; // lambda bodies of default methods
                }
                boolean declared =
                        typeLevel
                                || method.isAnnotationPresent(MainThread.class)
                                || method.isAnnotationPresent(AnyThread.class);
                assertThat(declared).as(type.getSimpleName() + "." + method.getName()).isTrue();
            }
        }
    }

    /**
     * Every player hook is {@code @AnyThread} to subscribe to, and the set is closed: a new hook
     * fails this test until its author decides, in {@link #OFF_MAIN_THREAD_HOOKS}, whether it may
     * fire off the main thread. ADR-009 Amendment A allows {@code preLogin}; its Amendment F adds
     * {@code tabComplete}.
     */
    private static final java.util.Set<String> OFF_MAIN_THREAD_HOOKS =
            java.util.Set.of("preLogin", "tabComplete");

    @Test
    void playerHooksAreAnyThreadAndOnlyTheListedOnesFireOffTheMainThread() {
        java.util.Set<String> names =
                java.util.Arrays.stream(PlayerHooks.class.getDeclaredMethods())
                        .peek(m ->
                                assertThat(m.isAnnotationPresent(AnyThread.class))
                                        .as(m.getName())
                                        .isTrue())
                        .map(Method::getName)
                        .collect(Collectors.toSet());
        assertThat(names)
                .containsExactlyInAnyOrder(
                        "join",
                        "quit",
                        "chat",
                        "changedWorld",
                        "respawn",
                        "preLogin",
                        "login",
                        "kick",
                        "move",
                        "bucket",
                        "command",
                        "gameModeChange",
                        "foodChange",
                        "consume",
                        "bedEnter",
                        "bedLeave",
                        "fish",
                        "lecternTake",
                        "eggThrow",
                        "spawnLocation",
                        "localeChange",
                        "tabComplete",
                        "suggestions",
                        "respawned",
                        "track",
                        "untrack",
                        "spawnPoint",
                        "attack",
                        "stopUsing",
                        "bedFail",
                        "deepSleep",
                        "spectate",
                        "attackCooldown",
                        "disconnected",
                        "recipeDiscover",
                        "slotChange",
                        "exhaustion",
                        "statistic",
                        "chatDecorate",
                        "commandList",
                        "recipeClick",
                        "advancement",
                        "input",
                        "items",
                        "experience");
        assertThat(names).containsAll(OFF_MAIN_THREAD_HOOKS);
        assertThat(OFF_MAIN_THREAD_HOOKS).containsExactlyInAnyOrder("preLogin", "tabComplete");
    }

    /**
     * ADR-009 Amendment H: the two profile hooks fire on the thread that makes the lookup. The set
     * stays closed: a new profile hook fails here until the architect decides.
     */
    @Test
    void theProfileHooksAreTheOnesAmendmentHLetsOffTheMainThread() {
        assertThat(
                        java.util.Arrays.stream(ProfileHooks.class.getDeclaredMethods())
                                .filter(m -> HookPoint.class == m.getReturnType())
                                .map(Method::getName))
                .containsExactlyInAnyOrder("lookup", "fill");
    }

    /**
     * ADR-009 Amendment G: the server ping fires on a pool of its own. It is the only hook directly
     * on {@code ServerInfoBridge}; those of {@link ServerHooks} fire on the main thread, and that
     * set is closed too.
     */
    @Test
    void theServerPingIsTheOnlyServerHookOffTheMainThread() throws Exception {
        assertThat(
                        java.util.Arrays.stream(ServerInfoBridge.class.getDeclaredMethods())
                                .filter(m -> HookPoint.class == m.getReturnType())
                                .map(Method::getName))
                .containsExactly("ping");
        assertThat(ServerInfoBridge.class.getMethod("ping").isAnnotationPresent(AnyThread.class))
                .isTrue();
        assertThat(
                        java.util.Arrays.stream(ServerHooks.class.getDeclaredMethods())
                                .filter(m -> HookPoint.class == m.getReturnType())
                                .map(Method::getName))
                .containsExactlyInAnyOrder(
                        "tickStart",
                        "tickEnd",
                        "reloaded",
                        "whitelistToggle",
                        "whitelistEntry",
                        "whitelistCheck");
    }

    /** ADR-070: what the new hooks hand out can only be used on the main thread. */
    @Test
    void theViewsOfAdr070AreMainThreadAndTheHookAccessorsAnyThread() throws Exception {
        for (Class<?> view :
                List.of(
                        RaidBridge.class,
                        MerchantBridge.class,
                        AnvilState.class,
                        EnchantState.class)) {
            assertThat(TYPES).contains(view);
            assertThat(view.isAnnotationPresent(MainThread.class)).as(view.getName()).isTrue();
        }
        for (Class<?> hooks :
                List.of(
                        MenuHooks.class,
                        FurnaceHooks.class,
                        ChunkHooks.class,
                        BorderHooks.class,
                        RaidHooks.class,
                        ServerHooks.class,
                        ProfileHooks.class)) {
            assertThat(TYPES).contains(hooks);
            for (Method method : hooks.getDeclaredMethods()) {
                if (!method.isSynthetic()) {
                    assertThat(method.isAnnotationPresent(AnyThread.class))
                            .as(hooks.getSimpleName() + "." + method.getName())
                            .isTrue();
                }
            }
        }
        for (String name : List.of("anvil", "merchant", "enchanting", "recipeKey")) {
            assertThat(InventoryBridge.class.getMethod(name).isAnnotationPresent(MainThread.class))
                    .as("InventoryBridge." + name)
                    .isTrue();
        }
        assertThat(
                        PlayerBridge.class
                                .getMethod("craftingGrid")
                                .isAnnotationPresent(MainThread.class))
                .isTrue();
        for (String name : List.of("all", "byKey")) {
            assertThat(
                            java.util.Arrays.stream(RecipeDirectory.class.getDeclaredMethods())
                                    .filter(m -> m.getName().equals(name))
                                    .allMatch(m -> m.isAnnotationPresent(MainThread.class)))
                    .as(name)
                    .isTrue();
        }
    }

    /** ADR-071: the hooks are subscribed from any thread; none of them fires off the server one. */
    @Test
    void theHookAccessorsOfAdr071AreAnyThreadAndTheAdvancementViewMainThread() throws Exception {
        for (Class<?> hooks :
                List.of(
                        PlayerInputHooks.class,
                        ItemUseHooks.class,
                        ExperienceHooks.class,
                        MachineBlockHooks.class,
                        CombatHooks.class,
                        AnimalHooks.class,
                        MobHooks.class,
                        BlockHooks.class,
                        EntityHooks.class,
                        MenuHooks.class,
                        ProjectileHooks.class,
                        PortalHooks.class)) {
            assertThat(TYPES).contains(hooks);
            for (Method method : hooks.getDeclaredMethods()) {
                if (!method.isSynthetic()) {
                    assertThat(method.isAnnotationPresent(AnyThread.class))
                            .as(hooks.getSimpleName() + "." + method.getName())
                            .isTrue();
                }
            }
        }
        assertThat(AdvancementView.class.isAnnotationPresent(MainThread.class)).isTrue();
        assertThat(BlockBridge.class.getMethod("gameEvents").isAnnotationPresent(AnyThread.class))
                .isTrue();
    }

    /** ADR-070 Amendment A: the raid a raider hands out is a main thread view. */
    @Test
    void aRaiderIsReadOnAnyThreadExceptItsRaidAndWrittenOnTheMainThread() throws Exception {
        assertThat(TYPES).contains(RaiderBridge.class);
        for (Method method : RaiderBridge.class.getDeclaredMethods()) {
            boolean mainThread =
                    method.getName().startsWith("set") || method.getName().equals("raid");
            assertThat(method.isAnnotationPresent(MainThread.class))
                    .as("RaiderBridge." + method.getName())
                    .isEqualTo(mainThread);
        }
        assertThat(EntityBridge.class.getMethod("raider").isAnnotationPresent(AnyThread.class))
                .isTrue();
    }

    /** ADR-066 Amendment A: a release that could be queued would be lost while the server stops. */
    @Test
    void pluginTicketsAreReadOnAnyThreadAndChangedOnTheMainThread() throws Exception {
        for (Method method :
                List.of(
                        WorldBridge.class.getMethod(
                                "addPluginTicket", int.class, int.class, String.class),
                        WorldBridge.class.getMethod(
                                "removePluginTicket", int.class, int.class, String.class),
                        WorldBridge.class.getMethod("removePluginTickets", String.class))) {
            assertThat(method.isAnnotationPresent(MainThread.class)).as(method.getName()).isTrue();
        }
        for (Method method :
                List.of(
                        WorldBridge.class.getMethod("pluginTicketOwners", int.class, int.class),
                        WorldBridge.class.getMethod("pluginTickets"))) {
            assertThat(method.isAnnotationPresent(AnyThread.class)).as(method.getName()).isTrue();
        }
    }

    /** ADR-071 "Mob data": plain state is racy to read, as on Paper, and written by the tick. */
    @Test
    void mobDataIsReadOnAnyThreadAndWrittenOnTheMainThread() throws Exception {
        List<Class<?>> views =
                List.of(
                        SlimeBridge.class,
                        SheepBridge.class,
                        ShulkerBridge.class,
                        PiglinBridge.class,
                        EnderDragonBridge.class,
                        ExperienceOrbBridge.class);
        assertThat(TYPES).containsAll(views);
        for (Class<?> type : views) {
            for (Method method : type.getDeclaredMethods()) {
                assertThat(method.isAnnotationPresent(MainThread.class))
                        .as(type.getSimpleName() + "." + method.getName())
                        .isEqualTo(method.getName().startsWith("set"));
            }
        }
        for (Method method :
                List.of(
                        LivingEntityBridge.class.getMethod("slime"),
                        LivingEntityBridge.class.getMethod("sheep"),
                        LivingEntityBridge.class.getMethod("shulker"),
                        LivingEntityBridge.class.getMethod("piglin"),
                        LivingEntityBridge.class.getMethod("enderDragon"),
                        LivingEntityBridge.class.getMethod("carriedInventory"),
                        LivingEntityBridge.class.getMethod("arrowsInBody"),
                        EntityBridge.class.getMethod("experienceOrb"),
                        PlayerBridge.class.getMethod("experienceCooldown"))) {
            assertThat(method.isDefault()).as(method.getName()).isTrue();
            assertThat(method.isAnnotationPresent(AnyThread.class)).as(method.getName()).isTrue();
        }
        for (Method method :
                List.of(
                        LivingEntityBridge.class.getMethod(
                                "setArrowsInBody", int.class, boolean.class),
                        PlayerBridge.class.getMethod("setExperienceCooldown", int.class),
                        PlayerBridge.class.getMethod(
                                "closeInventory", InventoryClose.Reason.class))) {
            assertThat(method.isDefault()).as(method.getName()).isTrue();
            assertThat(method.isAnnotationPresent(MainThread.class)).as(method.getName()).isTrue();
        }
    }

    /** ADR-009 Amendment J: the new handle is pushed to the wrapper, never fetched off-thread. */
    @Test
    void theHandleIsFetchedOnTheMainThreadAndPushedForEveryOther() throws Exception {
        assertThat(
                        EntityBridge.class
                                .getMethod("nativeHandle")
                                .isAnnotationPresent(MainThread.class))
                .isTrue();
        assertThat(
                        RetainedWrapper.class
                                .getMethod("heldBy", Object.class)
                                .isAnnotationPresent(AnyThread.class))
                .isTrue();
    }
}
