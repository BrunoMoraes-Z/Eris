// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.SenderKind;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;

/** The server console: messages go to the server log, and the console holds every permission. */
final class McConsole implements CommandSenderBridge, StackSender {

    private final MinecraftServer server;

    McConsole(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public String name() {
        return "CONSOLE";
    }

    @Override
    public void sendMessage(String legacyText) {
        server.sendSystemMessage(Texts.legacy(legacyText));
    }

    @Override
    public void sendComponent(String componentJson) {
        server.sendSystemMessage(Texts.json(componentJson, server.registryAccess()));
    }

    @Override
    public boolean hasPermission(String permission) {
        return true;
    }

    @Override
    public SenderKind kind() {
        return SenderKind.CONSOLE;
    }

    @Override
    public CommandSourceStack commandSource() {
        return server.createCommandSourceStack();
    }
}
