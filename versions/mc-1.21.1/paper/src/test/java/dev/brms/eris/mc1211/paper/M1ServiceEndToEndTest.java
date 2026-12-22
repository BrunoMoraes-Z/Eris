// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.ProfileProperty;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Tri;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;

/**
 * Milestone M1 on the Paper side: permissions through the bridge, offline players, profiles, server
 * facts, services, messaging, metadata and the server-level events, with a fake bridge and the
 * {@code hello} and {@code perms} fixture plugins.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@SuppressWarnings("deprecation") // the plugin-facing API under test is partly deprecated
class M1ServiceEndToEndTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Plugin hello;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        for (String fixture : List.of("hello", "perms")) {
            Files.copy(
                    PaperBindingEndToEndTest.fixtureJar(fixture),
                    plugins.resolve(fixture + ".jar"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        hello = Bukkit.getPluginManager().getPlugin("Hello");
    }

    @AfterAll
    void stop() {
        if (binding != null) {
            binding.close();
        }
    }

    // --- Events ---------------------------------------------------------------------------

    @Test
    @Order(1)
    void pluginEnableEventsFireAfterOnEnable() {
        // Perms loads before Hello (loadbefore), so it hears Hello being enabled.
        assertThat(bridge.console.messages)
                .containsSubsequence("perms: enabled", "hello: enabled")
                .contains("perms: PluginEnableEvent Hello");
        assertThat(bridge.console.messages.indexOf("hello: enabled"))
                .isLessThan(bridge.console.messages.indexOf("perms: PluginEnableEvent Hello"));
    }

    @Test
    @Order(2)
    void serverLoadEventFiresOnceOnTheFirstTickBeforeScheduledTasks() {
        assertThat(bridge.console.messages).noneMatch(m -> m.startsWith("perms: ServerLoadEvent"));

        bridge.tick(3);

        assertThat(
                        bridge.console.messages.stream()
                                .filter(m -> m.startsWith("perms: ServerLoadEvent")))
                .containsExactly("perms: ServerLoadEvent STARTUP");
        assertThat(bridge.console.messages.indexOf("perms: ServerLoadEvent STARTUP"))
                .isLessThan(bridge.console.messages.indexOf("hello: scheduled task ran"));
    }

    // --- Permissions ----------------------------------------------------------------------

    @Test
    @Order(10)
    void declaredPermissionsAreBridgeNodesOwnedByThePluginWithTheirDefaults() {
        var nodes = bridge.permissions;
        assertThat(nodes.node("perms.use")).isPresent();
        assertThat(nodes.node("perms.use").get().owner()).isEqualTo(ProviderKind.PLUGIN);
        assertThat(nodes.node("perms.use").get().defaultValue())
                .isEqualTo(dev.brms.eris.bridge.PermissionDefault.TRUE);
        assertThat(nodes.node("perms.admin").get().defaultValue())
                .isEqualTo(dev.brms.eris.bridge.PermissionDefault.OP);
        // Declared false, but a child of the operator default perms.admin: operators have it, as
        // in Bukkit (children of the default permissions are expanded).
        assertThat(nodes.node("perms.secret").get().defaultValue())
                .isEqualTo(dev.brms.eris.bridge.PermissionDefault.OP);
        assertThat(nodes.node("perms.denied").get().defaultValue())
                .isEqualTo(dev.brms.eris.bridge.PermissionDefault.NOT_OP);
        assertThat(nodes.node("perms.use").get().description()).isEqualTo("Use the fixture");
        assertThat(Bukkit.getPluginManager().getPermission("perms.admin").getChildren())
                .containsEntry("perms.use", true);
    }

    @Test
    @Order(11)
    void defaultsDecideWhenNobodyAnswers() {
        FakeBridge.FakePlayer pat = bridge.connect("Pat");
        Player player = Bukkit.getPlayer("Pat");

        assertThat(player.hasPermission("perms.use")).isTrue();
        assertThat(player.hasPermission("perms.admin")).isFalse();
        assertThat(player.hasPermission("perms.secret")).isFalse();
        assertThat(player.hasPermission("perms.denied")).isTrue();
        assertThat(player.hasPermission("nobody.declared.this")).isFalse();
        assertThat(player.hasPermission(new Permission("loose", PermissionDefault.TRUE))).isTrue();
        assertThat(player.isPermissionSet("perms.use")).isTrue();
        assertThat(player.isPermissionSet("perms.admin")).isFalse();
        assertThat(pat.name).isEqualTo("Pat");
    }

    @Test
    @Order(12)
    void operatorsGetOpDefaultsAndUnknownNodesButNotNotOpOnes() {
        bridge.connect("Olive");
        Player olive = Bukkit.getPlayer("Olive");
        bridge.permissions.invalidations.set(0);

        olive.setOp(true);

        assertThat(olive.isOp()).isTrue();
        assertThat(Bukkit.getOfflinePlayer(olive.getUniqueId()).isOp()).isTrue();
        assertThat(olive.hasPermission("perms.admin")).isTrue();
        assertThat(olive.hasPermission("perms.denied")).isFalse();
        assertThat(olive.hasPermission("nobody.declared.this")).isTrue();
        assertThat(bridge.permissions.invalidations.get()).isPositive();
        assertThat(Bukkit.getOperators()).extracting(OfflinePlayer::getName).contains("Olive");
    }

    @Test
    @Order(13)
    void attachmentsAnswerExplicitlyAndAnExplicitFalseBeatsOp() {
        Player pat = Bukkit.getPlayer("Pat");
        Player olive = Bukkit.getPlayer("Olive");
        bridge.permissions.invalidated.clear();

        PermissionAttachment attachment = pat.addAttachment(hello);
        attachment.setPermission("perms.secret", true);
        assertThat(pat.hasPermission("perms.secret")).isTrue();
        assertThat(pat.isPermissionSet("perms.secret")).isTrue();
        assertThat(pat.getEffectivePermissions())
                .anyMatch(i -> i.getPermission().equals("perms.secret") && i.getValue());
        assertThat(bridge.permissions.invalidated).contains(pat.getUniqueId());

        attachment.unsetPermission("perms.secret");
        assertThat(pat.hasPermission("perms.secret")).isFalse();
        pat.removeAttachment(attachment);

        PermissionAttachment deny = olive.addAttachment(hello, "perms.admin", false);
        assertThat(olive.hasPermission("perms.admin")).isFalse();
        olive.removeAttachment(deny);
        assertThat(olive.hasPermission("perms.admin")).isTrue();
    }

    @Test
    @Order(14)
    void attachmentChildrenAreExpandedThroughTheDeclaredParent() {
        Player pat = Bukkit.getPlayer("Pat");

        PermissionAttachment attachment = pat.addAttachment(hello, "perms.admin", true);

        assertThat(pat.hasPermission("perms.secret")).isTrue();
        assertThat(pat.hasPermission("perms.admin")).isTrue();
        pat.removeAttachment(attachment);
        assertThat(pat.hasPermission("perms.secret")).isFalse();
    }

    @Test
    @Order(15)
    void modAnswersBeatDefaultsButNotPluginAttachmentsOnPluginNodes() {
        Player pat = Bukkit.getPlayer("Pat");

        bridge.permissions.mod.put("ftb.only.node", Tri.TRUE);
        bridge.permissions.mod.put("perms.use", Tri.FALSE);
        try {
            // A mod grant of a node the plugin side does not know.
            assertThat(pat.hasPermission("ftb.only.node")).isTrue();
            // The plugin default is TRUE, but a MOD denial comes first (defaults are DEFAULT's).
            assertThat(pat.hasPermission("perms.use")).isFalse();
            // An explicit plugin attachment comes before the MOD answer for a plugin-owned node.
            PermissionAttachment attachment = pat.addAttachment(hello, "perms.use", true);
            assertThat(pat.hasPermission("perms.use")).isTrue();
            pat.removeAttachment(attachment);
        } finally {
            bridge.permissions.mod.clear();
        }
    }

    @Test
    @Order(15)
    void modAnswersReachUnregisteredPermissionObjectsAndIsPermissionSet() {
        Player pat = Bukkit.getPlayer("Pat");
        Permission loose = new Permission("loose.mod", PermissionDefault.FALSE);
        bridge.permissions.mod.put("loose.mod", Tri.TRUE);
        try {
            assertThat(pat.hasPermission(loose)).isTrue();
            assertThat(pat.isPermissionSet("loose.mod")).isTrue();
        } finally {
            bridge.permissions.mod.clear();
        }
        assertThat(pat.hasPermission(loose)).isFalse();
        assertThat(pat.isPermissionSet("loose.mod")).isFalse();
    }

    @Test
    @Order(16)
    void theChildrenOfADefaultPermissionAreDefaultsForThePlayerLikeInBukkit() {
        // ChestShop: shop.* is default true; shop.buy has no default of its own (OP) and is a
        // child.
        var manager = Bukkit.getPluginManager();
        manager.addPermission(new Permission("kids.buy", PermissionDefault.OP));
        manager.addPermission(new Permission("kids.deep", PermissionDefault.FALSE));
        manager.addPermission(
                new Permission(
                        "kids.mid",
                        "",
                        PermissionDefault.FALSE,
                        java.util.Map.of("kids.deep", true)));
        manager.addPermission(
                new Permission(
                        "kids.all",
                        "",
                        PermissionDefault.TRUE,
                        java.util.Map.of("kids.buy", true, "kids.mid", true, "kids.off", false)));
        manager.addPermission(new Permission("kids.off", PermissionDefault.OP));
        manager.addPermission(
                new Permission(
                        "kids.ops",
                        "",
                        PermissionDefault.OP,
                        java.util.Map.of("kids.opchild", true)));
        manager.addPermission(new Permission("kids.opchild", PermissionDefault.FALSE));
        Player pat = Bukkit.getPlayer("Pat");

        assertThat(pat.hasPermission("kids.all")).isTrue();
        assertThat(pat.hasPermission("kids.buy")).isTrue();
        assertThat(pat.hasPermission("kids.mid")).isTrue();
        assertThat(pat.hasPermission("kids.deep")).isTrue();
        // A child of an operator default stays for operators; a false child is not granted.
        assertThat(pat.hasPermission("kids.opchild")).isFalse();
        assertThat(pat.hasPermission("kids.off")).isFalse();
        assertThat(bridge.permissions.node("kids.buy").get().defaultValue())
                .isEqualTo(dev.brms.eris.bridge.PermissionDefault.TRUE);
        assertThat(bridge.permissions.node("kids.opchild").get().defaultValue())
                .isEqualTo(dev.brms.eris.bridge.PermissionDefault.OP);
    }

    @Test
    @Order(16)
    void aModOwnedNodeKeepsItsOwnerWhenAPluginDeclaresTheSameName() {
        bridge.permissions.registerNode(
                new dev.brms.eris.bridge.PermissionNodeSpec(
                        "shared.node",
                        "",
                        dev.brms.eris.bridge.PermissionDefault.FALSE,
                        ProviderKind.MOD));

        Bukkit.getPluginManager()
                .addPermission(new Permission("shared.node", PermissionDefault.TRUE));

        assertThat(bridge.permissions.node("shared.node").get().owner())
                .isEqualTo(ProviderKind.MOD);
        assertThat(bridge.permissions.node("shared.node").get().defaultValue())
                .isEqualTo(dev.brms.eris.bridge.PermissionDefault.FALSE);
    }

    @Test
    @Order(17)
    void runtimePermissionsRegisterAndUnregisterNodes() {
        var manager = Bukkit.getPluginManager();
        manager.addPermission(new Permission("perms.dynamic", "Added later", PermissionDefault.OP));

        assertThat(bridge.permissions.node("perms.dynamic")).isPresent();
        assertThatThrownBy(() -> manager.addPermission(new Permission("perms.dynamic")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already defined");
        assertThat(manager.getDefaultPermissions(true))
                .extracting(Permission::getName)
                .contains("perms.dynamic");
        assertThat(manager.getDefaultPermissions(false))
                .extracting(Permission::getName)
                .doesNotContain("perms.dynamic");

        manager.removePermission("perms.dynamic");

        // As on Paper only the registry entry goes: it stays a default permission for operators
        // (ADR-014 Amendment D.3.4), so the bridge keeps answering it from that default.
        assertThat(manager.getPermission("perms.dynamic")).isNull();
        assertThat(manager.getDefaultPermissions(true))
                .extracting(Permission::getName)
                .contains("perms.dynamic");
        assertThat(bridge.permissions.node("perms.dynamic").orElseThrow().defaultValue())
                .isEqualTo(dev.brms.eris.bridge.PermissionDefault.OP);
    }

    @Test
    @Order(18)
    void changingAPermissionDefaultRefreshesTheNode() {
        Permission permission = Bukkit.getPluginManager().getPermission("perms.secret");

        permission.setDefault(PermissionDefault.TRUE);

        assertThat(bridge.permissions.node("perms.secret").get().defaultValue())
                .isEqualTo(dev.brms.eris.bridge.PermissionDefault.TRUE);
        assertThat(Bukkit.getPlayer("Pat").hasPermission("perms.secret")).isTrue();
        permission.setDefault(PermissionDefault.FALSE);
        assertThat(Bukkit.getPlayer("Pat").hasPermission("perms.secret")).isFalse();
    }

    @Test
    @Order(19)
    void permissionSubscriptionsAreTracked() {
        Player pat = Bukkit.getPlayer("Pat");
        var manager = Bukkit.getPluginManager();
        assertThat(manager.getDefaultPermSubscriptions(false)).isNotEmpty();

        PermissionAttachment attachment = pat.addAttachment(hello, "perms.secret", true);

        assertThat(manager.getPermissionSubscriptions("perms.secret")).isNotEmpty();
        pat.removeAttachment(attachment);
    }

    @Test
    @Order(20)
    void pluginPermissionProvidersAnswerAsPluginProvidersAndCanBeRemoved() {
        UUID pat = Bukkit.getPlayer("Pat").getUniqueId();
        PermissionProvider luck =
                (subject, node) ->
                        subject.equals(pat) && node.equals("luck.fly") ? Tri.TRUE : Tri.UNDEFINED;
        Bukkit.getServicesManager()
                .register(PermissionProvider.class, luck, hello, ServicePriority.Normal);

        assertThat(Bukkit.getPlayer("Pat").hasPermission("luck.fly")).isTrue();
        assertThat(Bukkit.getPlayer("Olive").hasPermission("luck.fly"))
                .isTrue(); // op, unknown node
        bridge.connect("Quinn");
        assertThat(Bukkit.getPlayer("Quinn").hasPermission("luck.fly")).isFalse();
        assertThat(bridge.console.messages)
                .contains("perms: ServiceRegisterEvent PermissionProvider");

        Bukkit.getServicesManager().unregister(PermissionProvider.class, luck);

        assertThat(Bukkit.getPlayer("Pat").hasPermission("luck.fly")).isFalse();
        assertThat(bridge.console.messages)
                .contains("perms: ServiceUnregisterEvent PermissionProvider");
    }

    @Test
    @Order(21)
    void aThrowingProviderIsContainedAndARecursingOneDoesNotRecurse() {
        Player pat = Bukkit.getPlayer("Pat");
        PermissionProvider broken =
                (subject, node) -> {
                    throw new IllegalStateException("provider bug");
                };
        PermissionProvider recursive =
                (subject, node) -> {
                    // Like a Vault SuperPerms provider: asks the player, which asks the bridge.
                    pat.hasPermission("inner." + node);
                    return Tri.UNDEFINED;
                };
        Bukkit.getServicesManager()
                .register(PermissionProvider.class, broken, hello, ServicePriority.High);
        Bukkit.getServicesManager()
                .register(PermissionProvider.class, recursive, hello, ServicePriority.Low);
        try {
            assertThat(pat.hasPermission("perms.use")).isTrue();
            assertThat(pat.hasPermission("anything.else")).isFalse();
        } finally {
            Bukkit.getServicesManager().unregisterAll(hello);
        }
    }

    @Test
    @Order(22)
    void permissionChecksWorkFromOtherThreadsAndSeeAttachmentChangesFromThem() throws Exception {
        Player pat = Bukkit.getPlayer("Pat");
        AtomicBoolean seen = new AtomicBoolean();
        Thread worker =
                new Thread(() -> {
                    PermissionAttachment attachment = pat.addAttachment(hello, "async.node", true);
                    seen.set(pat.hasPermission("async.node"));
                    pat.removeAttachment(attachment);
                });
        worker.start();
        worker.join();

        assertThat(seen).isTrue();
        assertThat(pat.hasPermission("async.node")).isFalse();
        // Invalidation requested off the main thread is delivered on the next tick.
        bridge.permissions.invalidated.clear();
        bridge.tick(1);
        assertThat(bridge.permissions.invalidated).contains(pat.getUniqueId());
    }

    @Test
    @Order(23)
    void theConsoleHoldsEverythingUnlessAnAttachmentDenies() {
        var console = Bukkit.getConsoleSender();
        assertThat(console.hasPermission("anything")).isTrue();

        PermissionAttachment deny = console.addAttachment(hello, "console.denied", false);

        assertThat(console.hasPermission("console.denied")).isFalse();
        assertThat(console.hasPermission("console.other")).isTrue();
        console.removeAttachment(deny);
        assertThat(console.hasPermission("console.denied")).isTrue();
    }

    // --- Offline players ------------------------------------------------------------------

    @Test
    @Order(30)
    void offlinePlayersResolveByUuidAndNameLikePaper() {
        UUID uuid = UUID.randomUUID();
        FakeDirectory.Entry entry = bridge.directory.known(uuid, "Rowan");
        entry.first = 1_000L;
        entry.last = 2_000L;
        entry.banned = true;

        OfflinePlayer byUuid = Bukkit.getOfflinePlayer(uuid);
        OfflinePlayer byName = Bukkit.getOfflinePlayer("rowan");

        assertThat(byUuid.getName()).isEqualTo("Rowan");
        assertThat(byUuid.getUniqueId()).isEqualTo(uuid);
        assertThat(byUuid.hasPlayedBefore()).isTrue();
        assertThat(byUuid.getFirstPlayed()).isEqualTo(1_000L);
        assertThat(byUuid.getLastPlayed()).isEqualTo(2_000L);
        assertThat(byUuid.isOnline()).isFalse();
        assertThat(byUuid.getPlayer()).isNull();
        assertThat(byUuid.isBanned()).isTrue();
        assertThat(byName).isEqualTo(byUuid);
        assertThat(Bukkit.getOfflinePlayerIfCached("Rowan")).isEqualTo(byUuid);
        assertThat(Bukkit.getOfflinePlayerIfCached("Nobody")).isNull();
        assertThat(Bukkit.getPlayerUniqueId("Rowan")).isEqualTo(uuid);
        assertThat(byUuid.serialize()).containsEntry("UUID", uuid.toString());
        assertThat(Bukkit.getBannedPlayers()).contains(byUuid);
    }

    @Test
    @Order(31)
    void anUnknownNameGetsTheOfflineModeUuidAndOnlinePlayersAreTheSameObject() {
        OfflinePlayer ghost = Bukkit.getOfflinePlayer("Ghost");

        assertThat(ghost.getUniqueId())
                .isEqualTo(
                        UUID.nameUUIDFromBytes(
                                "OfflinePlayer:Ghost".getBytes(StandardCharsets.UTF_8)));
        assertThat(ghost.getName()).isEqualTo("Ghost");
        assertThat(ghost.hasPlayedBefore()).isFalse();
        assertThat(Bukkit.getOfflinePlayer(Bukkit.getPlayer("Pat").getUniqueId()))
                .isSameAs(Bukkit.getPlayer("Pat"));
        assertThat(Bukkit.getOfflinePlayer("Pat")).isSameAs(Bukkit.getPlayer("Pat"));
    }

    @Test
    @Order(32)
    void whitelistAndOpStateGoThroughTheBridge() {
        UUID uuid = UUID.randomUUID();
        bridge.directory.known(uuid, "Sasha");
        OfflinePlayer sasha = Bukkit.getOfflinePlayer(uuid);

        sasha.setWhitelisted(true);
        sasha.setOp(true);

        assertThat(sasha.isWhitelisted()).isTrue();
        assertThat(Bukkit.getWhitelistedPlayers()).contains(sasha);
        assertThat(Bukkit.getOperators()).contains(sasha);
        assertThat(Bukkit.getOfflinePlayers()).contains(sasha);
        assertThat(bridge.permissions.isOp(uuid)).isTrue();
        sasha.setWhitelisted(false);
        assertThat(Bukkit.getWhitelistedPlayers()).doesNotContain(sasha);
    }

    @Test
    @Order(33)
    void offlinePlayerReadsFromAnotherThreadUseTheLastSnapshot() throws Exception {
        UUID uuid = UUID.randomUUID();
        bridge.directory.known(uuid, "Tamsin");
        OfflinePlayer tamsin = Bukkit.getOfflinePlayer(uuid);
        assertThat(tamsin.getName()).isEqualTo("Tamsin"); // snapshot taken on the main thread

        CompletableFuture<String> name = CompletableFuture.supplyAsync(tamsin::getName);

        assertThat(name.get()).isEqualTo("Tamsin");
    }

    // --- Profiles -------------------------------------------------------------------------

    @Test
    @Order(40)
    void profilesCarryNameIdAndPropertiesAndCompleteFromTheCache() {
        UUID id = UUID.randomUUID();
        bridge.profiles.profiles.put(
                id,
                new ProfileData(
                        id,
                        "Ulla",
                        List.of(new ProfileProperty("textures", "dGV4", Optional.of("sig")))));

        var profile = Bukkit.createProfile(id);

        assertThat(profile.isComplete()).isFalse();
        assertThat(profile.completeFromCache()).isTrue();
        assertThat(profile.getName()).isEqualTo("Ulla");
        assertThat(profile.getId()).isEqualTo(id);
        assertThat(profile.hasProperty("textures")).isTrue();
        assertThat(profile.getProperties()).hasSize(1);
        profile.setProperty(new com.destroystokyo.paper.profile.ProfileProperty("x", "y"));
        assertThat(profile.removeProperty("x")).isTrue();
        assertThat(profile.clone()).isEqualTo(profile);
        assertThat(Bukkit.createProfile("Vic").getName()).isEqualTo("Vic");
        assertThat(Bukkit.createProfile(id, "Zed").getName()).isEqualTo("Zed");
        assertThat(Bukkit.createPlayerProfile(id).getUniqueId()).isEqualTo(id);
        assertThat(profile.update().join().getName()).isEqualTo("Ulla");
    }

    @Test
    @Order(41)
    void aPlayersProfileIsTheOneItJoinedWith() {
        Player pat = Bukkit.getPlayer("Pat");
        bridge.profiles.profiles.put(
                pat.getUniqueId(),
                new ProfileData(
                        pat.getUniqueId(),
                        "Pat",
                        List.of(new ProfileProperty("textures", "abc", Optional.empty()))));

        var profile = pat.getPlayerProfile();

        assertThat(profile.getName()).isEqualTo("Pat");
        assertThat(profile.getId()).isEqualTo(pat.getUniqueId());
        assertThat(profile.hasProperty("textures")).isTrue();
        assertThat(Bukkit.getOfflinePlayer(pat.getUniqueId()).getPlayerProfile().getName())
                .isEqualTo("Pat");
    }

    // --- Server facts ---------------------------------------------------------------------

    @Test
    @Order(50)
    void serverFactsComeFromTheBridge() {
        assertThat(Bukkit.getMaxPlayers()).isEqualTo(20);
        assertThat(Bukkit.getMotd()).isEqualTo("\u00a7aAn Eris test server");
        assertThat(Bukkit.getIp()).isEmpty();
        assertThat(Bukkit.getPort()).isEqualTo(25999);
        assertThat(Bukkit.getWorldContainer().toPath()).isEqualTo(Path.of("world-container"));
        assertThat(Bukkit.getPluginsFolder().toPath()).isEqualTo(Path.of("plugins"));
        assertThat(Bukkit.getTPS()).containsExactly(20.0, 19.5, 19.0);
        assertThat(Bukkit.getAverageTickTime()).isEqualTo(12.5);
        assertThat(Bukkit.hasWhitelist()).isFalse();
        assertThat(Bukkit.getOnlinePlayers()).extracting(Player::getName).contains("Pat", "Olive");
        assertThat(Bukkit.matchPlayer("pa")).extracting(Player::getName).containsExactly("Pat");
    }

    @Test
    @Order(51)
    void broadcastsReachEveryoneOrOnlyHoldersOfAPermission() {
        FakeBridge.FakePlayer pat =
                bridge.online.stream().filter(p -> p.name.equals("Pat")).findFirst().orElseThrow();
        FakeBridge.FakePlayer olive =
                bridge.online.stream()
                        .filter(p -> p.name.equals("Olive"))
                        .findFirst()
                        .orElseThrow();
        pat.messages.clear();
        olive.messages.clear();

        Bukkit.broadcastMessage("hello all");
        Bukkit.broadcast("for admins", "perms.admin");

        assertThat(pat.messages).containsExactly("hello all");
        assertThat(olive.messages).containsExactly("hello all", "for admins");
        assertThat(bridge.serverInfo.broadcasts).containsExactly("hello all", "for admins");
    }

    @Test
    @Order(52)
    void workerThreadsSeeOnlinePlayersAndNamesWithoutTouchingTheGame() throws Exception {
        UUID rowan = UUID.randomUUID();
        bridge.directory.known(rowan, "Rowan2");
        Bukkit.getOfflinePlayer("Rowan2"); // learned on the main thread

        CompletableFuture<List<String>> seen =
                CompletableFuture.supplyAsync(() -> {
                    // An instance that was never read on the main thread.
                    String byUuid = Bukkit.getOfflinePlayer(rowan).getName();
                    String byName = Bukkit.getOfflinePlayer("rowan2").getName();
                    OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached("ROWAN2");
                    Player online = Bukkit.getPlayerExact("pat");
                    return List.of(
                            String.valueOf(byUuid),
                            String.valueOf(byName),
                            String.valueOf(cached == null ? null : cached.getUniqueId()),
                            String.valueOf(online == null ? null : online.getName()),
                            String.valueOf(Bukkit.getOnlinePlayers().size()),
                            String.valueOf(Bukkit.getOperators().size()));
                });

        assertThat(seen.get(5, java.util.concurrent.TimeUnit.SECONDS))
                .containsExactly(
                        "Rowan2",
                        "Rowan2",
                        rowan.toString(),
                        "Pat",
                        String.valueOf(bridge.online.size()),
                        String.valueOf(Bukkit.getOperators().size()));
    }

    // --- Messaging, metadata, cleanup -----------------------------------------------------

    @Test
    @Order(58)
    void aReplacedPermissibleCannotBreakACheckThatComesFromTheBridge() throws Exception {
        Plugin perms = Bukkit.getPluginManager().getPlugin("Perms");
        Class<?> type =
                perms.getClass()
                        .getClassLoader()
                        .loadClass("dev.brms.eris.fixture.perms.ThrowingPermissible");
        Player pat = Bukkit.getPlayer("Pat");
        PermissibleBase thrower =
                (PermissibleBase)
                        type.getConstructor(org.bukkit.permissions.ServerOperator.class)
                                .newInstance(pat);
        AtomicBoolean foreignCalled = new AtomicBoolean();
        PermissibleBase foreign =
                new PermissibleBase(pat) {
                    @Override
                    public boolean hasPermission(String name) {
                        foreignCalled.set(true);
                        return true;
                    }

                    @Override
                    public boolean isPermissionSet(String name) {
                        foreignCalled.set(true);
                        return true;
                    }
                };
        ErisPlayer player = (ErisPlayer) pat;
        long failures = ((ErisServer) Bukkit.getServer()).pluginBoundary(perms).stats().failures();
        try {
            // A plugin's permissible that throws: contained, counted, no answer from it.
            player.permissibleSource(() -> thrower);
            assertThat(pat.hasPermission("replaced.node")).isFalse();
            assertThat(((ErisServer) Bukkit.getServer()).pluginBoundary(perms).stats().failures())
                    .isGreaterThan(failures);
            // A permissible no plugin owns is never called.
            player.permissibleSource(() -> foreign);
            assertThat(pat.hasPermission("replaced.node")).isFalse();
            assertThat(foreignCalled).isFalse();
        } finally {
            player.permissibleSource(null);
        }
    }

    @Test
    @Order(60)
    void metadataIsStoredByPlayerAndSurvivesUntilThePluginIsDisabled() {
        Player pat = Bukkit.getPlayer("Pat");

        pat.setMetadata("rank", new FixedMetadataValue(hello, "gold"));

        assertThat(pat.hasMetadata("rank")).isTrue();
        assertThat(pat.getMetadata("rank").get(0).asString()).isEqualTo("gold");
        pat.removeMetadata("rank", hello);
        assertThat(pat.hasMetadata("rank")).isFalse();
        pat.setMetadata("kept", new FixedMetadataValue(hello, 1));
    }

    @Test
    @Order(61)
    void messengerRegistersChannelsAndDropsOutgoingMessages() {
        var messenger = Bukkit.getMessenger();
        messenger.registerOutgoingPluginChannel(hello, "BungeeCord");

        assertThat(messenger.isOutgoingChannelRegistered(hello, "BungeeCord")).isTrue();
        Bukkit.getPlayer("Pat").sendPluginMessage(hello, "BungeeCord", new byte[] {1});
        Bukkit.getServer().sendPluginMessage(hello, "BungeeCord", new byte[] {1});
        assertThatThrownBy(() ->
                        Bukkit.getPlayer("Pat")
                                .sendPluginMessage(hello, "test:unregistered", new byte[0]))
                .isInstanceOf(org.bukkit.plugin.messaging.ChannelNotRegisteredException.class);
    }

    @Test
    @Order(62)
    void disablingAPluginReleasesServicesChannelsAndMetadata() {
        PermissionProvider grant =
                (subject, node) -> node.equals("gone.node") ? Tri.TRUE : Tri.UNDEFINED;
        Bukkit.getServicesManager()
                .register(PermissionProvider.class, grant, hello, ServicePriority.Normal);
        assertThat(Bukkit.getPlayer("Pat").hasPermission("gone.node")).isTrue();
        Bukkit.getServicesManager().register(String.class, "svc", hello, ServicePriority.Normal);
        assertThat(Bukkit.getServicesManager().load(String.class)).isEqualTo("svc");

        Bukkit.getPluginManager().disablePlugin(hello);

        assertThat(bridge.console.messages).contains("perms: PluginDisableEvent Hello");
        assertThat(Bukkit.getServicesManager().load(String.class)).isNull();
        // A disabled plugin's permission provider stops answering.
        assertThat(Bukkit.getPlayer("Pat").hasPermission("gone.node")).isFalse();
        assertThat(Bukkit.getMessenger().isOutgoingChannelRegistered(hello, "BungeeCord"))
                .isFalse();
        assertThat(Bukkit.getPlayer("Pat").hasMetadata("kept")).isFalse();
    }

    @Test
    @Order(63)
    void transitiveDependencyFollowsDependAndSoftdepend() {
        Plugin perms = Bukkit.getPluginManager().getPlugin("Perms");

        assertThat(
                        Bukkit.getPluginManager()
                                .isTransitiveDependency(
                                        perms.getPluginMeta(), hello.getPluginMeta()))
                .isFalse();
        assertThat(Bukkit.getPluginManager().useTimings()).isFalse();
    }

    @Test
    @Order(64)
    void paperSchedulersRunOnTheMainThreadTickAndTrackTheirState() throws Exception {
        Plugin perms = Bukkit.getPluginManager().getPlugin("Perms");
        var global = Bukkit.getGlobalRegionScheduler();
        java.util.List<String> ran = new java.util.concurrent.CopyOnWriteArrayList<>();

        var once = global.run(perms, task -> ran.add("once"));
        var delayed = global.runDelayed(perms, task -> ran.add("delayed"), 2);
        var repeating = global.runAtFixedRate(perms, task -> ran.add("repeat"), 1, 1);
        Bukkit.getRegionScheduler()
                .execute(perms, (org.bukkit.World) null, 0, 0, () -> ran.add("region"));
        assertThat(once.getExecutionState())
                .isEqualTo(
                        io.papermc.paper.threadedregions.scheduler.ScheduledTask.ExecutionState
                                .IDLE);

        bridge.tick(1);
        assertThat(ran).containsExactlyInAnyOrder("once", "region", "repeat");
        bridge.tick(1);
        assertThat(ran).contains("delayed");
        assertThat(once.getExecutionState())
                .isEqualTo(
                        io.papermc.paper.threadedregions.scheduler.ScheduledTask.ExecutionState
                                .FINISHED);
        assertThat(delayed.isRepeatingTask()).isFalse();
        assertThat(repeating.isRepeatingTask()).isTrue();

        assertThat(repeating.cancel())
                .isEqualTo(
                        io.papermc.paper.threadedregions.scheduler.ScheduledTask.CancelledState
                                .NEXT_RUNS_CANCELLED);
        assertThat(repeating.isCancelled()).isTrue();
        int before = ran.size();
        bridge.tick(2);
        assertThat(ran).hasSize(before);
        assertThatThrownBy(() -> global.runDelayed(perms, t -> {}, 0))
                .isInstanceOf(IllegalArgumentException.class);

        CompletableFuture<String> async = new CompletableFuture<>();
        Bukkit.getAsyncScheduler()
                .runNow(perms, task -> async.complete(Thread.currentThread().getName()));
        assertThat(async.get(5, java.util.concurrent.TimeUnit.SECONDS)).isNotNull();
    }

    @Test
    @Order(70)
    void leavingForgetsThePlayerStateAndDefaultSubscription() {
        FakeBridge.FakePlayer quinn =
                bridge.online.stream()
                        .filter(p -> p.name.equals("Quinn"))
                        .findFirst()
                        .orElseThrow();
        int before = Bukkit.getPluginManager().getDefaultPermSubscriptions(false).size();

        bridge.quit.fire(new dev.brms.eris.bridge.PlayerQuit(quinn));

        assertThat(Bukkit.getPluginManager().getDefaultPermSubscriptions(false))
                .hasSize(before - 1);
    }
}
