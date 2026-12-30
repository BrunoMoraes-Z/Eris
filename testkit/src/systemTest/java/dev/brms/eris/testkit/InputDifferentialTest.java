// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The player input events of ADR-071 track A1 on Paper build 133 and on Eris, driven by the packets
 * a client sends. Packet ids and layouts are those of protocol 767.
 */
class InputDifferentialTest {

    private static final String BOT = "ErisBot";
    private static final Duration STEP = Duration.ofMillis(700);

    private static final int CLIENT_INFORMATION = 0x0A;
    private static final int INTERACT = 0x16;
    private static final int ABILITIES = 0x23;
    private static final int PLAYER_ACTION = 0x24;
    private static final int PLAYER_COMMAND = 0x25;
    private static final int PLAYER_INPUT = 0x26;
    private static final int RECIPE_BOOK_SETTINGS = 0x28;
    private static final int RESOURCE_PACK = 0x2B;
    private static final int SWING = 0x36;
    private static final int ABILITIES_CLIENTBOUND = 0x38;

    private static final int PRESS_SHIFT = 0;
    private static final int RELEASE_SHIFT = 1;
    private static final int START_SPRINTING = 3;
    private static final int STOP_SPRINTING = 4;

    private interface Body {
        void write(DataOutputStream data) throws IOException;
    }

