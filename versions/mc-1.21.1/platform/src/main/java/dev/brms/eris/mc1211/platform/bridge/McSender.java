// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CommandSenderBridge;
import net.minecraft.commands.CommandSourceStack;

/**
 * Any command source that is not a player: the console, a command block, RCON, a test harness. It
 * lives as long as one command invocation and replies through the source itself, so a reply goes
 * back to whoever ran the command.
 */
final class McSender implements CommandSenderBridge {

    private final CommandSourceStack source;

    McSender(CommandSourceStack source) {
        this.source = source;
    }

    @Override
    public String name() {
        return source.getTextName();
    }

    @Override
    public void sendMessage(String legacyText) {
        source.sendSuccess(() -> Texts.legacy(legacyText), false);
    }

    @Override
    public void sendComponent(String componentJson) {
        source.sendSuccess(
                () -> Texts.json(componentJson, source.getServer().registryAccess()), false);
    }

    @Override
    public boolean hasPermission(String permission) {
        return source.hasPermission(McPlayer.OP_LEVEL);
    }
}
