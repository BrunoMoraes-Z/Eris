// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CommandBridge;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.EntityHooks;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.OfflinePlayerDirectory;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.ProfileBridge;
import dev.brms.eris.bridge.ServerInfoBridge;
import dev.brms.eris.bridge.TickSource;
import dev.brms.eris.bridge.WorldDirectory;
import dev.brms.eris.bridge.WorldHooks;
import dev.brms.eris.meta.ErisVersion;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The {@link GameBridge} of Minecraft 1.21.1. Created when the server is about to start and only
 * when there are plugins to run; it registers NeoForge listeners in its constructor (the permission
 * service is shared and always installed) and removes them in {@link #close()}.
 *
 * <p>Player wrappers are cached by UUID in a map cleared when the player logs out. A duck interface
 * on {@code ServerPlayer} would need a Mixin and would still hold a stale object after {@code
 * PlayerList.respawn} replaces the {@code ServerPlayer}; the wrappers hold only the UUID and
 * resolve the live player on each call.
 */
public final class ErisGameBridge implements GameBridge {

    private final MinecraftServer server;
    private final Map<UUID, McPlayer> players = new ConcurrentHashMap<>();
    private final McConsole console;
    private final BrigadierCommands commands;
    private final ServerTicks ticks;
    private final ErisHooks hooks;
    private final ErisWorldHooks worldHooks;
    private final ErisEntityHooks entityHooks;
    private final McPermissions permissions;
    private final McOfflinePlayers offlinePlayers;
    private final McProfiles profiles;
    private final McServerInfo serverInfo;
    private final String minecraftVersion = SharedConstants.getCurrentVersion().getName();

    public ErisGameBridge(MinecraftServer server, System.Logger logger) {
        this.server = server;
        this.console = new McConsole(server);
        this.ticks = new ServerTicks(server);
        this.commands = new BrigadierCommands(server, this::sender);
        this.hooks = new ErisHooks(this, logger);
        this.worldHooks = new ErisWorldHooks(logger);
        this.entityHooks = new ErisEntityHooks(logger);
        this.permissions = PermissionService.of(server, logger);
        permissions.setAsyncOps(true);
        this.offlinePlayers = new McOfflinePlayers(server, permissions, () -> this);
        this.profiles = new McProfiles(server, offlinePlayers);
        this.serverInfo = new McServerInfo(server, permissions);
    }

    /** Removes every NeoForge listener this bridge registered. */
    public void close() {
        hooks.close();
        commands.close();
        ticks.close();
        serverInfo.close();
        // The permission service outlives the plugins; only the op refresh stops.
        permissions.setAsyncOps(false);
        players.clear();
    }

    McPlayer wrap(ServerPlayer player) {
        return players.computeIfAbsent(
                player.getUUID(), id -> new McPlayer(server, player, permissions));
    }

    void forget(ServerPlayer player) {
        players.remove(player.getUUID());
    }

    /** The bridge sender for a command source: the player, the console or the source itself. */
    CommandSenderBridge sender(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer player) {
            return wrap(player);
        }
        return source.source == server ? console : new McSender(source);
    }

    @Override
    public String serverName() {
        return "Eris";
    }

    @Override
    public String minecraftVersion() {
        return minecraftVersion;
    }

    @Override
    public String serverVersion() {
        return ErisVersion.current().value();
    }

    @Override
    public List<PlayerBridge> onlinePlayers() {
        List<ServerPlayer> online = server.getPlayerList().getPlayers();
        List<PlayerBridge> result = new ArrayList<>(online.size());
        for (ServerPlayer player : online) {
            result.add(wrap(player));
        }
        return result;
    }

    @Override
    public Optional<PlayerBridge> player(UUID uuid) {
        ServerPlayer player = server.getPlayerList().getPlayer(uuid);
        return player == null ? Optional.empty() : Optional.of(wrap(player));
    }

    @Override
    public CommandSenderBridge console() {
        return console;
    }

    @Override
    public CommandBridge commands() {
        return commands;
    }

    @Override
    public TickSource ticks() {
        return ticks;
    }

    @Override
    public PlayerHooks hooks() {
        return hooks;
    }

    @Override
    public WorldDirectory worlds() {
        throw M2Pending.of("GameBridge.worlds");
    }

    @Override
    public WorldHooks worldHooks() {
        return worldHooks;
    }

    @Override
    public EntityHooks entityHooks() {
        return entityHooks;
    }

    @Override
    public PermissionsBridge permissions() {
        return permissions;
    }

    @Override
    public OfflinePlayerDirectory offlinePlayers() {
        return offlinePlayers;
    }

    @Override
    public ProfileBridge profiles() {
        return profiles;
    }

    @Override
    public ServerInfoBridge serverInfo() {
        return serverInfo;
    }
}
