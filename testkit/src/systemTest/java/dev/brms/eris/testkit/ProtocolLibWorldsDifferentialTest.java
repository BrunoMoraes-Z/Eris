// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * ADR-012, amendment on reflective members (tests 14 to 18), differential against Paper build 133:
 * ProtocolLib 5.3.0 reaches {@code Level#world} and {@code Level#getWorld()} by reflection from its
 * world and world-key converters. The fixture {@code plibprobe} (mode {@code worlds}) uses them on
 * the server thread, on real RESPAWN packets and on a Netty thread; the client reads the dimension
 * of every RESPAWN it receives. Behaviour is compared with Paper, not with a value chosen here.
 */
class ProtocolLibWorldsDifferentialTest {

    private static final String SCRIPT = "plib-worlds";
    private static final int PLAY_RESPAWN = 0x47;
    private static final int PLAY_SYSTEM_CHAT = 0x6C;

    /** A stack frame in BukkitConverters; the group is what both servers print alike. */
    private static final Pattern FRAME =
            Pattern.compile("^\\s*at .*?(BukkitConverters[.$][^(]*\\([^)]*\\))");

    private static FixtureScript script() {
        return PlibSupport.script(SCRIPT, true, List.of(), TestEnvironment.plibProbePlugin())
                .file("plugins/PlibProbe/config.yml", "mode: worlds\n")
                .awaitConsole("probe enabled", "plibprobe: enabled mode=worlds")
                .client("client", ProtocolLibWorldsDifferentialTest::client)
                .awaitConsole("netty read", "plibprobe: w17 key .*")
                .stop()
                .build();
    }

    /** The dimension key of every RESPAWN the client is sent, then one command for the probe. */
    private static List<String> client(int port) throws Exception {
        List<String> out = new ArrayList<>();
        try (MinimalClient client = PlibSupport.connect(port, "PlibBot")) {
            // The probe teleports on the server's tick clock and tells the player when it is
            // done, so the client reads until that line, however long the ticks take.
            List<MinimalClient.PlayPacket> packets =
                    client.collectPackets(
                            Duration.ofMinutes(3), ProtocolLibWorldsDifferentialTest::isDone);
            if (packets.isEmpty() || !isDone(packets.get(packets.size() - 1))) {
                out.add("MISSING: plibworlds-done within 3 minutes");
            }
            addRespawns(packets, out);
            client.sendChatCommand("plibworlds");
            // A respawn that arrives after the last expected one is compared too.
            addRespawns(client.collectPackets(Duration.ofSeconds(3)), out);
        }
        return out;
    }

    private static void addRespawns(List<MinimalClient.PlayPacket> packets, List<String> out)
            throws IOException {
        for (MinimalClient.PlayPacket packet : packets) {
            if (packet.id() == PLAY_RESPAWN) {
                out.add("respawn " + dimension(packet.data()));
            }
        }
    }

    /** The system chat line the probe sends after its last teleport. */
    private static boolean isDone(MinimalClient.PlayPacket packet) {
        return packet.id() == PLAY_SYSTEM_CHAT
                && new String(packet.data(), java.nio.charset.StandardCharsets.UTF_8)
                        .contains("plibworlds-done");
    }

    /** {@code CommonPlayerSpawnInfo}: the dimension type id (varint), then the dimension key. */
    private static String dimension(byte[] body) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        while ((in.readUnsignedByte() & 0x80) != 0) {
            // the rest of the dimension type id
        }
        int length = 0;
        int shift = 0;
        int read;
        do {
            read = in.readUnsignedByte();
            length |= (read & 0x7F) << shift;
            shift += 7;
        } while ((read & 0x80) != 0);
        return new String(in.readNBytes(length), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static List<String> converterFrames(List<String> log) {
        return log.stream()
                .map(FRAME::matcher)
                .filter(java.util.regex.Matcher::find)
                .map(matcher -> matcher.group(1))
                .toList();
    }

    @Test
    void worldAndWorldKeyConvertersBehaveAsOnPaper() throws Exception {
        Result result = DifferentialRun.both(script());
        System.out.println(result.markdown());
        List<String> paper = PlibSupport.probeLines("diff-" + SCRIPT + "-paper", "w");
        List<String> eris = PlibSupport.probeLines("diff-" + SCRIPT + "-eris", "w");
        System.out.println("Paper probe lines:\n" + String.join("\n", paper));
        System.out.println("Eris probe lines:\n" + String.join("\n", eris));

        // Test 18, on the raw output (stderr included): the failed lookup of Level#world, and
        // the class initialiser it happens in, never appear on Eris. With "debug: true"
        // ProtocolLib also logs, on both servers, that it finds no WorldType class; so any other
        // frame of BukkitConverters must be one Paper prints too.
        List<String> erisLog = PlibSupport.logLines("diff-" + SCRIPT + "-eris");
        assertThat(erisLog)
                .as("ProtocolLib converter failures on Eris")
                .noneMatch(line -> line.contains("Unable to find a field"))
                .noneMatch(line -> line.contains("BukkitConverters.<clinit>"));
        assertThat(converterFrames(erisLog))
                .as("BukkitConverters frames, compared with Paper's")
                .isEqualTo(converterFrames(PlibSupport.logLines("diff-" + SCRIPT + "-paper")));

        result.requireMatch();
        List<String> received =
                result.reference().observations().stream()
                        .map(DifferentialRun.Observation::text)
                        .filter(text -> text.startsWith("client: respawn "))
                        .toList();
        assertThat(received)
                .as("the client received the right dimensions despite the written keys")
                .containsExactly(
                        "client: respawn minecraft:the_nether",
                        "client: respawn minecraft:the_end",
                        "client: respawn minecraft:overworld");

        for (String world : List.of("overworld", "the_nether", "the_end")) {
            assertThat(eris)
                    .contains(
                            "w14 " + world + " same=true key=minecraft:" + world + " handle=true");
        }
        assertThat(eris)
                .as(
                        "the world-key modifier is not empty, so the read and write steps mean something")
                .anyMatch(line -> line.matches("w15 sizes structures=\\d+ worldKeys=[1-9].*"))
                .contains("w17 primary=false");
        assertThat(eris).containsExactlyElementsOf(paper);
    }
}
