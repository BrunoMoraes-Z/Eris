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

    /**
     * The chat that answers a typed command, as one text: Paper sends the two lines of a syntax
     * error as one message and NeoForge as two, which Eris keeps.
     */
    String answer(String command) throws IOException, DataFormatException {
        return String.join("", type(command));
    }

    private int nextRequest = 1;

    /** Asks for the completions of {@code line} (with its slash); empty when none came. */
    List<String> complete(String line) throws IOException, DataFormatException {
        int id = nextRequest++;
        client.requestSuggestions(id, line);
        return MinimalClient.suggestions(client.collectPackets(ANSWER)).stream()
                .filter(answer -> answer.id() == id)
                .flatMap(answer -> answer.entries().stream())
                .toList();
    }

    @Override
    public void close() throws IOException {
        client.close();
    }
}
