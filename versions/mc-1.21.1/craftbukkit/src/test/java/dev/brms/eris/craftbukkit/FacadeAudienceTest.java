// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BossBarBridge;
import dev.brms.eris.bridge.BossBars;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.TickSource;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The boss bar calls of a facade {@code CraftPlayer} (ADR-053). The generated base forwards only
 * the abstract methods of {@code Player}; the default methods of {@code Audience} would do nothing.
 */
class FacadeAudienceTest {

    /** A bridge type that answers the named methods and gives nothing else. */
    private static <T> T answering(Class<T> type, Map<String, Function<Object[], Object>> answers) {
        return type.cast(
                Proxy.newProxyInstance(
                        FacadeAudienceTest.class.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) -> answer(answers, proxy, method, args)));
    }

    private static Object answer(
            Map<String, Function<Object[], Object>> answers,
            Object proxy,
            Method method,
            Object[] args) {
        switch (method.getName()) {
            case "equals":
                return proxy == args[0];
            case "hashCode":
                return System.identityHashCode(proxy);
            default:
        }
        Function<Object[], Object> known = answers.get(method.getName());
        if (known != null) {
            return known.apply(args);
        }
        Class<?> type = method.getReturnType();
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == Optional.class) {
            return Optional.empty();
        }
        if (type == String.class) {
            return "test";
        }
        return type.isInterface() && type != List.class ? answering(type, Map.of()) : null;
    }

    @Test
    void theFacadePlayerShowsAndHidesBarsOfBothApis(@TempDir Path plugins) throws Exception {
        UUID id = UUID.randomUUID();
        List<String> text = new ArrayList<>();
        List<String> presented = new ArrayList<>();
        PlayerBridge bridgePlayer =
                answering(
                        PlayerBridge.class,
                        presentationAnswers(
                                presented,
                                Map.of(
                                        "uuid",
                                        args -> id,
                                        "name",
                                        args -> "Craft",
                                        "sendComponent",
                                        args -> {
                                            text.add("json:" + args[0]);
                                            return null;
                                        },
                                        "sendMessage",
                                        args -> {
                                            text.add("legacy:" + args[0]);
                                            return null;
                                        })));
        List<String> calls = new ArrayList<>();
        List<PlayerBridge> viewers = new ArrayList<>();
        BossBarBridge handle =
                answering(
                        BossBarBridge.class,
                        Map.of(
                                "addViewer",
                                args -> {
                                    calls.add("add");
                                    viewers.add((PlayerBridge) args[0]);
                                    return null;
                                },
                                "removeViewer",
                                args -> {
                                    calls.add("remove");
                                    viewers.remove(args[0]);
                                    return null;
                                },
                                "viewers",
                                args -> List.copyOf(viewers)));
        GameBridge game =
                answering(
                        GameBridge.class,
                        Map.of(
                                "ticks",
                                args ->
                                        answering(
                                                TickSource.class,
                                                Map.of("isMainThread", a -> true)),
                                "serverInfo",
                                args ->
                                        answering(
                                                dev.brms.eris.bridge.ServerInfoBridge.class,
                                                Map.of("pluginsFolder", a -> plugins)),
                                "player",
                                args -> Optional.of(bridgePlayer),
                                "bossBars",
                                args -> answering(BossBars.class, Map.of("create", a -> handle))));
        CraftServer server = new CraftServer(game, new CraftFacadeImpl(), null);
        java.lang.reflect.Field serverField = org.bukkit.Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        // A player's permissions ask Bukkit's server for a plugin manager; there is none here.
        serverField.set(null, answering(org.bukkit.Server.class, Map.of()));
        try {
            // What login and join do: the binding admits the player and keeps its one wrapper.
            Method objects =
                    dev.brms.eris.mc1211.paper.ErisServer.class.getDeclaredMethod("objects");
            objects.setAccessible(true);
            Object cache = objects.invoke(server);
            Method admit = cache.getClass().getDeclaredMethod("admit", PlayerBridge.class);
            admit.setAccessible(true);
            Player player = (Player) admit.invoke(cache, bridgePlayer);
            assertThat(player).isInstanceOf(org.bukkit.craftbukkit.entity.CraftPlayer.class);

            componentsArriveAsJson(player, text);
            presentationReachesTheBridge(player, presented);

            BossBar adventure =
                    BossBar.bossBar(
                            Component.text("a"), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
            player.showBossBar(adventure);
            assertThat(calls).containsExactly("add");
            assertThat(player.activeBossBars()).map(Object.class::cast).containsExactly(adventure);
            assertThat(adventure.viewers()).map(Object.class::cast).containsExactly(player);
            player.hideBossBar(adventure);
            assertThat(calls).containsExactly("add", "remove");

            org.bukkit.boss.BossBar bukkit =
                    server.createBossBar("b", BarColor.RED, BarStyle.SOLID);
            bukkit.addPlayer(player);
            assertThat(bukkit.getPlayers()).containsExactly(player);
            assertThat(bukkit.getPlayers().get(0)).isSameAs(player);
            bukkit.removePlayer(player);
            assertThat(calls).containsExactly("add", "remove", "add", "remove");
        } finally {
            serverField.set(null, null);
        }
    }

    /** Records the presentation methods of ADR-056 by name, next to the given answers. */
    private static Map<String, Function<Object[], Object>> presentationAnswers(
            List<String> calls, Map<String, Function<Object[], Object>> answers) {
        Map<String, Function<Object[], Object>> all = new java.util.HashMap<>(answers);
        for (String name :
                List.of(
                        "sendActionBar",
                        "setTitleTimes",
                        "sendTitleComponent",
                        "sendSubtitleComponent",
                        "clearTitle",
                        "setTabListComponents",
                        "playSound",
                        "stopSound")) {
            all.put(
                    name,
                    args -> {
                        calls.add(name);
                        return null;
                    });
        }
        all.put("location", args -> new dev.brms.eris.bridge.LocationRecord("w", 0, 0, 0, 0, 0));
        all.put("worldKey", args -> "w");
        return all;
    }

    /** The defaults of {@code Audience} that a {@code CraftPlayer} must forward (ADR-056). */
    private static void presentationReachesTheBridge(Player player, List<String> calls) {
        Component text = Component.text("t");
        var sound =
                net.kyori.adventure.sound.Sound.sound(
                        net.kyori.adventure.key.Key.key("a:b"),
                        net.kyori.adventure.sound.Sound.Source.MASTER,
                        1f,
                        1f);
        player.sendActionBar(text);
        player.showTitle(net.kyori.adventure.title.Title.title(text, text, null));
        player.sendTitlePart(net.kyori.adventure.title.TitlePart.TITLE, text);
        player.clearTitle();
        player.sendPlayerListHeader(text);
        player.sendPlayerListFooter(text);
        player.sendPlayerListHeaderAndFooter(text, text);
        player.playSound(sound);
        player.playSound(sound, 1, 2, 3);
        player.playSound(sound, player);
        player.playSound(sound, net.kyori.adventure.sound.Sound.Emitter.self());
        player.stopSound(net.kyori.adventure.sound.SoundStop.all());
        assertThat(calls)
                .containsExactly(
                        "sendActionBar",
                        "sendSubtitleComponent",
                        "sendTitleComponent",
                        "sendTitleComponent",
                        "clearTitle",
                        "setTabListComponents",
                        "setTabListComponents",
                        "setTabListComponents",
                        "playSound",
                        "playSound",
                        "playSound",
                        "playSound",
                        "stopSound");
    }

    /** A hex colour, a hover and a click survive every overload (ADR-055 section 6). */
    @SuppressWarnings("deprecation") // the overloads plugins still call
    private static void componentsArriveAsJson(Player player, List<String> sent) {
        Component message =
                Component.text("hex")
                        .color(net.kyori.adventure.text.format.TextColor.color(0x12, 0x34, 0x56))
                        .hoverEvent(Component.text("tip"))
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/help"));
        String json =
                "json:"
                        + net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson()
                                .serialize(message);
        assertThat(json).contains("#123456", "hoverEvent", "clickEvent");
        var nobody = net.kyori.adventure.identity.Identity.nil();
        var type = net.kyori.adventure.audience.MessageType.SYSTEM;
        List<Runnable> overloads =
                List.of(
                        () -> player.sendMessage(message),
                        () -> player.sendMessage(nobody, message),
                        () -> player.sendMessage(() -> nobody, message),
                        () -> player.sendMessage(message, type),
                        () -> player.sendMessage(nobody, message, type),
                        () -> player.sendMessage(() -> nobody, message, type),
                        () -> player.sendMessage((net.kyori.adventure.text.ComponentLike) message),
                        () ->
                                player.sendMessage(
                                        message,
                                        net.kyori.adventure.chat.ChatType.CHAT.bind(
                                                Component.text("name"))));
        for (Runnable overload : overloads) {
            sent.clear();
            overload.run();
            assertThat(sent).containsExactly(json);
        }
    }

    /** ADR-022 Amendment H had the same gap as the boss bars. */
    @Test
    void theAudienceDefaultsTheBindingImplementsAreOverridden() throws Exception {
        Class<?> player = org.bukkit.craftbukkit.entity.CraftPlayer.class;
        assertThat(player.getDeclaredMethod("openBook", net.kyori.adventure.inventory.Book.class))
                .isNotNull();
        assertThat(player.getDeclaredMethod("showBossBar", BossBar.class)).isNotNull();
        assertThat(player.getDeclaredMethod("hideBossBar", BossBar.class)).isNotNull();
    }
}
