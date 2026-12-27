// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nms;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;

/**
 * Lets mod machines ({@code FakePlayer}s) act next to real protection plugins and reports what the
 * game and the plugins did, one {@code machine-probe: key=value} console line each (ADR-040). Run
 * for the player named {@code MachineOwner}. The region of the test covers x and z 0 to 15.
 */
final class MachineProbe {

    private static final UUID INDUSTRIAL_FOREGOING =
            UUID.fromString("d28b7061-fb92-4064-90fb-7e02b95a72a5");
    private static final UUID MINECRAFT = UUID.fromString("41c82c87-7afb-4024-ba57-13d2c99cae77");
    private static final double IN_REGION = 5.5;
    private static final double OUTSIDE = 40.5;

    private MachineProbe() {}

    private static void say(String line) {
        Bukkit.getConsoleSender().sendMessage("machine-probe: " + line);
    }

    // The NeoForge class is not on the compile path of this fixture.
    private static ServerPlayer machine(ServerLevel level, UUID id, String name) throws Exception {
        return (ServerPlayer)
                ServerLevel.class
                        .getClassLoader()
                        .loadClass("net.neoforged.neoforge.common.util.FakePlayerFactory")
                        .getMethod("get", ServerLevel.class, GameProfile.class)
                        .invoke(null, level, new GameProfile(id, name));
    }

    /** Puts a new entity at {@code x} and has the machine attack it once. */
    private static <T extends Entity> T attacked(
            ServerLevel level, ServerPlayer machine, EntityType<T> type, double x) {
        T target = type.create(level);
        target.moveTo(x, 200, 5.5, 0, 0);
        level.addFreshEntity(target);
        machine.moveTo(x, 200, 4.5, 0, 0);
        return target;
    }

    private static void living(
            String key,
            ServerLevel level,
            ServerPlayer machine,
            EntityType<? extends LivingEntity> type,
            double x) {
        LivingEntity target = attacked(level, machine, type, x);
        boolean hurt = target.hurt(level.damageSources().playerAttack(machine), 1f);
        say(key + "=" + (hurt && target.getHealth() < target.getMaxHealth()));
        target.discard();
    }

    private static void object(
            String key, ServerLevel level, ServerPlayer machine, EntityType<?> type) {
        Entity target = attacked(level, machine, type, IN_REGION);
        boolean hurt = target.hurt(level.damageSources().playerAttack(machine), 1f);
        say(key + "=" + hurt + "/removed=" + target.isRemoved());
        target.discard();
    }

    /** Whether EssentialsX still points its record of the owner at the owner's own player. */
    private static boolean essentialsKeeps(Player owner) throws Exception {
        var essentials = Bukkit.getPluginManager().getPlugin("Essentials");
        Object user =
                essentials
                        .getClass()
                        .getMethod("getUser", UUID.class)
                        .invoke(essentials, owner.getUniqueId());
        return user.getClass().getMethod("getBase").invoke(user) == owner;
    }

    static void run(Player owner) {
        try {
            ServerLevel level = ((CraftWorld) Bukkit.getWorlds().get(0)).getHandle();
            ServerPlayer foregoing = machine(level, INDUSTRIAL_FOREGOING, "[IF]");
            ServerPlayer plain = machine(level, MINECRAFT, "[Minecraft]");
            living("region-cow-if", level, foregoing, EntityType.COW, IN_REGION);
            living("region-cow-minecraft", level, plain, EntityType.COW, IN_REGION);
            living("region-zombie-if", level, foregoing, EntityType.ZOMBIE, IN_REGION);
            living("open-cow-if", level, foregoing, EntityType.COW, OUTSIDE);
            object("region-boat-if", level, foregoing, EntityType.BOAT);
            object("region-item-frame-if", level, foregoing, EntityType.ITEM_FRAME);
            object("region-armor-stand-if", level, foregoing, EntityType.ARMOR_STAND);

            ServerPlayer deployer = machine(level, owner.getUniqueId(), "Deployer");
            say("essentials-start=" + essentialsKeeps(owner));
            living("owned-open-cow", level, deployer, EntityType.COW, OUTSIDE);
            say("essentials-after-owned-hit=" + essentialsKeeps(owner));
            owner.setOp(true);
            level.getServer()
                    .getCommands()
                    .performPrefixedCommand(deployer.createCommandSourceStack(), "ping");
            owner.setOp(false);
            say("essentials-after-owned-command=" + essentialsKeeps(owner));
        } catch (Throwable t) {
            t.printStackTrace();
            say("failed=" + t);
        }
        say("done=true");
        owner.sendMessage("machine-probe-done");
    }
}
