// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.brms.eris.bridge.PlayerJoin;
import dev.brms.eris.bridge.PlayerQuit;
import dev.brms.eris.bridge.ProfileData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-009 Amendment D: off the server thread, the reads a plugin acts on are never answered by a
 * cache default. There are no listeners here, so entry alone has to fill what they need.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation") // getLastPlayed, getLastLogin and getLastSeen
class OfflineViewReadsTest {

    private static final ProfileProperty TEXTURES =
            new ProfileProperty("textures", "skin-value", "skin-signature");

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    /** A player the server has data for, or not, who has not joined yet. */
    private FakeBridge.FakePlayer newPlayer(String name, boolean playedBefore) {
        FakeBridge.FakePlayer player = new FakeBridge.FakePlayer(name);
        player.game = bridge;
        bridge.directory.known(player.uuid(), name).played = playedBefore;
        return player;
    }

    private void join(FakeBridge.FakePlayer player) {
        bridge.online.add(player);
        bridge.join.fire(new PlayerJoin(player));
    }

    private void quit(FakeBridge.FakePlayer player) {
        bridge.quit.fire(new PlayerQuit(player));
        bridge.online.remove(player);
    }

    private void giveSkin(FakeBridge.FakePlayer player) {
        bridge.profiles.profiles.put(
                player.uuid(),
                new ProfileData(
                        player.uuid(),
                        player.name(),
                        List.of(
                                new dev.brms.eris.bridge.ProfileProperty(
                                        TEXTURES.getName(),
                                        TEXTURES.getValue(),
                                        Optional.ofNullable(TEXTURES.getSignature())))));
    }

    /** On another thread while the server does not tick, so only recorded values can answer. */
    private static <T> T offThreadWithoutTick(Supplier<T> read) throws Exception {
        return CompletableFuture.supplyAsync(read).get(10, TimeUnit.SECONDS);
    }

