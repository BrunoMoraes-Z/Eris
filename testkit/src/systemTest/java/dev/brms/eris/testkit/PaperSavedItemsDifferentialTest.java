// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Item files move between Paper and Eris (the {@code savedmeta} fixture): what Paper saved loads on
 * Eris, what Eris saves again or saves itself loads on Paper, and every item shows the same data in
 * a chest ({@code data get}) as on the server that made it. The same for Paper's {@code
 * serializeAsBytes}.
 */
class PaperSavedItemsDifferentialTest {

    private static final Duration STEP = Duration.ofSeconds(60);
    private static final Pattern SHOWN = Pattern.compile("savedmeta: shown \\d+ (\\S+)");

    @Test
    void itemsSavedOnPaperLoadOnErisAndTheReverse() throws Exception {
        PaperReference reference = PaperReference.pinned();
        Path paper = reference.newServer("saved-items-paper", port());
        install(paper);
        Path eris = TestEnvironment.newServer("saved-items-eris", port());
        TestEnvironment.warmUp(eris, LaunchMode.ERIS, Boots.READY_TIMEOUT);
        install(eris);

        Files.writeString(
                Files.createDirectories(paper.resolve("plugins/SavedMeta")).resolve("hand.yml"),
                HAND_WRITTEN);
        Files.writeString(
                Files.createDirectories(eris.resolve("plugins/SavedMeta")).resolve("hand.yml"),
                HAND_WRITTEN);
        Files.writeString(eris.resolve("plugins/SavedMeta/refused.yml"), REFUSED);
        Map<String, String> byHand;
        Map<String, String> saved;
        Map<String, String> savedNative;
        Map<String, String> madeOnEris;
        try (Server server = new Server(paper, reference.command(), "write")) {
            server.run("savedmeta save paper", "savedmeta: saved paper = \\d+");
            server.run("savedmeta native native", "savedmeta: saved native = \\d+");
            saved = server.show("load", "paper");
            savedNative = server.show("load", "native");
            byHand = server.show("load", "hand");
            server.stop();
        }
        assertThat(saved).hasSizeGreaterThan(40);
        move(paper, eris, "paper.yml", "paper-bytes.yml", "native.yml");

        try (Server server = new Server(eris, erisCommand(eris), "read")) {
            Map<String, String> loaded = server.show("load", "paper");
            server.run("savedmeta resave resaved", "savedmeta: resaved resaved = " + saved.size());
            assertSame("Paper's YAML on Eris", loaded, saved);
            assertSame(
                    "Paper's YAML of API items on Eris",
                    server.show("load", "native"),
                    savedNative);
            assertSame("Paper's bytes on Eris", server.show("bytes", "paper"), saved);
            assertSame("Hand-written YAML on Eris", server.show("load", "hand"), byHand);
            // A component of a data pack that is not there: the item still goes into a chest,
            // through the game's codec, and keeps what was refused.
            String refused = server.show("load", "refused").get("ruby");
            assertThat(refused).contains("eris-refused").doesNotContain("minecraft:trim");
            server.run("savedmeta resave refusedback", "savedmeta: resaved refusedback = 1");
            assertThat(server.show("load", "refusedback").get("ruby")).isEqualTo(refused);
            // Written back under its own key, so the file holds all of it.
            assertThat(Files.readString(eris.resolve("plugins/SavedMeta/refusedback.yml")))
                    .contains("eris-refused")
                    .contains("absent:ruby");
            server.run("savedmeta native eris", "savedmeta: saved eris = \\d+");
            // What the API built on Eris; legacy strings become other text components than on
            // Paper, so these are compared with what Eris itself made of them.
            madeOnEris = server.show("load", "eris");
            server.stop();
            // The one warning expected is that of the refused trim.
            assertThat(QuietLog.problems(server.lines()))
                    .filteredOn(line -> !line.contains("of a saved item cannot be read"))
                    .as("Eris log")
                    .isEmpty();
        }
        move(eris, paper, "resaved.yml", "eris.yml", "eris-bytes.yml");

        try (Server server = new Server(paper, reference.command(), "back")) {
            assertSame(
                    "Eris's copy of Paper's YAML on Paper", server.show("load", "resaved"), saved);
            assertSame(
                    "Eris's YAML of API items on Paper", server.show("load", "eris"), madeOnEris);
            assertSame("Eris's bytes on Paper", server.show("bytes", "eris"), madeOnEris);
            server.stop();
            assertThat(QuietLog.problems(server.lines())).as("Paper log").isEmpty();
        }
    }

    private static String handWritten(String name, String meta) {
        return "  "
                + name
                + ":\n    ==: org.bukkit.inventory.ItemStack\n    v: 3955\n"
                + "    type: DIAMOND_SWORD\n    meta:\n      ==: ItemMeta\n"
                + "      meta-type: UNSPECIFIC\n"
                + meta.indent(6);
    }

