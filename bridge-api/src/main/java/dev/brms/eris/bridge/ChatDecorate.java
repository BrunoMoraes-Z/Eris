// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A chat message is about to get its decoration. Main thread; a handler must not retain the
 * instance.
 */
public final class ChatDecorate {

    private final Optional<PlayerBridge> player;
    private String messageJson;
    private final boolean command;
    private boolean cancelled;

    public ChatDecorate(Optional<PlayerBridge> player, String messageJson, boolean command) {
        this.player = Objects.requireNonNull(player, "player");
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
        this.command = command;
    }

    public Optional<PlayerBridge> player() {
        return player;
    }

    public String messageJson() {
        return messageJson;
    }

    public void messageJson(String messageJson) {
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
    }

    public boolean command() {
        return command;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
