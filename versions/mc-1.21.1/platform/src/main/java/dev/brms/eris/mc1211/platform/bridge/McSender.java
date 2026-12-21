// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.SenderKind;
import net.minecraft.commands.CommandSourceStack;

/**
 * Any command source that is not a player: the console, a command block, RCON, a test harness. It
 * lives as long as one command invocation and replies through the source itself, so a reply goes
 * back to whoever ran the command.
 */
final class McSender implements CommandSenderBridge, StackSender {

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

    @Override
    public SenderKind kind() {
        return SenderSources.kindOf(source);
    }

    @Override
    public CommandSourceStack commandSource() {
        // Only the kinds the platform knows run commands; a stack from a test harness or another
        // mod's source is OTHER and stays unmapped (Paper's behaviour for an unknown sender).
        if (kind() == SenderKind.OTHER) {
            throw new IllegalArgumentException("Unsupported sender: " + name());
        }
        return source;
    }
}
