// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;

/**
 * ADR-058 T1 acceptance with the real Multiverse-Core 5.9.0 (a black box): it enables, imports the
 * three worlds of the game, answers {@code /mv list}, keeps them over a second boot, and leaves the
 * shared settings of the game (difficulty, spawn chunk radius, world spawn) as they were.
 */
class MultiverseLoadTest {

    private static final List<String> WORLDS = List.of("world", "world_nether", "world_the_end");

    /** Multiverse 5 stores a world under its dimension key. */
    private static final List<String> KEYS =
            List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end");

    private static final Duration ANSWER = Duration.ofSeconds(30);

    @Test
    void multiverseLoadsAndKnowsTheWorlds() throws Exception {
        Path server = Boots.prepared("multiverse", LaunchMode.ERIS, false);
        Map<String, String> before = settings(server.resolve("world/level.dat"));
        Path plugins = Files.createDirectories(server.resolve("plugins"));
        Files.copy(TestEnvironment.multiversePlugin(), plugins.resolve("multiverse-core.jar"));

        for (String boot : List.of("first", "second")) {
            List<String> log = bootAndList(server, boot);

            assertThat(log)
                    .as("%s boot: no stack trace, no failure of the plugin", boot)
                    .noneMatch(line -> line.startsWith("\tat "))
                    .noneMatch(line -> line.contains("Exception"))
                    .noneMatch(line -> line.contains("Failed to load Multiverse-Core"))
                    .noneMatch(line -> line.contains("/ERROR]"));
            String worlds = Files.readString(plugins.resolve("Multiverse-Core/worlds.yml"));
            for (String key : KEYS) {
                assertThat(worlds)
                        .as("%s boot: worlds.yml holds %s", boot, key)
                        .containsPattern("(?m)^" + key + ":");
            }
            // Multiverse moves a spawn it finds unsafe; only the overworld's is the game's.
            boolean movedSpawn =
                    log.stream().anyMatch(line -> line.contains("New Spawn for 'world' "));
            Map<String, String> after = settings(server.resolve("world/level.dat"));
            if (movedSpawn) {
                after.keySet().removeIf(key -> key.startsWith("Spawn"));
                before.keySet().removeIf(key -> key.startsWith("Spawn"));
            }
            assertThat(after).as("%s boot: shared settings", boot).isEqualTo(before);
        }
    }

    private static List<String> bootAndList(Path directory, String name) throws Exception {
        try (ServerProcess server =
                ServerProcess.start(
                        Boots.launch(directory, LaunchMode.ERIS, name, MixinAuditTest.VERIFY))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            int mark = server.mark();
            server.send("mv list");
            for (String world : WORLDS) {
                server.awaitLine(mark, line -> line.matches(".*\\b" + world + "\\b.*"), ANSWER);
            }
            assertThat(server.stop(Boots.STOP_TIMEOUT)).as("exit code").isZero();
            List<String> lines = server.lines();
            lines.forEach(System.out::println);
            return lines;
        }
    }

    /** The values of {@code level.dat} that every dimension shares. */
    private static Map<String, String> settings(Path levelDat) throws IOException {
        Map<String, String> all = new LinkedHashMap<>();
        try (DataInputStream in =
                new DataInputStream(new GZIPInputStream(Files.newInputStream(levelDat)))) {
            int type = in.readByte();
            in.readUTF();
            read(in, type, "", all);
        }
        Map<String, String> shared = new LinkedHashMap<>();
        for (String key :
                List.of(
                        "Difficulty",
                        "SpawnX",
                        "SpawnY",
                        "SpawnZ",
                        "SpawnAngle",
                        "GameRules.spawnChunkRadius")) {
            String value = all.get("Data." + key);
            assertThat(value).as("level.dat Data.%s", key).isNotNull();
            shared.put(key, value);
        }
        return shared;
    }

    /** Flattens an NBT tag into {@code path -> text}; lists and arrays are only skipped. */
    private static void read(DataInputStream in, int type, String path, Map<String, String> out)
            throws IOException {
        switch (type) {
            case 1 -> out.put(path, String.valueOf(in.readByte()));
            case 2 -> out.put(path, String.valueOf(in.readShort()));
            case 3 -> out.put(path, String.valueOf(in.readInt()));
            case 4 -> out.put(path, String.valueOf(in.readLong()));
            case 5 -> out.put(path, String.valueOf(in.readFloat()));
            case 6 -> out.put(path, String.valueOf(in.readDouble()));
            case 7 -> in.skipNBytes(in.readInt());
            case 8 -> out.put(path, in.readUTF());
            case 9 -> {
                int element = in.readByte();
                for (int i = in.readInt(); i > 0; i--) {
                    read(in, element, path + "[]", out);
                }
            }
            case 10 -> {
                for (int child = in.readByte(); child != 0; child = in.readByte()) {
                    String key = in.readUTF();
                    read(in, child, path.isEmpty() ? key : path + "." + key, out);
                }
            }
            case 11 -> in.skipNBytes(4L * in.readInt());
            case 12 -> in.skipNBytes(8L * in.readInt());
            default -> throw new IOException("Unknown NBT tag " + type);
        }
    }
}
