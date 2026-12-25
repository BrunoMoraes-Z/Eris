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
     *       the GameTests of {@code setCanSee}).
     * </ul>
     */
    static final Map<String, java.util.function.UnaryOperator<String>> KNOWN_DIFFERENCES =
            knownDifferences();

    private static Map<String, java.util.function.UnaryOperator<String>> knownDifferences() {
        Map<String, java.util.function.UnaryOperator<String>> rows =
                new java.util.LinkedHashMap<>();
        rows.put("scenario: SkinB after join: ", paper -> drop(paper, "add-entity SkinA"));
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

    // ---- the player of an online-mode server ----------------------------------------------

    private static final String OWN_A = textures("SkinA", 3);
    private static final String OWN_B = textures("SkinB", 4);
    private static final String OTHER = textures("Friend", 5);

    /**
     * The setup of a real report: online mode, the owner's plugin set, nothing stored for the
     * player, and the short {@code /skin <name>} form, first with the own name and then with
     * another player's. The textures come from a local session service that both servers reach
     * through authlib's {@code minecraft.api.*.host} properties, so they go through the same
     * authentication code as Mojang's. The Mojang lookups of SkinsRestorer are answered by its own
     * cache files, stamped in the year 2100: the plugin expires a cached UUID after 60 seconds, and
     * the two servers of a run do not reach the command equally fast. The player then logs in again
     * and must get the stored skin.
     */
    static FixtureScript premiumScript(String sessionService) {
        long never = 4_102_444_800L;
        UUID friend = offline("Friend");
        FixtureScript.Builder builder =
                FixtureScript.named("skinsrestorer-premium")
                        .jvmArg("-Dminecraft.api.session.host=" + sessionService)
                        .jvmArg("-Dminecraft.api.services.host=" + sessionService)
                        .prepare(SkinsRestorerDifferentialTest::onlineMode);
        for (java.nio.file.Path plugin :
                List.of(
                        TestEnvironment.skinsRestorerPlugin(),
                        TestEnvironment.skinDrivePlugin(),
                        TestEnvironment.protocolLibPlugin(),
                        TestEnvironment.essentialsPlugin(),
                        TestEnvironment.essentialsSpawnPlugin(),
                        TestEnvironment.vaultPlugin(),
                        TestEnvironment.placeholderApiPlugin(),
                        TestEnvironment.worldEditPlugin(),
                        TestEnvironment.worldGuardPlugin(),
                        TestEnvironment.griefPreventionPlugin(),
                        TestEnvironment.chestShopPlugin())) {
            builder.plugin(plugin);
        }
        return builder.file(
                        // GriefPrevention would refuse the second login for a minute.
                        "plugins/GriefPreventionData/config.yml",
                        "GriefPrevention:\n  Spam:\n    LoginCooldownSeconds: 0\n")
                .file(
                        "plugins/SkinsRestorer/config.yml",
                        CONFIG + "commands:\n  skinChangeCooldown: 0\n  skinErrorCooldown: 0\n")
                .file("plugins/SkinsRestorer/cache/SkinA.mojangcache", cache(SKIN_A, never))
                .file("plugins/SkinsRestorer/cache/Friend.mojangcache", cache(friend, never))
                .file(
                        "plugins/SkinsRestorer/skins/" + SKIN_A + ".playerskin",
                        playerSkin(SKIN_A, "SkinA", OWN_A, signature(3), never))
                .file(
                        "plugins/SkinsRestorer/skins/" + friend + ".playerskin",
                        playerSkin(friend, "Friend", OTHER, signature(5), never))
                .awaitConsole("enabled", ".*Enabling SkinsRestorer.*")
                .awaitConsole("drive enabled", "skindrive: enabled")
                .client("premium", SkinsRestorerDifferentialTest::premiumScenario)
                .awaitConsole(
                        "profile after /skin Friend",
                        "skindrive: changed SkinA textures=" + hash(OTHER))
                .stop()
                .build();
    }

    private static void onlineMode(DifferentialRun.Target target, java.nio.file.Path directory)
            throws IOException {
        java.nio.file.Path file = directory.resolve("server.properties");
        String properties = java.nio.file.Files.readString(file);
        java.nio.file.Files.writeString(
                file, properties.replace("online-mode=false", "online-mode=true"));
    }

    /**
     * A session service that knows {@code SkinA} and {@code SkinB}: {@code hasJoined} answers with
     * the profile and its signed textures, every other request with 404.
     */
    private static com.sun.net.httpserver.HttpServer sessionService() throws IOException {
        Map<String, String> textures = Map.of("SkinA", OWN_A, "SkinB", OWN_B);
        Map<String, String> signatures = Map.of("SkinA", signature(3), "SkinB", signature(4));
        var server =
                com.sun.net.httpserver.HttpServer.create(
                        new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    String name = null;
                    String query = String.valueOf(exchange.getRequestURI().getQuery());
                    for (String pair : query.split("&")) {
                        if (pair.startsWith("username=")) {
                            name = pair.substring("username=".length());
                        }
                    }
                    if (exchange.getRequestURI().getPath().endsWith("/hasJoined")
                            && textures.containsKey(name)) {
                        byte[] body =
                                ("{\"id\":\""
                                                + offline(name).toString().replace("-", "")
                                                + "\",\"name\":\""
                                                + name
                                                + "\",\"properties\":[{\"name\":\"textures\","
                                                + "\"value\":\""
                                                + textures.get(name)
                                                + "\",\"signature\":\""
                                                + signatures.get(name)
                                                + "\"}]}")
                                        .getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().add("Content-Type", "application/json");
                        exchange.sendResponseHeaders(200, body.length);
                        exchange.getResponseBody().write(body);
                    } else {
                        exchange.sendResponseHeaders(404, -1);
                    }
                    exchange.close();
                });
        server.start();
        return server;
    }

    @Test
    void aPremiumProfileReachesTheClientsTheSameOnPaperAndOnEris() throws Exception {
        var sessions = sessionService();
        Result result;
        try {
            result =
                    DifferentialRun.both(
                            premiumScript("http://127.0.0.1:" + sessions.getAddress().getPort()));
        } finally {
            sessions.stop(0);
        }
        System.out.println(result.markdown());
        org.junit.jupiter.api.Assertions.assertEquals(List.of(), result.failures());
        // The only differences are the known ones of KNOWN_DIFFERENCES: a stationary second
        // client is not paired with the player until the refresh pairs it.
        for (int i = 0; i < result.reference().observations().size(); i++) {
            String paper = withoutSuccessMessage(result.reference().observations().get(i).text());
            String eris = withoutSuccessMessage(result.eris().observations().get(i).text());
            if (paper.equals(eris)) {
                continue;
            }
            String row = "premium: SkinB after join: ";
            String token = "add-entity SkinA";
            if (paper.startsWith("premium: SkinB after /skin SkinA: ")) {
                row = "premium: SkinB after /skin SkinA: ";
                token = "remove-entity SkinA";
            }
            org.junit.jupiter.api.Assertions.assertTrue(
                    paper.startsWith(row),
                    "unexpected difference:\nPaper: " + paper + "\nEris:  " + eris);
            org.junit.jupiter.api.Assertions.assertEquals(
                    drop(paper.substring(row.length()), token), eris.substring(row.length()), row);
        }
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            Map<String, String> rows = new java.util.HashMap<>();
            for (DifferentialRun.Observation observation : side.observations()) {
                int colon = observation.text().indexOf(": ");
                int second = observation.text().indexOf(": ", colon + 2);
                if (colon >= 0 && second >= 0) {
                    rows.put(
                            observation.text().substring(colon + 2, second),
                            observation.text().substring(second + 2));
                }
            }
            String own = "add SkinA textures=" + hash(OWN_A) + " sig=" + hash(signature(3));
            String other = "add SkinA textures=" + hash(OTHER) + " sig=" + hash(signature(5));
            // the client looks its own tab entry up by the UUID of Login Success
            assertThat(rows.get("SkinA login success"))
                    .as(side.target().toString())
                    .isEqualTo(
                            SKIN_A
                                    + " SkinA textures="
                                    + hash(OWN_A)
                                    + " sig="
                                    + hash(signature(3)));
            assertThat(rows.get("SkinA login success again"))
                    .as(side.target().toString())
                    .startsWith(SKIN_A + " SkinA ");
            // (a) the profile of the login reaches the player itself and the second client
            assertThat(rows.get("SkinA after join")).as(side.target().toString()).contains(own);
            assertThat(rows.get("SkinB after join")).as(side.target().toString()).contains(own);
            // the own name: the client is told again, with the same textures and signature
            assertThat(rows.get("SkinA after /skin SkinA"))
                    .as(side.target().toString())
                    .contains("remove SkinA | " + own + " | respawn");
            for (String name : List.of("SkinA", "Friend")) {
                assertThat(rows.get("SkinA after /skin " + name))
                        .as(side.target().toString())
                        .contains(SUCCESS);
            }
            // the stored skin, not the session's, on the next login
            assertThat(rows.get("SkinA after rejoin")).as(side.target().toString()).contains(other);
            // (b) another name: both clients end up with the other textures, signed
            assertThat(rows.get("SkinA after /skin Friend"))
                    .as(side.target().toString())
                    .contains("remove SkinA | " + other + " | respawn");
            assertThat(rows.get("SkinB after /skin Friend"))
                    .as(side.target().toString())
                    .contains("remove SkinA | " + other)
                    .contains("add-entity SkinA");
        }
    }

    /** The UUID, name and textures of the Login Success packet. */
    private static String loginSuccess(MinimalClient client) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(client.loginSuccess()));
        StringBuilder row = new StringBuilder();
        row.append(new UUID(in.readLong(), in.readLong()));
        row.append(' ').append(string(in));
        int count = varInt(in);
        for (int i = 0; i < count; i++) {
            String property = string(in);
            String value = string(in);
            String signature = in.readBoolean() ? string(in) : null;
            row.append(' ')
                    .append(property)
                    .append('=')
                    .append(hash(value))
                    .append(" sig=")
                    .append(signature == null ? "none" : hash(signature));
        }
        return row.toString();
    }

    private static String string(DataInputStream in) throws IOException {
        return new String(in.readNBytes(varInt(in)), StandardCharsets.UTF_8);
    }

    private static final String SUCCESS = "chat '[SkinsRestorerYour skin changed. '";

    /**
     * The row without the success message: the plugin sends it from its own thread, so where it
     * falls among the packets of the refresh is not fixed on either server.
     */
    private static String withoutSuccessMessage(String row) {
        return row.replace(SUCCESS + " | ", "").replace(" | " + SUCCESS, "");
    }

    @SuppressWarnings("try") // the first connection is closed early to log in again
    private static List<String> premiumScenario(int port) throws Exception {
        List<String> out = new ArrayList<>();
        try (MinimalClient a = connect(port, "SkinA")) {
            Map<Integer, String> entities = new java.util.HashMap<>();
            entities.put(a.entityId(), "SkinA");
            out.add("SkinA login success: " + loginSuccess(a));
            out.add(
                    "SkinA after join: "
                            + describe(a.collectPackets(Duration.ofSeconds(3)), true, entities));
            try (MinimalClient b = connect(port, "SkinB")) {
                entities.put(b.entityId(), "SkinB");
                out.add(
                        "SkinB after join: "
                                + describe(
                                        b.collectPackets(Duration.ofSeconds(4)), true, entities));
                a.collectPackets(Duration.ofSeconds(1));
                for (String name : List.of("SkinA", "Friend")) {
                    a.sendChatCommand("skin " + name);
                    out.add(
                            "SkinA after /skin "
                                    + name
                                    + ": "
                                    + describe(
                                            a.collectPackets(Duration.ofSeconds(5)),
                                            false,
                                            entities));
                    out.add(
                            "SkinB after /skin "
                                    + name
                                    + ": "
                                    + describe(
                                            b.collectPackets(Duration.ofSeconds(2)),
                                            false,
                                            entities));
                }
                // The next login of a player with a stored skin: SkinsRestorer puts it on the
                // authenticated profile at pre-login.
                a.close();
                Thread.sleep(5000);
                try (MinimalClient again = connect(port, "SkinA")) {
                    entities.put(again.entityId(), "SkinA");
                    out.add("SkinA login success again: " + loginSuccess(again));
                    // Only the tab entries. The rest of a second join is not about skins, and
                    // EssentialsX greets the returning player as a new one on Eris.
                    String row =
                            describe(again.collectPackets(Duration.ofSeconds(3)), true, entities);
                    out.add(
                            "SkinA after rejoin: "
                                    + java.util.Arrays.stream(row.split(" \\| "))
                                            .filter(token -> token.startsWith("add "))
                                            .collect(java.util.stream.Collectors.joining(" | ")));
                }
            }
        }
        return out;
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

    private static String cache(UUID id, long epochSeconds) {
        return "{\"uniqueId\":\"" + id + "\",\"timestamp\":" + epochSeconds + ",\"dataVersion\":1}";
    }

    private static String playerSkin(
            UUID id, String name, String value, String signature, long epochSeconds) {
        return "{\"uniqueId\":\""
                + id
                + "\",\"lastKnownName\":\""
                + name
                + "\",\"value\":\""
                + value
                + "\",\"signature\":\""
                + signature
                + "\",\"timestamp\":"
                + epochSeconds
                + ",\"dataVersion\":1}";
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
