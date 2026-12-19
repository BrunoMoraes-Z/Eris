// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game proof that the platform loaded in a real NeoForge server: the Mixin was applied, the
 * brand is still NeoForge's, and {@code /eris version} answers with the real runtime versions.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ErisGameTests {

    private ErisGameTests() {}

    /** The Mixin on MinecraftServer was applied by Mixin (recorded by the config plugin). */
    @GameTest(template = "empty")
    public static void mixinApplied(GameTestHelper helper) {
        if (!MixinAudit.isApplied("MinecraftServerMixin")) {
            helper.fail("MinecraftServerMixin was not applied: " + MixinAudit.describe());
        }
        helper.succeed();
    }

    /** With no plugins the brand stays NeoForge's (ARCHITECTURE 8.2) and the Mixin is a no-op. */
    @GameTest(template = "empty")
    public static void brandStaysNeoForge(GameTestHelper helper) {
        String brand = server(helper).getServerModName();
        if (!"neoforge".equals(brand)) {
            helper.fail("Server brand changed to '" + brand + "'");
        }
        helper.succeed();
    }

    /** {@code /eris version} replies with Eris, Minecraft, NeoForge and Java versions. */
    @GameTest(template = "empty")
    public static void versionCommand(GameTestHelper helper) throws CommandSyntaxException {
        MinecraftServer server = server(helper);
        List<String> replies = new ArrayList<>();
        CommandSource capture =
                new CommandSource() {
                    @Override
                    public void sendSystemMessage(Component message) {
                        replies.add(message.getString());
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
                };
        // Permission level 0: the command must work for everybody.
        CommandSourceStack source =
                new CommandSourceStack(
                        capture,
                        Vec3.ZERO,
                        Vec2.ZERO,
                        helper.getLevel(),
                        0,
                        "eris-test",
                        Component.literal("eris-test"),
                        server,
                        null);
        int result = server.getCommands().getDispatcher().execute("eris version", source);
        if (result != 1 || replies.size() != 1) {
            helper.fail("Unexpected /eris version result " + result + " replies " + replies);
        }
        String reply = replies.get(0);
        String javaVersion = Runtime.version().toString();
        if (!reply.startsWith("Eris ")
                || !reply.contains("Minecraft 1.21.1")
                || !reply.contains("NeoForge 21.1.")
                || !reply.contains("Java " + javaVersion)) {
            helper.fail("Unexpected /eris version reply: " + reply);
        }
        helper.succeed();
    }

    private static MinecraftServer server(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        return level.getServer();
    }
}
