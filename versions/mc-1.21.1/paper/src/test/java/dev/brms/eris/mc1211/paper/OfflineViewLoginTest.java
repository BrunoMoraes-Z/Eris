// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.brms.eris.bridge.LoginResult;
import dev.brms.eris.bridge.PlayerJoin;
import dev.brms.eris.bridge.PlayerLogin;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLoginEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-009 Amendment D: a player wrapped at login, who is not in the player list yet. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation") // getLastPlayed, getLastLogin and getLastSeen
class OfflineViewLoginTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Consumer<PlayerLoginEvent> onLogin = e -> {};

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerLoginEvent.class,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (l, e) -> onLogin.accept((PlayerLoginEvent) e),
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private FakeBridge.FakePlayer newPlayer(String name) {
        FakeBridge.FakePlayer player = new FakeBridge.FakePlayer(name);
        player.game = bridge;
        bridge.directory.known(player.uuid(), name);
        return player;
    }

    private void login(FakeBridge.FakePlayer player, Consumer<PlayerLoginEvent> listener) {
        onLogin = listener;
        bridge.login.fire(new PlayerLogin(player, null, "localhost", LoginResult.ALLOWED, ""));
    }

    private void join(FakeBridge.FakePlayer player) {
        bridge.online.add(player);
        bridge.join.fire(new PlayerJoin(player));
    }

    private static <T> T offThreadWithoutTick(Supplier<T> read) throws Exception {
        return CompletableFuture.supplyAsync(read).get(10, TimeUnit.SECONDS);
    }

    @Test
    void theJoinRecordsAgainWhatTheLoginSaw() throws Exception {
        FakeBridge.FakePlayer fake = newPlayer("TwoSteps");
        FakeDirectory.Entry entry = bridge.directory.known(fake.uuid(), "TwoSteps");
        entry.last = 1_000L;
        login(fake, e -> {});

        entry.played = false;
        entry.last = 2_000L;
        join(fake);
        Player player = Bukkit.getPlayer(fake.uuid());

        assertThat(offThreadWithoutTick(player::hasPlayedBefore)).isFalse();
        assertThat(offThreadWithoutTick(player::getLastPlayed)).isEqualTo(2_000L);
    }

    @Test
    void writingBackTheProfileReadAtLoginDoesNotEraseTheSkin() {
        FakeBridge.FakePlayer fake = newPlayer("EarlyRead");
        PlayerProfile[] held = new PlayerProfile[1];
        login(
                fake,
                e -> {
                    held[0] = e.getPlayer().getPlayerProfile();
                    e.getPlayer().setPlayerProfile(held[0]);
                });
        join(fake);
        Bukkit.getPlayer(fake.uuid()).setPlayerProfile(held[0]);

        assertThat(fake.profileWrites).isEmpty();
    }

    @Test
    void whatAPluginChangesAtLoginIsWritten() {
        FakeBridge.FakePlayer fake = newPlayer("EarlyWrite");
        login(
                fake,
                e -> {
                    Player player = e.getPlayer();
                    PlayerProfile changed = player.getPlayerProfile();
                    changed.setProperty(new ProfileProperty("textures", "value", "signature"));
                    player.setPlayerProfile(changed);
                    PlayerProfile cleared = player.getPlayerProfile();
                    cleared.clearProperties();
                    player.setPlayerProfile(cleared);
                    player.setPlayerProfile(
                            Bukkit.createProfile(player.getUniqueId(), player.getName()));
                });

        assertThat(fake.profileWrites).hasSize(3);
        assertThat(fake.profileWrites.get(0)).hasSize(1);
        assertThat(fake.profileWrites.get(1)).isEmpty();
        assertThat(fake.profileWrites.get(2)).isEmpty();
    }
}
