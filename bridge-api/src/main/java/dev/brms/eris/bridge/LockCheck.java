// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * The game is about to test whether a player may open a locked container. Main thread; a handler
 * must not retain the instance.
 */
public final class LockCheck {

    private final BlockRef block;
    private final PlayerBridge player;
    private Optional<ItemSnapshot> keyItem;
    private Tri result;
    private Optional<String> messageJson;
    private Optional<LockSound> sound;

    public LockCheck(
            BlockRef block,
            PlayerBridge player,
            Optional<ItemSnapshot> keyItem,
            Tri result,
            Optional<String> messageJson,
            Optional<LockSound> sound) {
        this.block = Objects.requireNonNull(block, "block");
        this.player = Objects.requireNonNull(player, "player");
        this.keyItem = Objects.requireNonNull(keyItem, "keyItem");
        this.result = Objects.requireNonNull(result, "result");
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
        this.sound = Objects.requireNonNull(sound, "sound");
    }

    public BlockRef block() {
        return block;
    }

    public PlayerBridge player() {
        return player;
    }

    /** The item to test instead of the one the player holds; empty for the held one. */
    public Optional<ItemSnapshot> keyItem() {
        return keyItem;
    }

    public void keyItem(Optional<ItemSnapshot> keyItem) {
        this.keyItem = Objects.requireNonNull(keyItem, "keyItem");
    }

    /** {@code UNDEFINED} leaves the test to the game. */
    public Tri result() {
        return result;
    }

    public void result(Tri result) {
        this.result = Objects.requireNonNull(result, "result");
    }

    /** What a refused player reads; empty for nothing. */
    public Optional<String> messageJson() {
        return messageJson;
    }

    public void messageJson(Optional<String> messageJson) {
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
    }

    /** What a refused player hears; empty for nothing. */
    public Optional<LockSound> sound() {
        return sound;
    }

    public void sound(Optional<LockSound> sound) {
        this.sound = Objects.requireNonNull(sound, "sound");
    }
}
