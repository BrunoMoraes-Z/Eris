// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nms;

import com.mojang.authlib.GameProfile;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Lets mod machines run commands of real EssentialsX, WorldEdit and LuckPerms with the machine
 * switch on (ADR-040 section 6, item 4), and reports the effects, one {@code machine-sender:
 * key=value} console line each. Run for the player named {@code SenderOwner}.
 */
final class MachineSenderProbe {

    private static final UUID INDUSTRIAL_FOREGOING =
            UUID.fromString("d28b7061-fb92-4064-90fb-7e02b95a72a5");
    private static final int Y = 200;

    private MachineSenderProbe() {}

    private static void say(String line) {
        Bukkit.getConsoleSender().sendMessage("machine-sender: " + line);
    }

    // The switch is off until ADR-040 track M7, and nothing but a test turns it on.
    private static void machineActors(boolean on) throws Exception {
        // The server is a subclass of the class that holds the bridge.
        Class<?> type = Bukkit.getServer().getClass();
        while (!type.getName().endsWith(".ErisServer")) {
            type = type.getSuperclass();
        }
        Field field = type.getDeclaredField("bridge");
        field.setAccessible(true);
        Object bridge = field.get(Bukkit.getServer());
        Method method = bridge.getClass().getDeclaredMethod("machineActors", boolean.class);
        method.setAccessible(true);
        method.invoke(bridge, on);
    }

    private static ServerPlayer machine(ServerLevel level, UUID id, String name) throws Exception {
        return (ServerPlayer)
                ServerLevel.class
                        .getClassLoader()
                        .loadClass("net.neoforged.neoforge.common.util.FakePlayerFactory")
                        .getMethod("get", ServerLevel.class, GameProfile.class)
                        .invoke(null, level, new GameProfile(id, name));
    }

    private static Object essentialsUser(UUID id) throws Exception {
        Plugin essentials = Bukkit.getPluginManager().getPlugin("Essentials");
        return essentials.getClass().getMethod("getUser", UUID.class).invoke(essentials, id);
    }

    private static String balance(Player owner) throws Exception {
        Object user = essentialsUser(owner.getUniqueId());
        Object money = user.getClass().getMethod("getMoney").invoke(user);
        return ((java.math.BigDecimal) money).stripTrailingZeros().toPlainString();
    }

    private static boolean keeps(Player owner) throws Exception {
        Object user = essentialsUser(owner.getUniqueId());
        return user.getClass().getMethod("getBase").invoke(user) == owner;
    }

    // Read from LuckPerms' own user data, which is where its command writes.
    private static boolean granted(Player owner, String node) throws Exception {
        ClassLoader loader =
                Bukkit.getPluginManager().getPlugin("LuckPerms").getClass().getClassLoader();
        Object api =
                loader.loadClass("net.luckperms.api.LuckPermsProvider")
                        .getMethod("get")
                        .invoke(null);
        Object users = call(loader, api, "LuckPerms", "getUserManager");
        Object user =
                loader.loadClass("net.luckperms.api.model.user.UserManager")
                        .getMethod("getUser", UUID.class)
                        .invoke(users, owner.getUniqueId());
        Object nodes =
                loader.loadClass("net.luckperms.api.model.PermissionHolder")
                        .getMethod("getNodes")
                        .invoke(user);
        for (Object each : (java.util.Collection<?>) nodes) {
            Object key =
                    loader.loadClass("net.luckperms.api.node.Node")
                            .getMethod("getKey")
                            .invoke(each);
            if (node.equals(key)) {
                return true;
            }
        }
        return false;
    }

    private static Object call(ClassLoader loader, Object target, String type, String method)
            throws Exception {
        return loader.loadClass("net.luckperms.api." + type).getMethod(method).invoke(target);
    }

    private static void run(CommandSourceStack source, List<String> commands) {
        for (String command : commands) {
            source.getServer().getCommands().performPrefixedCommand(source, command);
        }
    }

    private static List<String> commands(Player owner, int x, String block, String node) {
        return List.of(
                "eco give " + owner.getName() + " 100",
                "ping",
                "//world " + owner.getWorld().getName(),
                "//pos1 " + x + "," + Y + ",5",
                "//pos2 " + x + "," + Y + ",5",
                "//set " + block,
                "lp user " + owner.getName() + " permission set " + node + " true");
    }

    private static void report(String phase, Player owner, int x, String node) throws Exception {
        World world = owner.getWorld();
        Material block = world.getBlockAt(x, Y, 5).getType();
        say(phase + "-balance=" + balance(owner));
        say(phase + "-block=" + block.getKey().getKey());
        say(phase + "-node=" + granted(owner, node));
        say(phase + "-essentials-keeps=" + keeps(owner));
    }

    static void start(Plugin plugin, Player owner) {
        step(
                plugin,
                owner,
                () -> {
                    ServerLevel level = ((CraftWorld) owner.getWorld()).getHandle();
                    machineActors(true);
                    owner.getWorld().getBlockAt(5, Y, 5).setType(Material.AIR);
                    owner.getWorld().getBlockAt(7, Y, 5).setType(Material.AIR);
                    say("start-balance=" + balance(owner));
                    say("start-essentials-keeps=" + keeps(owner));
                    ServerPlayer deployer = machine(level, owner.getUniqueId(), "Deployer");
                    ServerPlayer shared = machine(level, INDUSTRIAL_FOREGOING, "[IF]");
                    // A non-operator's machine, also with the level a command sign gives anybody.
                    List<String> lines = commands(owner, 5, "stone", "eris.machine.other");
                    run(deployer.createCommandSourceStack().withPermission(2), lines);
                    run(shared.createCommandSourceStack().withPermission(2), lines);
                    // In the same tick: EssentialsX may repair a replaced record later.
                    say("other-essentials-keeps-at-once=" + keeps(owner));
                    later(plugin, owner, () -> operator(plugin, owner, level));
                });
    }

    private static void operator(Plugin plugin, Player owner, ServerLevel level) throws Exception {
        report("other", owner, 5, "eris.machine.other");
        ServerPlayer deployer = machine(level, owner.getUniqueId(), "Deployer");
        owner.setOp(true);
        run(deployer.createCommandSourceStack(), commands(owner, 7, "glass", "eris.machine.op"));
        say("op-essentials-keeps-at-once=" + keeps(owner));
        later(
                plugin,
                owner,
                () -> {
                    report("op", owner, 7, "eris.machine.op");
                    owner.setOp(false);
                    machineActors(false);
                    say("done=true");
                    owner.sendMessage("machine-sender-done");
                });
    }

    private interface Step {
        void run() throws Exception;
    }

    // LuckPerms finishes its commands on threads of its own.
    private static void later(Plugin plugin, Player owner, Step step) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> step(plugin, owner, step), 100L);
    }

    private static void step(Plugin plugin, Player owner, Step step) {
        try {
            step.run();
        } catch (Throwable t) {
            t.printStackTrace();
            say("failed=" + t);
            say("done=true");
            owner.sendMessage("machine-sender-done");
        }
    }
}
