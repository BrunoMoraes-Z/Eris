// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;

/**
 * A connected player, by UUID. The entity members come from {@link McLivingEntity}: the wrapper
 * holds a weak reference to the current {@code ServerPlayer}, refreshed by the bridge on respawn
 * (the game builds a new object then), and resolves it again from the player list on the server
 * thread when the cached one is gone. A player that has left makes every call a no-op.
 */
final class McPlayer extends McLivingEntity implements PlayerBridge {

    /** The vanilla operator level that stands in for "holds every permission". */
    static final int OP_LEVEL = 2;

    private final MinecraftServer server;
    private final String name;
    private final McPermissions permissions;

    McPlayer(ErisGameBridge bridge, ServerPlayer player, McPermissions permissions) {
        super(bridge, player);
        this.server = bridge.server();
        this.permissions = permissions;
        this.name = player.getGameProfile().getName();
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void sendMessage(String legacyText) {
        ServerPlayer player = current();
        if (player != null) {
            player.sendSystemMessage(Texts.legacy(legacyText));
        }
    }

    @Override
    public void sendComponent(String componentJson) {
        ServerPlayer player = current();
        if (player != null) {
            player.sendSystemMessage(Texts.json(componentJson, server.registryAccess()));
        }
    }

    @Override
    public boolean hasPermission(String permission) {
        // The whole bridge chain: plugin and mod providers, then node defaults and op status.
        return permissions.check(uuid(), permission).orElse(false);
    }

    @Override
    public GameModeKind gameMode() {
        ServerPlayer player = current();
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
    public void setGameMode(GameModeKind mode) {
        bridge.requireMainThread("player game mode");
        ServerPlayer player = current();
        if (player != null) {
            player.setGameMode(
                    switch (mode) {
                        case CREATIVE -> GameType.CREATIVE;
                        case ADVENTURE -> GameType.ADVENTURE;
                        case SPECTATOR -> GameType.SPECTATOR;
                        case SURVIVAL -> GameType.SURVIVAL;
                    });
        }
    }

    @Override
    public int foodLevel() {
        ServerPlayer player = current();
        return player == null ? 0 : player.getFoodData().getFoodLevel();
    }

    @Override
    public void setFoodLevel(int level) {
        bridge.requireMainThread("player food level");
        ServerPlayer player = current();
        if (player != null) {
            player.getFoodData().setFoodLevel(Math.max(0, Math.min(20, level)));
        }
    }

    @Override
    public float saturation() {
        ServerPlayer player = current();
        return player == null ? 0 : player.getFoodData().getSaturationLevel();
    }

    @Override
    public void setSaturation(float saturation) {
        bridge.requireMainThread("player saturation");
        ServerPlayer player = current();
        if (player != null) {
            float clamped = Math.max(0, Math.min(saturation, player.getFoodData().getFoodLevel()));
            player.getFoodData().setSaturation(clamped);
        }
    }

    @Override
    public boolean allowFlight() {
        ServerPlayer player = current();
        // mayFly() also counts the CREATIVE_FLIGHT attribute mods use.
        return player != null && player.mayFly();
    }

    @Override
    @SuppressWarnings(
            "deprecation") // NeoForge: the field is still what the abilities packet carries
    public void setAllowFlight(boolean allow) {
        bridge.requireMainThread("player allow flight");
        ServerPlayer player = current();
        if (player != null) {
            player.getAbilities().mayfly = allow;
            if (!allow) {
                player.getAbilities().flying = false;
            }
            sendAbilities(player);
        }
    }

    @Override
    public boolean isFlying() {
        ServerPlayer player = current();
        return player != null && player.getAbilities().flying;
    }

    @Override
    public void setFlying(boolean flying) {
        bridge.requireMainThread("player flying");
        ServerPlayer player = current();
        if (player != null && player.mayFly()) {
            player.getAbilities().flying = flying;
            sendAbilities(player);
        }
    }

    private static void sendAbilities(ServerPlayer player) {
        // A player without a connection (an in-game test double) has no client to tell.
        if (player.connection != null) {
            player.onUpdateAbilities();
        }
    }

    @Override
    public void kick(String legacyReason) {
        bridge.requireMainThread("player kick");
        ServerPlayer player = current();
        if (player != null && player.connection != null) {
            net.minecraft.network.chat.Component reason = Texts.legacy(legacyReason);
            // The kick hook reports a plugin kick as PLUGIN; the game cannot tell from the message.
            LoginFlow.asPluginKick(() -> player.connection.disconnect(reason));
        }
    }

    @Override
    public Optional<LocationRecord> respawnPoint() {
        bridge.requireMainThread("player respawn point");
        ServerPlayer player = current();
        BlockPos pos = player == null ? null : player.getRespawnPosition();
        if (pos == null) {
            return Optional.empty();
        }
        Optional<ServerLevel> level =
                bridge.levelOf(player.getRespawnDimension().location().toString());
        if (level.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(
                new LocationRecord(
                        player.getRespawnDimension().location().toString(),
                        pos.getX() + 0.5,
                        pos.getY(),
                        pos.getZ() + 0.5,
                        player.getRespawnAngle(),
                        0));
    }

    private ServerPlayer current() {
        Entity entity = live();
        return entity instanceof ServerPlayer player ? player : null;
    }

    /** The live player on the server thread, or null once gone; package-private for inventories. */
    ServerPlayer livePlayer() {
        return current();
    }

    private McInventory inventory;
    private McInventory enderChest;
    private String openTitle = "Container";
    private net.minecraft.world.inventory.AbstractContainerMenu titledMenu;
    private String pendingTitle;

    /** The title this wrapper opened {@code menu} with, or a neutral one for a game-opened menu. */
    String openTitleFor(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        return pendingTitle != null ? pendingTitle : menu == titledMenu ? openTitle : "Container";
    }

    @Override
    public InventoryBridge inventory() {
        McInventory view = inventory;
        if (view == null) {
            view = inventory = McInventory.ofPlayer(bridge, this);
        }
        return view;
    }

    @Override
    public InventoryBridge enderChest() {
        McInventory view = enderChest;
        if (view == null) {
            view = enderChest = McInventory.ofEnderChest(bridge, this);
        }
        return view;
    }

    @Override
    public int heldSlot() {
        bridge.requireMainThread("player held slot");
        ServerPlayer player = current();
        return player == null ? 0 : player.getInventory().selected;
    }

    @Override
    public void setHeldSlot(int slot) {
        bridge.requireMainThread("player held slot");
        if (slot < 0 || slot > 8) {
            throw new IllegalArgumentException("Slot must be between 0 and 8: " + slot);
        }
        ServerPlayer player = current();
        if (player != null) {
            player.getInventory().selected = slot;
            player.connection.send(
                    new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(slot));
        }
    }

    @Override
    public ItemSnapshot cursorItem() {
        bridge.requireMainThread("player cursor item");
        ServerPlayer player = current();
        return bridge.itemCodec()
                .snapshot(
                        player == null
                                ? net.minecraft.world.item.ItemStack.EMPTY
                                : player.containerMenu.getCarried());
    }

    @Override
    public void setCursorItem(ItemSnapshot stack) {
        bridge.requireMainThread("player cursor item");
        ServerPlayer player = current();
        if (player != null) {
            player.containerMenu.setCarried(bridge.itemCodec().toStack(stack));
            player.containerMenu.sendAllDataToRemote();
        }
    }

    @Override
    public OpenView openView() {
        bridge.requireMainThread("player open view");
        ServerPlayer player = current();
        if (player == null || player.containerMenu == player.inventoryMenu) {
            return new OpenView(Optional.empty(), "Crafting", null);
        }
        net.minecraft.world.inventory.AbstractContainerMenu menu = player.containerMenu;
        String type = null;
        try {
            var key = net.minecraft.core.registries.BuiltInRegistries.MENU.getKey(menu.getType());
            type = key == null ? null : key.toString();
        } catch (UnsupportedOperationException unnamed) {
            // A menu without a registered type (some mod menus): no type key.
        }
        net.minecraft.world.Container top = null;
        for (var slot : menu.slots) {
            if (!(slot.container instanceof net.minecraft.world.entity.player.Inventory)) {
                top = slot.container;
                break;
            }
        }
        return new OpenView(
                top == null ? Optional.empty() : Optional.of(McInventory.wrap(bridge, top, type)),
                openTitle,
                type);
    }

    @Override
    public boolean open(InventoryBridge container, String legacyTitle) {
        bridge.requireMainThread("player open inventory");
        ServerPlayer player = current();
        if (player == null || !player.isAlive() || !(container instanceof McInventory inventory)) {
            return false;
        }
        net.minecraft.world.Container game = inventory.container();
        if (game == null) {
            return false;
        }
        var provider =
                McMenus.provider(
                        game, inventory.menuTypeKey().orElse(null), Texts.legacy(legacyTitle));
        if (provider == null) {
            return false;
        }
        openTitle = legacyTitle;
        boolean opened;
        pendingTitle = legacyTitle;
        try {
            opened = player.openMenu(provider).isPresent();
        } finally {
            pendingTitle = null;
        }
        titledMenu = opened ? player.containerMenu : null;
        return opened;
    }

    @Override
    public void closeInventory() {
        bridge.requireMainThread("player close inventory");
        ServerPlayer player = current();
        if (player != null) {
            player.closeContainer();
        }
    }

    @Override
    public void updateInventory() {
        bridge.requireMainThread("player update inventory");
        ServerPlayer player = current();
        if (player != null) {
            player.containerMenu.sendAllDataToRemote();
        }
    }
}
