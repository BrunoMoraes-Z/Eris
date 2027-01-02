// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.brms.eris.bridge.MachineIdentity;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPlayer;
import io.papermc.paper.entity.TeleportFlag;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.md_5.bungee.api.chat.BaseComponent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.Plugin;

/**
 * The {@code Player} plugins see for a mod machine (ADR-040 section 3): the identity of the machine
 * and nothing else. It is never in the player cache and never attached to permissions, so nothing
 * that is keyed by UUID can make it its owner. It is equal only to itself.
 *
 * <p>It answers reads from the machine's own state, has no permissions and is offline. What would
 * reach a client is dropped. What would change the machine or anything kept under its UUID is
 * ignored; the first such call of each plugin is logged at {@code FINE}.
 *
 * <p>It implements every member {@link ErisPlayer} does, so a plugin that can handle a player never
 * meets an {@code UnsupportedOperationException} on a machine that it would not meet on a player: a
 * listener that throws lets the machine through.
 *
 * <p>No command is dispatched as this object ({@link MachineGate}). A command that a machine runs
 * has a sender of its own, {@link ErisMachineCommandSender}.
 *
 * <p>It is not a {@code CraftPlayer} with the CraftBukkit facade.
 */
@SuppressWarnings({"unchecked", "deprecation", "removal", "rawtypes"}) // erased stubs
@org.bukkit.configuration.serialization.SerializableAs("Player")
public final class ErisMachinePlayer extends UnsupportedPlayer {

    private final ErisServer server;
    private final PlayerBridge bridge;
    private final MachineIdentity identity;
    private volatile ErisPlayerMetadata metadata;
    private volatile org.bukkit.persistence.PersistentDataContainer data;

