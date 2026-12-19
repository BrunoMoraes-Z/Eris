// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.UUID;

/** A connected player. Identity is the UUID, never a game object. */
public interface PlayerBridge extends CommandSenderBridge {

    /** The player's stable identity. */
    @AnyThread
    UUID uuid();
}
