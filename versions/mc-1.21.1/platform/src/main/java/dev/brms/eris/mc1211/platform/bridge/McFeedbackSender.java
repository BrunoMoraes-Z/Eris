// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CommandSenderBridge;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * The sender of {@code Bukkit#createCommandSender} (ADR-072): an operator without a place or an
 * entity whose messages go to one receiver only. The source stack is the one of Paper's {@code
 * FeedbackForwardingSender} (build 133): overworld shared spawn, level 4, success and failure
 * accepted, admins not informed.
 */
final class McFeedbackSender implements CommandSenderBridge, StackSender, CommandSource {

    private static final String NAME = "FeedbackForwardingSender";

    private final MinecraftServer server;
    private final Consumer<String> receiver;

    McFeedbackSender(MinecraftServer server, Consumer<String> receiver) {
        this.server = server;
        this.receiver = receiver;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void sendMessage(String legacyText) {
        sendSystemMessage(Texts.legacy(legacyText));
    }

    @Override
    public void sendComponent(String componentJson) {
        receiver.accept(componentJson);
    }

    @Override
    public boolean hasPermission(String permission) {
        return true;
    }

    @Override
    public CommandSourceStack commandSource() {
        ServerLevel level = server.overworld();
        return new CommandSourceStack(
                this,
                Vec3.atLowerCornerOf(level.getSharedSpawnPos()),
                Vec2.ZERO,
                level,
                4,
                NAME,
                Component.literal(NAME),
                server,
                null);
    }

    @Override
    public void sendSystemMessage(Component message) {
        receiver.accept(Texts.toJson(message, server.registryAccess()));
    }

    @Override
    public boolean acceptsSuccess() {
        return true;
    }

    @Override
    public boolean acceptsFailure() {
        return true;
    }

    @Override
    public boolean shouldInformAdmins() {
        return false;
    }
}
