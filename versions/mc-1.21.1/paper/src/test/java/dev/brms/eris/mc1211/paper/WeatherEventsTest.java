// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.WeatherChange;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.weather.LightningStrikeEvent;
import org.bukkit.event.weather.ThunderChangeEvent;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The weather and lightning binding of ADR-050 against the fake bridge. */
class WeatherEventsTest {

    private static final String WORLD = "minecraft:overworld";

    private FakeBridge bridge;

    /** One test: a JVM publishes one server, so the class boots one binding. */
    @Test
    void theEventsFollowTheHooks(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            eachKindFiresItsOwnEventWithEveryCauseAndCarriesTheCancel();
            HandlerList.unregisterAll();
            everyLightningCauseReachesThePlugin();
            HandlerList.unregisterAll();
            aRefusedStrikeIsStillReturnedAndIsNotValid();
            HandlerList.unregisterAll();
            theCausingPlayerOfATridentStrikeIsAnswered();
            HandlerList.unregisterAll();
            aModVetoedStrikeReachesOnlyCancelAwareListenersAndCannotBeLifted();
            HandlerList.unregisterAll();
            binding.reconcileHooks();
            hooksAreSubscribedOnlyWhileSomebodyListens();
        }
    }

    private static <T extends Event> void listen(Class<T> type, Consumer<T> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> handler.accept(type.cast(event)),
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    private WeatherChange change(
            WeatherChange.Kind kind, boolean state, WeatherChange.Cause cause) {
        WeatherChange change = new WeatherChange(WORLD, kind, state, cause);
        bridge.weather.fire(change);
        return change;
    }

    private LightningStrike strike(LightningStrike.Cause cause, boolean vetoed) {
        var at = new LocationRecord(WORLD, 1, 65, 1, 0, 0);
        LightningStrike strike =
                new LightningStrike(new FakeWorlds.FakeBolt(bridge, at, false), cause, vetoed);
        bridge.lightning.fire(strike);
        return strike;
    }

    private void hooksAreSubscribedOnlyWhileSomebodyListens() {
        assertThat(bridge.weather.hasSubscribers()).isFalse();
        assertThat(bridge.lightning.hasSubscribers()).isFalse();

        listen(ThunderChangeEvent.class, event -> {});
        assertThat(bridge.weather.hasSubscribers()).isTrue();
        assertThat(bridge.lightning.hasSubscribers()).isFalse();

        listen(LightningStrikeEvent.class, event -> {});
        assertThat(bridge.lightning.hasSubscribers()).isTrue();

        Bukkit.getPluginManager().disablePlugin(Bukkit.getPluginManager().getPlugin("Hello"));
        assertThat(bridge.weather.hasSubscribers()).isFalse();
        assertThat(bridge.lightning.hasSubscribers()).isFalse();
    }

    private void eachKindFiresItsOwnEventWithEveryCauseAndCarriesTheCancel() {
        List<String> seen = new ArrayList<>();
        listen(
                WeatherChangeEvent.class,
                event -> {
                    seen.add("rain " + event.toWeatherState() + " " + event.getCause());
                    event.setCancelled(!event.toWeatherState());
                });
        listen(
                ThunderChangeEvent.class,
                event -> {
                    seen.add("thunder " + event.toThunderState() + " " + event.getCause());
                    event.setCancelled(event.toThunderState());
                });
        List<String> expected = new ArrayList<>();
        for (WeatherChange.Cause cause : WeatherChange.Cause.values()) {
            assertThat(change(WeatherChange.Kind.RAIN, true, cause).cancelled()).isFalse();
            assertThat(change(WeatherChange.Kind.RAIN, false, cause).cancelled()).isTrue();
            assertThat(change(WeatherChange.Kind.THUNDER, true, cause).cancelled()).isTrue();
            assertThat(change(WeatherChange.Kind.THUNDER, false, cause).cancelled()).isFalse();
            expected.add("rain true " + cause);
            expected.add("rain false " + cause);
            expected.add("thunder true " + cause);
            expected.add("thunder false " + cause);
        }
        assertThat(seen).containsExactlyElementsOf(expected);
    }

    private void everyLightningCauseReachesThePlugin() {
        List<String> seen = new ArrayList<>();
        listen(LightningStrikeEvent.class, event -> seen.add(event.getCause().name()));
        for (LightningStrike.Cause cause : LightningStrike.Cause.values()) {
            assertThat(strike(cause, false).cancelled()).isFalse();
        }
        assertThat(seen)
                .containsExactlyElementsOf(
                        java.util.Arrays.stream(LightningStrike.Cause.values())
                                .map(Enum::name)
                                .toList());
    }

    private void aRefusedStrikeIsStillReturnedAndIsNotValid() {
        World world = Bukkit.getWorlds().get(0);
        Location at = new Location(world, 2, 70, 2);
        List<org.bukkit.entity.LightningStrike> seen = new ArrayList<>();
        assertThat(world.strikeLightning(at).isValid()).isTrue();
        listen(
                LightningStrikeEvent.class,
                event -> {
                    seen.add(event.getLightning());
                    event.setCancelled(true);
                });

        var real = world.strikeLightning(at);
        var effect = world.strikeLightningEffect(at);

        assertThat(List.of(real, effect)).containsExactlyElementsOf(seen);
        assertThat(real.isValid()).isFalse();
        assertThat(effect.isValid()).isFalse();
        assertThat(real.isEffect()).isFalse();
        assertThat(effect.isEffect()).isTrue();
        assertThat(real.getCausingEntity()).isNull();
    }

    private void theCausingPlayerOfATridentStrikeIsAnswered() {
        FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Thrower");
        bridge.online.add(player);
        var bolt =
                new FakeWorlds.FakeBolt(bridge, new LocationRecord(WORLD, 1, 65, 1, 0, 0), false);
        bolt.causingPlayer = player;
        List<Object> seen = new ArrayList<>();
        listen(
                LightningStrikeEvent.class,
                event -> {
                    seen.add(event.getLightning().getCausingPlayer().getName());
                    seen.add(event.getLightning().getCausingEntity().getName());
                });

        bridge.lightning.fire(new LightningStrike(bolt, LightningStrike.Cause.TRIDENT, false));

        assertThat(seen).containsExactly("Thrower", "Thrower");
    }

    private void aModVetoedStrikeReachesOnlyCancelAwareListenersAndCannotBeLifted() {
        List<Boolean> seen = new ArrayList<>();
        listen(
                LightningStrikeEvent.class,
                event -> {
                    seen.add(event.isCancelled());
                    event.setCancelled(false);
                });

        LightningStrike vetoed = strike(LightningStrike.Cause.UNKNOWN, true);

        assertThat(seen).containsExactly(true);
        assertThat(vetoed.cancelled()).isTrue();
    }
}
