// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendSuggestionsEvent;
import com.mojang.brigadier.suggestion.Suggestion;
import dev.brms.eris.bridge.Suggestions;
import dev.brms.eris.bridge.UnknownCommand;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.command.UnknownCommandEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** What the binding writes back into the payloads of ADR-070 track U. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CommandEventsTest {

    private final FakeBridge bridge = new FakeBridge();
    private final FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Probe");
    private final Listener marker = new Listener() {};
    private PaperBinding binding;
    private Plugin plugin;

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
        bridge.online.add(player);
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
    }

    @AfterEach
    void unregister() {
        HandlerList.unregisterAll(marker);
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private <E extends Event> void listen(Class<E> type, Consumer<E> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        marker,
                        EventPriority.NORMAL,
                        (listener, event) -> handler.accept(type.cast(event)),
                        plugin);
        binding.reconcileHooks();
    }

    private Suggestions offered(Suggestions.Entry... entries) {
        Suggestions request = new Suggestions(player, "/msg ", 5, 0, List.of(entries));
        request.cancelled(entries.length == 0);
        bridge.suggestions.fire(request);
        return request;
    }

    @Test
    void anUntouchedPayloadStaysAsItWas() {
        listen(AsyncPlayerSendSuggestionsEvent.class, event -> {});
        listen(UnknownCommandEvent.class, event -> {});
        var tipped = new Suggestions.Entry("a", "{\"text\":\"tip\"}");
        Suggestions request = offered(tipped);
        assertThat(request.entries()).containsExactly(tipped);
        assertThat(request.entries().get(0)).isSameAs(tipped);
        assertThat(request.cancelled()).isFalse();

        String json = "{\"color\":\"red\",\"text\":\"nope\"}";
        UnknownCommand unknown = new UnknownCommand(player, "nothing", json);
        bridge.unknownCommand.fire(unknown);
        assertThat(unknown.messageJson()).isSameAs(json);
    }

    @Test
    void aKeptTooltipGoesBackAsTheSameJson() {
        listen(
                AsyncPlayerSendSuggestionsEvent.class,
                event ->
                        event.getSuggestions()
                                .getList()
                                .add(new Suggestion(event.getSuggestions().getRange(), "added")));
        var tipped = new Suggestions.Entry("a", "{\"color\":\"gold\",\"text\":\"tip\"}");
        assertThat(offered(tipped).entries())
                .containsExactly(tipped, new Suggestions.Entry("added", null));
    }

    @Test
    void anEmptyListStartsCancelledAndTheMessageCanBeRemoved() {
        List<Boolean> seen = new ArrayList<>();
        listen(AsyncPlayerSendSuggestionsEvent.class, event -> seen.add(event.isCancelled()));
        listen(UnknownCommandEvent.class, event -> event.message(null));
        assertThat(offered().cancelled()).isTrue();
        assertThat(seen).containsExactly(true);

        UnknownCommand unknown = new UnknownCommand(player, "nothing", "{\"text\":\"x\"}");
        bridge.unknownCommand.fire(unknown);
        assertThat(unknown.messageJson()).isNull();
    }

    @Test
    void anUnknownLineReachesTheGameOnlyWhileSomebodyListens() {
        bridge.dispatched.clear();
        assertThat(Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "erisnothing a")).isFalse();
        assertThat(bridge.dispatched).isEmpty();

        listen(UnknownCommandEvent.class, event -> {});
        assertThat(Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "erisnothing a")).isFalse();
        assertThat(bridge.dispatched)
                .singleElement()
                .satisfies(call -> assertThat(call[1]).isEqualTo("erisnothing a"));
    }
}
