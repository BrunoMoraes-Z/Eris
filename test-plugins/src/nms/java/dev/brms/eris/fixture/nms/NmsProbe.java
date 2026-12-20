// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nms;

import com.google.common.collect.Multimap;
import com.mojang.authlib.properties.Property;
import java.lang.reflect.Field;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftLivingEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.PermissionAttachmentInfo;

/**
 * Every Minecraft and CraftBukkit reference of the N1 fixture. Each step reports its own outcome so
 * the report shows which step failed instead of stopping at the first. Steps:
 *
 * <ul>
 *   <li>{@code cast}: {@code (CraftPlayer) player} and {@code getHandle()} (same object twice);
 *   <li>{@code field}: reads {@code ServerPlayer#experienceLevel} and {@code connection} (Mojang
 *       names, public fields) and the game profile name;
 *   <li>{@code guava}: the profile's property map as a {@code Multimap}, an interface call whose
 *       class comes from the game layer's Guava;
 *   <li>{@code brigadier}: the server's command dispatcher through its Brigadier types;
 *   <li>{@code server}: {@code (CraftServer) Bukkit.getServer()}, {@code getServer()} and {@code
 *       getHandle()} (only meaningful on a dedicated server);
 *   <li>{@code world}: {@code (CraftWorld) player.getWorld()} and its {@code ServerLevel} (M2);
 *   <li>{@code entity}: {@code CraftPlayer} is a {@code CraftLivingEntity} and a {@code
 *       CraftEntity} whose handle is the same {@code ServerPlayer}; health is forwarded (M2);
 *   <li>{@code perm}: what LuckPerms does: reflect on {@code CraftHumanEntity#perm}, replace it
 *       with its own {@code PermissibleBase} and expect {@code hasPermission} to follow it. The
 *       replacement stays in place so the test can ask the permission bridge about it afterwards.
 * </ul>
 */
final class NmsProbe {

    private NmsProbe() {}

    static String report(Player player) {
        StringBuilder out = new StringBuilder();
        out.append("cast=").append(step(() -> cast(player)));
        out.append(" field=").append(step(() -> field(player)));
        out.append(" guava=").append(step(() -> guava(player)));
        out.append(" brigadier=").append(step(() -> brigadier(player)));
        out.append(" server=").append(step(() -> server()));
        out.append(" world=").append(step(() -> world(player)));
        out.append(" entity=").append(step(() -> entity(player)));
        out.append(" items=").append(step(() -> items(player)));
        out.append(" perm=").append(step(() -> perm(player)));
        return out.toString();
    }

    private interface Step {
        String run() throws Throwable;
    }

    private static String step(Step step) {
        try {
            return step.run();
        } catch (Throwable t) {
            StringBuilder out = new StringBuilder("ERR(").append(t.getClass().getSimpleName());
            for (Throwable c = t; c != null; c = c.getCause()) {
                out.append(c == t ? ": " : " <- ").append(c.getMessage());
            }
            return out.append(')').toString();
        }
    }

    private static String cast(Player player) {
        CraftPlayer craft = (CraftPlayer) player;
        ServerPlayer handle = craft.getHandle();
        return handle == craft.getHandle() ? "ok" : "differs";
    }

