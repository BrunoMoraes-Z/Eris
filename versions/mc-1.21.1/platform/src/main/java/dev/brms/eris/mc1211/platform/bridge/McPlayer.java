// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.GameModeChange;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.ParticleBurst;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.RetainedWrapper;
import dev.brms.eris.bridge.SpawnPointSet;
import dev.brms.eris.mc1211.platform.InventoryMixinSupport;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundOpenBookPacket;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;

/**
 * A connected player, by UUID. The entity members come from {@link McLivingEntity}: the wrapper
 * holds a weak reference to the current {@code ServerPlayer}, refreshed by the bridge on respawn
 * (the game builds a new object then), and resolves it again from the player list on the server
 * thread when the cached one is gone. A player that has left makes every call a no-op.
 */
final class McPlayer extends McLivingEntity implements PlayerBridge, StackSender {
    @Override
    public void playLevelEvent(LocationRecord at, int eventId, int data) {
        ServerPlayer player = current();
        if (player == null || player.connection == null) {
            return;
        }
        player.connection.send(
                new ClientboundLevelEventPacket(
                        eventId, BlockPos.containing(at.x(), at.y(), at.z()), data, false));
    }

    // The binding's wrapper, told about the new player object of a respawn; null before the
    // player is admitted and once he left. Written and told under the lock, so that the last
    // object it is told is the newest one, whichever thread retains it.
    private Object wrapper;
    private final Object wrapperLock = new Object();

    /**
     * Unlike an entity's, a player's wrapper is not given to the game object: the game builds a new
     * one at a respawn and restores nothing of Eris's onto it. The bridge keeps it and hands each
     * new object to it, so that {@code getHandle()} is right off the server thread too.
     */
    @Override
    public void retainWrapper(Object held) {
        synchronized (wrapperLock) {
            wrapper = held;
            tell();
        }
    }

    @Override
    void refreshed(Entity player) {
        tell();
    }

    /** The player left: his wrapper keeps the object it has. */
    void letGoOfWrapper() {
        synchronized (wrapperLock) {
            wrapper = null;
        }
    }

    /** Reads the object under the lock: a refresh writes it before it asks for the lock. */
    private void tell() {
        synchronized (wrapperLock) {
            Entity player = lastSeen();
            if (player != null && wrapper instanceof RetainedWrapper retained) {
                retained.heldBy(player);
            }
        }
    }

    private volatile int lastLatency;

    @Override
    public int latency() {
        // Not live(): off the server thread it answers nothing for a dead player, who is removed
        // from the world after a second but stays connected.
        if (lastSeen() instanceof ServerPlayer player && player.connection != null) {
            lastLatency = player.connection.latency();
        }
        return lastLatency;
    }

    @Override
    public void respawn() {
        bridge.requireMainThread("player respawn");
        ServerPlayer player = server.getPlayerList().getPlayer(uuid());
        if (player != null) {
            bridge.playerHooks().respawn(player);
        }
    }

    /** Set once per server run: the first self-respawn names the plugin that asked for it. */
    private static final java.util.concurrent.atomic.AtomicBoolean REFRESH_ANNOUNCED =
            new java.util.concurrent.atomic.AtomicBoolean();

    @Override
    public void setProfileProperties(
            java.util.List<dev.brms.eris.bridge.ProfileProperty> properties) {
        setProfileProperties(properties, null);
    }

    @Override
    public void setProfileProperties(
            java.util.List<dev.brms.eris.bridge.ProfileProperty> properties, String origin) {
        bridge.requireMainThread("player profile");
        java.util.Objects.requireNonNull(properties, "properties");
        ServerPlayer player = current();
        if (player == null) {
            return;
        }
        // A new GameProfile with a new PropertyMap: the old objects may still sit in a packet the
        // network thread has not encoded yet (ADR-035, ruling 2).
        var old = player.getGameProfile();
        Runnable swap =
                () -> {
                    var replacement =
                            new com.mojang.authlib.GameProfile(old.getId(), old.getName());
                    for (dev.brms.eris.bridge.ProfileProperty p : properties) {
                        replacement
                                .getProperties()
                                .put(
                                        p.name(),
                                        p.signature().isPresent()
                                                ? new com.mojang.authlib.properties.Property(
                                                        p.name(), p.value(), p.signature().get())
                                                : new com.mojang.authlib.properties.Property(
                                                        p.name(), p.value()));
                    }
                    ((dev.brms.eris.mc1211.platform.mixin.PlayerAccess) player)
                            .eris$setGameProfile(replacement);
                };
        // Listed means the join added the player to the player list, right before it sends the
        // list entry (Paper's sentListPacket). Before that nobody has seen the profile.
        if (player.getServer() == null
                || !player.getServer().getPlayerList().getPlayers().contains(player)
                || player.connection == null) {
            swap.run();
            return;
        }
        // ADR-035 Amendment A: inside the player's own JOIN hook the client is still loading, so
        // the self part is only the tab remove and add, and no respawn or other level packet.
        if (dev.brms.eris.mc1211.platform.ErisJoinState.isJoining(player.getUUID())) {
            bridge.visibility().refreshProfile(player, swap, true);
            return;
        }
        bridge.visibility().refreshProfile(player, swap);
        refreshSelf(player, origin);
    }

