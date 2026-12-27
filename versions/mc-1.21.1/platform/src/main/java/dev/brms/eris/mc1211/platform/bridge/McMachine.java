// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.MachineIdentity;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.ParticleBurst;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.ProfileProperty;
import dev.brms.eris.bridge.SenderKind;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * A mod's fake player as plugins reach it (ADR-040): the identity it had when this object was made,
 * the state of the game object to read, and nothing to change. It is no {@link McPlayer}, which
 * resolves by UUID and would act on the owner. Messages are dropped, no permission is held, every
 * change is ignored, and it is equal to itself only.
 *
 * <p>There are two kinds (ADR-040 section 6, item 4d). The one events use is reused while the
 * identity is unchanged, holds nothing and runs no command. {@link #forCommand} makes the one of a
 * single command, which keeps that command's source and answers for its level.
 */
final class McMachine extends McLivingEntity implements PlayerBridge, StackSender {

    private final MachineIdentity identity;
    private final UUID gameUuid;
    private final String profileName;
    private final String ownerName;
    private final InventoryBridge inventory;
    private final InventoryBridge enderChest;
    // Null for the object events use.
    private final CommandSourceStack source;

    /**
     * @param gameUuid the UUID the game object answers now
     * @param profileName the name the mod gave the machine
     * @param ownerName the last known name of the player with that UUID, or null for none
     */
    McMachine(
            ErisGameBridge bridge,
            FakePlayer fake,
            UUID gameUuid,
            String profileName,
            String ownerName) {
        this(
                bridge,
                fake,
                gameUuid,
                profileName,
                ownerName,
                identify(gameUuid, profileName, ownerName),
                null);
    }

    private McMachine(
            ErisGameBridge bridge,
            FakePlayer fake,
            UUID gameUuid,
            String profileName,
            String ownerName,
            MachineIdentity identity,
            CommandSourceStack source) {
        super(bridge, fake, identity.uuid());
        this.source = source;
        this.identity = identity;
        this.gameUuid = gameUuid;
        this.profileName = profileName;
        this.ownerName = ownerName;
        this.inventory =
                new McMachineInventory(
                        bridge,
                        this,
                        () -> {
                            FakePlayer player = current();
                            return player == null ? null : player.getInventory();
                        },
                        null);
        this.enderChest =
                new McMachineInventory(
                        bridge,
                        this,
                        () -> {
                            FakePlayer player = current();
                            return player == null ? null : player.getEnderChestInventory();
                        },
                        "minecraft:generic_9x3");
    }

    /**
     * The object of one command this machine runs: the same identity, and {@code source} as it is,
     * so that what it dispatches has the same entity, level, position and permission level.
     */
    McMachine forCommand(FakePlayer fake, CommandSourceStack source) {
        return new McMachine(bridge, fake, gameUuid, profileName, ownerName, identity, source);
    }

    // The mod that made the machine is not known yet (ADR-040, track M8a).
    private static MachineIdentity identify(UUID uuid, String profileName, String ownerName) {
        return ownerName != null
                ? MachineIdentity.owned(MachineIdentity.UNKNOWN_MOD, uuid, ownerName)
                : MachineIdentity.shared(MachineIdentity.UNKNOWN_MOD, uuid, profileName);
    }

    /** Whether the game object still has the identity this object was made for. */
    boolean isStill(UUID uuid, String name, String owner) {
        return gameUuid.equals(uuid)
                && Objects.equals(profileName, name)
                && Objects.equals(ownerName, owner);
    }

    private FakePlayer current() {
        Entity entity = live();
        return entity instanceof FakePlayer fake ? fake : null;
    }

    @Override
    public Optional<MachineIdentity> machine() {
        return Optional.of(identity);
    }

    @Override
    public String name() {
        return identity.name();
    }

    @Override
    public SenderKind kind() {
        return SenderKind.PLAYER;
    }

    @Override
    public CommandSourceStack commandSource() {
        if (source == null) {
            // A stack built here would have the operator's full level, whatever ran the machine.
            throw new IllegalArgumentException(
                    "Unsupported sender: " + name() + " is a machine that runs no command");
        }
        return source;
    }

    /** No node: for the object of a command, whether its source has the level of an operator. */
    @Override
    public boolean hasPermission(String permission) {
        return source != null && source.hasPermission(McPlayer.OP_LEVEL);
    }

    // --- reads of the game object --------------------------------------------------------------

    @Override
    public GameModeKind gameMode() {
        FakePlayer player = current();
        if (player == null) {
            return GameModeKind.SURVIVAL;
        }
        return switch (player.gameMode.getGameModeForPlayer()) {
            case CREATIVE -> GameModeKind.CREATIVE;
            case ADVENTURE -> GameModeKind.ADVENTURE;
            case SPECTATOR -> GameModeKind.SPECTATOR;
            default -> GameModeKind.SURVIVAL;
        };
    }

    @Override
    public int foodLevel() {
        FakePlayer player = current();
        return player == null ? 0 : player.getFoodData().getFoodLevel();
    }

    @Override
    public float saturation() {
        FakePlayer player = current();
        return player == null ? 0 : player.getFoodData().getSaturationLevel();
    }

    @Override
    public boolean allowFlight() {
        FakePlayer player = current();
        return player != null && player.mayFly();
    }

    @Override
    public boolean isFlying() {
        FakePlayer player = current();
        return player != null && player.getAbilities().flying;
    }

    @Override
    public float walkSpeed() {
        FakePlayer player = current();
        return player == null ? 0.2f : player.getAbilities().getWalkingSpeed() * 2f;
    }

    @Override
    public float flySpeed() {
        FakePlayer player = current();
        return player == null ? 0.1f : player.getAbilities().getFlyingSpeed() * 2f;
    }

    @Override
    public float exp() {
        FakePlayer player = current();
        return player == null ? 0 : player.experienceProgress;
    }

    @Override
    public int level() {
        FakePlayer player = current();
        return player == null ? 0 : player.experienceLevel;
    }

    @Override
    public int totalExperience() {
        FakePlayer player = current();
        return player == null ? 0 : player.totalExperience;
    }

    @Override
    public InventoryBridge inventory() {
        return inventory;
    }

    @Override
    public InventoryBridge enderChest() {
        return enderChest;
    }

    @Override
    public int heldSlot() {
        bridge.requireMainThread("player held slot");
        FakePlayer player = current();
        return player == null ? 0 : player.getInventory().selected;
    }

    @Override
    public ItemSnapshot cursorItem() {
        bridge.requireMainThread("player cursor item");
        FakePlayer player = current();
        return bridge.itemCodec()
                .snapshot(player == null ? ItemStack.EMPTY : player.containerMenu.getCarried());
    }

    @Override
    public OpenView openView() {
        return new OpenView(Optional.empty(), "Crafting", null);
    }

    @Override
    public Optional<LocationRecord> respawnPoint() {
        return Optional.empty();
    }

    @Override
    public LocationRecord compassTarget() {
        FakePlayer player = current();
        BlockPos spawn = player == null ? BlockPos.ZERO : player.serverLevel().getSharedSpawnPos();
        return new LocationRecord(worldKey(), spawn.getX(), spawn.getY(), spawn.getZ(), 0, 0);
    }

    // --- no client: nothing to read from it and nothing to send ------------------------------

    @Override
    public Optional<java.net.InetSocketAddress> address() {
        return Optional.empty();
    }

    @Override
    public String locale() {
        return "en_us";
    }

    @Override
    public boolean canSee(PlayerBridge other) {
        return true;
    }

    @Override
    public int statistic(String statTypeKey, String valueKey) {
        return 0;
    }

    @Override
    public Optional<String> tabListName() {
        return Optional.empty();
    }

    @Override
    public void sendMessage(String legacyText) {}

    @Override
    public void spawnParticles(ParticleBurst burst) {}

    @Override
    public void sendComponent(String componentJson) {}

    @Override
    public void sendTitle(
            String legacyTitle, String legacySubtitle, int fadeIn, int stay, int fadeOut) {}

    @Override
    public void sendBlockChange(String worldKey, int x, int y, int z, String state) {}

    @Override
    public void clearTitle(boolean reset) {}

    @Override
    public void stopSound(String soundKey, String category) {}

    @Override
    public void playLevelEvent(LocationRecord at, int eventId, int data) {}

    @Override
    public void sendHealthUpdate(double health, int foodLevel, float saturation) {}

    @Override
    public void openBook(ItemSnapshot book) {}

    @Override
    public void sendActionBar(String componentJson) {}

    @Override
    public void setTitleTimes(int fadeIn, int stay, int fadeOut) {}

    @Override
    public void sendTitleComponent(String componentJson) {}

    @Override
    public void sendSubtitleComponent(String componentJson) {}

    @Override
    public void setTabListComponents(String headerJson, String footerJson) {}

    @Override
    public void playSound(
            LocationRecord at,
            String soundKey,
            String category,
            float volume,
            float pitch,
            long seed) {}

    @Override
    public void playSound(
            EntityBridge emitter,
            String soundKey,
            String category,
            float volume,
            float pitch,
            long seed) {}

    // --- every change is ignored (ADR-040 section 3) -------------------------------------------

    @Override
    public void setGameMode(GameModeKind mode) {}

    @Override
    public void setFoodLevel(int level) {}

    @Override
    public void setSaturation(float saturation) {}

    @Override
    public void setAllowFlight(boolean allow) {}

    @Override
    public void setFlying(boolean flying) {}

    @Override
    public void kick(String legacyReason) {}

    @Override
    public void setHeldSlot(int slot) {}

    @Override
    public void setCursorItem(ItemSnapshot stack) {}

    @Override
    public boolean open(InventoryBridge container, String legacyTitle) {
        return false;
    }

    @Override
    public boolean openWorkstation(String menuTypeKey, String legacyTitle) {
        return false;
    }

    @Override
    public void closeInventory() {}

    @Override
    public void updateInventory() {}

    @Override
    public void setTabListName(String legacyName) {}

    @Override
    public void setWalkSpeed(float speed) {}

    @Override
    public void setFlySpeed(float speed) {}

    @Override
    public void setExp(float progress) {}

    @Override
    public void setLevel(int level) {}

    @Override
    public void setTotalExperience(int points) {}

    @Override
    public void giveExperience(int points) {}

    @Override
    public int applyMending(int points) {
        return points;
    }

    @Override
    public void setExhaustion(float exhaustion) {}

    @Override
    public void setCanSee(PlayerBridge other, boolean canSee) {}

    @Override
    public void chat(String message) {}

    @Override
    public void updateCommands() {}

    @Override
    public void setStatistic(String statTypeKey, String valueKey, int value) {}

    @Override
    public void setClientTime(long dayTime, boolean fixed) {}

    @Override
    public void resetClientTime() {}

    @Override
    public void setClientWeather(boolean raining) {}

    @Override
    public void resetClientWeather() {}

    @Override
    public void setCompassTarget(LocationRecord target) {}

    @Override
    public void setRespawnPoint(LocationRecord at, boolean force) {}

    @Override
    public void setProfileProperties(List<ProfileProperty> properties) {}

    @Override
    public void setProfileProperties(List<ProfileProperty> properties, String origin) {}

    @Override
    public int latency() {
        return 0; // no client behind it
    }

    @Override
    public void respawn() {
        // A machine does not die as a player does.
    }
}
