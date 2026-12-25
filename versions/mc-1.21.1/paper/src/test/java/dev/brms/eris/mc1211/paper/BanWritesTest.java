// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.brms.eris.bridge.BanEntry;
import dev.brms.eris.bridge.ProfileBan;
import dev.brms.eris.bridge.ProfileData;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.ban.IpBanList;
import org.bukkit.ban.ProfileBanList;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** Bans written by plugins (ADR-054): both lists, names that wait for Mojang, and threads. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "unchecked", "rawtypes", "removal"})
class BanWritesTest {

    private final FakeBridge bridge = new FakeBridge();
    private final List<LogRecord> logs = new CopyOnWriteArrayList<>();
    private PaperBinding binding;
    private Path toml;
    private Handler handler;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        toml = tmp.resolve("eris.toml");
        bridge.serverInfo.pluginsFolder = plugins;
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        logs.add(record);
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        Logger.getLogger("Minecraft").addHandler(handler);
    }

    @AfterAll
    void stop() {
        Logger.getLogger("Minecraft").removeHandler(handler);
        binding.close();
    }

    @BeforeEach
    void reset() throws IOException {
        bridge.serverInfo.profileBans.clear();
        bridge.serverInfo.ipBans.clear();
        bridge.serverInfo.onlineMode = true;
        bridge.profiles.owners.clear();
        bridge.profiles.lookups.clear();
        Files.deleteIfExists(toml);
        logs.clear();
    }

    private static ProfileBanList bans() {
        return (ProfileBanList) Bukkit.getServer().getBanList(BanList.Type.PROFILE);
    }

    private static UUID offline(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    private UUID owner(String name) {
        UUID uuid = UUID.randomUUID();
        bridge.profiles.owners.put(
                name.toLowerCase(java.util.Locale.ROOT), new ProfileData(uuid, name, List.of()));
        return uuid;
    }

    private UUID stored(String name, Instant created) {
        UUID uuid = UUID.randomUUID();
        bridge.serverInfo.profileBans.put(
                uuid,
                new ProfileBan(uuid, new BanEntry(name, "r", "s", created, Optional.empty())));
        return uuid;
    }

    private boolean isListed(UUID uuid) {
        return bridge.serverInfo.profileBans.containsKey(uuid);
    }

    private BanEntry written(UUID uuid) {
        return bridge.serverInfo.profileBans.get(uuid).entry();
    }

    private long logged(Level level, String part) {
        return logs.stream()
                .filter(r -> r.getLevel() == level && r.getMessage().contains(part))
                .count();
    }

    private void answer(int lookup, UUID uuid, String name) {
        bridge.profiles
                .lookups
                .get(lookup)
                .answer()
                .complete(Optional.of(new ProfileData(uuid, name, List.of())));
    }

    private <T> CompletableFuture<T> offThread(Supplier<T> call) {
        CompletableFuture<T> result = CompletableFuture.supplyAsync(call);
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!result.isDone() && System.nanoTime() < deadline) {
            bridge.tick(1);
            Thread.onSpinWait();
        }
        return result;
    }

    // ---- both list types, entries --------------------------------------------------------

    @Test
    void nameAndProfileAreOneList() {
        UUID uuid = owner("Alice");
        Bukkit.getBanList(BanList.Type.NAME).addBan("alice", "grief", (Date) null, "admin");
        assertThat(isListed(uuid)).isTrue();
        assertThat(written(uuid).target()).isEqualTo("Alice");
        assertThat(
                        Bukkit.getServer()
                                .getBanList(io.papermc.paper.ban.BanListType.PROFILE)
                                .getEntries())
                .hasSize(1);
        assertThat(bans().getBanEntries()).hasSize(1);
        assertThat(Bukkit.getOfflinePlayer(uuid).isBanned()).isTrue();
    }

    @Test
    void entriesAreCopiesThatSaveAndRemoveWrite() {
        UUID uuid = owner("Bob");
        Date end = new Date(System.currentTimeMillis() + 3_600_000);
        org.bukkit.BanEntry<PlayerProfile> entry = bans().addBan("Bob", " ", end, null);
        assertThat(entry.getReason()).isEqualTo("Banned by an operator.");
        assertThat(entry.getSource()).isEqualTo("(Unknown)");
        assertThat(entry.getExpiration()).isEqualTo(end).isNotSameAs(end);
        assertThat(entry.getTarget()).isEqualTo("Bob");
        assertThat(entry.getBanTarget().getId()).isEqualTo(uuid);

        entry.getExpiration().setTime(0);
        entry.setReason("changed");
        assertThat(written(uuid).reason()).isEqualTo("Banned by an operator.");
        entry.setExpiration(Date.from(Instant.parse("1899-12-31T04:00:00Z")));
        assertThat(entry.getExpiration()).isNull();
        entry.setCreated(null);
        entry.save();
        assertThat(written(uuid).reason()).isEqualTo("changed");
        assertThat(written(uuid).expires()).isEmpty();
        assertThat(written(uuid).created()).isAfter(Instant.now().minusSeconds(60));

        entry.remove();
        assertThat(isListed(uuid)).isFalse();
        assertThat(Bukkit.getOfflinePlayer(uuid).isBanned()).isFalse();
    }

    @Test
    void pastExpiryStillReturnsAnEntryButBansNobody() {
        UUID uuid = owner("Past");
        var entry = bans().addBan("Past", "r", new Date(1_000), "s");
        assertThat(entry).isNotNull();
        assertThat(bans().isBanned("Past")).isFalse();
        assertThat(Bukkit.getOfflinePlayer(uuid).isBanned()).isFalse();
    }

    @Test
    void preconditionsUsePapersMessages() {
        assertThatThrownBy(() -> bans().addBan((String) null, "r", (Date) null, "s"))
                .hasMessage("Ban target cannot be null");
        assertThatThrownBy(() -> bans().addBan((PlayerProfile) null, "r", (Date) null, "s"))
                .hasMessage("PlayerProfile cannot be null");
        PlayerProfile noId = Bukkit.createProfile("Nobody");
        assertThatThrownBy(() -> bans().addBan(noId, "r", (Date) null, "s"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The PlayerProfile UUID cannot be null");
        assertThatThrownBy(() -> bans().pardon((String) null)).hasMessage("Target cannot be null");
        assertThat(bans().isBanned(noId)).isFalse();
        assertThat(bridge.serverInfo.profileBans).isEmpty();
    }

    // ---- section 2: the table ------------------------------------------------------------

    @Test
    void uuidTextIsTheUuidInEveryNameCall() {
        UUID uuid = UUID.randomUUID();
        assertThat((Object) bans().addBan(uuid.toString(), "r", (Date) null, "s")).isNotNull();
        assertThat(isListed(uuid)).isTrue();
        assertThat(bans().isBanned(uuid.toString())).isTrue();
        assertThat((Object) bans().getBanEntry(uuid.toString())).isNotNull();
        bans().pardon(uuid.toString());
        assertThat(isListed(uuid)).isFalse();
        assertThat(bridge.profiles.lookups).isEmpty();
    }

    @Test
    void unknownNameWithoutMojangIdentityBansTheOfflineUuid() {
        bridge.serverInfo.onlineMode = false;
        assertThat((Object) bans().addBan("Cracked", "r", (Date) null, "s")).isNotNull();
        assertThat(isListed(offline("Cracked"))).isTrue();
        assertThat(bridge.profiles.lookups).isEmpty();
    }

    @Test
    void proxyFlagsMeanMojangIdentity() throws IOException {
        bridge.serverInfo.onlineMode = false;
        Files.writeString(toml, "[proxy.velocity]\nenabled = true\n");
        assertThat((Object) bans().addBan("Proxied", "r", (Date) null, "s")).isNull();
        assertThat(bridge.profiles.lookups).hasSize(1);
        Files.writeString(toml, "[proxy.velocity]\nenabled = true\nonline-mode = false\n");
        assertThat((Object) bans().addBan("Proxied2", "r", (Date) null, "s")).isNotNull();
        Files.writeString(toml, "[proxy]\nbungeecord = true\n");
        assertThat((Object) bans().addBan("Proxied3", "r", (Date) null, "s")).isNull();
        bans().pardon("Proxied");
        bans().pardon("Proxied3");
    }

    @Test
    void unknownHolderReadsAndPardonsByTheStoredName() {
        UUID older = stored("Gone", Instant.ofEpochSecond(1_000));
        assertThat(bans().isBanned("gone")).isTrue();
        UUID newer = stored("Gone", Instant.ofEpochSecond(2_000));
        assertThat(
                        ((org.bukkit.BanEntry<PlayerProfile>) bans().getBanEntry("GONE"))
                                .getBanTarget()
                                .getId())
                .isEqualTo(newer);

        bans().pardon("Gone");
        assertThat(isListed(older) && isListed(newer)).isTrue();
        assertThat(logged(Level.WARNING, older.toString())).isEqualTo(1);
        assertThat(logged(Level.WARNING, newer.toString())).isEqualTo(1);

        bans().pardon(newer.toString());
        bans().pardon("Gone");
        assertThat(bridge.serverInfo.profileBans).isEmpty();

        bans().pardon("Nothing");
        bans().pardon("nothing");
        assertThat(logged(Level.WARNING, "Nothing was pardoned for")).isEqualTo(1);
    }

    @Test
    void knownHolderIsPardonedAndReadByUuid() {
        UUID holder = owner("Reused");
        UUID former = stored("Reused", Instant.EPOCH);
        assertThat(bans().isBanned("Reused")).isFalse();
        assertThat((Object) bans().getBanEntry("Reused")).isNull();
        bans().addBan("Reused", "r", (Date) null, "s");
        bans().pardon("Reused");
        assertThat(isListed(holder)).isFalse();
        assertThat(isListed(former)).isTrue();
    }

    @Test
    void profileOfAnUnknownNameStandsForTheName() {
        OfflinePlayer unknown = Bukkit.getOfflinePlayer("Stranger");
        assertThat(unknown.getUniqueId()).isEqualTo(offline("Stranger"));
        assertThat((Object) unknown.ban("r", (Date) null, "s")).isNull();
        assertThat((Object) unknown.banPlayer("r")).isNull();
        assertThat(bridge.serverInfo.profileBans).isEmpty();
        assertThat(bridge.profiles.lookups).hasSize(1);

        UUID real = stored("Stranger", Instant.EPOCH);
        PlayerProfile profile = unknown.getPlayerProfile();
        assertThat(bans().isBanned(profile)).isTrue();
        assertThat((bans().getBanEntry(profile)).getBanTarget().getId()).isEqualTo(real);
        bans().pardon(profile);
        assertThat(isListed(real)).isFalse();
        answer(0, real, "Stranger"); // pardoned while waiting
        assertThat(bridge.serverInfo.profileBans).isEmpty();
    }

    // ---- a name found without proof ------------------------------------------------------

    @Test
    void aFormerHolderIsReadButNeverBannedByName() {
        UUID former = UUID.randomUUID();
        bridge.directory.known(former, "Former");
        OfflinePlayer found = Bukkit.getOfflinePlayer("Former");
        assertThat(found.getUniqueId()).isEqualTo(former);

        assertThat((Object) found.ban("r", (Date) null, "s")).isNull();
        assertThat((Object) bans().addBan(found.getPlayerProfile(), "r", (Date) null, "s"))
                .isNull();
        assertThat((Object) found.banPlayer("r")).isNull();
        assertThat((Object) Bukkit.getOfflinePlayerIfCached("Former").ban("r", (Date) null, "s"))
                .isNull();
        assertThat(isListed(former)).isFalse();
        UUID now = UUID.randomUUID();
        answer(0, now, "Former");
        assertThat(isListed(now)).isTrue();
        assertThat(isListed(former)).isFalse();

        owner("Former");
        bans().addBan(found.getPlayerProfile().getId().toString(), "old", (Date) null, "s");
        assertThat(found.isBanned()).isTrue();
    }

    @Test
    void theCurrentOwnerIsAskedBeforeTheDirectory() {
        bridge.directory.known(UUID.randomUUID(), "Taken");
        UUID holder = owner("Taken");
        OfflinePlayer found = Bukkit.getOfflinePlayer("Taken");
        assertThat(found.getUniqueId()).isEqualTo(holder);
        assertThat(Bukkit.getPlayerUniqueId("Taken")).isEqualTo(holder);
        found.ban("r", (Date) null, "s");
        assertThat(isListed(holder)).isTrue();
    }

    @Test
    void pardonOfAnUnprovenProfileGoesByTheName() {
        UUID former = stored("Old", Instant.EPOCH);
        bridge.directory.known(former, "Lent");
        OfflinePlayer found = Bukkit.getOfflinePlayer("Lent");
        UUID holder = stored("Lent", Instant.EPOCH);
        bans().pardon(found.getPlayerProfile());
        assertThat(isListed(holder)).isFalse();
        assertThat(isListed(former)).isTrue();
    }

    @Test
    void anOffThreadViewIsUnprovenToo() {
        UUID former = UUID.randomUUID();
        bridge.directory.known(former, "Cached");
        Bukkit.getOfflinePlayer("Cached"); // learned on the main thread
        offThread(() -> Bukkit.getOfflinePlayer("Cached").ban("r", (Date) null, "s")).join();
        assertThat(isListed(former)).isFalse();
        assertThat(bridge.profiles.lookups).hasSize(1);
        bans().pardon("Cached");
    }

    @Test
    void offThreadIsBannedSeesAPardonAndAnExpiry() {
        UUID uuid = stored("Lifted", Instant.EPOCH);
        OfflinePlayer view = Bukkit.getOfflinePlayer(uuid);
        assertThat(view.isBanned()).isTrue();
        bans().pardon(uuid.toString());
        bridge.serverInfo.profileBans.put(
                uuid,
                new ProfileBan(
                        uuid,
                        new BanEntry(
                                "Lifted", "r", "s", Instant.EPOCH, Optional.of(Instant.EPOCH))));
        assertThat(offThread(view::isBanned).join()).isFalse();
    }

    @Test
    void offThreadIsBannedAnswersFromTheCacheWhenNoTickComes() {
        UUID uuid = stored("Stalled", Instant.EPOCH);
        OfflinePlayer view = Bukkit.getOfflinePlayer(uuid);
        assertThat(view.isBanned()).isTrue();
        // Nothing ticks while this thread waits, as when the server thread is blocked.
        var answer = CompletableFuture.supplyAsync(view::isBanned);
        assertThat(answer).succeedsWithin(Duration.ofSeconds(5)).isEqualTo(true);
        bridge.tick(1);
    }

    @Test
    void aProfileCompletedByNameNeverBansAFormerHolder() {
        UUID former = UUID.randomUUID();
        bridge.profiles.profiles.put(former, new ProfileData(former, "Completed", List.of()));

        PlayerProfile unproven = Bukkit.createProfile("Completed");
        assertThat(unproven.completeFromCache()).isTrue();
        assertThat(unproven.getId()).isEqualTo(former);
        assertThat((Object) bans().addBan(unproven, "r", (Date) null, "s")).isNull();
        assertThat(isListed(former)).isFalse();
        bans().pardon("Completed");

        UUID holder = owner("Completed");
        PlayerProfile proven = Bukkit.createProfile("Completed");
        assertThat(proven.complete(false)).isTrue();
        assertThat(proven.getId()).isEqualTo(holder);
        bans().addBan(proven, "r", (Date) null, "s");
        assertThat(isListed(holder)).isTrue();
        assertThat(isListed(former)).isFalse();
        bridge.profiles.profiles.remove(former);
    }

    @Test
    void anOfflineUuidBanWarnsOfAnotherUuidUnderTheName() {
        bridge.serverInfo.onlineMode = false;
        UUID plugged = UUID.randomUUID();
        bridge.profiles.profiles.put(plugged, new ProfileData(plugged, "Plugged", List.of()));
        bans().addBan("Plugged", "r", (Date) null, "s");
        assertThat(isListed(offline("Plugged"))).isTrue();
        assertThat(logged(Level.WARNING, plugged.toString())).isEqualTo(1);
        bridge.profiles.profiles.remove(plugged);
    }

    @Test
    void anIpv6BanWarns() {
        Bukkit.banIP("::1");
        assertThat(logged(Level.WARNING, "IPv6")).isEqualTo(1);
        assertThat(bridge.serverInfo.ipBans).hasSize(1);
    }

    // ---- section 3: waiting for Mojang ---------------------------------------------------

    @Test
    void foundBansWithTheOriginalValues() {
        Date end = new Date(System.currentTimeMillis() + 3_600_000);
        assertThat((Object) bans().addBan("waiter", "why", end, "who")).isNull();
        assertThat(bans().isBanned("waiter")).isFalse();
        assertThat(logged(Level.INFO, "waits for the profile lookup")).isEqualTo(1);
        UUID uuid = UUID.randomUUID();
        answer(0, uuid, "Waiter");
        assertThat(written(uuid).target()).isEqualTo("Waiter");
        assertThat(written(uuid).reason()).isEqualTo("why");
        assertThat(written(uuid).source()).isEqualTo("who");
        assertThat(written(uuid).expires().map(Instant::toEpochMilli)).contains(end.getTime());
        assertThat(logged(Level.INFO, uuid.toString())).isEqualTo(1);
    }

    @Test
    void theAnswerFromAnotherThreadIsAppliedOnTheNextTick() {
        bans().addBan("Threaded", "r", (Date) null, "s");
        UUID uuid = UUID.randomUUID();
        CompletableFuture.runAsync(() -> answer(0, uuid, "Threaded")).join();
        assertThat(isListed(uuid)).isFalse();
        bridge.tick(1);
        assertThat(isListed(uuid)).isTrue();
    }

    @Test
    void aSecondBanReplacesTheWaitingOneWithOneLookup() {
        bans().addBan("Twice", "first", (Date) null, "s");
        bans().addBan("twice", "second", (Date) null, "s");
        assertThat(bridge.profiles.lookups).hasSize(1);
        UUID uuid = UUID.randomUUID();
        answer(0, uuid, "Twice");
        assertThat(written(uuid).reason()).isEqualTo("second");
    }

    @Test
    void pardonWhileWaitingCancels() {
        bans().addBan("Forgiven", "r", (Date) null, "s");
        bans().pardon("forgiven");
        answer(0, UUID.randomUUID(), "Forgiven");
        assertThat(bridge.serverInfo.profileBans).isEmpty();
        assertThat(logged(Level.WARNING, "Nothing was pardoned")).isZero();
    }

    @Test
    void pardonByUuidWhileWaitingIsNotUndone() {
        bans().addBan("ByUuid", "r", (Date) null, "s");
        UUID uuid = UUID.randomUUID();
        bans().pardon(uuid.toString());
        answer(0, uuid, "ByUuid");
        assertThat(bridge.serverInfo.profileBans).isEmpty();
    }

    @Test
    void aBanWrittenWhileWaitingStays() {
        bans().addBan("Overtaken", "old", new Date(System.currentTimeMillis() + 60_000), "s");
        UUID uuid = UUID.randomUUID();
        bans().addBan(uuid.toString(), "permanent", (Date) null, "admin");
        answer(0, uuid, "Overtaken");
        assertThat(written(uuid).reason()).isEqualTo("permanent");
        assertThat(written(uuid).expires()).isEmpty();
    }

    @Test
    void editingAnotherHoldersBanKeepsTheWaitingOne() {
        UUID former = stored("Shared", Instant.EPOCH);
        var old = (org.bukkit.BanEntry<PlayerProfile>) bans().getBanEntry("Shared");
        bans().addBan("Shared", "new", (Date) null, "s");
        old.save();
        UUID uuid = UUID.randomUUID();
        answer(0, uuid, "Shared");
        assertThat(isListed(former) && isListed(uuid)).isTrue();
    }

    @Test
    void noAccountAndNoAnswerWarn() {
        bans().addBan("Missing", "r", (Date) null, "s");
        bridge.profiles.lookups.get(0).answer().complete(Optional.empty());
        assertThat(logged(Level.WARNING, "'Missing' was NOT banned: no account")).isEqualTo(1);
        bans().addBan("Offline", "r", (Date) null, "s");
        bridge.profiles
                .lookups
                .get(1)
                .answer()
                .completeExceptionally(new IllegalStateException("service down"));
        assertThat(logged(Level.WARNING, "service down")).isEqualTo(1);
        assertThat(bridge.serverInfo.profileBans).isEmpty();
    }

    @Test
    void aPlayerWhoJoinedDuringTheWaitIsKicked() {
        bans().addBan("Sneaky", "why", (Date) null, "s");
        FakeBridge.FakePlayer player = bridge.connect("Sneaky");
        answer(0, player.uuid(), "Sneaky");
        assertThat(isListed(player.uuid())).isTrue();
        assertThat(player.kicked).isEqualTo("You are banned from this server.\nReason: why");
    }

    // ---- OfflinePlayer and Player --------------------------------------------------------

    @Test
    void offlinePlayerBanNeverKicksButBanPlayerDoes() {
        FakeBridge.FakePlayer fake = bridge.connect("Steve");
        OfflinePlayer view =
                new ErisOfflinePlayer((ErisServer) Bukkit.getServer(), fake.uuid(), "Steve");
        view.ban("quiet", (Instant) null, "s");
        assertThat(fake.kicked).isNull();
        assertThat(isListed(fake.uuid())).isTrue();
        view.banPlayer("loud");
        assertThat(fake.kicked).isEqualTo("loud");
        assertThat(written(fake.uuid()).reason()).isEqualTo("loud");
    }

    @Test
    void playerBanKicksUnlessToldNotTo() {
        FakeBridge.FakePlayer fake = bridge.connect("Kicked");
        Player player = Bukkit.getPlayer(fake.uuid());
        player.ban("quiet", (Duration) null, "s", false);
        assertThat(fake.kicked).isNull();
        player.ban("bye", Duration.ofHours(1), "s");
        assertThat(fake.kicked).isEqualTo("bye");
        assertThat(written(fake.uuid()).expires()).isPresent();
        assertThat(player.isBanned()).isTrue();
    }

    @Test
    void banPlayerNeverGoesThroughTheName() {
        FakeBridge.FakePlayer fake = bridge.connect("Renamed");
        UUID other = owner("Renamed");
        Bukkit.getPlayer(fake.uuid()).banPlayer("r");
        assertThat(isListed(fake.uuid())).isTrue();
        assertThat(isListed(other)).isFalse();
    }

    @Test
    void banPlayerFullWritesBothBansAndKicks() {
        FakeBridge.FakePlayer fake = bridge.connect("Full");
        Bukkit.getPlayer(fake.uuid()).banPlayerFull("all");
        assertThat(isListed(fake.uuid())).isTrue();
        assertThat(bridge.serverInfo.ipBans)
                .singleElement()
                .extracting(BanEntry::target)
                .isEqualTo("127.0.0.1");
        assertThat(fake.kicked).isEqualTo("all");
    }

    @Test
    void banIpWritesAndKicks() {
        FakeBridge.FakePlayer fake = bridge.connect("Addr");
        Player player = Bukkit.getPlayer(fake.uuid());
        var entry = player.banIp("r", (Date) null, "s", false);
        assertThat(entry.getTarget()).isEqualTo("127.0.0.1");
        assertThat(fake.kicked).isNull();
        player.banIp("out", (Instant) null, "s", true);
        assertThat(fake.kicked).isEqualTo("out");
        fake.address = null;
        assertThatThrownBy(() -> player.banIp("r", (Date) null, "s", true))
                .hasMessage("The Address of this Player is null");
    }

    // ---- IP list and Server --------------------------------------------------------------

    @Test
    void ipListWrites() throws Exception {
        IpBanList list = Bukkit.getBanList(BanList.Type.IP);
        InetAddress address = InetAddress.getByName("10.1.1.1");
        var entry = list.addBan(address, "", Duration.ofHours(1), "");
        assertThat(entry.getReason()).isEqualTo("Banned by an operator.");
        assertThat(entry.getExpiration()).isNotNull();
        entry.setExpiration(null);
        entry.save();
        assertThat(bridge.serverInfo.ipBans.get(0).expires()).isEmpty();
        entry.remove();
        assertThat(bridge.serverInfo.ipBans).isEmpty();
        list.addBan("not an address", "r", (Date) null, "s"); // not validated, as on Paper
        list.pardon("not an address");
        assertThatThrownBy(() -> list.addBan((String) null, "r", (Date) null, "s"))
                .hasMessage("Ban target cannot be null");

        Bukkit.banIP("10.1.1.2");
        assertThat(Bukkit.getIPBans()).containsExactly("10.1.1.2");
        Bukkit.unbanIP("10.1.1.2");
        Bukkit.getServer().banIP(address);
        Bukkit.getServer().unbanIP(address);
        assertThat(bridge.serverInfo.ipBans).isEmpty();
        assertThatThrownBy(() -> Bukkit.banIP(" ")).hasMessage("Address cannot be null or blank.");
    }

    // ---- threads -------------------------------------------------------------------------

    @Test
    void offThreadWritesAndReadsHopToTheTick() {
        UUID uuid = owner("Async");
        assertThat(
                        offThread(
                                        () -> {
                                            bans().addBan("Async", "r", (Date) null, "s");
                                            Bukkit.banIP("10.2.2.2");
                                            return bans().isBanned("Async");
                                        })
                                .join())
                .isTrue();
        assertThat(isListed(uuid)).isTrue();
        assertThat(bridge.serverInfo.ipBans).hasSize(1);
    }

    @Test
    void offThreadPlayerBanWritesThenRefusesTheKick() {
        FakeBridge.FakePlayer fake = bridge.connect("AsyncKick");
        Player player = Bukkit.getPlayer(fake.uuid());
        assertThatThrownBy(() -> offThread(() -> player.ban("r", (Date) null, "s")).join())
                .hasMessageContaining("Asynchronous player kick!");
        assertThat(isListed(fake.uuid())).isTrue();
        assertThat(fake.kicked).isNull();
    }

    @Test
    void anUnansweredWriteSaysThatItIsStillApplied() {
        UUID uuid = owner("Slow");
        var call =
                CompletableFuture.supplyAsync(() -> bans().addBan("Slow", "r", (Date) null, "s"));
        assertThatThrownBy(call::join).hasMessageContaining("is still applied on a later tick");
        assertThat(isListed(uuid)).isFalse();
        bridge.tick(1);
        assertThat(isListed(uuid)).isTrue();
    }
}