    private static String field(Player player) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        String name = handle.getGameProfile().getName();
        return name + "/" + (handle.connection != null) + "/" + handle.experienceLevel;
    }

    private static String guava(Player player) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        Multimap<String, Property> properties = handle.getGameProfile().getProperties();
        return "size" + properties.size();
    }

    private static String brigadier(Player player) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        com.mojang.brigadier.CommandDispatcher<CommandSourceStack> dispatcher =
                handle.getServer().getCommands().getDispatcher();
        return dispatcher.getRoot().getChildren().isEmpty() ? "empty" : "ok";
    }

    private static String server() {
        CraftServer server = (CraftServer) Bukkit.getServer();
        return server.getServer().getClass().getSimpleName()
                + "/"
                + server.getHandle().getClass().getSimpleName();
    }

    /** M2: the world's {@code ServerLevel} and the world the player's location points at. */
    private static String world(Player player) {
        CraftWorld world = (CraftWorld) player.getWorld();
        ServerLevel level = world.getHandle();
        boolean same = level == ((CraftPlayer) player).getHandle().serverLevel();
        return level.dimension().location()
                + "/"
                + same
                + "/"
                + (world == Bukkit.getWorlds().get(0));
    }

    /** M2: the chain, the entity-level handle and the health forwarded to the Eris object. */
    private static String entity(Player player) {
        CraftEntity entity = (CraftEntity) player;
        boolean living = player instanceof CraftLivingEntity;
        boolean sameHandle = entity.getHandle() == ((CraftPlayer) player).getHandle();
        return living
                + "/"
                + sameHandle
                + "/"
                + player.getHealth()
                + "/"
                + (player.getLocation().getWorld() == player.getWorld());
    }

    /**
     * M3 (N2): {@code CraftItemStack} conversions, a mirror of a live game stack, the player's
     * {@code CraftInventoryPlayer} and {@code CraftMagicNumbers}.
     */
    @SuppressWarnings("deprecation")
    private static String items(Player player) {
        org.bukkit.inventory.ItemStack bukkit =
                new org.bukkit.inventory.ItemStack(org.bukkit.Material.DIAMOND_SWORD, 2);
        bukkit.editMeta(meta -> meta.setDisplayName("Probe"));
        net.minecraft.world.item.ItemStack nms =
                org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(bukkit);
        boolean type = nms.is(net.minecraft.world.item.Items.DIAMOND_SWORD) && nms.getCount() == 2;
        boolean name = nms.getHoverName().getString().equals("Probe");
        org.bukkit.inventory.ItemStack back =
                org.bukkit.craftbukkit.inventory.CraftItemStack.asBukkitCopy(nms);
        boolean same = back.equals(bukkit);
        org.bukkit.craftbukkit.inventory.CraftItemStack mirror =
                org.bukkit.craftbukkit.inventory.CraftItemStack.asCraftMirror(nms);
        mirror.setAmount(5);
        boolean mirrored = nms.getCount() == 5;
        net.minecraft.world.entity.player.Inventory handle =
                ((org.bukkit.craftbukkit.inventory.CraftInventoryPlayer) player.getInventory())
                        .getInventory();
        boolean inventory = handle == ((CraftPlayer) player).getHandle().getInventory();
        boolean numbers =
                org.bukkit.craftbukkit.util.CraftMagicNumbers.getItem(org.bukkit.Material.DIAMOND)
                                == net.minecraft.world.item.Items.DIAMOND
                        && org.bukkit.craftbukkit.util.CraftMagicNumbers.getMaterial(
                                        net.minecraft.world.item.Items.DIAMOND)
                                == org.bukkit.Material.DIAMOND
                        && org.bukkit.craftbukkit.util.CraftMagicNumbers.getBlock(
                                        org.bukkit.Material.STONE)
                                == net.minecraft.world.level.block.Blocks.STONE;
        return type
                + "/"
                + name
                + "/"
                + same
                + "/"
                + mirrored
                + "/"
                + inventory
                + "/"
                + numbers
                + "/"
                + lossless();
    }

    /**
     * A game stack with typed custom data and a component that has no codec goes through a mirror
     * and an {@code editMeta} of the display name: everything else on the stack is unchanged.
     */
    private static boolean lossless() {
        net.minecraft.world.item.ItemStack stack =
                new net.minecraft.world.item.ItemStack(
                        net.minecraft.world.item.Items.DIAMOND_SWORD);
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putByte("b", (byte) 1);
        tag.putLong("l", 7L);
        stack.set(
                net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.of(tag));
        stack.set(
                net.minecraft.core.component.DataComponents.CREATIVE_SLOT_LOCK,
                net.minecraft.util.Unit.INSTANCE);
        net.minecraft.world.item.ItemStack before = stack.copy();
        org.bukkit.craftbukkit.inventory.CraftItemStack mirror =
                org.bukkit.craftbukkit.inventory.CraftItemStack.asCraftMirror(stack);
        mirror.editMeta(
                meta -> meta.displayName(net.kyori.adventure.text.Component.text("Renamed")));
        boolean renamed = stack.getHoverName().getString().equals("Renamed");
        stack.remove(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
        return renamed && net.minecraft.world.item.ItemStack.matches(before, stack);
    }

    private static String perm(Player player) throws ReflectiveOperationException {
        Field field =
                Class.forName("org.bukkit.craftbukkit.entity.CraftHumanEntity")
                        .getDeclaredField("perm");
        field.setAccessible(true);
        PermissibleBase before = (PermissibleBase) field.get(player);
        boolean beforeAnswer = player.hasPermission("nms.probe.yes");
        field.set(player, new Injected(player));
        boolean after = player.hasPermission("nms.probe.yes");
        boolean other = player.hasPermission("nms.probe.no");
        boolean set = player.isPermissionSet("nms.probe.yes");
        return before.getClass().getSimpleName()
                + "/"
                + beforeAnswer
                + "/"
                + after
                + "/"
                + other
                + "/"
                + set;
    }

    /** A permissible that answers one node, like LuckPerms' own subclass does for all of them. */
    private static final class Injected extends PermissibleBase {

        Injected(Player player) {
            super(player);
        }

        @Override
        public boolean hasPermission(String name) {
            return name.equals("nms.probe.yes");
        }

        @Override
        public boolean isPermissionSet(String name) {
            return name.equals("nms.probe.yes");
        }

        @Override
        public java.util.Set<PermissionAttachmentInfo> getEffectivePermissions() {
            return java.util.Set.of();
        }
    }

    /**
     * What LuckPerms does at {@code PlayerLoginEvent}: replaces {@code CraftHumanEntity#perm} with
     * a permissible built from the data it loaded at {@code AsyncPlayerPreLoginEvent}. Here that
     * data is a string; with data the permissible grants {@code lp.fromdb}, without it nothing.
     */
    static String injectLuckPermsStyle(Player player, String loaded)
            throws ReflectiveOperationException {
        Field field =
                Class.forName("org.bukkit.craftbukkit.entity.CraftHumanEntity")
                        .getDeclaredField("perm");
        field.setAccessible(true);
        field.set(player, new LuckPermsLike(player, loaded != null));
        return "injected";
    }

    private static final class LuckPermsLike extends PermissibleBase {

        private final boolean granted;

        LuckPermsLike(Player player, boolean granted) {
            super(player);
            this.granted = granted;
        }

        @Override
        public boolean hasPermission(String name) {
            return granted && name.equals("lp.fromdb");
        }

        @Override
        public boolean isPermissionSet(String name) {
            return granted && name.equals("lp.fromdb");
        }

        @Override
        public java.util.Set<PermissionAttachmentInfo> getEffectivePermissions() {
            return java.util.Set.of();
        }
    }
}
