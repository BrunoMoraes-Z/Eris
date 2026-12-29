// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.destroystokyo.paper.event.profile.FillProfileEvent;
import com.destroystokyo.paper.event.profile.LookupProfileEvent;
import com.destroystokyo.paper.event.profile.PreFillProfileEvent;
import com.destroystokyo.paper.event.profile.PreLookupProfileEvent;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.brms.eris.bridge.Phase;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.ProfileFill;
import dev.brms.eris.bridge.ProfileLookup;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The profile events of ADR-070 track N over a fake bridge: answers, edits, threads. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProfileEventsTest {

    private static final UUID ID = UUID.fromString("11111111-2222-3333-4444-555555555555");

    private final FakeBridge bridge = new FakeBridge();
    private final Listener marker = new Listener() {};
    private PaperBinding binding;
    private Plugin plugin;
    private int generation;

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
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
    }

    @AfterEach
    void forgetListeners() {
        generation++;
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private <E extends Event> void on(Class<E> type, java.util.function.Consumer<E> handler) {
        int registeredIn = generation;
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        marker,
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (registeredIn == generation && type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        plugin);
    }

    private static ProfileData data(String name, String textures) {
        return new ProfileData(
                ID,
                name,
                textures == null
                        ? List.of()
                        : List.of(
                                new dev.brms.eris.bridge.ProfileProperty(
                                        "textures", textures, Optional.of("signature"))));
    }

    /** A lookup is made on whatever thread asks. */
    private static void onWorker(Runnable body) throws InterruptedException {
        List<Throwable> thrown = new ArrayList<>();
        Thread worker = new Thread(body, "profile-worker");
        worker.setUncaughtExceptionHandler((t, e) -> thrown.add(e));
        worker.start();
        worker.join();
        assertThat(thrown).isEmpty();
    }

    @Test
    void aPreLookupAnswerKeepsSixteenPropertiesAtMost() {
        on(
                PreLookupProfileEvent.class,
                event -> {
                    Set<ProfileProperty> many = new java.util.LinkedHashSet<>();
                    for (int i = 0; i < 17; i++) {
                        many.add(new ProfileProperty("p" + i, "v"));
                    }
                    event.setUUID(ID);
                    event.setProfileProperties(many);
                });
        ProfileLookup lookup = new ProfileLookup(Phase.BEFORE, "Alice", Optional.empty());

        bridge.profilesHooks.lookup.fire(lookup);

        assertThat(lookup.answer().orElseThrow().properties()).hasSize(16);
    }

    @Test
    void aPreLoginProfileTheGameCannotSendIsNotTaken() throws InterruptedException {
        List<Object> saved = new ArrayList<>();
        for (int i = 0; i < 17; i++) {
            saved.add(java.util.Map.of("name", "p" + i, "value", "v"));
        }
        on(
                org.bukkit.event.player.AsyncPlayerPreLoginEvent.class,
                event ->
                        event.setPlayerProfile(
                                ErisPlayerProfile.deserialize(
                                        java.util.Map.of("name", "Crowd", "properties", saved))));
        var login =
                new dev.brms.eris.bridge.PlayerPreLogin(
                        "Crowd",
                        ID,
                        java.net.InetAddress.getLoopbackAddress(),
                        false,
                        "",
                        data("Crowd", "skin"));

        onWorker(() -> bridge.preLogin.fire(login));

        assertThat(login.profile()).isEqualTo(data("Crowd", "skin"));
    }

    @Test
    void aPreLookupAnswerNeedsAUuid() {
        List<Boolean> asynchronous = new ArrayList<>();
        on(
                PreLookupProfileEvent.class,
                event -> {
                    asynchronous.add(event.isAsynchronous());
                    if (event.getName().equals("Alice")) {
                        event.setUUID(ID);
                        event.setProfileProperties(Set.of(new ProfileProperty("textures", "skin")));
                    } else {
                        event.setProfileProperties(Set.of(new ProfileProperty("textures", "skin")));
                    }
                });
        assertThat(bridge.profilesHooks.lookup.hasSubscribers()).isTrue();

        ProfileLookup alice = new ProfileLookup(Phase.BEFORE, "Alice", Optional.empty());
        bridge.profilesHooks.lookup.fire(alice);
        ProfileLookup bob = new ProfileLookup(Phase.BEFORE, "Bob", Optional.empty());
        bridge.profilesHooks.lookup.fire(bob);

        assertThat(alice.answer()).isPresent();
        assertThat(alice.answer().get().uuid()).isEqualTo(ID);
        assertThat(alice.answer().get().name()).isEqualTo("Alice");
        assertThat(alice.answer().get().properties()).hasSize(1);
        assertThat(bob.answer()).isEmpty();
        assertThat(asynchronous).containsExactly(false, false);
    }

    @Test
    void theEventsAreAsynchronousOffTheServerThread() throws InterruptedException {
        List<String> seen = new ArrayList<>();
        on(
                LookupProfileEvent.class,
                event ->
                        seen.add(
                                "lookup "
                                        + event.getPlayerProfile().getName()
                                        + " "
                                        + event.isAsynchronous()));
        on(
                FillProfileEvent.class,
                event ->
                        seen.add(
                                "fill "
                                        + event.getProperties().size()
                                        + " "
                                        + event.isAsynchronous()));

        onWorker(() -> {
            bridge.profilesHooks.lookup.fire(
                    new ProfileLookup(Phase.AFTER, "Alice", Optional.of(data("Alice", null))));
            bridge.profilesHooks.fill.fire(new ProfileFill(Phase.AFTER, data("Alice", "skin")));
        });

        assertThat(seen).containsExactly("lookup Alice true", "fill 1 true");
    }

    @Test
    void onlyWhatAPluginChangedGoesBack() {
        on(
                PreFillProfileEvent.class,
                event -> {
                    if ("Changed".equals(event.getPlayerProfile().getName())) {
                        event.setProperties(List.of(new ProfileProperty("textures", "new")));
                    }
                });

        ProfileData untouched = data("Kept", "old");
        ProfileFill kept = new ProfileFill(Phase.BEFORE, untouched);
        bridge.profilesHooks.fill.fire(kept);
        ProfileFill changed = new ProfileFill(Phase.BEFORE, data("Changed", "old"));
        bridge.profilesHooks.fill.fire(changed);

        assertThat(kept.profile()).isSameAs(untouched);
        assertThat(changed.profile().properties())
                .extracting(dev.brms.eris.bridge.ProfileProperty::value)
                .containsExactly("new");
        assertThat(changed.profile().uuid()).isEqualTo(ID);
    }

    @Test
    @SuppressWarnings("removal") // setId is what a plugin built against 1.21.1 may still call
    void aNullUuidKeepsTheOneAsked() {
        List<String> names = new ArrayList<>();
        on(
                PreFillProfileEvent.class,
                event -> {
                    names.add(event.getPlayerProfile().getName());
                    event.getPlayerProfile().setId(null);
                });
        ProfileFill fill = new ProfileFill(Phase.BEFORE, data("", null));

        bridge.profilesHooks.fill.fire(fill);

        assertThat(fill.profile().uuid()).isEqualTo(ID);
        // As Paper's mirror of a head with an id alone.
        assertThat(names).containsExactly("");
    }

    /** As Paper's createAuthLibProfile: a plugin cannot build a name the game cannot encode. */
    @Test
    @SuppressWarnings("removal") // setName is what a plugin built against 1.21.1 may still call
    void aNameTheGameCannotEncodeIsRefused() {
        for (String bad : List.of("seventeen_letters", "has space", "caf\u00e9")) {
            assertThatThrownBy(() -> Bukkit.createProfile(ID, bad))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> Bukkit.createProfile(bad))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> Bukkit.createProfile(ID, "Good").setName(bad))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(Bukkit.createProfile(ID, "Good_name_16char").getName()).hasSize(16);
    }
}