    /** On another thread while the server ticks. */
    private <T> T offThread(Supplier<T> read) throws Exception {
        CompletableFuture<T> result = CompletableFuture.supplyAsync(read);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!result.isDone() && System.nanoTime() < deadline) {
            bridge.tick(1);
            Thread.sleep(1);
        }
        return result.get(1, TimeUnit.SECONDS);
    }

    @Test
    void aReturningPlayerIsKnownToAnAsyncTaskWithNoEarlierRead() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("Returning", true);
        bridge.directory.known(fake.uuid(), "Returning").first = 1_000L;
        join(fake);
        Player player = Bukkit.getPlayer(fake.uuid());

        assertThat(offThreadWithoutTick(player::hasPlayedBefore)).isTrue();
        assertThat(offThreadWithoutTick(player::getFirstPlayed)).isEqualTo(1_000L);
    }

    @Test
    void theFirstSessionAnswerDoesNotOutliveTheSession() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("Newcomer", false);
        join(fake);
        Player player = Bukkit.getPlayer(fake.uuid());
        assertThat(player.hasPlayedBefore()).isFalse();
        assertThat(offThreadWithoutTick(player::hasPlayedBefore)).isFalse();

        quit(fake);
        OfflinePlayer gone = Bukkit.getOfflinePlayer(fake.uuid());
        assertThat(offThreadWithoutTick(gone::hasPlayedBefore)).isTrue();

        bridge.directory.known(fake.uuid(), "Newcomer");
        join(fake);
        Player again = Bukkit.getPlayer(fake.uuid());
        assertThat(offThreadWithoutTick(again::hasPlayedBefore)).isTrue();
    }

    @Test
    void listingThePlayersDoesNotEndTheFirstSession() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("Autosaved", false);
        join(fake);
        Player player = Bukkit.getPlayer(fake.uuid());

        // The game writes the data file while the player is online.
        bridge.directory.known(fake.uuid(), "Autosaved");
        Bukkit.getOfflinePlayers();

        assertThat(offThreadWithoutTick(player::hasPlayedBefore)).isFalse();
    }

    @Test
    void aPlayerNeverWrappedIsReadOnTheNextTick() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("Absent", true);
        OfflinePlayer absent = Bukkit.getOfflinePlayer(fake.uuid());

        assertThat(offThread(absent::hasPlayedBefore)).isTrue();
    }

    @Test
    void aRecordedPlayedBeforeNeedsNoRead() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("Recorded", true);
        join(fake);
        quit(fake);
        OfflinePlayer gone = Bukkit.getOfflinePlayer(fake.uuid());
        // A read would now say otherwise, so only the recorded value can answer true.
        bridge.directory.known(fake.uuid(), "Recorded").played = false;

        assertThat(offThread(gone::hasPlayedBefore)).isTrue();
        assertThat(offThreadWithoutTick(gone::hasPlayedBefore)).isTrue();
    }

    @Test
    void timesNeverReadAreAskedOnTheNextTick() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("Elsewhere", true);
        FakeDirectory.Entry entry = bridge.directory.known(fake.uuid(), "Elsewhere");
        entry.first = 1_000L;
        entry.last = 2_000L;
        OfflinePlayer elsewhere = Bukkit.getOfflinePlayer(fake.uuid());

        assertThat(offThread(elsewhere::getFirstPlayed)).isEqualTo(1_000L);
        assertThat(offThread(elsewhere::getLastPlayed)).isEqualTo(2_000L);
        assertThat(offThreadWithoutTick(elsewhere::getLastLogin)).isEqualTo(2_000L);
        assertThat(offThreadWithoutTick(elsewhere::getLastSeen)).isEqualTo(2_000L);
    }

    @Test
    void timesAreRecordedOnEntryAndAtQuit() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("Timed", true);
        bridge.directory.known(fake.uuid(), "Timed").last = 2_000L;
        join(fake);
        Player player = Bukkit.getPlayer(fake.uuid());
        assertThat(offThreadWithoutTick(player::getLastPlayed)).isEqualTo(2_000L);

        long before = System.currentTimeMillis();
        quit(fake);
        OfflinePlayer gone = Bukkit.getOfflinePlayer(fake.uuid());
        assertThat(offThreadWithoutTick(gone::getLastPlayed)).isGreaterThanOrEqualTo(before);
    }

    @Test
    void theWhitelistIsReadOnTheNextTick() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("Listed", true);
        bridge.directory.known(fake.uuid(), "Listed").whitelisted = true;
        OfflinePlayer listed = Bukkit.getOfflinePlayer(fake.uuid());

        assertThat(offThread(listed::isWhitelisted)).isTrue();
    }

    @Test
    void anAsyncProfileReadCarriesTheSignedTextures() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("Skinned", true);
        giveSkin(fake);
        join(fake);
        Player player = Bukkit.getPlayer(fake.uuid());

        assertThat(offThread(player::getPlayerProfile).getProperties()).containsExactly(TEXTURES);
    }

    @Test
    void theRecordedProfileAnswersWhenNoTickDoes() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("Stalled", true);
        giveSkin(fake);
        join(fake);
        Player player = Bukkit.getPlayer(fake.uuid());

        assertThat(offThreadWithoutTick(player::getPlayerProfile).getProperties())
                .containsExactly(TEXTURES);
    }

    @Test
    void writingBackAnAsyncProfileKeepsTheSkin() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("RoundTrip", true);
        giveSkin(fake);
        join(fake);
        Player player = Bukkit.getPlayer(fake.uuid());

        PlayerProfile read = offThread(player::getPlayerProfile);
        offThread(() -> {
            player.setPlayerProfile(read);
            return null;
        });
        bridge.tick(1);

        assertThat(fake.profileWrites).hasSize(1);
        assertThat(fake.profileWrites.get(0))
                .containsExactly(
                        new dev.brms.eris.bridge.ProfileProperty(
                                "textures", "skin-value", Optional.of("skin-signature")));
        assertThat(offThread(player::getPlayerProfile).getProperties()).containsExactly(TEXTURES);
    }

    @Test
    void theRecordedProfileFollowsAWrite() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("Changed", true);
        giveSkin(fake);
        join(fake);
        Player player = Bukkit.getPlayer(fake.uuid());
        ProfileProperty replaced = new ProfileProperty("textures", "new-value", "new-signature");

        PlayerProfile profile = player.getPlayerProfile();
        profile.setProperty(replaced);
        player.setPlayerProfile(profile);

        assertThat(offThreadWithoutTick(player::getPlayerProfile).getProperties())
                .containsExactly(replaced);
    }
}
