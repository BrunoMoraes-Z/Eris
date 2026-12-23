// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedSet;
import java.util.zip.DataFormatException;

/** A joined client that types commands and keeps what came back (ADR-014, Amendment F tests). */
final class PermissionBot implements AutoCloseable {

    private static final Duration ANSWER = Duration.ofMillis(1500);

    private final MinimalClient client;
    private final List<MinimalClient.PlayPacket> joined = new ArrayList<>();

    private PermissionBot(MinimalClient client) {
        this.client = client;
    }

    static PermissionBot join(int port, String name) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            MinimalClient client = null;
            try {
                client = MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20));
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, name);
                if (!result.joined()) {
                    throw new IllegalStateException("refused: " + result.disconnectReason());
                }
                PermissionBot bot = new PermissionBot(client);
                bot.joined.addAll(client.collectPackets(Duration.ofSeconds(5)));
                return bot;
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

    /** The labels of the command tree the client received when it joined. */
    SortedSet<String> roots() throws IOException {
        return MinimalClient.commandRoots(joined);
    }

    /** Types {@code command} (no slash) and returns the system chat that followed. */
    List<String> type(String command) throws IOException, DataFormatException {
        client.sendChatCommand(command);
        return MinimalClient.systemChat(client.collectPackets(ANSWER));
    }

    @Override
    public void close() throws IOException {
        client.close();
    }
}