    /** The one INFO line of the first refresh of a run; {@code origin} null prints "unknown". */
    static String refreshNotice(String origin, String playerName) {
        return "Plugin "
                + (origin == null ? "unknown" : origin)
                + " changed the profile of "
                + playerName
                + ": the player is sent the respawn packet vanilla sends after a death"
                + " (keep all data), without a respawn, clone or dimension event."
                + " This notice is logged once per run.";
    }

    /** Paper's {@code CraftPlayer#refreshPlayer}, in its order (ADR-035, ruling 3e). */
    private void refreshSelf(ServerPlayer player, String origin) {
        if (REFRESH_ANNOUNCED.compareAndSet(false, true)) {
            bridge.logInfo(refreshNotice(origin, name));
        }
        ServerLevel level = player.serverLevel();
        var connection = player.connection;
        connection.send(
                new net.minecraft.network.protocol.game.ClientboundRespawnPacket(
                        player.createCommonSpawnInfo(level),
                        net.minecraft.network.protocol.game.ClientboundRespawnPacket
                                .KEEP_ALL_DATA));
        player.onUpdateAbilities();
        // The vanilla teleport standing in for Paper's internalTeleport, inside Eris's exempt
        // window so no plugin teleport event or veto sees it (ADR-035, ruling 3e).
        dev.brms.eris.mc1211.platform.MoveSupport.resync(player);
        sendPermissionLevel(player);
        server.getPlayerList().sendLevelInfo(player, level);
        sendAllPlayerInfoAsPaper(player, level);
        connection.send(
                new net.minecraft.network.protocol.game.ClientboundSetExperiencePacket(
                        player.experienceProgress, player.totalExperience, player.experienceLevel));
        for (var effect : player.getActiveEffects()) {
            connection.send(
                    new net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket(
                            player.getId(), effect, false));
        }
    }

    /**
     * Paper's refresh sends only the operator level entity event, not the command tree that {@code
     * PlayerList#sendPlayerPermissionLevel} adds: the connection keeps its tree over a respawn.
     */
    private void sendPermissionLevel(ServerPlayer player) {
        int level = server.getProfilePermissions(player.getGameProfile());
        player.connection.send(
                new net.minecraft.network.protocol.game.ClientboundEntityEventPacket(
                        player, (byte) (24 + Math.max(0, Math.min(4, level)))));
    }

    /**
     * Paper's {@code PlayerList#sendAllPlayerInfo}, which sends more than the game's. The health
     * goes out here, so the game's {@code resetSentInfo} (a second one next tick) is not called.
     * Paper's health scale is not implemented by Eris, so the values are the real ones.
     */
    private static void sendAllPlayerInfoAsPaper(ServerPlayer player, ServerLevel level) {
        var connection = player.connection;
        player.inventoryMenu.sendAllDataToRemote();
        connection.send(
                new net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket(
                        player.getId(), player.getAttributes().getSyncableAttributes()));
        var food = player.getFoodData();
        connection.send(
                new net.minecraft.network.protocol.game.ClientboundSetHealthPacket(
                        player.getHealth(), food.getFoodLevel(), food.getSaturationLevel()));
        var values =
                new java.util.ArrayList<
                        net.minecraft.network.syncher.SynchedEntityData.DataValue<?>>();
        for (var item :
                ((dev.brms.eris.mc1211.platform.mixin.SynchedEntityDataAccess)
                                player.getEntityData())
                        .eris$itemsById()) {
            values.add(item.value());
        }
        connection.send(
                new net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket(
                        player.getId(), values));
        connection.send(new ClientboundSetCarriedItemPacket(player.getInventory().selected));
        var rules = level.getGameRules();
        connection.send(
                new net.minecraft.network.protocol.game.ClientboundEntityEventPacket(
                        player,
                        (byte) (rules.getBoolean(GameRules.RULE_REDUCEDDEBUGINFO) ? 22 : 23)));
        connection.send(
                new net.minecraft.network.protocol.game.ClientboundGameEventPacket(
                        net.minecraft.network.protocol.game.ClientboundGameEventPacket
                                .IMMEDIATE_RESPAWN,
                        rules.getBoolean(GameRules.RULE_DO_IMMEDIATE_RESPAWN) ? 1.0F : 0.0F));
    }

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
    public dev.brms.eris.bridge.SenderKind kind() {
        return dev.brms.eris.bridge.SenderKind.PLAYER;
    }

    @Override
    public net.minecraft.commands.CommandSourceStack commandSource() {
        ServerPlayer player = current();
        if (player == null) {
            throw new IllegalArgumentException("Unsupported sender: " + name + " is not online");
        }
        return player.createCommandSourceStack();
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
        return kindOf(player.gameMode.getGameModeForPlayer());
    }

