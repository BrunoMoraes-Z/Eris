// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A command line named no command, or did not parse (ADR-070).
 *
 * <p>There is no "edited" flag: the platform compares the message with its own copy, and the
 * binding writes back only what the plugin changed, never a value that only went from JSON to a
 * component and back.
 */
public final class UnknownCommand {

    private final CommandSenderBridge sender;
    private final String line;
    private String messageJson;

    public UnknownCommand(CommandSenderBridge sender, String line, String messageJson) {
        this.sender = Objects.requireNonNull(sender, "sender");
        this.line = Objects.requireNonNull(line, "line");
        this.messageJson = messageJson;
    }

    public CommandSenderBridge sender() {
        return sender;
    }

    public String line() {
        return line;
    }

    /** The message as component JSON; {@code null}: say nothing. */
    public String messageJson() {
        return messageJson;
    }

    public void messageJson(String messageJson) {
        this.messageJson = messageJson;
    }
}