    ErisMachinePlayer(ErisServer server, PlayerBridge bridge, MachineIdentity identity) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
        this.identity = identity;
    }

    /** Notes a change a plugin asked for and did not get: one line per plugin, at FINE. */
    void ignored() {
        Logger logger = server.getLogger();
        // The level is read first: finding the plugin walks the stack.
        if (!logger.isLoggable(Level.FINE)) {
            return;
        }
        String caller = CallerPlugin.name();
        String plugin = caller == null ? "an unknown plugin" : caller;
        if (server.objects().firstIgnoredMachineWrite(plugin)) {
            logger.fine(
                    "Changes that "
                            + plugin
                            + " makes to the player of a mod machine are ignored, first seen on "
                            + identity.name());
        }
    }

    // --- identity -----------------------------------------------------------------------------

    @Override
    public UUID getUniqueId() {
        return identity.uuid();
    }

    @Override
    public String getScoreboardEntryName() {
        return getName();
    }

    @Override
    public int getMaxFireTicks() {
        return 20;
    }

    @Override
    public String getName() {
        return identity.name();
    }

    @Override
    public Component name() {
        return Component.text(identity.name());
    }

    @Override
    public Server getServer() {
        return server;
    }

    @Override
    public Player getPlayer() {
        return this;
    }

    @Override
    public java.util.Map<String, Object> serialize() {
        return java.util.Map.of("name", identity.name());
    }

    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }

    @Override
    public String toString() {
        return "ErisMachinePlayer{" + identity.name() + "}";
    }

    @Override
    public PlayerProfile getPlayerProfile() {
        return server.objects().profile(identity.uuid(), identity.name());
    }

    @Override
    public void setPlayerProfile(PlayerProfile profile) {
        ignored();
    }

    // --- offline, no rights -------------------------------------------------------------------

    @Override
    public boolean isOnline() {
        return false;
    }

    @Override
    public boolean isValid() {
        return false;
    }

    @Override
    public boolean isOp() {
        return false;
    }

    @Override
    public void setOp(boolean value) {
        ignored();
    }

    @Override
    public boolean hasPermission(String name) {
        return false;
    }

    @Override
    public boolean hasPermission(Permission perm) {
        return false;
    }

    @Override
    public boolean isPermissionSet(String name) {
        return false;
    }

    @Override
    public boolean isPermissionSet(Permission perm) {
        return false;
    }

    /** An attachment that is attached to nothing: a plugin may set it, nothing reads it. */
    private PermissionAttachment unattached(Plugin plugin) {
        ignored();
        return new PermissionAttachment(plugin, this);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin) {
        return unattached(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value) {
        return unattached(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, int ticks) {
        return unattached(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(
            Plugin plugin, String name, boolean value, int ticks) {
        return unattached(plugin);
    }

    @Override
    public void removeAttachment(PermissionAttachment attachment) {}

    @Override
    public void recalculatePermissions() {}

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        return Set.of();
    }

    // --- no client: particles are dropped --------------------------------------------------

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle, double x, double y, double z, int count) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data,
            boolean force) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            Object data) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle, double x, double y, double z, int count, Object data) {}

    @Override
    public void spawnParticle(org.bukkit.Particle particle, Location location, int count) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data,
            boolean force) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            Object data) {}

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle, Location location, int count, Object data) {}

    // --- the OfflinePlayer view ---------------------------------------------------------------

    @Override
    public boolean isBanned() {
        return false;
    }

    @Override
    public boolean isWhitelisted() {
        return false;
    }

    @Override
    public void setWhitelisted(boolean value) {
        ignored();
    }

    @Override
    public boolean hasPlayedBefore() {
        return identity.kind() != MachineIdentity.Kind.SHARED;
    }

    @Override
    public long getFirstPlayed() {
        return 0;
    }

    @Override
    public long getLastPlayed() {
        return 0;
    }

    @Override
    public long getLastLogin() {
        return 0;
    }

    @Override
    public long getLastSeen() {
        return 0;
    }

    // Bans and kicks would hit the owner by UUID. Paper's ban methods are nullable.

    private <T> T refused() {
        ignored();
        return null;
    }

    @Override
    public org.bukkit.BanEntry ban(String reason, java.util.Date expires, String source) {
        return refused();
    }

    @Override
    public org.bukkit.BanEntry ban(String reason, java.time.Instant expires, String source) {
        return refused();
    }

    @Override
    public org.bukkit.BanEntry ban(String reason, java.time.Duration duration, String source) {
        return refused();
    }

    @Override
    public org.bukkit.BanEntry ban(
            String reason, java.util.Date expires, String source, boolean kickPlayer) {
        return refused();
    }

    @Override
    public org.bukkit.BanEntry ban(
            String reason, java.time.Instant expires, String source, boolean kickPlayer) {
        return refused();
    }

    @Override
    public org.bukkit.BanEntry ban(
            String reason, java.time.Duration duration, String source, boolean kickPlayer) {
        return refused();
    }

    @Override
    public org.bukkit.BanEntry banPlayer(
            String reason, java.util.Date expires, String source, boolean kickIfOnline) {
        return refused();
    }

    @Override
    public org.bukkit.BanEntry banIp(
            String reason, java.util.Date expires, String source, boolean kickPlayer) {
        return refused();
    }

    @Override
    public org.bukkit.BanEntry banIp(
            String reason, java.time.Instant expires, String source, boolean kickPlayer) {
        return refused();
    }

    @Override
    public org.bukkit.BanEntry banIp(
            String reason, java.time.Duration duration, String source, boolean kickPlayer) {
        return refused();
    }

    @Override
    public org.bukkit.BanEntry banPlayerFull(String reason, java.util.Date expires, String source) {
        return refused();
    }

    @Override
    public void kickPlayer(String message) {
        ignored();
    }

    @Override
    public void kick() {
        ignored();
    }

    @Override
    public void kick(Component message) {
        ignored();
    }

    @Override
    public void kick(Component message, PlayerKickEvent.Cause cause) {
        ignored();
    }

    @Override
    public void remove() {
        ignored();
    }

    // --- metadata and persistent data: stores of its own --------------------------------------

    private ErisPlayerMetadata metadata() {
        ErisPlayerMetadata store = metadata;
        if (store == null) {
            metadata = store = new ErisPlayerMetadata();
        }
        return store;
    }

    @Override
    public void setMetadata(String key, MetadataValue value) {
        // WorldGuard lets an "NPC" through.
        if ("NPC".equals(key)) {
            ignored();
            return;
        }
        metadata().setMetadata(identity.uuid(), key, value);
    }

    @Override
    public List<MetadataValue> getMetadata(String key) {
        return metadata().getMetadata(identity.uuid(), key);
    }

    @Override
    public boolean hasMetadata(String key) {
        return metadata().hasMetadata(identity.uuid(), key);
    }

    @Override
    public void removeMetadata(String key, Plugin plugin) {
        metadata().removeMetadata(identity.uuid(), key, plugin);
    }

    @Override
    public org.bukkit.persistence.PersistentDataContainer getPersistentDataContainer() {
        org.bukkit.persistence.PersistentDataContainer container = data;
        if (container == null) {
            data =
                    container =
                            new ErisPersistentDataContainer(
                                    ErisDataContainerView.detached(java.util.Map.of()));
        }
        return container;
    }

    // --- nothing reaches a client -------------------------------------------------------------

    @Override
    public void sendMessage(String message) {}

    @Override
    public void sendMessage(String... messages) {}

    @Override
    public void sendMessage(UUID sender, String message) {}

    @Override
    public void sendMessage(UUID sender, String... messages) {}

    @Override
    public void sendMessage(Component message) {}

    @Override
    public void sendMessage(
            net.kyori.adventure.identity.Identity source,
            Component message,
            net.kyori.adventure.audience.MessageType type) {}

    @Override
    public void sendRawMessage(String message) {}

    @Override
    public void sendPluginMessage(Plugin source, String channel, byte[] message) {}

    @Override
    public Set<String> getListeningPluginChannels() {
        return Set.of();
    }

    @Override
    public void sendHealthUpdate(double health, int foodLevel, float saturation) {}

    @Override
    public void sendHealthUpdate() {}

    @Override
    public void sendTitle(com.destroystokyo.paper.Title title) {}

    @Override
    public void updateTitle(com.destroystokyo.paper.Title title) {}

    @Override
    public void showTitle(BaseComponent[] title) {}

    @Override
    public void showTitle(BaseComponent title) {}

    @Override
    public void showTitle(
            BaseComponent[] title, BaseComponent[] subtitle, int fadeIn, int stay, int fadeOut) {}

    @Override
    public void showTitle(
            BaseComponent title, BaseComponent subtitle, int fadeIn, int stay, int fadeOut) {}

    @Override
    public void showTitle(net.kyori.adventure.title.Title title) {}

    @Override
    public <T> void sendTitlePart(net.kyori.adventure.title.TitlePart<T> part, T value) {}

    @Override
    public void sendTitle(String title, String subtitle) {}

    @Override
    public void sendTitle(String title, String subtitle, int fadeIn, int stay, int fadeOut) {}

    @Override
    public void setSubtitle(BaseComponent[] subtitle) {}

    @Override
    public void setSubtitle(BaseComponent subtitle) {}

    @Override
    public void setTitleTimes(int fadeIn, int stay, int fadeOut) {}

    @Override
    public void clearTitle() {}

    @Override
    public void hideTitle() {}

    @Override
    public void resetTitle() {}

    @Override
    public void sendActionBar(Component message) {}

    @Override
    public void sendActionBar(String message) {}

    @Override
    public void sendActionBar(char alternateChar, String message) {}

    @Override
    public void sendActionBar(BaseComponent... message) {}

    @Override
    public void sendBlockChange(Location loc, org.bukkit.block.data.BlockData block) {}

    @Override
    public void sendBlockChange(Location loc, org.bukkit.Material material, byte data) {}

    @Override
    public void sendBlockChanges(java.util.Collection blocks) {}

    @Override
    public void sendBlockChanges(java.util.Collection blocks, boolean suppressLightUpdates) {}

    @Override
    public void sendMultiBlockChange(java.util.Map blockChanges) {}

    @Override
    public void playEffect(Location location, org.bukkit.Effect effect, int data) {}

    @Override
    public void playEffect(Location location, org.bukkit.Effect effect, Object data) {}

    @Override
    public void playSound(Location location, org.bukkit.Sound sound, float volume, float pitch) {}

    @Override
    public void playSound(
            Location location,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {}

    @Override
    public void playSound(Location location, String sound, float volume, float pitch) {}

    @Override
    public void playSound(
            Location location,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {}

    @Override
    public void playSound(
            Location location,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {}

    @Override
    public void playSound(
            Location location,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {}

    @Override
    public void playSound(Entity entity, org.bukkit.Sound sound, float volume, float pitch) {}

    @Override
    public void playSound(
            Entity entity,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {}

    @Override
    public void playSound(Entity entity, String sound, float volume, float pitch) {}

    @Override
    public void playSound(
            Entity entity,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {}

    @Override
    public void playSound(
            Entity entity,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {}

    @Override
    public void playSound(
            Entity entity,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {}

    @Override
    public void stopSound(String sound) {}

    @Override
    public void stopSound(String sound, org.bukkit.SoundCategory category) {}

    @Override
    public void stopSound(org.bukkit.Sound sound) {}

    @Override
    public void stopSound(org.bukkit.Sound sound, org.bukkit.SoundCategory category) {}

    @Override
    public void stopSound(org.bukkit.SoundCategory category) {}

    @Override
    public void stopAllSounds() {}

    @Override
    public void playSound(net.kyori.adventure.sound.Sound sound) {}

    @Override
    public void playSound(net.kyori.adventure.sound.Sound sound, double x, double y, double z) {}

    @Override
    public void playSound(
            net.kyori.adventure.sound.Sound sound,
            net.kyori.adventure.sound.Sound.Emitter emitter) {}

    @Override
    public void stopSound(net.kyori.adventure.sound.SoundStop stop) {}

    @Override
    public void showBossBar(net.kyori.adventure.bossbar.BossBar bar) {}

    @Override
    public void hideBossBar(net.kyori.adventure.bossbar.BossBar bar) {}

    @Override
    public Iterable<? extends net.kyori.adventure.bossbar.BossBar> activeBossBars() {
        return List.of();
    }

    @Override
    public void openBook(org.bukkit.inventory.ItemStack book) {}

    @Override
    public void openBook(net.kyori.adventure.inventory.Book book) {}

    private final Player.Spigot spigot =
            new Player.Spigot() {
                @Override
                public void sendMessage(BaseComponent component) {}

                @Override
                public void sendMessage(BaseComponent... components) {}

                @Override
                public void sendMessage(UUID sender, BaseComponent component) {}

                @Override
                public void sendMessage(UUID sender, BaseComponent... components) {}

                @Override
                public void sendMessage(
                        net.md_5.bungee.api.ChatMessageType position, BaseComponent component) {}

                @Override
                public void sendMessage(
                        net.md_5.bungee.api.ChatMessageType position,
                        BaseComponent... components) {}

                @Override
                public void sendMessage(
                        net.md_5.bungee.api.ChatMessageType position,
                        UUID sender,
                        BaseComponent component) {}

                @Override
                public void sendMessage(
                        net.md_5.bungee.api.ChatMessageType position,
                        UUID sender,
                        BaseComponent... components) {}

                @Override
                public java.net.InetSocketAddress getRawAddress() {
                    return null;
                }

                @Override
                public int getPing() {
                    return 0;
                }

                @Override
                public void respawn() {}
            };

    @Override
    public int getPing() {
        return 0;
    }

    @Override
    public Player.Spigot spigot() {
        return spigot;
    }

    // --- the machine cannot be moved or changed -----------------------------------------------

    @Override
    public boolean teleport(Location location, TeleportCause cause, TeleportFlag... flags) {
        ignored();
        return false;
    }

    @Override
    public CompletableFuture<Boolean> teleportAsync(
            Location location, TeleportCause cause, TeleportFlag... flags) {
        ignored();
        return CompletableFuture.completedFuture(false);
    }

    @Override
    public void setVelocity(org.bukkit.util.Vector velocity) {
        ignored();
    }

    @Override
    public void setRotation(float yaw, float pitch) {
        ignored();
    }

    @Override
    public boolean setPassenger(Entity passenger) {
        ignored();
        return false;
    }

    @Override
    public boolean addPassenger(Entity passenger) {
        ignored();
        return false;
    }

    @Override
    public boolean removePassenger(Entity passenger) {
        ignored();
        return false;
    }

    @Override
    public boolean eject() {
        ignored();
        return false;
    }

    @Override
    public boolean leaveVehicle() {
        ignored();
        return false;
    }

    @Override
    public void setCustomName(String name) {
        ignored();
    }

    @Override
    public void customName(Component name) {
        ignored();
    }

    @Override
    public void setFireTicks(int ticks) {
        ignored();
    }

    @Override
    public void setPortalCooldown(int cooldown) {
        ignored();
    }

    @Override
    public void setFreezeTicks(int ticks) {
        ignored();
    }

    @Override
    public void setFallDistance(float distance) {
        ignored();
    }

    @Override
    public void setGliding(boolean gliding) {
        ignored();
    }

    @Override
    public void setSwimming(boolean swimming) {
        ignored();
    }

    @Override
    public void setAI(boolean ai) {
        ignored();
    }

    @Override
    public boolean setLeashHolder(Entity holder) {
        ignored();
        return false;
    }

    @Override
    public void setHealth(double health) {
        ignored();
    }

    @Override
    public boolean addPotionEffect(org.bukkit.potion.PotionEffect effect) {
        ignored();
        return false;
    }

    @Override
    public boolean addPotionEffect(org.bukkit.potion.PotionEffect effect, boolean force) {
        ignored();
        return false;
    }

    @Override
    public boolean addPotionEffects(java.util.Collection effects) {
        ignored();
        return false;
    }

    @Override
    public void removePotionEffect(org.bukkit.potion.PotionEffectType type) {
        ignored();
    }

    @Override
    public void setRemainingAir(int ticks) {
        ignored();
    }

    @Override
    public void damage(double amount) {
        ignored();
    }

    @Override
    public void damage(double amount, Entity source) {
        ignored();
    }

    @Override
    public GameMode getGameMode() {
        return switch (bridge.gameMode()) {
            case SURVIVAL -> GameMode.SURVIVAL;
            case CREATIVE -> GameMode.CREATIVE;
            case ADVENTURE -> GameMode.ADVENTURE;
            case SPECTATOR -> GameMode.SPECTATOR;
        };
    }

    @Override
    public void setGameMode(GameMode mode) {
        ignored();
    }

    @Override
    public int getFoodLevel() {
        return bridge.foodLevel();
    }

    @Override
    public void setFoodLevel(int value) {
        ignored();
    }

    @Override
    public float getSaturation() {
        return bridge.saturation();
    }

    @Override
    public void setSaturation(float value) {
        ignored();
    }

    @Override
    public void setExhaustion(float value) {
        ignored();
    }

    @Override
    public boolean getAllowFlight() {
        return bridge.allowFlight();
    }

    @Override
    public void setAllowFlight(boolean flight) {
        ignored();
    }

    @Override
    public boolean isFlying() {
        return bridge.isFlying();
    }

    @Override
    public void setFlying(boolean value) {
        ignored();
    }

    @Override
    public float getWalkSpeed() {
        return bridge.walkSpeed();
    }

    @Override
    public void setWalkSpeed(float value) {
        ignored();
    }

    @Override
    public float getFlySpeed() {
        return bridge.flySpeed();
    }

    @Override
    public void setFlySpeed(float value) {
        ignored();
    }

    @Override
    public int getExpCooldown() {
        return 0;
    }

    @Override
    public void setExpCooldown(int ticks) {
        ignored();
    }

    @Override
    public float getExp() {
        return bridge.exp();
    }

    @Override
    public void setExp(float exp) {
        ignored();
    }

    @Override
    public int getLevel() {
        return bridge.level();
    }

    @Override
    public void setLevel(int level) {
        ignored();
    }

    @Override
    public int getTotalExperience() {
        return bridge.totalExperience();
    }

    @Override
    public void setTotalExperience(int exp) {
        ignored();
    }

    @Override
    public void giveExp(int amount, boolean applyMending) {
        ignored();
    }

    /** Nothing is repaired, so every point is left over. */
    @Override
    public int applyMending(int amount) {
        ignored();
        return amount;
    }

    @Override
    public boolean isSneaking() {
        return entityBridge().isSneaking();
    }

    @Override
    public boolean performCommand(String command) {
        ignored();
        return false;
    }

    @Override
    public void chat(String message) {
        ignored();
    }

    @Override
    public void updateCommands() {}

    // --- items --------------------------------------------------------------------------------

    @Override
    public org.bukkit.inventory.PlayerInventory getInventory() {
        return new ErisMachineInventory(
                server, new ErisMachineSlots(bridge.inventory(), bridge), this);
    }

    @Override
    public org.bukkit.inventory.Inventory getEnderChest() {
        return new ErisMachineEnderChest(
                server, new ErisMachineSlots(bridge.enderChest(), bridge), this);
    }

    @Override
    public org.bukkit.inventory.EntityEquipment getEquipment() {
        return new ErisMachineEquipment(server, this, bridge);
    }

    @Override
    public org.bukkit.inventory.ItemStack getItemInHand() {
        return getInventory().getItemInMainHand();
    }

    @Override
    public void setItemInHand(org.bukkit.inventory.ItemStack item) {
        ignored();
    }

    @Override
    public org.bukkit.inventory.ItemStack getItemOnCursor() {
        return server.items().stack(bridge.cursorItem());
    }

    @Override
    public void setItemOnCursor(org.bukkit.inventory.ItemStack item) {
        ignored();
    }

    @Override
    public org.bukkit.inventory.InventoryView getOpenInventory() {
        ErisInventory own = (ErisInventory) getInventory();
        return new ErisInventoryView(server, this, own, own, true, "Crafting");
    }

    @Override
    public org.bukkit.inventory.InventoryView openInventory(
            org.bukkit.inventory.Inventory inventory) {
        return refused();
    }

    @Override
    public void openInventory(org.bukkit.inventory.InventoryView view) {
        ignored();
    }

    @Override
    public void closeInventory() {
        ignored();
    }

    @Override
    public void closeInventory(org.bukkit.event.inventory.InventoryCloseEvent.Reason reason) {
        ignored();
    }

    @Override
    public void updateInventory() {}

    @Override
    public org.bukkit.inventory.InventoryView openWorkbench(Location location, boolean force) {
        return refused();
    }

    @Override
    public org.bukkit.inventory.InventoryView openAnvil(Location location, boolean force) {
        return refused();
    }

    @Override
    public org.bukkit.inventory.InventoryView openGrindstone(Location location, boolean force) {
        return refused();
    }

    @Override
    public org.bukkit.inventory.InventoryView openLoom(Location location, boolean force) {
        return refused();
    }

    @Override
    public org.bukkit.inventory.InventoryView openCartographyTable(
            Location location, boolean force) {
        return refused();
    }

    @Override
    public org.bukkit.inventory.InventoryView openSmithingTable(Location location, boolean force) {
        return refused();
    }

    @Override
    public org.bukkit.inventory.InventoryView openStonecutter(Location location, boolean force) {
        return refused();
    }

    // --- what a player keeps for the client ---------------------------------------------------

    @Override
    public org.bukkit.scoreboard.Scoreboard getScoreboard() {
        return server.getScoreboardManager().getMainScoreboard();
    }

    @Override
    public void setScoreboard(org.bukkit.scoreboard.Scoreboard scoreboard) {
        ignored();
    }

    @Override
    public Component displayName() {
        return name();
    }

    @Override
    public void displayName(Component name) {
        ignored();
    }

    @Override
    public String getDisplayName() {
        return LegacyComponentSerializer.legacySection().serialize(displayName());
    }

    @Override
    public void setDisplayName(String name) {
        ignored();
    }

    @Override
    public String getPlayerListName() {
        return identity.name();
    }

    @Override
    public void setPlayerListName(String name) {
        ignored();
    }

    @Override
    public Component playerListHeader() {
        return null;
    }

    @Override
    public Component playerListFooter() {
        return null;
    }

    @Override
    public String getPlayerListHeader() {
        return Presentation.toLegacy(null);
    }

    @Override
    public String getPlayerListFooter() {
        return Presentation.toLegacy(null);
    }

    @Override
    public void setPlayerListHeader(String header) {}

    @Override
    public void setPlayerListFooter(String footer) {}

    @Override
    public void setPlayerListHeaderFooter(String header, String footer) {}

    @Override
    public void setPlayerListHeaderFooter(BaseComponent[] header, BaseComponent[] footer) {}

    @Override
    public void setPlayerListHeaderFooter(BaseComponent header, BaseComponent footer) {}

    @Override
    public void sendPlayerListHeader(Component header) {}

    @Override
    public void sendPlayerListFooter(Component footer) {}

    @Override
    public void sendPlayerListHeaderAndFooter(Component header, Component footer) {}

    @Override
    public Location getRespawnLocation() {
        return null;
    }

    @Override
    public Location getBedSpawnLocation() {
        return null;
    }

    @Override
    public Location getPotentialBedLocation() {
        return null;
    }

    @Override
    public void setBedSpawnLocation(Location location) {
        ignored();
    }

    @Override
    public void setBedSpawnLocation(Location location, boolean force) {
        ignored();
    }

    @Override
    public void setPlayerTime(long time, boolean relative) {
        ignored();
    }

    @Override
    public long getPlayerTime() {
        return getWorld().getFullTime();
    }

    @Override
    public long getPlayerTimeOffset() {
        return 0;
    }

    @Override
    public boolean isPlayerTimeRelative() {
        return true;
    }

    @Override
    public void resetPlayerTime() {}

    @Override
    public void setPlayerWeather(org.bukkit.WeatherType type) {
        ignored();
    }

    @Override
    public org.bukkit.WeatherType getPlayerWeather() {
        return null;
    }

    @Override
    public void resetPlayerWeather() {}

    @Override
    public void setCompassTarget(Location location) {
        ignored();
    }

    @Override
    public Location getCompassTarget() {
        return getLocation();
    }

    @Override
    public boolean isSleepingIgnored() {
        return false;
    }

    @Override
    public void setSleepingIgnored(boolean isSleeping) {
        ignored();
    }

    @Override
    public int getStatistic(org.bukkit.Statistic statistic) {
        return 0;
    }

    @Override
    public int getStatistic(org.bukkit.Statistic statistic, org.bukkit.Material material) {
        return 0;
    }

    @Override
    public void setStatistic(org.bukkit.Statistic statistic, int newValue) {
        ignored();
    }

    @Override
    public void hidePlayer(Player player) {
        ignored();
    }

    @Override
    public void hidePlayer(Plugin plugin, Player player) {
        ignored();
    }

    @Override
    public void showPlayer(Player player) {
        ignored();
    }

    @Override
    public void showPlayer(Plugin plugin, Player player) {
        ignored();
    }

    @Override
    public boolean canSee(Player other) {
        return true;
    }

    @Override
    public java.net.InetSocketAddress getAddress() {
        return null;
    }

    @Override
    public String getLocale() {
        return "en_us";
    }

    /** A machine has no client: the game's default client information. */
    @Override
    @SuppressWarnings("rawtypes") // the stub it overrides is erased
    public Object getClientOption(com.destroystokyo.paper.ClientOption option) {
        if (option == com.destroystokyo.paper.ClientOption.LOCALE) {
            return getLocale();
        }
        if (option == com.destroystokyo.paper.ClientOption.VIEW_DISTANCE) {
            return 2;
        }
        if (option == com.destroystokyo.paper.ClientOption.CHAT_VISIBILITY) {
            return com.destroystokyo.paper.ClientOption.ChatVisibility.FULL;
        }
        if (option == com.destroystokyo.paper.ClientOption.CHAT_COLORS_ENABLED) {
            return true;
        }
        if (option == com.destroystokyo.paper.ClientOption.SKIN_PARTS) {
            return PlayerInputEvents.skinParts(0);
        }
        if (option == com.destroystokyo.paper.ClientOption.MAIN_HAND) {
            return getMainHand();
        }
        if (option == com.destroystokyo.paper.ClientOption.ALLOW_SERVER_LISTINGS
                || option == com.destroystokyo.paper.ClientOption.TEXT_FILTERING_ENABLED) {
            return false;
        }
        return super.getClientOption(option);
    }

    @Override
    public org.bukkit.inventory.MainHand getMainHand() {
        return org.bukkit.inventory.MainHand.RIGHT;
    }

    @Override
    public java.util.Locale locale() {
        return java.util.Locale.US;
    }

    // ADR-072, piece B1: a machine has no key, no bed, no eyes and no file; nothing changes it.

    @Override
    public boolean isSprinting() {
        return false;
    }

    @Override
    public void setSprinting(boolean sprinting) {
        ignored();
    }

    @Override
    public boolean isBlocking() {
        return false;
    }

    @Override
    public boolean isHandRaised() {
        return false;
    }

    @Override
    public float getAttackCooldown() {
        return 1;
    }

    @Override
    public float getCooledAttackStrength(float adjustTicks) {
        return 1;
    }

    @Override
    public float getCooldownPeriod() {
        return 5;
    }

    @Override
    public void resetCooldown() {
        ignored();
    }

    @Override
    public boolean hasCooldown(org.bukkit.Material material) {
        return false;
    }

    @Override
    public int getCooldown(org.bukkit.Material material) {
        return 0;
    }

    @Override
    public void setCooldown(org.bukkit.Material material, int ticks) {
        ignored();
    }

    @Override
    public float getExhaustion() {
        return 0;
    }

    @Override
    public GameMode getPreviousGameMode() {
        return null;
    }

    @Override
    public Location getLastDeathLocation() {
        return null;
    }

    @Override
    public void setLastDeathLocation(Location location) {
        ignored();
    }

    @Override
    public int getSleepTicks() {
        return 0;
    }

    @Override
    public boolean isDeeplySleeping() {
        return false;
    }

    @Override
    public Location getBedLocation() {
        throw new IllegalStateException("Not sleeping");
    }

    @Override
    public boolean sleep(Location location, boolean force) {
        ignored();
        return false;
    }

    @Override
    public void wakeup(boolean setSpawnLocation) {
        ignored();
    }

    @Override
    public org.bukkit.entity.FishHook getFishHook() {
        return null;
    }

    @Override
    public org.bukkit.entity.Entity getSpectatorTarget() {
        return null;
    }

    @Override
    public void setSpectatorTarget(org.bukkit.entity.Entity target) {
        ignored();
    }

    @Override
    public void giveExpLevels(int amount) {
        ignored();
    }

    @Override
    public int getExpToLevel() {
        return 0;
    }

    @Override
    public int getExperiencePointsNeededForNextLevel() {
        return 0;
    }

    @Override
    public int calculateTotalExperiencePoints() {
        return 0;
    }

    @Override
    public void setExperienceLevelAndProgress(int totalExperience) {
        ignored();
    }

    @Override
    public java.time.Duration getIdleDuration() {
        return java.time.Duration.ZERO;
    }

    @Override
    public void resetIdleDuration() {
        ignored();
    }

    @Override
    public boolean breakBlock(org.bukkit.block.Block block) {
        ignored();
        return false;
    }

    @Override
    public boolean dropItem(boolean dropAll) {
        ignored();
        return false;
    }

    @Override
    public boolean isConnected() {
        return false;
    }

    @Override
    public void saveData() {
        ignored();
    }

    @Override
    public void lookAt(
            double x, double y, double z, io.papermc.paper.entity.LookAnchor playerAnchor) {
        ignored();
    }

    @Override
    public void lookAt(
            org.bukkit.entity.Entity entity,
            io.papermc.paper.entity.LookAnchor playerAnchor,
            io.papermc.paper.entity.LookAnchor entityAnchor) {
        ignored();
    }

    @Override
    public void setRespawnLocation(Location location) {
        ignored();
    }

    @Override
    public void setRespawnLocation(Location location, boolean force) {
        ignored();
    }
}
