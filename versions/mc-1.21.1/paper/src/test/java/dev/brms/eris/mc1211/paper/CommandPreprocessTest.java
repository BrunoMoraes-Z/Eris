// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.PlayerCommand;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** {@code PlayerCommandPreprocessEvent} over {@code PlayerHooks#command} (ADR-039 section 6). */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CommandPreprocessTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private FakeBridge.FakePlayer player;
    private java.util.function.Consumer<PlayerCommandPreprocessEvent> listener = event -> {};
    private final List<String> logged = new ArrayList<>();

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
        player = bridge.connect("Typist");
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private PlayerCommand type(String line) {
        PlayerCommand command = new PlayerCommand(player, line);
        bridge.command.fire(command);
        return command;
    }

    @Test
    void subscribesOnlyWhileAPluginListensAndAppliesWhatItDid() {
        assertThat(bridge.command.hasSubscribers()).isFalse();

        var plugin = Bukkit.getPluginManager().getPlugin("Hello");
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerCommandPreprocessEvent.class,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (ignored, event) -> listener.accept((PlayerCommandPreprocessEvent) event),
                        plugin);
        assertThat(bridge.command.hasSubscribers()).isTrue();

        List<String> seen = new ArrayList<>();
        listener =
                event -> {
                    seen.add(event.getPlayer().getName() + " " + event.getMessage());
                };
        PlayerCommand untouched = type("/home base");
        assertThat(seen).containsExactly("Typist /home base");
        assertThat(untouched.cancelled()).isFalse();
        assertThat(untouched.edited()).isFalse();

        listener = event -> event.setCancelled(true);
        assertThat(type("/home").cancelled()).isTrue();

        listener = event -> event.setMessage("/spawn now");
        PlayerCommand rewritten = type("/home");
        assertThat(rewritten.cancelled()).isFalse();
        assertThat(rewritten.message()).isEqualTo("/spawn now");

        // Passed on as the plugin left it: the platform drops one character, as Paper does.
        listener = event -> event.setMessage("xspawn");
        assertThat(type("/home").message()).isEqualTo("xspawn");

        chatWithASlashFiresItToo();
        nothingLogsTheText();

        Bukkit.getPluginManager().disablePlugin(plugin);
        assertThat(bridge.command.hasSubscribers()).isFalse();
    }

    /** Paper's {@code Player#chat("/x")} goes through the same event. */
    private void chatWithASlashFiresItToo() {
        var target = Bukkit.getPlayerExact("Typist");
        List<String> seen = new ArrayList<>();
        listener = event -> seen.add(event.getMessage());

        player.chats.clear();
        target.chat("/home");
        target.chat("//wand");
        target.chat("hello there");
        assertThat(seen).containsExactly("/home", "//wand");
        assertThat(player.chats).containsExactly("/home", "//wand", "hello there");

        player.chats.clear();
        listener = event -> event.setCancelled(true);
        target.chat("/home");
        assertThat(player.chats).isEmpty();

        listener = event -> event.setMessage("xspawn");
        target.chat("/home");
        assertThat(player.chats).containsExactly("/spawn");
    }

    /** A listener that throws is reported, without the command that may hold a password. */
    private void nothingLogsTheText() {
        String secret = "hunter2secret";
        Logger root = Logger.getLogger("");
        Handler capture =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        StringWriter text = new StringWriter();
                        text.append(String.valueOf(record.getMessage()));
                        if (record.getParameters() != null) {
                            text.append(java.util.Arrays.toString(record.getParameters()));
                        }
                        if (record.getThrown() != null) {
                            record.getThrown().printStackTrace(new PrintWriter(text));
                        }
                        logged.add(text.toString());
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        PrintStream out = System.out;
        PrintStream err = System.err;
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        Logger server = Bukkit.getLogger();
        root.addHandler(capture);
        server.addHandler(capture);
        System.setOut(new PrintStream(printed, true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(printed, true, StandardCharsets.UTF_8));
        try {
            listener =
                    event -> {
                        throw new IllegalStateException("listener failed");
                    };
            PlayerCommand command = type("/login " + secret);
            assertThat(command.cancelled()).isFalse();
            assertThat(command.edited()).isFalse();
        } finally {
            System.setOut(out);
            System.setErr(err);
            root.removeHandler(capture);
            server.removeHandler(capture);
        }
        assertThat(printed.toString(StandardCharsets.UTF_8) + String.join("\n", logged))
                .contains("listener failed")
                .doesNotContain(secret);
    }
}
