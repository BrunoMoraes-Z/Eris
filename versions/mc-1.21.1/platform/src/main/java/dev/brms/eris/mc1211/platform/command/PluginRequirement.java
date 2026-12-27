// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import java.util.function.Predicate;
import net.minecraft.commands.CommandSourceStack;

/**
 * The requirement of a plugin command's node. It marks the node as a plugin's, so that {@link
 * ErisLiteralNode} does not suggest it to a source that may not use it.
 */
public record PluginRequirement(Predicate<CommandSourceStack> predicate)
        implements Predicate<CommandSourceStack> {

    @Override
    public boolean test(CommandSourceStack source) {
        return predicate.test(source);
    }
}