    private static GameModeKind kindOf(GameType type) {
        return switch (type) {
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
            PlayerStateMixinSupport.GameModes hook = PlayerStateMixinSupport.gameModes();
            if (hook != null) {
                PlayerStateMixinSupport.gameModeCause(hook, player, GameModeChange.Cause.PLUGIN);
            }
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
            // A respawned player is added to the level before the game lists it in place of the
            // dead one. Disconnecting it now would leave a ghost: the game lists it afterwards.
            ServerPlayer listed = server.getPlayerList().getPlayer(uuid());
            if (listed != null && listed != player) {
                server.tell(
                        new net.minecraft.server.TickTask(
                                server.getTickCount(), () -> kick(legacyReason)));
                return;
            }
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

    @Override
    public void openBook(ItemSnapshot book) {
        bridge.requireMainThread("player open book");
        ServerPlayer player = current();
        if (player == null || player.connection == null) {
            return;
        }
        // Built before anything is sent, so that a bad book leaves the client untouched.
        ItemStack stack = writtenBook(book);
        Inventory items = player.getInventory();
        InventoryMenu menu = player.inventoryMenu;
        OptionalInt slot = menu.findSlot(items, items.selected);
        if (slot.isEmpty()) {
            return;
        }
        // Packets only (ADR-022 Amendment H): no inventory slot is written and the menu's state
        // id is not advanced. The book is not resolved, as on Paper by default.
        player.connection.send(
                new ClientboundContainerSetSlotPacket(
                        InventoryMenu.CONTAINER_ID, menu.getStateId(), slot.getAsInt(), stack));
        player.connection.send(new ClientboundOpenBookPacket(InteractionHand.MAIN_HAND));
        player.connection.send(
                new ClientboundContainerSetSlotPacket(
                        InventoryMenu.CONTAINER_ID,
                        menu.getStateId(),
                        slot.getAsInt(),
                        items.getSelected()));
    }

    private ItemStack writtenBook(ItemSnapshot book) {
        ItemStack stack;
        try {
            stack = bridge.itemCodec().toStack(book);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            // A malformed key, or a mod's codec, can throw something else.
            throw new IllegalArgumentException("The book could not be decoded: " + book, e);
        }
        if (!stack.is(Items.WRITTEN_BOOK)) {
            throw new IllegalArgumentException("Not a minecraft:written_book: " + book);
        }
        return stack;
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
    private McInventory ownGrid;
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
    public Optional<InventoryBridge> craftingGrid() {
        bridge.requireMainThread("player crafting grid");
        McInventory view = ownGrid;
        if (view == null) {
            view = ownGrid = McInventory.ofOwnGrid(bridge, this);
        }
        return Optional.of(view);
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
        InventoryBridge view = ErisInventoryHooks.horseView(bridge, menu);
        if (view == null) {
            view = ErisInventoryHooks.playerView(bridge, menu);
        }
        if (view == null) {
            view = ErisInventoryHooks.stationView(bridge, menu, type);
        }
        if (view == null) {
            for (var slot : menu.slots) {
                if (!(slot.container instanceof net.minecraft.world.entity.player.Inventory)) {
                    view = McInventory.wrap(bridge, slot.container, type);
                    break;
                }
            }
        }
        // A null key means the player's own screen (OpenView): a menu of a mod that has neither a
        // registered type nor a container must not read as that.
        return new OpenView(
                Optional.ofNullable(view),
                openTitle,
                view == null && type == null ? "eris:unnamed" : type);
    }

    @Override
    public boolean open(InventoryBridge container, String legacyTitle) {
        bridge.requireMainThread("player open inventory");
        ServerPlayer player = current();
        if (player == null || !player.isAlive() || !(container instanceof McInventory inventory)) {
            return false;
        }
        // A plain menu over a horse's slots would outlive a replaced container (ADR-057).
        if (inventory.isHorseInventory()) {
            return false;
        }
        // The game keeps a mob's carried container valid for ever: a window over it would outlive
        // the mob and give out items that are saved with the mob too (ADR-071 "Mob data").
        if (inventory.isCarriedInventory()) {
            return false;
        }
        net.minecraft.world.Container game = inventory.container();
        // Your own inventory as the top of a menu would show every slot twice, and a shift click
        // would merge a stack with itself (ADR-020).
        if (game == player.getInventory()) {
            return false;
        }
        // A menu over a removed entity would only close again.
        if (game == null || game instanceof RemovedContainer) {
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
    public int experienceCooldown() {
        return handle() instanceof ServerPlayer player ? player.takeXpDelay : 0;
    }

    @Override
    public void setExperienceCooldown(int ticks) {
        bridge.requireMainThread("player experience cooldown");
        if (!(writable() instanceof ServerPlayer player)) {
            return;
        }
        int wanted = bridge.experienceHooks().pluginCooldown(player, Math.max(0, ticks));
        // Looked up again: the handler may have respawned or removed the player.
        if (writable() instanceof ServerPlayer live) {
            live.takeXpDelay = wanted;
        }
    }

    @Override
    public void closeInventory() {
        closeInventory(InventoryClose.Reason.PLUGIN);
    }

    @Override
    public void closeInventory(InventoryClose.Reason reason) {
        bridge.requireMainThread("player close inventory");
        ServerPlayer player = current();
        if (player == null) {
            return;
        }
        // The binding's close at a teleport: only a window, see the hooks.
        if (reason == InventoryClose.Reason.TELEPORT) {
            bridge.inventoryHooksImpl().closeForTeleport(player);
            return;
        }
        InventoryMixinSupport.closeAs(
                player,
                reason == null ? InventoryClose.Reason.PLUGIN : reason,
                player::closeContainer);
    }

    @Override
    public void updateInventory() {
        bridge.requireMainThread("player update inventory");
        ServerPlayer player = current();
        if (player != null) {
            player.containerMenu.sendAllDataToRemote();
        }
    }

    // --- Presentation and body state (ADR-022) ------------------------------------------------

    @Override
    public void sendTitle(
            String legacyTitle, String legacySubtitle, int fadeIn, int stay, int fadeOut) {
        bridge.requireMainThread("player title");
        ServerPlayer player = current();
        if (player == null || player.connection == null) {
            return;
        }
        player.connection.send(
                new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(
                        fadeIn, stay, fadeOut));
        if (legacySubtitle != null) {
            player.connection.send(
                    new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(
                            Texts.legacy(legacySubtitle)));
        }
        if (legacyTitle != null) {
            player.connection.send(
                    new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(
                            Texts.legacy(legacyTitle)));
        }
    }

    @Override
    public void clearTitle(boolean reset) {
        bridge.requireMainThread("player title");
        ServerPlayer player = current();
        if (player != null && player.connection != null) {
            player.connection.send(
                    new net.minecraft.network.protocol.game.ClientboundClearTitlesPacket(reset));
        }
    }

    @Override
    public void sendHealthUpdate(double health, int foodLevel, float saturation) {
        bridge.requireMainThread("player health update");
        ServerPlayer player = current();
        if (player == null || player.connection == null) {
            return;
        }
        // Sent as given: no clamping, no validation, and no server-side state is touched.
        player.connection.send(
                new net.minecraft.network.protocol.game.ClientboundSetHealthPacket(
                        (float) health, foodLevel, saturation));
    }

    private static final RateLimitedFailures PLUGIN_MESSAGE_FAILURES = new RateLimitedFailures();

    @Override
    public boolean sendPluginMessage(String channel, byte[] data) {
        // Any thread (ADR-037): the gate reads immutable snapshots and the connection's own send
        // hops to the network thread. A failure never reaches the plugin as an exception.
        try {
            return dev.brms.eris.mc1211.platform.messaging.PluginChannels.send(
                    current(), channel, data);
        } catch (RuntimeException failure) {
            PLUGIN_MESSAGE_FAILURES.report(bridge, "plugin message", failure);
            return false;
        }
    }

    @Override
    public java.util.Set<String> pluginChannels() {
        ServerPlayer player = current();
        return player == null || player.connection == null
                ? java.util.Set.of()
                : dev.brms.eris.mc1211.platform.messaging.PluginChannels.clientChannels(
                        player.connection.getConnection());
    }

    @Override
    public void sendBlockChange(String worldKey, int x, int y, int z, String state) {
        if (!bridge.server().isSameThread()) {
            bridge.server().execute(() -> sendBlockChange(worldKey, x, y, z, state));
            return;
        }
        ServerPlayer player = current();
        var parsed = bridge.mcBlocks().state(state);
        if (player == null
                || player.connection == null
                || parsed.isEmpty()
                || !player.serverLevel().dimension().location().toString().equals(worldKey)) {
            return;
        }
        player.connection.send(
                new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(
                        new net.minecraft.core.BlockPos(x, y, z), parsed.get()));
    }

    @Override
    public void sendActionBar(String componentJson) {
        send(
                "player action bar",
                () ->
                        new net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket(
                                Texts.json(componentJson, server.registryAccess())));
    }

    @Override
    public void setTitleTimes(int fadeIn, int stay, int fadeOut) {
        send(
                "player title",
                () ->
                        new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(
                                fadeIn, stay, fadeOut));
    }

    @Override
    public void sendTitleComponent(String componentJson) {
        send(
                "player title",
                () ->
                        new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(
                                Texts.json(componentJson, server.registryAccess())));
    }

    @Override
    public void sendSubtitleComponent(String componentJson) {
        send(
                "player title",
                () ->
                        new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(
                                Texts.json(componentJson, server.registryAccess())));
    }

    /** One packet to this player, built only when there is a connection to send it to. */
    private void send(
            String operation,
            java.util.function.Supplier<net.minecraft.network.protocol.Packet<?>> packet) {
        bridge.requireMainThread(operation);
        ServerPlayer player = current();
        if (player != null && player.connection != null) {
            player.connection.send(packet.get());
        }
    }

    @Override
    public void playSound(
            LocationRecord at,
            String soundKey,
            String category,
            float volume,
            float pitch,
            long seed) {
        bridge.requireMainThread("player sound");
        ServerPlayer player = current();
        var sound = Sounds.holder(soundKey);
        if (player == null || player.connection == null || sound == null) {
            return;
        }
        player.connection.send(
                new net.minecraft.network.protocol.game.ClientboundSoundPacket(
                        sound,
                        net.minecraft.sounds.SoundSource.valueOf(category),
                        at.x(),
                        at.y(),
                        at.z(),
                        volume,
                        pitch,
                        seed));
    }

    @Override
    public void playSound(
            dev.brms.eris.bridge.EntityBridge emitter,
            String soundKey,
            String category,
            float volume,
            float pitch,
            long seed) {
        bridge.requireMainThread("player sound");
        ServerPlayer player = current();
        var sound = Sounds.holder(soundKey);
        Entity entity = emitter instanceof McEntity wrapper ? wrapper.live() : null;
        if (player == null || player.connection == null || sound == null || entity == null) {
            return;
        }
        player.connection.send(
                new net.minecraft.network.protocol.game.ClientboundSoundEntityPacket(
                        sound,
                        net.minecraft.sounds.SoundSource.valueOf(category),
                        entity,
                        volume,
                        pitch,
                        seed));
    }

    @Override
    public void stopSound(String soundKey, String category) {
        bridge.requireMainThread("player sound");
        ServerPlayer player = current();
        net.minecraft.resources.ResourceLocation id =
                soundKey == null
                        ? null
                        : net.minecraft.resources.ResourceLocation.tryParse(soundKey);
        // A key that does not parse names no sound: it must not stop every sound.
        if (player == null || player.connection == null || (soundKey != null && id == null)) {
            return;
        }
        player.connection.send(
                new net.minecraft.network.protocol.game.ClientboundStopSoundPacket(
                        id,
                        category == null
                                ? null
                                : net.minecraft.sounds.SoundSource.valueOf(category)));
    }

    @Override
    public void setTabListComponents(String headerJson, String footerJson) {
        bridge.requireMainThread("player tab list");
        ServerPlayer player = current();
        // Null during PlayerLoginEvent. NeoForge's method would store the texts, fail to send them
        // and then send nothing for the same texts later, so it is not called at all.
        if (player != null && player.connection != null) {
            player.setTabListHeaderFooter(tabText(headerJson), tabText(footerJson));
        }
    }

    private net.minecraft.network.chat.Component tabText(String componentJson) {
        return componentJson == null
                ? net.minecraft.network.chat.Component.empty()
                : Texts.json(componentJson, server.registryAccess());
    }

    private String tabName;

    @Override
    public Optional<String> tabListName() {
        return Optional.ofNullable(tabName);
    }

    @Override
    public void setTabListName(String legacyName) {
        bridge.requireMainThread("player tab list");
        ServerPlayer player = current();
        if (player != null) {
            tabName = legacyName;
            bridge.clientStates()
                    .setTabName(player, legacyName == null ? null : Texts.legacy(legacyName));
        }
    }

    @Override
    public float walkSpeed() {
        ServerPlayer player = current();
        return player == null ? 0.2f : player.getAbilities().getWalkingSpeed() * 2f;
    }

    @Override
    public void setWalkSpeed(float speed) {
        bridge.requireMainThread("player walk speed");
        ServerPlayer player = current();
        if (player != null) {
            // As CraftPlayer#setWalkSpeed (build 133): the ability and the movement attribute.
            player.getAbilities().setWalkingSpeed(speed / 2f);
            sendAbilities(player);
            var attribute =
                    player.getAttribute(
                            net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            if (attribute != null) {
                attribute.setBaseValue(player.getAbilities().getWalkingSpeed());
            }
        }
    }

    @Override
    public float flySpeed() {
        ServerPlayer player = current();
        return player == null ? 0.1f : player.getAbilities().getFlyingSpeed() * 2f;
    }

    @Override
    public void setFlySpeed(float speed) {
        bridge.requireMainThread("player fly speed");
        ServerPlayer player = current();
        if (player != null) {
            player.getAbilities().setFlyingSpeed(speed / 2f);
            sendAbilities(player);
        }
    }

    @Override
    public void spawnParticles(ParticleBurst burst) {
        bridge.requireMainThread("player particle spawn");
        ParticleOptions options = McParticles.options(bridge, burst);
        ServerPlayer player = current();
        if (options == null || player == null || player.connection == null) {
            return;
        }
        // To this player only, whatever the distance (ADR-066).
        player.connection.send(
                new ClientboundLevelParticlesPacket(
                        options,
                        burst.force(),
                        burst.position().x(),
                        burst.position().y(),
                        burst.position().z(),
                        (float) burst.offset().x(),
                        (float) burst.offset().y(),
                        (float) burst.offset().z(),
                        (float) burst.extra(),
                        burst.count()));
    }

    private static void sendExperience(ServerPlayer player) {
        if (player.connection != null) {
            player.connection.send(
                    new net.minecraft.network.protocol.game.ClientboundSetExperiencePacket(
                            player.experienceProgress,
                            player.totalExperience,
                            player.experienceLevel));
        }
    }

    @Override
    public float exp() {
        ServerPlayer player = current();
        return player == null ? 0 : player.experienceProgress;
    }

    @Override
    public void setExp(float progress) {
        bridge.requireMainThread("player experience");
        ServerPlayer player = current();
        if (player != null) {
            player.experienceProgress = progress;
            sendExperience(player);
        }
    }

    @Override
    public int level() {
        ServerPlayer player = current();
        return player == null ? 0 : player.experienceLevel;
    }

    @Override
    public void setLevel(int level) {
        bridge.requireMainThread("player experience");
        ServerPlayer player = current();
        if (player != null) {
            player.experienceLevel = level;
            sendExperience(player);
        }
    }

    @Override
    public int totalExperience() {
        ServerPlayer player = current();
        return player == null ? 0 : player.totalExperience;
    }

    @Override
    public void setTotalExperience(int points) {
        bridge.requireMainThread("player experience");
        ServerPlayer player = current();
        if (player != null) {
            player.totalExperience = points;
            sendExperience(player);
        }
    }

    @Override
    public void giveExperience(int points) {
        bridge.requireMainThread("player experience");
        ServerPlayer player = current();
        if (player != null) {
            // ServerPlayer resets the last sent value, so the game sends the packet itself.
            player.giveExperiencePoints(points);
        }
    }

    /** {@code ExperienceOrb#repairPlayerItems} for one item, without its recursion (ADR-055). */
    @Override
    public int applyMending(int points) {
        bridge.requireMainThread("player experience");
        ServerPlayer player = current();
        if (player == null || points <= 0) {
            return points;
        }
        var picked =
                net.minecraft.world.item.enchantment.EnchantmentHelper.getRandomItemWith(
                        net.minecraft.world.item.enchantment.EnchantmentEffectComponents
                                .REPAIR_WITH_XP,
                        player,
                        net.minecraft.world.item.ItemStack::isDamaged);
        if (picked.isEmpty()) {
            return points;
        }
        var stack = picked.get().itemStack();
        int possible =
                net.minecraft.world.item.enchantment.EnchantmentHelper
                        .modifyDurabilityToRepairFromXp(
                                player.serverLevel(),
                                stack,
                                (int) (points * stack.getXpRepairRatio()));
        int repaired = Math.min(possible, stack.getDamageValue());
        if (repaired <= 0) {
            return points;
        }
        return bridge.playerHooks()
                .experience()
                .mendFromPoints(player, picked.get(), points, possible, repaired);
    }

    @Override
    public void setExhaustion(float exhaustion) {
        bridge.requireMainThread("player exhaustion");
        ServerPlayer player = current();
        if (player != null) {
            player.getFoodData().setExhaustion(exhaustion);
        }
    }

    @Override
    public boolean canSee(PlayerBridge other) {
        return other.machine().isPresent() || bridge.visibility().canSee(uuid(), other.uuid());
    }

    @Override
    public void setCanSee(PlayerBridge other, boolean canSee) {
        bridge.requireMainThread("player visibility");
        ServerPlayer viewer = current();
        ServerPlayer target = other instanceof McPlayer mc ? mc.current() : null;
        if (viewer == null || target == null || viewer == target) {
            return;
        }
        if (canSee) {
            bridge.visibility().show(viewer, target);
        } else {
            bridge.visibility().hide(viewer, target);
        }
    }

    @Override
    public Optional<java.net.InetSocketAddress> address() {
        ServerPlayer player = current();
        if (player != null
                && player.connection != null
                && player.connection.getRemoteAddress() instanceof java.net.InetSocketAddress ip) {
            return Optional.of(ip);
        }
        return Optional.empty();
    }

    @Override
    public String locale() {
        ServerPlayer player = current();
        return player == null ? "en_us" : player.clientInformation().language();
    }

    @Override
    public void chat(String message) {
        bridge.requireMainThread("player chat");
        ServerPlayer player = current();
        if (player == null || message.isEmpty()) {
            return;
        }
        if (message.startsWith("/")) {
            // Not performPrefixedCommand: it drops a second slash, and Paper's handleCommand
            // runs "//wand" as the command "/wand".
            String command = message.substring(1);
            var commands = server.getCommands();
            commands.performCommand(
                    commands.getDispatcher().parse(command, player.createCommandSourceStack()),
                    command);
            return;
        }
        // The decorator chain carries NeoForge's ServerChatEvent, which the chat hook rides on.
        net.minecraft.network.chat.Component decorated =
                server.getChatDecorator()
                        .decorate(player, net.minecraft.network.chat.Component.literal(message));
        if (decorated == null) {
            return;
        }
        server.getPlayerList()
                .broadcastChatMessage(
                        net.minecraft.network.chat.PlayerChatMessage.system(message)
                                .withUnsignedContent(decorated),
                        player,
                        net.minecraft.network.chat.ChatType.bind(
                                net.minecraft.network.chat.ChatType.CHAT, player));
    }

    @Override
    public void updateCommands() {
        bridge.requireMainThread("player commands");
        ServerPlayer player = current();
        if (player != null) {
            server.getCommands().sendCommands(player);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static net.minecraft.stats.Stat<?> stat(String typeKey, String valueKey) {
        var typeId = net.minecraft.resources.ResourceLocation.tryParse(typeKey);
        var valueId = net.minecraft.resources.ResourceLocation.tryParse(valueKey);
        if (typeId == null || valueId == null) {
            return null;
        }
        var type = net.minecraft.core.registries.BuiltInRegistries.STAT_TYPE.getOptional(typeId);
        if (type.isEmpty()) {
            return null;
        }
        net.minecraft.stats.StatType raw = type.get();
        var value = raw.getRegistry().getOptional(valueId);
        return value.isEmpty() ? null : raw.get(value.get());
    }

    @Override
    public int statistic(String statTypeKey, String valueKey) {
        ServerPlayer player = current();
        net.minecraft.stats.Stat<?> stat = stat(statTypeKey, valueKey);
        return player == null || stat == null ? 0 : player.getStats().getValue(stat);
    }

    @Override
    public void setStatistic(String statTypeKey, String valueKey, int value) {
        bridge.requireMainThread("player statistic");
        ServerPlayer player = current();
        net.minecraft.stats.Stat<?> stat = stat(statTypeKey, valueKey);
        if (player != null && stat != null) {
            player.getStats().setValue(player, stat, value);
        }
    }

    @Override
    public void setClientTime(long dayTime, boolean fixed) {
        bridge.requireMainThread("player time");
        ServerPlayer player = current();
        if (player != null && player.connection != null) {
            bridge.clientStates().setTime(player, dayTime, fixed);
        }
    }

    @Override
    public void resetClientTime() {
        bridge.requireMainThread("player time");
        ServerPlayer player = current();
        if (player != null && player.connection != null) {
            bridge.clientStates().resetTime(player);
        }
    }

    @Override
    public void setClientWeather(boolean raining) {
        bridge.requireMainThread("player weather");
        ServerPlayer player = current();
        if (player != null && player.connection != null) {
            bridge.clientStates().setWeather(player, raining);
        }
    }

    @Override
    public void resetClientWeather() {
        bridge.requireMainThread("player weather");
        ServerPlayer player = current();
        if (player != null && player.connection != null) {
            bridge.clientStates().resetWeather(player);
        }
    }

    private volatile LocationRecord compass;

    @Override
    public void setCompassTarget(LocationRecord target) {
        bridge.requireMainThread("player compass");
        ServerPlayer player = current();
        if (player != null) {
            compass = target;
            if (player.connection != null) {
                player.connection.send(
                        new net.minecraft.network.protocol.game
                                .ClientboundSetDefaultSpawnPositionPacket(
                                BlockPos.containing(target.x(), target.y(), target.z()),
                                target.yaw()));
            }
        }
    }

    @Override
    public LocationRecord compassTarget() {
        LocationRecord target = compass;
        if (target != null) {
            return target;
        }
        ServerPlayer player = current();
        BlockPos spawn = player == null ? BlockPos.ZERO : player.serverLevel().getSharedSpawnPos();
        return new LocationRecord(
                player == null
                        ? "minecraft:overworld"
                        : player.level().dimension().location().toString(),
                spawn.getX(),
                spawn.getY(),
                spawn.getZ(),
                0,
                0);
    }

    @Override
    public void setRespawnPoint(LocationRecord at, boolean force) {
        bridge.requireMainThread("player respawn point");
        ServerPlayer player = current();
        if (player == null) {
            return;
        }
        if (at == null) {
            PlayerMomentMixinSupport.withCause(
                    player,
                    SpawnPointSet.Cause.PLUGIN,
                    () -> player.setRespawnPosition(null, null, 0f, false, false));
            return;
        }
        Optional<ServerLevel> level = bridge.levelOf(at.worldKey());
        if (level.isPresent()) {
            PlayerMomentMixinSupport.withCause(
                    player,
                    SpawnPointSet.Cause.PLUGIN,
                    () ->
                            player.setRespawnPosition(
                                    level.get().dimension(),
                                    BlockPos.containing(at.x(), at.y(), at.z()),
                                    at.yaw(),
                                    force,
                                    false));
        }
    }

    @Override
    public boolean openWorkstation(String menuTypeKey, String legacyTitle) {
        bridge.requireMainThread("player open workstation");
        ServerPlayer player = current();
        if (player == null || !player.isAlive()) {
            return false;
        }
        var provider = McMenus.workstation(menuTypeKey, Texts.legacy(legacyTitle));
        if (provider == null) {
            return false;
        }
        openTitle = legacyTitle;
        pendingTitle = legacyTitle;
        boolean opened;
        try {
            opened = player.openMenu(provider).isPresent();
        } finally {
            pendingTitle = null;
        }
        titledMenu = opened ? player.containerMenu : null;
        return opened;
    }

    // ADR-072, piece B1: what a player does. The actions are in McPlayerActions.

    @Override
    public boolean isSprinting() {
        ServerPlayer player = current();
        return player != null && player.isSprinting();
    }

    @Override
    public void setSprinting(boolean sprinting) {
        bridge.requireMainThread("player sprinting");
        ServerPlayer player = current();
        if (player != null) {
            player.setSprinting(sprinting);
        }
    }

    /**
     * Not in {@code McLivingEntity} yet: the item in use is piece A2's, which moves these two there
     * for every living entity.
     */
    @Override
    public Optional<dev.brms.eris.bridge.ItemUse> itemUse() {
        ServerPlayer player = current();
        if (player == null || !player.isUsingItem()) {
            return Optional.empty();
        }
        return Optional.of(
                new dev.brms.eris.bridge.ItemUse(
                        player.getUsedItemHand() == InteractionHand.OFF_HAND,
                        player.getTicksUsingItem(),
                        player.getUseItemRemainingTicks()));
    }

    @Override
    public boolean isBlocking() {
        ServerPlayer player = current();
        return player != null && player.isBlocking();
    }

    @Override
    public float attackStrength(float ticksAhead) {
        ServerPlayer player = current();
        return player == null ? 1 : player.getAttackStrengthScale(ticksAhead);
    }

    @Override
    public float attackPeriod() {
        ServerPlayer player = current();
        return player == null ? 5 : player.getCurrentItemAttackStrengthDelay();
    }

    @Override
    public void resetAttackStrength() {
        bridge.requireMainThread("player attack strength");
        ServerPlayer player = current();
        if (player != null) {
            player.resetAttackStrengthTicker();
        }
    }

    @Override
    public int itemCooldown(String itemKey) {
        bridge.requireMainThread("player item cooldown");
        ServerPlayer player = current();
        return player == null ? 0 : McPlayerActions.itemCooldown(player, itemKey);
    }

    @Override
    public void setItemCooldown(String itemKey, int ticks) {
        bridge.requireMainThread("player item cooldown");
        ServerPlayer player = current();
        if (player != null && player.connection != null) {
            McPlayerActions.setItemCooldown(player, itemKey, ticks);
        }
    }

    @Override
    public float exhaustion() {
        ServerPlayer player = current();
        return player == null ? 0 : player.getFoodData().getExhaustionLevel();
    }

    @Override
    public Optional<GameModeKind> previousGameMode() {
        ServerPlayer player = current();
        GameType previous = player == null ? null : player.gameMode.getPreviousGameModeForPlayer();
        return previous == null ? Optional.empty() : Optional.of(kindOf(previous));
    }

    @Override
    public Optional<LocationRecord> lastDeathPoint() {
        ServerPlayer player = current();
        if (player == null) {
            return Optional.empty();
        }
        return player.getLastDeathLocation()
                .map(at ->
                        new LocationRecord(
                                at.dimension().location().toString(),
                                at.pos().getX(),
                                at.pos().getY(),
                                at.pos().getZ(),
                                0,
                                0));
    }

    @Override
    public void setLastDeathPoint(LocationRecord place) {
        bridge.requireMainThread("player last death point");
        ServerPlayer player = current();
        if (player == null) {
            return;
        }
        if (place == null) {
            player.setLastDeathLocation(Optional.empty());
            return;
        }
        bridge.levelOf(place.worldKey())
                .ifPresent(level ->
                        player.setLastDeathLocation(
                                Optional.of(
                                        net.minecraft.core.GlobalPos.of(
                                                level.dimension(),
                                                BlockPos.containing(
                                                        place.x(), place.y(), place.z())))));
    }

    @Override
    public int sleepTicks() {
        ServerPlayer player = current();
        return player == null ? 0 : player.getSleepTimer();
    }

    @Override
    public Optional<dev.brms.eris.bridge.BlockCoord> bed() {
        ServerPlayer player = current();
        if (player == null) {
            return Optional.empty();
        }
        return player.getSleepingPos()
                .map(at -> new dev.brms.eris.bridge.BlockCoord(at.getX(), at.getY(), at.getZ()));
    }

    @Override
    public boolean sleepAt(int x, int y, int z, boolean force) {
        bridge.requireMainThread("player sleep");
        ServerPlayer player = current();
        return player != null
                && player.connection != null
                && McPlayerActions.sleepAt(player, new BlockPos(x, y, z), force);
    }

    @Override
    public void wakeUp(boolean setRespawnPoint) {
        bridge.requireMainThread("player wake up");
        ServerPlayer player = current();
        if (player != null && player.connection != null && player.isSleeping()) {
            player.stopSleepInBed(true, setRespawnPoint);
        }
    }

    @Override
    public Optional<dev.brms.eris.bridge.EntityBridge> fishingHook() {
        bridge.requireMainThread("player fishing hook");
        ServerPlayer player = current();
        return player == null || player.fishing == null || player.fishing.isRemoved()
                ? Optional.empty()
                : Optional.of(bridge.entity(player.fishing));
    }

    @Override
    public Optional<dev.brms.eris.bridge.EntityBridge> spectated() {
        bridge.requireMainThread("player spectator target");
        ServerPlayer player = current();
        return player == null || player.getCamera() == player
                ? Optional.empty()
                : Optional.of(bridge.entity(player.getCamera()));
    }

    @Override
    public void setSpectated(dev.brms.eris.bridge.EntityBridge entity) {
        bridge.requireMainThread("player spectator target");
        ServerPlayer player = current();
        if (player == null || player.connection == null || !player.isSpectator()) {
            return;
        }
        if (entity == null) {
            player.setCamera(null);
            return;
        }
        // A target that is gone changes nothing: it is not a request to stop spectating.
        Entity target = entity instanceof McEntity wrapper ? wrapper.live() : null;
        if (target != null && !target.isRemoved()) {
            player.setCamera(target);
        }
    }

    @Override
    public void giveLevels(int levels) {
        bridge.requireMainThread("player experience");
        ServerPlayer player = current();
        if (player != null) {
            player.giveExperienceLevels(levels);
        }
    }

    @Override
    public int experienceToNextLevel() {
        bridge.requireMainThread("player experience");
        ServerPlayer player = current();
        return player == null ? 0 : player.getXpNeededForNextLevel();
    }

    @Override
    public long idleMillis() {
        ServerPlayer player = current();
        return player == null
                ? 0
                : Math.max(0, net.minecraft.Util.getMillis() - player.getLastActionTime());
    }

    @Override
    public void resetIdle() {
        bridge.requireMainThread("player idle time");
        ServerPlayer player = current();
        if (player != null) {
            player.resetLastActionTime();
        }
    }

    @Override
    public boolean breakBlock(int x, int y, int z) {
        bridge.requireMainThread("player block break");
        ServerPlayer player = current();
        return player != null
                && player.connection != null
                && McPlayerActions.breakBlock(bridge, player, new BlockPos(x, y, z));
    }

    @Override
    public float digSpeed(int x, int y, int z) {
        bridge.requireMainThread("player dig speed");
        ServerPlayer player = current();
        return player == null ? 0 : McPlayerActions.digSpeed(player, new BlockPos(x, y, z));
    }

    @Override
    public boolean dropHeld(boolean all) {
        bridge.requireMainThread("player item drop");
        ServerPlayer player = current();
        return player != null && player.connection != null && McPlayerActions.dropHeld(player, all);
    }

    @Override
    public void lookAt(dev.brms.eris.bridge.Vec3d place, boolean fromEyes) {
        bridge.requireMainThread("player look");
        ServerPlayer player = current();
        // Vec3d holds finite values only.
        if (player == null || player.connection == null) {
            return;
        }
        player.lookAt(
                fromEyes
                        ? net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES
                        : net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.FEET,
                new net.minecraft.world.phys.Vec3(place.x(), place.y(), place.z()));
    }

    @Override
    public void saveData() {
        bridge.requireMainThread("player save");
        ServerPlayer player = current();
        // Only the object the player list holds: a stale one would write over newer files. After
        // the quit save the mount is already off and would not be written with the player again.
        if (player != null
                && server.getPlayerList().getPlayer(uuid()) == player
                && !McPlayerActions.saved(player)) {
            ((dev.brms.eris.mc1211.platform.mixin.PlayerListSaveInvoker) server.getPlayerList())
                    .eris$save(player);
        }
    }
}
