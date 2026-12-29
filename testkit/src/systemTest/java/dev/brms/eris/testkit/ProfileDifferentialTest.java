// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 track N: the profile events on Paper build 133 and on Eris. Both servers run in online
 * mode (in offline mode Paper asks nobody) against a stand-in for Mojang's services on this
 * machine, so no request leaves it. The console and two player heads cause the lookups; no client
 * joins.
 */
class ProfileDifferentialTest {

    private static final String FILLED_ID = "[1,2,3,4]";
    private static final String ID_ONLY = "[5,6,7,8]";

    /** Stands in for the profile and session services, and records what was asked. */
    private static final class Mojang implements AutoCloseable {
        final List<String> requests = new CopyOnWriteArrayList<>();
        private final HttpServer server;

        Mojang() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", this::answer);
            server.start();
        }

        List<String> jvmArgs() {
            String host = "http://127.0.0.1:" + server.getAddress().getPort();
            return List.of(
                    "-Dminecraft.api.session.host=" + host,
                    "-Dminecraft.api.services.host=" + host);
        }

        private void answer(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            String body =
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String reply = null;
            if (path.equals("/minecraft/profile/lookup/bulk/byname")) {
                requests.add("names " + body);
                List<String> found = new ArrayList<>();
                Matcher name = Pattern.compile("\"([^\"]+)\"").matcher(body);
                while (name.find()) {
                    found.add(
                            "{\"id\":\""
                                    + undashed(idOf(name.group(1)))
                                    + "\",\"name\":\""
                                    + name.group(1)
                                    + "\"}");
                }
                reply = "[" + String.join(",", found) + "]";
            } else if (path.startsWith("/session/minecraft/profile/")) {
                String id = path.substring(path.lastIndexOf('/') + 1);
                requests.add("session " + id);
                reply =
                        "{\"id\":\""
                                + id
                                + "\",\"name\":\"SessionName\",\"properties\":[{"
                                + "\"name\":\"textures\",\"value\":\"sessionskin\","
                                + "\"signature\":\"sessionsig\"}]}";
            } else if (path.equals("/publickeys")) {
                reply = "{\"profilePropertyKeys\":[],\"playerCertificateKeys\":[]}";
            } else {
                requests.add("other " + path);
            }
            byte[] bytes = (reply == null ? "{}" : reply).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply == null ? 404 : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        }

        private static UUID idOf(String name) {
            return UUID.nameUUIDFromBytes(
                    ("stub:" + name.toLowerCase(java.util.Locale.ROOT))
                            .getBytes(StandardCharsets.UTF_8));
        }

        private static String undashed(UUID id) {
            return id.toString().replace("-", "");
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static FixtureScript script() {
        return FixtureScript.named("profiles")
                .plugin(TestEnvironment.profileDrivePlugin())
                .prepare((target, directory) -> onlineMode(directory))
                .awaitConsole("drive enabled", "profiles: enabled")
                .console("forceload add 0 0", "Marked chunk|No chunks were marked")
                // The server thread: a name the services know, then one the plugin answers.
                .console("whitelist add Fetched", "Added [Ff]etched to the whitelist")
                .console("whitelist add Answered", "Added Answered to the whitelist")
                // Workers: a head by name, by name answered, by id, and by id filled.
                .console(head(1, "{name:\"Headname\"}"), "Changed the block")
                .awaitConsole("head by name", "prof: fill 'SessionName' sessionskin")
                .consoleUntil(data(1), shows("sessionskin"), ANY_DATA)
                .console(head(2, "{name:\"Answered\"}"), "Changed the block")
                .consoleUntil(data(2), shows("answeredskin"), ANY_DATA)
                .console(head(3, "{id:[I;5,6,7,8]}"), "Changed the block")
                .consoleUntil(data(3), shows("sessionskin"), ANY_DATA)
                .console(head(4, "{id:[I;1,2,3,4]}"), "Changed the block")
                .consoleUntil(data(4), shows("pluginskin"), ANY_DATA)
                .console(signature(1), "block data.*\"sessionsig\"")
                .console(signature(2), "block data.*\"answeredsig\"")
                .console(signature(3), "block data.*\"sessionsig\"")
                .console(signature(4), "Found no elements")
                .collectConsole("prof: ")
                .stop()
                .build();
    }

    // Whole lines of the command's answer: a plugin line of a late fill names a skin too.
    private static final String ANY_DATA = "^.*(block data|Found no elements).*$";

    private static String shows(String skin) {
        return "^.*block data.*\"" + skin + "\".*$";
    }

    private static String head(int x, String profile) {
        return "setblock " + x + " 200 0 minecraft:player_head{profile:" + profile + "}";
    }

    private static String data(int x) {
        // One field: the two servers print a compound's keys in different orders.
        return "data get block " + x + " 200 0 profile.properties[0].value";
    }

    private static String signature(int x) {
        return "data get block " + x + " 200 0 profile.properties[0].signature";
    }

    private static void onlineMode(Path directory) throws IOException {
        Path properties = directory.resolve("server.properties");
        String text = Files.readString(properties);
        String online = text.replace("online-mode=false", "online-mode=true");
        assertThat(online).as("server.properties").contains("online-mode=true");
        Files.writeString(properties, online);
    }

    @Test
    void theProfileEventsAreTheSameOnPaperAndOnEris() throws Exception {
        FixtureScript script = script();
        try (Mojang paperServices = new Mojang();
                Mojang erisServices = new Mojang()) {
            var reference =
                    DifferentialRun.run(
                            script, DifferentialRun.Target.PAPER, paperServices.jvmArgs());
            var eris =
                    DifferentialRun.run(
                            script, DifferentialRun.Target.ERIS, erisServices.jvmArgs());
            List<String> differences = DifferentialRun.compare(reference, eris);
            System.out.println("Paper requests: " + paperServices.requests);
            System.out.println("Eris requests:  " + erisServices.requests);
            System.out.println(
                    new DifferentialRun.Result(script, reference, eris, differences).markdown());

            assertThat(differences).isEmpty();
            assertThat(erisServices.requests).containsExactlyElementsOf(paperServices.requests);
            // The answered name and the filled id were never asked for.
            assertThat(erisServices.requests)
                    .noneMatch(r -> r.toLowerCase(java.util.Locale.ROOT).contains("answered"))
                    .noneMatch(r -> r.contains("00000001000000020000000300000004"));
            List<String> rows =
                    eris.observations().stream().map(DifferentialRun.Observation::text).toList();
            assertThat(rows).noneMatch(row -> row.startsWith("MISSING"));
            for (String text :
                    new String[] {
                        "prelookup Fetched async=false",
                        "lookup Fetched",
                        "prelookup Answered async=false",
                        "prefill 'headname'",
                        "fill 'SessionName' sessionskin async=true",
                    }) {
                assertThat(rows).as(text).anyMatch(row -> row.contains(text));
            }
            assertThat(QuietLog.ofErisRun(script.name())).as("quiet Eris log").isEmpty();
        }
    }
}