    private static void send(MinimalClient client, int id, Body body) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        body.write(new DataOutputStream(bytes));
        client.sendPlayPacket(id, bytes.toByteArray());
        client.collectPackets(STEP);
    }

    private static void varInt(DataOutputStream data, int value) throws IOException {
        int left = value;
        while ((left & ~0x7F) != 0) {
            data.writeByte(left & 0x7F | 0x80);
            left >>>= 7;
        }
        data.writeByte(left);
    }

    private static void command(MinimalClient client, int action) throws Exception {
        send(
                client,
                PLAYER_COMMAND,
                data -> {
                    varInt(data, 0);
                    varInt(data, action);
                    varInt(data, 0);
                });
    }

    private static void input(MinimalClient client, boolean sneak) throws Exception {
        send(
                client,
                PLAYER_INPUT,
                data -> {
                    data.writeFloat(0);
                    data.writeFloat(0);
                    data.writeByte(sneak ? 0x02 : 0);
                });
    }

    private static void settings(
            MinimalClient client, String locale, int distance, int chat, int skin, int hand)
            throws Exception {
        client.sendPlayPacket(CLIENT_INFORMATION, information(locale, distance, chat, skin, hand));
        client.collectPackets(STEP);
    }

    private static byte[] information(String locale, int distance, int chat, int skin, int hand)
            throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        byte[] code = locale.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        varInt(data, code.length);
        data.write(code);
        data.writeByte(distance);
        varInt(data, chat);
        data.writeBoolean(true);
        data.writeByte(skin);
        varInt(data, hand);
        data.writeBoolean(false);
        data.writeBoolean(true);
        return bytes.toByteArray();
    }

    private static void interact(MinimalClient client, int type, int hand) throws Exception {
        send(
                client,
                INTERACT,
                data -> {
                    varInt(data, 999_999);
                    varInt(data, type);
                    if (type == 2) {
                        data.writeFloat(0.25F);
                        data.writeFloat(0.5F);
                        data.writeFloat(0.75F);
                    }
                    if (type != 1) {
                        varInt(data, hand);
                    }
                    data.writeBoolean(false);
                });
    }

    private static void chat(MinimalClient client, String command) throws Exception {
        client.sendChatCommand("idrive " + command);
        client.collectPackets(STEP);
    }

    /** Sends a flight toggle and says whether the server answered with the player's abilities. */
    private static boolean fly(MinimalClient client, boolean flying) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new DataOutputStream(bytes).writeByte(flying ? 0x02 : 0);
        client.sendPlayPacket(ABILITIES, bytes.toByteArray());
        return client.collectPackets(STEP).stream()
                .anyMatch(packet -> packet.id() == ABILITIES_CLIENTBOUND);
    }

    private static List<String> drive(int port) throws Exception {
        List<String> observed = new ArrayList<>();
        try (MinimalClient client = join(port, BOT, null)) {
            client.collectPackets(Duration.ofSeconds(5));
            chat(client, "setup");
            client.collectPackets(Duration.ofSeconds(2));

            // Toggles, allowed, repeated and refused.
            command(client, PRESS_SHIFT);
            command(client, PRESS_SHIFT);
            chat(client, "state pressed");
            command(client, RELEASE_SHIFT);
            command(client, START_SPRINTING);
            command(client, STOP_SPRINTING);
            chat(client, "refuse sneak");
            chat(client, "refuse sprint");
            command(client, PRESS_SHIFT);
            command(client, START_SPRINTING);
            chat(client, "state refused");
            chat(client, "allow sneak");
            chat(client, "allow sprint");

            // Swings.
            send(client, SWING, data -> varInt(data, 0));
            send(client, SWING, data -> varInt(data, 1));
            chat(client, "refuse swing");
            send(client, SWING, data -> varInt(data, 0));
            chat(client, "allow swing");

            // Flight: not allowed yet (no event), then in creative mode.
            fly(client, true);
            chat(client, "creative");
            client.collectPackets(Duration.ofSeconds(1));
            observed.add("flight allowed, answered=" + fly(client, true));
            chat(client, "state flying");
            fly(client, true);
            fly(client, false);
            chat(client, "refuse flight");
            observed.add("flight refused, answered=" + fly(client, true));
            chat(client, "state grounded");
            chat(client, "allow flight");

            // Unknown entities: attack, interact and interact at.
            interact(client, 1, 0);
            interact(client, 0, 0);
            interact(client, 2, 1);

            // Recipe book and resource pack.
            send(
                    client,
                    RECIPE_BOOK_SETTINGS,
                    data -> {
                        varInt(data, 0);
                        data.writeBoolean(true);
                        data.writeBoolean(false);
                    });
            send(
                    client,
                    RECIPE_BOOK_SETTINGS,
                    data -> {
                        varInt(data, 3);
                        data.writeBoolean(false);
                        data.writeBoolean(true);
                    });
            UUID pack = new UUID(11, 12);
            for (int status : new int[] {3, 4, 0, 1}) {
                send(
                        client,
                        RESOURCE_PACK,
                        data -> {
                            data.writeLong(pack.getMostSignificantBits());
                            data.writeLong(pack.getLeastSignificantBits());
                            varInt(data, status);
                        });
            }

            // Settings: the same twice, then hand and locale together.
            settings(client, "en_us", 8, 0, 0x7F, 1);
            settings(client, "en_us", 8, 0, 0x7F, 1);
            settings(client, "pt_br", 6, 1, 0x01, 0);

            // Mining started and given up.
            chat(client, "setup");
            send(client, PLAYER_ACTION, data -> action(data, 0));
            send(client, PLAYER_ACTION, data -> action(data, 1));

            // A passenger's sneak comes with the input packet; refused, the player stays mounted.
            chat(client, "boat");
            client.collectPackets(Duration.ofSeconds(1));
            chat(client, "refuse sneak");
            input(client, true);
            input(client, true);
            chat(client, "state mounted");
            chat(client, "allow sneak");
            input(client, false);
            input(client, true);
            client.collectPackets(Duration.ofSeconds(1));
            chat(client, "state dismounted");
        }
        // A login with settings of its own, sent in the configuration phase as a client does.
        try (MinimalClient client = join(port, "PtBot", information("pt_br", 5, 1, 0x03, 0))) {
            client.collectPackets(Duration.ofSeconds(3));
        }
        return observed;
    }

    /** Start (0) or abort (1) of mining the block under the spot beside the player, face up. */
    private static void action(DataOutputStream data, int action) throws IOException {
        varInt(data, action);
        data.writeLong((1L << 38) | (0L << 12) | 199);
        data.writeByte(1);
        varInt(data, action + 1);
    }

    private static MinimalClient join(int port, String name, byte[] settings) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            MinimalClient client = null;
            try {
                client = MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20));
                if (settings != null) {
                    client.settingsOnJoin(settings);
                }
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, name);
                if (!result.joined()) {
                    throw new IllegalStateException("refused: " + result.disconnectReason());
                }
                return client;
            } catch (Exception e) {
                if (client != null) {
                    client.close();
                }
                last = e;
                Thread.sleep(250);
            }
        }
        throw last;
    }

    static FixtureScript script() {
        return FixtureScript.named("player-input")
                .plugin(TestEnvironment.inputdrivePlugin())
                .awaitConsole("drive enabled", ".*inputdrive: enabled.*")
                .console("forceload add 0 0", ".*(force|already).*")
                .client("input", InputDifferentialTest::drive)
                .collectConsole("inputdrive: ")
                .stop()
                .build();
    }

    private static List<String> texts(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.startsWith("command forceload"))
                // Known difference: Paper raises PlayerLocaleChangeEvent at a login, Eris does not.
                .filter(text -> !text.endsWith(" at login"))
                .toList();
    }

    @Test
    void inputEventsAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(script());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(texts(result.eris())).containsExactlyElementsOf(texts(result.reference()));
        // Equal runs would also pass if nothing happened.
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            assertThat(texts(side))
                    .as("%s", side.target())
                    .anyMatch(row -> row.contains("sneak true was=true"))
                    .anyMatch(row -> row.contains("sprint true"))
                    // The login: Paper raises the settings event before the join.
                    .anyMatch(row -> row.contains("distance=2 chat=FULL"))
                    .anyMatch(row ->
                            row.contains("options locale=pt_br distance=5")
                                    && row.contains("changed=truetrue")
                                    && row.endsWith("before=2/RIGHT"))
                    .anyMatch(row -> row.contains("state refused sneak=false"))
                    .anyMatch(row -> row.contains("animation OFF_ARM_SWING PlayerArmSwingEvent"))
                    .anyMatch(row -> row.contains("flight true was=false"))
                    .anyMatch(row -> row.contains("unknown 999999 attack=true"))
                    .anyMatch(row -> row.contains("book SMOKER open=false filtering=true"))
                    .anyMatch(row -> row.contains("pack DECLINED"))
                    .anyMatch(row -> row.contains("hand RIGHT player=RIGHT"))
                    .anyMatch(row -> row.contains("abort STONE 1,199,0 item=STICK"))
                    .anyMatch(row -> row.contains("state mounted sneak=false"))
                    .anyMatch(row -> row.contains("state mounted") && row.contains("riding=true"))
                    .anyMatch(row ->
                            row.contains("state dismounted") && row.contains("riding=false"));
        }
    }
}
