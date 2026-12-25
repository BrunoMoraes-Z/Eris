// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nms;

import com.google.common.collect.Multimap;
import com.mojang.authlib.properties.Property;
import java.lang.reflect.Field;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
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
import org.spigotmc.WatchdogThread;

/**
 * Every Minecraft and CraftBukkit reference of the N1 fixture. Each step reports its own outcome so
 * the report shows which step failed instead of stopping at the first. Steps:
 *
 * <ul>
 *   <li>{@code watchdog}: WorldEdit's reflective steps on {@code WatchdogThread} and the time
 *       {@code tick()} moves (ADR-059);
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
 *   <li>{@code shapes}: a cow, a zombie, a wolf, a villager, a slime and an arrow spawned beside
 *       the player keep their Bukkit interfaces ({@code Animals}, {@code Monster}, {@code
 *       Tameable}, {@code Creature}, {@code Mob}, {@code Projectile}) under the facade, are {@code
 *       CraftEntity} and have a working {@code getHandle()};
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
        out.append(" shapes=").append(step(() -> shapes(player)));
        out.append(" items=").append(step(() -> NmsItemsProbe.items(player)));
        out.append(" blocks=").append(step(() -> NmsBlocksProbe.blocks(player)));
        out.append(" states=").append(step(() -> NmsBlocksProbe.states(player)));
        out.append(" perm=").append(step(() -> perm(player)));
        out.append(" watchdog=").append(step(() -> watchdog(player)));
        // These two fill and clear the inventory, so only for the player the system test joins.
        if (player.getName().equals("NmsBot")) {
            out.append(" views=").append(step(() -> NmsViewsProbe.views(player)));
            out.append(" budget=").append(step(() -> NmsViewsProbe.budget(player)));
        }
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

    /**
     * ADR-059: WorldEdit's own steps ({@code SpigotWatchdog}), then the effect on the time the
     * vanilla watchdog reads, set 30 s back as a long edit leaves it and restored afterwards.
     */
    private static String watchdog(Player player) throws ReflectiveOperationException {
        Field instanceField = WatchdogThread.class.getDeclaredField("instance");
        instanceField.setAccessible(true);
        Field lastTickField = WatchdogThread.class.getDeclaredField("lastTick");
        lastTickField.setAccessible(true);
        Object instance = instanceField.get(null);
        boolean armed = (Long) lastTickField.get(instance) != 0L;
        MinecraftServer server = ((CraftPlayer) player).getHandle().getServer();
        long saved = server.getNextTickTime();
        long stale = Util.getNanos() - 30_000_000_000L;
        try {
            server.nextTickTimeNanos = stale;
            long before = Util.getNanos();
            WatchdogThread.tick();
            return armed + "/" + (server.getNextTickTime() >= before);
        } finally {
            server.nextTickTimeNanos = saved;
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

    private static String shapes(Player player) {
        org.bukkit.Location where = player.getLocation().add(2, 0, 2);
        org.bukkit.World world = player.getWorld();
        StringBuilder out = new StringBuilder();
        for (org.bukkit.entity.EntityType type :
                new org.bukkit.entity.EntityType[] {
                    org.bukkit.entity.EntityType.COW,
                    org.bukkit.entity.EntityType.ZOMBIE,
                    org.bukkit.entity.EntityType.WOLF,
                    org.bukkit.entity.EntityType.VILLAGER,
                    org.bukkit.entity.EntityType.SLIME,
                    org.bukkit.entity.EntityType.ARROW
                }) {
            org.bukkit.entity.Entity entity = world.spawnEntity(where, type);
            try {
                CraftEntity craft = (CraftEntity) entity;
                boolean handle = craft.getHandle().getUUID().equals(entity.getUniqueId());
                boolean living = entity instanceof CraftLivingEntity;
                if (out.length() > 0) {
                    out.append(',');
                }
                out.append(type.name().toLowerCase(java.util.Locale.ROOT))
                        .append(':')
                        .append(flag(entity instanceof org.bukkit.entity.Animals, 'A'))
                        .append(flag(entity instanceof org.bukkit.entity.Monster, 'M'))
                        .append(flag(entity instanceof org.bukkit.entity.Tameable, 'T'))
                        .append(flag(entity instanceof org.bukkit.entity.Creature, 'C'))
                        .append(flag(entity instanceof org.bukkit.entity.Mob, 'B'))
                        .append(flag(entity instanceof org.bukkit.entity.Projectile, 'P'))
                        .append(flag(living, 'L'))
                        .append(flag(handle, 'H'))
                        .append(flag(world.getEntity(entity.getUniqueId()) == entity, 'S'));
            } finally {
                entity.remove();
            }
        }
        return out.toString();
    }

    private static char flag(boolean value, char letter) {
        return value ? letter : '-';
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
