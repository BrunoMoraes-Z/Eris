// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * M5 acceptance of SkinsRestorer 15.12.7 (roadmap, F5 target list), used as a black box and with no
 * network: {@code advanced.noConnections} is on, the skins are seeded into the plugin's file
 * storage as custom skins (a fixture textures property whose signature is not a real one: an
 * offline-mode client never checks it), so the plugin never calls Mojang or MineSkin.
 *
 * <p>The scenario: {@code SkinA} has {@code fixture1} set in storage, so SkinsRestorer writes its
 * textures into the login profile (an {@code
 * AsyncPlayerPreLoginEvent#getPlayerProfile().setProperty} call); {@code SkinB} joins and reads the
 * tab-list entry of {@code SkinA}; then {@code SkinA} runs {@code /skin set fixture2}. The
 * comparison covers the profile as the server reads it (the {@code skindrive} fixture), the {@code
 * Player Info Update} packets the second client receives, what {@code SkinA} itself is sent, and
 * the messages.
 */
class SkinsRestorerDifferentialTest {

    private static final UUID SKIN_A = offline("SkinA");
    private static final UUID SKIN_B = offline("SkinB");
    private static final Map<UUID, String> NAMES = Map.of(SKIN_A, "SkinA", SKIN_B, "SkinB");

    private static final String VALUE_1 = textures("fixture1", 1);
    private static final String SIGNATURE_1 = signature(1);
    private static final String VALUE_2 = textures("fixture2", 2);
    private static final String SIGNATURE_2 = signature(2);

    /**
     * The plugin's own switches: no network, and a debug line that names the refresher it picks.
     */
    private static final String CONFIG = "advanced:\n  noConnections: true\ndev:\n  debug: true\n";

    static FixtureScript.Builder base(String name) {
        return FixtureScript.named(name)
                .plugin(TestEnvironment.skinsRestorerPlugin())
                .plugin(TestEnvironment.skinDrivePlugin())
                .file("plugins/SkinsRestorer/config.yml", CONFIG)
                .file(
                        "plugins/SkinsRestorer/skins/fixture1.customskin",
                        customSkin("fixture1", VALUE_1, SIGNATURE_1))
                .file(
                        "plugins/SkinsRestorer/skins/fixture2.customskin",
                        customSkin("fixture2", VALUE_2, SIGNATURE_2))
                .file(
                        "plugins/SkinsRestorer/players/" + SKIN_A + ".player",
                        playerFile(SKIN_A, "fixture1"))
                .awaitConsole("enabled", ".*Enabling SkinsRestorer.*")
                .awaitConsole("drive enabled", "skindrive: enabled");
    }

    static final FixtureScript ENABLE = base("skinsrestorer-enable").join("SkinA").stop().build();

    // No grant and no identity setting: the compatibility database (ADR-036) grants SkinsRestorer
    // 15.12.7 the NMS access and the Paper identity, so this runs zero-config.

    @Test
    void skinsRestorerEnablesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ENABLE);
        System.out.println(result.markdown());
        result.requireMatch();
        assertThat(QuietLog.ofErisRun(result.script().name(), List.of(noNetwork(0))))
                .as("Eris log")
                .isEmpty();
    }

    /**
     * {@link #CONFIG} turns the plugin's network access off, and it logs a stack trace for every
     * lookup that then fails. How many depends on its batching and retries; the enable run stops a
     * second after the join, which may be before the first lookup has run.
     */
    private static QuietLog.Expected noNetwork(int atLeast) {
        return QuietLog.Expected.thrown(
                        "SkinsRestorer's lookups with its connections disabled",
                        atLeast,
                        Integer.MAX_VALUE,
                        "SkinsRestorer",
                        "Connections are disabled\\.$")
                .causedBy("Connections are disabled\\.$");
    }

    static final FixtureScript SCENARIO =
            base("skinsrestorer-skins")
                    .awaitConsole("refresher", "Using \\w+SkinRefresher")
                    .client("scenario", SkinsRestorerDifferentialTest::scenario)
                    .awaitConsole(
                            "profile after /skin set",
                            "skindrive: changed SkinA textures=" + hash(VALUE_2))
                    .stop()
                    .build();

    /**
     * The rows that differ today, each documented in docs/PLUGIN-ROADMAP.md (SkinsRestorer block).
     * Each row maps what Paper printed to the exact line Eris must print, so any other change in
     * the row fails the test:
     *
     * <ul>
     *   <li>a stationary second client is not paired with the player's entity by the game until a
     *       section change (vanilla {@code ChunkMap}); Paper pairs at once, so Eris has no {@code
     *       add-entity} at join and no {@code remove-entity} before the tab entry is removed (the
     *       hide and show of the refresh does pair the entity; its tracking events are covered by
     *       the GameTests of {@code setCanSee}). The values the pairing carries are missing with
     *       it.
     * </ul>
     */
    static final Map<String, java.util.function.UnaryOperator<String>> KNOWN_DIFFERENCES =
            knownDifferences();

    private static Map<String, java.util.function.UnaryOperator<String>> knownDifferences() {
        Map<String, java.util.function.UnaryOperator<String>> rows =
                new java.util.LinkedHashMap<>();
        rows.put(
                "scenario: SkinB after join: ",
                // The pairing Paper does at once carries the entity's synched values with it.
                paper -> drop(drop(paper, "add-entity SkinA"), "data SkinA 090341a00000ff"));
        rows.put("scenario: SkinB after /skin set: ", paper -> drop(paper, "remove-entity SkinA"));
        return rows;
    }

    /** The line without one {@code " | "} separated token. */
    private static String drop(String line, String token) {
        List<String> parts = new ArrayList<>(List.of(line.split(" \\| ")));
        if (!parts.remove(token)) {
            throw new IllegalStateException("'" + token + "' is not in: " + line);
        }
        return String.join(" | ", parts);
    }

    @Test
    void theSkinsAreAppliedTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(SCENARIO);
        System.out.println(result.markdown());

        org.junit.jupiter.api.Assertions.assertEquals(List.of(), result.failures());
        // Every difference must be a known row, and the Eris line must be exactly what the row's
        // rule makes of Paper's line; every known row must really differ.
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < result.reference().observations().size(); i++) {
            String paper = result.reference().observations().get(i).text();
            String eris = result.eris().observations().get(i).text();
            if (paper.equals(eris)) {
                continue;
            }
            String row =
                    KNOWN_DIFFERENCES.keySet().stream()
                            .filter(paper::startsWith)
                            .findFirst()
                            .orElse(null);
            org.junit.jupiter.api.Assertions.assertNotNull(
                    row, "unexpected difference:\nPaper: " + paper + "\nEris:  " + eris);
            org.junit.jupiter.api.Assertions.assertEquals(
                    KNOWN_DIFFERENCES.get(row).apply(paper.substring(row.length())),
                    eris.substring(row.length()),
                    "row " + row);
            seen.add(row);
        }
        org.junit.jupiter.api.Assertions.assertEquals(
                List.copyOf(KNOWN_DIFFERENCES.keySet()), seen);

        // What the second client reads must be the new skin on both servers, and the player's own
        // client must be sent its own refresh (an exception in the NMS path would drop it).
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            String all =
                    side.observations().stream()
                            .map(DifferentialRun.Observation::text)
                            .reduce("", (x, y) -> x + "\n" + y);
            String observer =
                    side.observations().stream()
                            .map(DifferentialRun.Observation::text)
                            .filter(text -> text.startsWith("scenario: SkinB after /skin set: "))
                            .findFirst()
                            .orElse("");
            org.junit.jupiter.api.Assertions.assertTrue(
                    observer.contains("remove SkinA | add SkinA textures=" + hash(VALUE_2)),
                    side.target() + ": the observer was not sent the new tab entry\n" + all);
            org.junit.jupiter.api.Assertions.assertTrue(
                    all.contains(
                            "add SkinA textures="
                                    + hash(VALUE_2)
                                    + " sig="
                                    + hash(SIGNATURE_2)
                                    + " | respawn | position"),
                    side.target() + ": the player was not sent its own refresh\n" + all);
            org.junit.jupiter.api.Assertions.assertTrue(
                    all.contains("[SkinsRestorerYour skin changed."),
                    side.target() + ": no success message\n" + all);
        }
        assertThat(
                        QuietLog.ofErisRun(
                                result.script().name(),
                                List.of(
                                        noNetwork(1),
                                        QuietLog.Expected.thrown(
                                                        "SkinB has no stored skin and cannot be looked up",
                                                        0,
                                                        Integer.MAX_VALUE,
                                                        "SkinsRestorer",
                                                        "Failed to get UUID for player: SkinB$")
                                                .causedBy(
                                                        "Connections are disabled\\.$",
                                                        "Failed to get UUID for player: SkinB$"))))
                .as("Eris log")
                .isEmpty();
        // Neither server may log an error for this run (the plugin's WARN lines about the
        // disabled network are the same on both).
        for (String server :
                List.of("diff-skinsrestorer-skins-paper", "diff-skinsrestorer-skins-eris")) {
            org.junit.jupiter.api.Assertions.assertEquals(
                    List.of(), errorLines(server), server + " logged errors");
        }
    }

    /** The ERROR lines of one server's log (the file the run left behind). */
    private static List<String> errorLines(String server) throws IOException {
        java.nio.file.Path root =
                java.nio.file.Path.of(System.getProperty("eris.test.work"), "servers", server);
        java.nio.file.Path log =
                java.nio.file.Files.isRegularFile(root.resolve("test-logs/differential.log"))
                        ? root.resolve("test-logs/differential.log")
                        : root.resolve("logs/latest.log");
        return java.nio.file.Files.readAllLines(log, StandardCharsets.UTF_8).stream()
                .filter(line -> line.contains("/ERROR]"))
                .toList();
    }

    static final FixtureScript GUI =
            base("skinsrestorer-gui")
                    .awaitConsole("refresher", "Using \\w+SkinRefresher")
                    .client("gui", SkinsRestorerDifferentialTest::gui)
                    .awaitConsole(
                            "profile after the click",
                            "skindrive: changed SkinA textures=" + hash(VALUE_2))
                    .stop()
                    .build();

    /**
     * {@code /skins} builds its inventory and heads on a common-pool thread and opens it on the
     * server thread; so does the page a click on the menu leads to. The player clicks the second
     * stored skin there and gets it, on both servers.
     */
    @Test
    void theSkinsGuiOpensAndAppliesTheClickedSkin() throws Exception {
        Result result = DifferentialRun.both(GUI);
        System.out.println(result.markdown());
        result.requireMatch();
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            String all =
                    side.observations().stream()
                            .map(DifferentialRun.Observation::text)
                            .reduce("", (x, y) -> x + "\n" + y);
            org.junit.jupiter.api.Assertions.assertTrue(
                    all.contains("lists fixture1=true fixture2=true"),
                    side.target() + ": the GUI did not list the skins\n" + all);
        }
        assertThat(QuietLog.ofErisRun(result.script().name(), List.of(noNetwork(0))))
                .as("Eris log")
                .isEmpty();
        org.junit.jupiter.api.Assertions.assertEquals(
                List.of(), errorLines("diff-skinsrestorer-gui-eris"), "Eris logged errors");
    }

    /** Container packets, protocol 767. */
    private static final int OPEN_SCREEN = 0x33;

    private static final int CONTAINER_CONTENT = 0x13;

    /** The "skins" button of the main menu, which opens the page of stored skins. */
    private static final int SKINS_BUTTON_SLOT = 20;

    /** The stored skins come first on that page, by name: fixture2 is the second head. */
    private static final int FIXTURE_2_SLOT = 1;

    /** A screen the server opened: its window, state id, and contents as bytes. */
    private record Screen(int window, int state, String line, String contents) {}

    static List<String> gui(int port) throws Exception {
        List<String> out = new ArrayList<>();
        try (MinimalClient a = connect(port, "SkinA")) {
            a.collectPackets(Duration.ofSeconds(3));
            a.sendChatCommand("skins");
            Screen menu = screen(a.collectPackets(Duration.ofSeconds(6)));
            out.add("menu: " + menu.line());
            if (menu.window() < 0) {
                return out;
            }
            a.clickContainer(menu.window(), menu.state(), SKINS_BUTTON_SLOT);
            Screen page = screen(a.collectPackets(Duration.ofSeconds(6)));
            out.add(
                    "page: "
                            + page.line()
                            + " lists fixture1="
                            + page.contents().contains("fixture1")
                            + " fixture2="
                            + page.contents().contains("fixture2"));
            if (page.window() < 0) {
                return out;
            }
            a.clickContainer(page.window(), page.state(), FIXTURE_2_SLOT);
            Map<Integer, String> entities = new java.util.HashMap<>();
            entities.put(a.entityId(), "SkinA");
            String answer = describe(a.collectPackets(Duration.ofSeconds(5)), false, entities);
            out.add(
                    "page: after the click respawn="
                            + answer.contains("respawn")
                            + " changed="
                            + answer.contains("Your skin changed."));
        }
        return out;
    }

    private static Screen screen(List<MinimalClient.PlayPacket> packets) throws IOException {
        int window = -1;
        int state = -1;
        int slots = -1;
        String open = "no screen";
        String contents = "";
        for (MinimalClient.PlayPacket packet : packets) {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(packet.data()));
            if (packet.id() == OPEN_SCREEN) {
                window = varInt(in);
                int type = varInt(in);
                open = "open screen type=" + type + " title='" + NbtText.read(in) + "'";
            } else if (packet.id() == CONTAINER_CONTENT && in.readUnsignedByte() == window) {
                state = varInt(in);
                slots = varInt(in);
                contents = new String(packet.data(), StandardCharsets.ISO_8859_1);
            }
        }
        return new Screen(state < 0 ? -1 : window, state, open + " slots=" + slots, contents);
    }

    // ---- the scenario ---------------------------------------------------------------------

    static List<String> scenario(int port) throws Exception {
        List<String> out = new ArrayList<>();
        try (MinimalClient a = connect(port, "SkinA")) {
            Map<Integer, String> entities = new java.util.HashMap<>();
            entities.put(a.entityId(), "SkinA");
            out.add(
                    "SkinA after join: "
                            + describe(a.collectPackets(Duration.ofSeconds(3)), true, entities));
            try (MinimalClient b = connect(port, "SkinB")) {
                entities.put(b.entityId(), "SkinB");
                out.add(
                        "SkinB after join: "
                                + describe(
                                        b.collectPackets(Duration.ofSeconds(4)), true, entities));
                // What SkinA is sent for SkinB's join (the order of the tab entry, the entity and
                // the join line differs between the servers, so the row is compared sorted).
                out.add(
                        "SkinA after SkinB joined: "
                                + describe(
                                        a.collectPackets(Duration.ofSeconds(2)), true, entities));
                a.sendChatCommand("skin set fixture2");
                out.add(
                        "SkinA after /skin set: "
                                + describe(
                                        a.collectPackets(Duration.ofSeconds(5)), false, entities));
                out.add(
                        "SkinB after /skin set: "
                                + describe(
                                        b.collectPackets(Duration.ofSeconds(2)), false, entities));
            }
        }
        return out;
    }

    private static MinimalClient connect(int port, String name) throws Exception {
        IOException last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            MinimalClient client = MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20));
            try {
                if (client.join("127.0.0.1", port, name).joined()) {
                    return client;
                }
            } catch (IOException e) {
                last = e;
            }
            client.close();
            Thread.sleep(250);
        }
        throw last != null ? last : new IOException("could not join as " + name);
    }

    /** The packets that matter to a skin, in order, as one line. */
    private static String describe(
            List<MinimalClient.PlayPacket> packets, boolean sorted, Map<Integer, String> entities)
            throws IOException {
        List<String> parts = new ArrayList<>();
        for (MinimalClient.PlayPacket packet : packets) {
            switch (packet.id()) {
                case PlayerInfoPackets.INFO_UPDATE -> {
                    for (PlayerInfoPackets.Entry entry : PlayerInfoPackets.update(packet.data())) {
                        String who = NAMES.getOrDefault(entry.id(), entry.id().toString());
                        if (!entry.added()) {
                            parts.add("update-other " + who);
                            continue;
                        }
                        String textures = "none";
                        for (PlayerInfoPackets.Property p : entry.properties()) {
                            if (p.name().equals("textures")) {
                                textures =
                                        "textures="
                                                + hash(p.value())
                                                + " sig="
                                                + (p.signature() == null
                                                        ? "none"
                                                        : hash(p.signature()));
                            }
                        }
                        parts.add(
                                "add "
                                        + who
                                        + " "
                                        + (textures.equals("none") ? "textures=none" : textures));
                    }
                }
                case PlayerInfoPackets.INFO_REMOVE -> {
                    for (UUID id : PlayerInfoPackets.remove(packet.data())) {
                        parts.add("remove " + NAMES.getOrDefault(id, id.toString()));
                    }
                }
                case 0x01 -> {
                    DataInputStream in =
                            new DataInputStream(new ByteArrayInputStream(packet.data()));
                    varInt(in); // entity id
                    UUID id = new UUID(in.readLong(), in.readLong());
                    if (NAMES.containsKey(id)) {
                        parts.add("add-entity " + NAMES.get(id));
                    }
                }
                case 0x42 -> {
                    DataInputStream in =
                            new DataInputStream(new ByteArrayInputStream(packet.data()));
                    int count = varInt(in);
                    for (int i = 0; i < count; i++) {
                        String who = entities.get(varInt(in));
                        if (who != null) {
                            parts.add("remove-entity " + who);
                        }
                    }
                }
                case 0x58 -> {
                    // The players' own synched values, byte for byte after the entity id.
                    DataInputStream in =
                            new DataInputStream(new ByteArrayInputStream(packet.data()));
                    String who = entities.get(varInt(in));
                    if (who != null) {
                        parts.add(
                                "data "
                                        + who
                                        + " "
                                        + java.util.HexFormat.of().formatHex(in.readAllBytes()));
                    }
                }
                case 0x1F -> {
                    // The operator level and reduced debug info a refresh sets (22 to 28).
                    DataInputStream in =
                            new DataInputStream(new ByteArrayInputStream(packet.data()));
                    String who = entities.get(in.readInt());
                    int status = in.readUnsignedByte();
                    if (who != null && status >= 22 && status <= 28) {
                        parts.add("status " + who + " " + status);
                    }
                }
                case 0x22 -> {
                    if (packet.data()[0] == 11) {
                        parts.add("immediate-respawn");
                    }
                }
                case 0x47 -> parts.add("respawn");
                case 0x40 -> parts.add("position");
                case 0x5D -> parts.add("health");
                case 0x6C -> {
                    parts.add(
                            "chat '"
                                    + NbtText.read(
                                            new DataInputStream(
                                                    new ByteArrayInputStream(packet.data())))
                                    + "'");
                }
                default -> {}
            }
        }
        if (sorted) {
            // Right after a join the two servers send the same entries in a different order.
            parts.sort(null);
        }
        return String.join(" | ", parts);
    }

    // ---- fixtures ---------------------------------------------------------------------------

    private static UUID offline(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /** A textures value as Mojang writes it: base64 of the JSON with the skin URL. */
    private static String textures(String name, int index) {
        String json =
                "{\"timestamp\":1700000000000,\"profileId\":\""
                        + "00000000000000000000000000000000".substring(0, 31)
                        + index
                        + "\",\"profileName\":\""
                        + name
                        + "\",\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/"
                        + String.valueOf(index).repeat(64)
                        + "\"}}}";
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 512 deterministic bytes in base64: the shape of Mojang's signature, which nobody checks
     * offline.
     */
    private static String signature(int index) {
        byte[] bytes = new byte[512];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) (i * 31 + index);
        }
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static String customSkin(String name, String value, String signature) {
        return "{\"skinName\":\""
                + name
                + "\",\"value\":\""
                + value
                + "\",\"signature\":\""
                + signature
                + "\",\"dataVersion\":1}";
    }

    private static String playerFile(UUID id, String skin) {
        return "{\"uniqueId\":\""
                + id
                + "\",\"skinIdentifier\":{\"identifier\":\""
                + skin
                + "\",\"type\":\"CUSTOM\"},\"offlineModeWarningDismissed\":true,\"dataVersion\":2}";
    }

    private static int varInt(DataInputStream in) throws IOException {
        int value = 0;
        int shift = 0;
        while (true) {
            int b = in.readUnsignedByte();
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return value;
            }
            shift += 7;
        }
    }

    /** The same short hash the skindrive fixture prints. */
    static String hash(String text) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
