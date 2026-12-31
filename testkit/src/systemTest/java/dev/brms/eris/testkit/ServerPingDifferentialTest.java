// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@code PaperServerListPingEvent} (ADR-069 section 4) on the pinned Paper reference and on Eris: a
 * vanished player, an edited answer, hidden players and a cancel, as a client of the server list
 * sees them. Compared by meaning: the version names differ, and only NeoForge sends {@code
 * isModded}.
 */
class ServerPingDifferentialTest {

    private static final String BOT = "ErisBot";
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private static String ping(int port, String mode) {
        try (MinimalClient client = MinimalClient.connect("127.0.0.1", port, TIMEOUT)) {
            String raw = client.status(mode + ".test", port);
            return mode + " -> " + meaning(JsonParser.parseString(raw).getAsJsonObject());
        } catch (Exception e) {
            return mode + " -> no answer";
        }
    }

    private static String meaning(JsonObject status) {
        JsonElement description = status.get("description");
        // A text with no style is the same component written as a string.
        if (description.isJsonObject()
                && description.getAsJsonObject().keySet().equals(java.util.Set.of("text"))) {
            description = description.getAsJsonObject().get("text");
        }
        JsonObject version = status.getAsJsonObject("version");
        JsonElement players = status.has("players") ? sorted(status.get("players")) : null;
        String favicon = status.has("favicon") ? status.get("favicon").getAsString() : "none";
        return "description="
                + sorted(description)
                + " players="
                + players
                + " version="
                + version.get("name").getAsString().replace("Paper ", "")
                + "/"
                + version.get("protocol").getAsInt()
                + " favicon="
                + favicon;
    }

    /** The same JSON with its keys in one order: two codecs write them differently. */
    private static JsonElement sorted(JsonElement json) {
        if (json instanceof JsonObject object) {
            JsonObject ordered = new JsonObject();
            object.keySet().stream()
                    .sorted()
                    .forEach(key -> ordered.add(key, sorted(object.get(key))));
            return ordered;
        }
        if (json instanceof JsonArray array) {
            JsonArray ordered = new JsonArray();
            array.forEach(element -> ordered.add(sorted(element)));
            return ordered;
        }
        return json;
    }

    @SuppressWarnings("try") // the bot only has to be online
    private static List<String> drive(int port) throws Exception {
        try (PermissionBot bot = PermissionBot.join(port, BOT)) {
            // The game refreshes its answer every five seconds; Paper counts live.
            Thread.sleep(8000);
            List<String> observed = new ArrayList<>();
            for (String mode : List.of("plain", "vanish", "edit", "hide", "cancel", "plain")) {
                observed.add(ping(port, mode));
            }
            return observed;
        }
    }

    @Test
    void theServerListPingMatchesPaper() throws Exception {
        Result result =
                DifferentialRun.both(
                        FixtureScript.named("server-ping")
                                .plugin(TestEnvironment.pingdrivePlugin())
                                .awaitConsole("drive enabled", ".*pingdrive-enabled.*")
                                .client("pings", ServerPingDifferentialTest::drive)
                                .collectConsole(
                                        "pingdrive-(plain|vanish|edit|hide|cancel|bukkit) .*")
                                .stop()
                                .build());

        System.out.println(result.markdown());
        result.requireMatch();
        // Equal runs would also pass if nothing had fired.
        List<String> paper =
                result.reference().observations().stream()
                        .map(DifferentialRun.Observation::text)
                        .toList();
        assertThat(paper)
                .anyMatch(o -> o.contains("pingdrive-vanish removed ErisBot"))
                .anyMatch(o -> o.contains("vanish -> ") && o.contains("\"online\":0"))
                .anyMatch(o -> o.contains("edit -> ") && o.contains("\"max\":77"))
                .anyMatch(o -> o.contains("cancel -> no answer"));
    }
}
