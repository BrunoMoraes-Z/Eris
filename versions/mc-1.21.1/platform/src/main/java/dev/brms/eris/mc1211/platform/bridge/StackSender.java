// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import net.minecraft.commands.CommandSourceStack;

/**
 * A platform sender that can become a command source (ADR-034 decision 3). Only the senders the
 * platform creates implement it, so a sender from anywhere else cannot be dispatched as: it is
 * "unmapped", as Paper's {@code VanillaCommandWrapper#getListener} treats an unknown sender.
 */
interface StackSender {

    /**
     * The source this sender runs commands as.
     *
     * @throws IllegalArgumentException if the sender can no longer run commands (a player that
     *     left)
     */
    CommandSourceStack commandSource();
}