    /** Names and lore that only look like JSON, as kit and shop files have them. */
    private static final String HAND_WRITTEN =
            "items:\n"
                    + handWritten(
                            "bracket", "display-name: '[VIP] Sword'\nlore:\n- '[Click] to use'")
                    + handWritten("brace", "display-name: '{x'\nlore:\n- '\"abc'")
                    + handWritten("word", "display-name: Name\nlore:\n- plain\nDamage: 4");

    private static final String REFUSED =
            "items:\n"
                    + handWritten(
                            "ruby",
                            "trim:\n  material: absent:ruby\n  pattern: minecraft:coast\nDamage: 3");

    private static void assertSame(
            String what, Map<String, String> got, Map<String, String> wanted) {
        List<String> differences = new ArrayList<>();
        wanted.forEach((name, data) -> {
            if (!data.equals(got.get(name))) {
                differences.add(name + "\n  wanted " + data + "\n  got    " + got.get(name));
            }
        });
        assertThat(differences).as(what).isEmpty();
        assertThat(got.keySet()).as(what).isEqualTo(wanted.keySet());
    }

    /**
     * Printed SNBT with the entries of every compound and list in one order: the servers print the
     * same compound in different orders.
     */
    private static String sorted(String snbt) {
        List<String> tokens =
                new ArrayList<>(Arrays.asList(snbt.split("(?<=[\\{\\[,])|(?=[\\}\\],])")));
        tokens.replaceAll(t -> t.replace(",", "").strip());
        tokens.removeIf(String::isEmpty);
        Collections.sort(tokens);
        return String.join("|", tokens);
    }

    private static Map<String, String> port() throws IOException {
        return Map.of("server-port", Integer.toString(TestEnvironment.freePort()));
    }

    private static void install(Path server) throws IOException {
        Path jar = TestEnvironment.savedMetaPlugin();
        Path plugins = Files.createDirectories(server.resolve("plugins"));
        Files.copy(jar, plugins.resolve(jar.getFileName()));
    }

    private static void move(Path from, Path to, String... files) throws IOException {
        Path target = Files.createDirectories(to.resolve("plugins/SavedMeta"));
        for (String file : files) {
            Files.copy(
                    from.resolve("plugins/SavedMeta").resolve(file),
                    target.resolve(file),
                    StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static List<String> erisCommand(Path directory) {
        return Boots.launch(directory, LaunchMode.ERIS, "saved-items", List.of()).command();
    }

    private static final class Server implements AutoCloseable {
        private final ServerProcess process;

        Server(Path directory, List<String> command, String name)
                throws IOException, InterruptedException {
            process = ServerProcess.start(directory, command, name);
            try {
                process.awaitDone(Boots.READY_TIMEOUT);
                run("forceload add 0 0", "force loaded|No chunks were marked.*");
                run("setblock 0 100 0 minecraft:chest", "Changed the block.*|Could not set.*");
            } catch (RuntimeException | InterruptedException | IOException e) {
                process.close();
                throw e;
            }
        }

        String run(String command, String answer) throws IOException, InterruptedException {
            Pattern pattern = Pattern.compile(answer);
            String line =
                    process.command(
                            command,
                            raw ->
                                    ConsoleLine.message(raw)
                                            .map(message -> pattern.matcher(message).find())
                                            .orElse(false),
                            STEP);
            Matcher matcher = pattern.matcher(ConsoleLine.message(line).orElseThrow());
            matcher.find();
            return matcher.group();
        }

        /** Loads a file and reads each of its items out of the chest, by name. */
        Map<String, String> show(String how, String file) throws IOException, InterruptedException {
            String answer =
                    run("savedmeta " + how + " " + file, "savedmeta: loaded " + file + " = .*");
            String[] names = answer.substring(answer.indexOf('=') + 2).split(",");
            Map<String, String> items = new LinkedHashMap<>();
            for (int i = 0; i < names.length; i++) {
                String shown = run("savedmeta show " + i, "savedmeta: shown " + i + " \\S+");
                Matcher matcher = SHOWN.matcher(shown);
                matcher.find();
                String data =
                        run(
                                "data get block 0 100 0 Items[0]",
                                "has the following block data: .*|Found no elements matching .*");
                items.put(matcher.group(1), sorted(data));
            }
            return items;
        }

        void stop() throws IOException, InterruptedException {
            assertThat(process.stop(Boots.STOP_TIMEOUT)).as("exit code").isZero();
        }

        List<String> lines() {
            return new ArrayList<>(process.lines());
        }

        @Override
        public void close() {
            process.close();
        }
    }
}
