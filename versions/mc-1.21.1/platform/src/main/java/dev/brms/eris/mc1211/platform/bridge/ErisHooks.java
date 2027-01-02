// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerChangedWorld;
import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.PlayerCommand;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.PlayerJoin;
import dev.brms.eris.bridge.PlayerKick;
import dev.brms.eris.bridge.PlayerLogin;
import dev.brms.eris.bridge.PlayerMove;
import dev.brms.eris.bridge.PlayerPreLogin;
import dev.brms.eris.bridge.PlayerQuit;
import dev.brms.eris.bridge.PlayerRespawn;
import dev.brms.eris.bridge.PlayerSpawnLocation;
import dev.brms.eris.bridge.RespawnCause;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Suggestions;
import dev.brms.eris.mc1211.platform.CommandMixinSupport;
import dev.brms.eris.mc1211.platform.ErisJoinState;
import dev.brms.eris.mc1211.platform.LifeNotes;
import dev.brms.eris.mc1211.platform.MoveSupport;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import dev.brms.eris.mc1211.platform.RespawnChanges;
import dev.brms.eris.mc1211.platform.SignMixinSupport;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;

/**
 * Fires the player hooks from the NeoForge events (ADR-008). Every listener starts with the {@code
 * hasSubscribers()} gate, so an event nobody subscribed to costs one volatile read and allocates
 * nothing.
 *
 * <ul>
 *   <li>join: {@code PlayerLoggedInEvent}, fired by {@code PlayerList.placeNewPlayer} on the main
 *       thread after the player is in the world; while a plugin subscribes it also delivers the
 *       join line the Mixin held back, after the hook ran (ADR-034);
 *   <li>quit: {@code PlayerLoggedOutEvent}, fired by {@code PlayerList.remove} before the player
 *       leaves the list, so the quit hook still sees the player online; it delivers the held quit
 *       line to the players that stay (ADR-034);
 *   <li>chat: {@code ServerChatEvent} at {@link #CHAT_PRIORITY}, skipped when a mod cancelled it.
 *       {@code ServerGamePacketListenerImpl.handleChat} reaches the event through {@code
 *       server.execute}, so it fires on the main thread (verified in 21.1.268).
 * </ul>
 */
final class ErisHooks implements PlayerHooks {

    /**
     * Mods that decorate or filter chat run at NORMAL; plugins see the result. MONITOR-style
     * observers of the final message run later still.
     */
    static final EventPriority CHAT_PRIORITY = EventPriority.LOW;

    /** Threads of the pre-login hook; a login is mostly waiting for a database or a web call. */
    private static final int LOGIN_THREADS = 8;

    /**
     * Logins waiting for a free pre-login thread. When it is full, {@code LoginFlow#preLogin} gets
     * a rejection and the login continues without the plugin hooks (fail open; the game's own ban
     * and whitelist checks still run).
     */
    private static final int LOGIN_QUEUE = 256;

    private final Consumer<PlayerEvent.PlayerLoggedInEvent> joinListener = this::onJoin;
    private final Consumer<PlayerEvent.PlayerLoggedOutEvent> quitListener = this::onQuit;
    private final Consumer<ServerChatEvent> chatListener = this::onChat;
    private final Consumer<PlayerEvent.PlayerChangedDimensionEvent> changedListener =
            this::onChangedDimension;
    private final Consumer<PlayerRespawnPositionEvent> respawnPositionListener =
            this::onRespawnPosition;
    private final Consumer<PlayerEvent.PlayerRespawnEvent> respawnedListener = this::onRespawned;
    private final Consumer<PlayerEvent.PlayerRespawnEvent> restoreListener = this::onRestore;
    private final Consumer<ServerPlayer> placedListener = this::onPlaced;
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private final System.Logger logger;
    private final ErisGameBridge bridge;
    private final SimpleHookPoint<PlayerMove> move;
    private final ActivatingHookPoint<PlayerMove> moveActive;
    private final SimpleHookPoint<PlayerJoin> join;
    private final ActivatingHookPoint<PlayerJoin> joinActive;
    private final SimpleHookPoint<PlayerQuit> quit;
    private final ActivatingHookPoint<PlayerQuit> quitActive;
    private final SimpleHookPoint<PlayerChat> chat;
    private final SimpleHookPoint<PlayerChangedWorld> changedWorld;
    private final SimpleHookPoint<PlayerRespawn> respawn;
    private final SimpleHookPoint<PlayerPreLogin> preLogin;
    private final SimpleHookPoint<PlayerLogin> login;
    private final SimpleHookPoint<PlayerKick> kick;
    private final SimpleHookPoint<PlayerCommand> command;
    private final ActivatingHookPoint<PlayerCommand> commandActive;
    private final TypedCommands typedCommands;
    private final SignCommands signCommands;
    private final ErisLoginPlace loginPlace;
    private final ErisClientPacketHooks clientPackets;
    private final ErisCommandListHooks commandList;
    private final ErisInputHooks input;
    private final ErisExperienceHooks experience;
    private final ErisPlayerItemHooks items;
    private final ErisPlayerMomentHooks moments;
    // Server thread only: the player a plugin's respawn is replacing right now.
    private ServerPlayer pluginRespawn;
    private final Object loginPoolLock = new Object();
    private ThreadPoolExecutor loginPool;

    @Override
    public HookPoint<dev.brms.eris.bridge.PlayerRespawned> respawned() {
        return bridge.entityLife().respawned();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.PlayerTrack> track() {
        return bridge.entityLife().track();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.PlayerUntrack> untrack() {
        return bridge.entityLife().untrack();
    }

    ErisHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.move = new SimpleHookPoint<>("player.move", logger);
        this.moveActive = new ActivatingHookPoint<>(move, this::syncMove);
        this.join = new SimpleHookPoint<>("player.join", logger);
        this.joinActive = new ActivatingHookPoint<>(join, LoginFlow::syncLines);
        this.quit = new SimpleHookPoint<>("player.quit", logger);
        this.quitActive = new ActivatingHookPoint<>(quit, LoginFlow::syncLines);
        this.chat = new SimpleHookPoint<>("player.chat", logger);
        this.changedWorld = new SimpleHookPoint<>("player.changedWorld", logger);
        this.respawn = new SimpleHookPoint<>("player.respawn", logger);
        this.preLogin = new SimpleHookPoint<>("player.preLogin", logger);
        this.login = new SimpleHookPoint<>("player.login", logger);
        this.kick = new SimpleHookPoint<>("player.kick", logger);
        this.command = new SimpleHookPoint<>("player.command", logger);
        this.commandActive = new ActivatingHookPoint<>(command, this::syncCommand);
        this.typedCommands = new TypedCommands(bridge, command, logger);
        this.signCommands = new SignCommands(bridge, command, logger);
        this.loginPlace = new ErisLoginPlace(bridge, logger);
        this.clientPackets = new ErisClientPacketHooks(bridge, logger);
        this.commandList = new ErisCommandListHooks(bridge, logger);
        this.input = new ErisInputHooks(bridge, logger);
        this.experience = new ErisExperienceHooks(bridge, logger);
        this.items = new ErisPlayerItemHooks(bridge);
        this.moments = new ErisPlayerMomentHooks(bridge, logger);
        NeoForge.EVENT_BUS.addListener(joinListener);
        NeoForge.EVENT_BUS.addListener(quitListener);
        NeoForge.EVENT_BUS.addListener(CHAT_PRIORITY, true, ServerChatEvent.class, chatListener);
        NeoForge.EVENT_BUS.addListener(changedListener);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOW,
                false,
                PlayerRespawnPositionEvent.class,
                respawnPositionListener);
        NeoForge.EVENT_BUS.addListener(respawnedListener);
        PlayerMomentMixinSupport.addPlacedListener(placedListener);
        // After the mods restored theirs, and before PlayerPostRespawnEvent, also at LOWEST.
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, false, PlayerEvent.PlayerRespawnEvent.class, restoreListener);
        LoginFlow.install(this);
    }

    ErisGameBridge bridge() {
        return bridge;
    }

    SimpleHookPoint<PlayerPreLogin> preLoginHook() {
        return preLogin;
    }

    SimpleHookPoint<PlayerLogin> loginHook() {
        return login;
    }

    SimpleHookPoint<PlayerKick> kickHook() {
        return kick;
    }

    SimpleHookPoint<PlayerJoin> joinHook() {
        return join;
    }

    SimpleHookPoint<PlayerQuit> quitHook() {
        return quit;
    }

    void log(System.Logger.Level level, String message, Throwable thrown) {
        if (thrown == null) {
            logger.log(level, message);
        } else {
            logger.log(level, message, thrown);
        }
    }

    /**
     * The threads the pre-login hook runs on: created on first use (a server whose plugins never
     * subscribe never starts one), daemon, and left to time out when no login is in flight. The
     * game's authenticator threads and the network threads never wait on it.
     */
    ThreadPoolExecutor loginExecutor() {
        synchronized (loginPoolLock) {
            if (loginPool == null) {
                AtomicInteger ids = new AtomicInteger();
                ThreadPoolExecutor pool =
                        new ThreadPoolExecutor(
                                LOGIN_THREADS,
                                LOGIN_THREADS,
                                30,
                                TimeUnit.SECONDS,
                                new LinkedBlockingQueue<>(LOGIN_QUEUE),
                                task -> {
                                    Thread thread =
                                            new Thread(
                                                    task,
                                                    "Eris pre-login #" + ids.incrementAndGet());
                                    thread.setDaemon(true);
                                    return thread;
                                });
                pool.allowCoreThreadTimeOut(true);
                loginPool = pool;
            }
            return loginPool;
        }
    }

    @Override
    public HookPoint<PlayerJoin> join() {
        return joinActive;
    }

    @Override
    public HookPoint<PlayerQuit> quit() {
        return quitActive;
    }

    @Override
    public HookPoint<PlayerChat> chat() {
        return chat;
    }

    @Override
    public HookPoint<PlayerChangedWorld> changedWorld() {
        return changedWorld;
    }

    @Override
    public HookPoint<PlayerRespawn> respawn() {
        return respawn;
    }

    @Override
    public HookPoint<PlayerSpawnLocation> spawnLocation() {
        return loginPlace.spawnLocation();
    }

    /** {@code PlayerBridge#respawn} (ADR-067). Server thread; {@code player} may be stale. */
    void respawn(ServerPlayer player) {
        PlayerList list = bridge.server().getPlayerList();
        LifeNotes notes = (LifeNotes) player;
        // The list is left by the old object before the respawn events run, so a call from inside
        // one of them stops here.
        if (list.getPlayer(player.getUUID()) != player
                || !list.getPlayers().contains(player)
                || player.getHealth() > 0.0F
                || notes.eris$isLeaving()) {
            return;
        }
        if (notes.eris$isDying()) {
            MinecraftServer server = bridge.server();
            // tell, not execute: execute would run it at once on this thread.
            notes.eris$afterDeath(() ->
                    server.tell(
                            new TickTask(
                                    server.getTickCount(),
                                    () -> {
                                        if (PlatformHooks.RESPAWN.active()) {
                                            respawn(player);
                                        }
                                    })));
            return;
        }
        ServerPlayer outer = pluginRespawn;
        pluginRespawn = player;
        try {
            ServerPlayer next = list.respawn(player, false, Entity.RemovalReason.KILLED);
            // As handleClientCommand does: otherwise the session keeps the removed player.
            next.connection.player = next;
        } finally {
            pluginRespawn = outer;
        }
    }

    @Override
    public HookPoint<PlayerPreLogin> preLogin() {
        return preLogin;
    }

    @Override
    public HookPoint<PlayerLogin> login() {
        return login;
    }

    @Override
    public HookPoint<PlayerKick> kick() {
        return kick;
    }

    @Override
    public HookPoint<PlayerCommand> command() {
        return commandActive;
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.PlayerLocaleChange> localeChange() {
        return clientPackets.localeChange();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.PlayerTabComplete> tabComplete() {
        return clientPackets.tabComplete();
    }

    @Override
    public HookPoint<Suggestions> suggestions() {
        return clientPackets.suggestions();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.PlayerCommandList> commandList() {
        return commandList.hook();
    }

    @Override
    public dev.brms.eris.bridge.ItemUseHooks items() {
        return items;
    }

    @Override
    public ErisExperienceHooks experience() {
        return experience;
    }

    @Override
    public dev.brms.eris.bridge.PlayerInputHooks input() {
        return input;
    }

    ErisClientPacketHooks clientPackets() {
        return clientPackets;
    }

    TypedCommands typedCommands() {
        return typedCommands;
    }

    private synchronized void syncCommand() {
        if (command.hasSubscribers()) {
            CommandMixinSupport.set(typedCommands);
            SignMixinSupport.setClick(signCommands);
        } else {
            CommandMixinSupport.clear(typedCommands);
            SignMixinSupport.clearClick(signCommands);
        }
    }

    @Override
    public HookPoint<PlayerMove> move() {
        return moveActive;
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.PlayerBucket> bucket() {
        return bridge.bucketHook();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.GameModeChange> gameModeChange() {
        return bridge.playerStates().gameModeChange();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.FoodChange> foodChange() {
        return bridge.playerStates().foodChange();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.ItemConsume> consume() {
        return bridge.playerActions().consume();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BedEnter> bedEnter() {
        return bridge.playerActions().bedEnter();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BedLeave> bedLeave() {
        return bridge.playerActions().bedLeave();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.PlayerFish> fish() {
        return bridge.shearFish().fish();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.LecternTake> lecternTake() {
        return bridge.lecterns().lecternTake();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.EggThrow> eggThrow() {
        return bridge.eggs().eggThrow();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.SpawnPointSet> spawnPoint() {
        return moments.spawnPoint();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.PlayerAttack> attack() {
        return moments.attack();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.StopUsing> stopUsing() {
        return moments.stopUsing();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BedFail> bedFail() {
        return moments.bedFail();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.DeepSleep> deepSleep() {
        return moments.deepSleep();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.Spectate> spectate() {
        return moments.spectate();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.AttackCooldownReset> attackCooldown() {
        return moments.attackCooldown();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.ConnectionClosed> disconnected() {
        return moments.disconnected();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.RecipeDiscover> recipeDiscover() {
        return moments.recipeDiscover();
    }

    /** The plain hook point the move gate fires (ADR-030). */
    SimpleHookPoint<PlayerMove> moveHook() {
        return move;
    }

    /**
     * Turns the move gate on while a plugin subscribes. The generation bump on every activation
     * makes the Mixin forget a last position it kept while the hook was off.
     */
    private synchronized void syncMove() {
        boolean wanted = move.hasSubscribers();
        if (wanted && !PlatformHooks.MOVE.active()) {
            MoveSupport.bumpGeneration();
        }
        if (wanted) {
            bridge.useMoveGate();
        }
        PlatformHooks.MOVE.setActive(wanted);
    }

    void close() {
        loginPlace.close();
        clientPackets.close();
        commandList.close();
        input.close();
        experience.close();
        moments.close();
        LoginFlow.uninstall(this);
        CommandMixinSupport.clear(typedCommands);
        SignMixinSupport.clearClick(signCommands);
        synchronized (loginPoolLock) {
            if (loginPool != null) {
                // Logins still queued are not dropped silently: each is disconnected and logged.
                for (Runnable pending : loginPool.shutdownNow()) {
                    if (pending instanceof LoginFlow.PendingLogin login) {
                        login.drop();
                    }
                }
            }
        }
        NeoForge.EVENT_BUS.unregister(joinListener);
        NeoForge.EVENT_BUS.unregister(quitListener);
        NeoForge.EVENT_BUS.unregister(chatListener);
        NeoForge.EVENT_BUS.unregister(changedListener);
        NeoForge.EVENT_BUS.unregister(respawnPositionListener);
        NeoForge.EVENT_BUS.unregister(respawnedListener);
        NeoForge.EVENT_BUS.unregister(restoreListener);
        PlayerMomentMixinSupport.removePlacedListener(placedListener);
    }

    private void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        bridge.mcWorlds().refreshPlayers();
        // ADR-034 B: the line the game would have broadcast is held while plugins subscribe.
        Component held = PlatformHooks.JOIN.active() ? ErisJoinState.takeJoin(player) : null;
        Component message = held;
        if (join.hasSubscribers()) {
            String initial = held == null ? null : toJson(held);
            PlayerJoin hook = new PlayerJoin(bridge.wrap(player), initial);
            ErisJoinState.beginJoining(player);
            try {
                join.fire(hook);
            } finally {
                ErisJoinState.endJoining(player);
            }
            message = resolve(hook.joinMessageJson(), initial, held);
        }
        if (message != null && !message.getString().isEmpty()) {
            bridge.server().getPlayerList().broadcastSystemMessage(message, false);
        }
    }

    private void onQuit(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        try {
            // Before the quit hook and the save, as on Paper.
            bridge.inventoryHooksImpl().closeBeforeLogout(player);
            Component held = PlatformHooks.QUIT.active() ? ErisJoinState.takeQuit(player) : null;
            Component message = held;
            if (quit.hasSubscribers()) {
                String initial = held == null ? null : toJson(held);
                PlayerQuit hook = new PlayerQuit(bridge.wrap(player), initial);
                quit.fire(hook);
                message = resolve(hook.quitMessageJson(), initial, held);
            }
            if (message != null) {
                ErisJoinState.broadcastExcept(bridge.server().getPlayerList(), message, player);
            }
        } finally {
            // A quit handler may have opened a menu: its close must not come after the save.
            bridge.inventoryHooksImpl().closeBeforeLogout(player);
            ErisJoinState.forget(player);
            bridge.mcWorlds().refreshPlayers(player);
            bridge.forget(player);
            // After the quit hook, which may still read and write the player's scoreboard.
            dev.brms.eris.mc1211.platform.ScoreboardMixinSupport.forget(player);
        }
    }

    private String toJson(Component component) {
        return Texts.toJson(component, bridge.server().registryAccess());
    }

    /**
     * The line to send after a join or quit hook: {@code null} means none (null or blank JSON), an
     * unchanged JSON keeps the game's own component, and anything else is parsed.
     */
    private Component resolve(String json, String initial, Component held) {
        if (json == null || json.isBlank()) {
            return null;
        }
        if (json.equals(initial)) {
            return held;
        }
        return Texts.json(json, bridge.server().registryAccess());
    }

    private void onChat(ServerChatEvent event) {
        // ADR-028: a mod-cancelled message reaches plugins only while one asked for it.
        boolean mod = event.isCanceled();
        if (mod ? !chat.wantsCancelled() : !chat.hasSubscribers()) {
            return;
        }
        // The text as it stands now, so a mod that ran before the bridge (a censor at HIGH) is seen
        // by the plugins; with no such mod it is the raw text the player typed (ADR-031 A.2 V2).
        String raw = event.getMessage().getString();
        PlayerChat message = new PlayerChat(bridge.wrap(event.getPlayer()), raw, mod);
        chat.fire(message);
        if (mod) {
            // Sticky veto: a rewrite or an un-cancel by a plugin is not applied.
            return;
        }
        if (message.cancelled()) {
            event.setCanceled(true);
            // Chat can arrive off the server thread; the ring is main thread only and ignores it.
            if (VetoSettings.chat) {
                FinalVerdicts.record(event, FinalVerdicts.CANCEL);
            }
        } else if (!raw.equals(message.message())) {
            // Only a rewrite replaces the text, so decoration other mods applied survives.
            Component text = Component.literal(message.message());
            event.setMessage(text);
            // ADR-031 A.1 (V2): the same reference is what the wrap compares with. The ring
            // ignores a record made off the server thread.
            if (VetoSettings.valueChat) {
                FinalVerdicts.recordValue(event, FinalVerdicts.SET_TEXT, text);
            }
        }
    }

    private void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        bridge.mcWorlds().refreshPlayers();
        if (!changedWorld.hasSubscribers()) {
            return;
        }
        if (!bridge.server().isSameThread()) {
            // Notification only: re-post to the server thread (ADR-009 decision 7).
            bridge.server().execute(() -> onChangedDimension(event));
            return;
        }
        changedWorld.fire(
                new PlayerChangedWorld(bridge.wrap(player), event.getFrom().location().toString()));
    }

    /** The game built a new ServerPlayer: point the wrapper at it. */
    private void onPlaced(ServerPlayer player) {
        bridge.refreshPlayer(player);
    }

    private void onRespawned(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer) {
            bridge.mcWorlds().refreshPlayers();
        }
    }

    private void onRestore(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            RespawnChanges.apply(player);
        }
    }

    private void onRespawnPosition(PlayerRespawnPositionEvent event) {
        if (!respawn.hasSubscribers() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!bridge.server().isSameThread()) {
            if (warned.add("respawn-thread")) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "Dropped PlayerRespawnPositionEvent fired off the server thread (ADR-009)");
            }
            return;
        }
        DimensionTransition transition = event.getDimensionTransition();
        Vec3 pos = transition.pos();
        LocationRecord original;
        try {
            original =
                    new LocationRecord(
                            transition.newLevel().dimension().location().toString(),
                            pos.x,
                            pos.y,
                            pos.z,
                            transition.yRot(),
                            transition.xRot());
        } catch (IllegalArgumentException notFinite) {
            return;
        }
        boolean bed = false;
        boolean anchor = false;
        BlockPos respawnPos = player.getRespawnPosition();
        if (respawnPos != null && !transition.missingRespawnBlock()) {
            Optional<ServerLevel> level =
                    bridge.levelOf(player.getRespawnDimension().location().toString());
            if (level.isPresent()) {
                BlockState state = level.get().getBlockState(respawnPos);
                bed = state.getBlock() instanceof BedBlock;
                anchor = state.getBlock() instanceof RespawnAnchorBlock;
            }
        }
        PlayerRespawn payload =
                new PlayerRespawn(
                        bridge.wrap(player),
                        original,
                        event.isFromEndFight()
                                ? RespawnCause.END_PORTAL
                                : player == pluginRespawn
                                        ? RespawnCause.PLUGIN
                                        : RespawnCause.DEATH,
                        bed,
                        anchor);
        RespawnChanges.watch(player);
        respawn.fire(payload);
        LocationRecord changed = payload.location();
        if (changed.equals(original)) {
            return;
        }
        Optional<ServerLevel> target = bridge.levelOf(changed.worldKey());
        if (target.isEmpty()) {
            if (warned.add("respawn-world:" + changed.worldKey())) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "A plugin chose respawn world {0}, which is not loaded; the game's choice"
                                + " stays",
                        changed.worldKey());
            }
            return;
        }
        event.setDimensionTransition(
                new DimensionTransition(
                        target.get(),
                        new Vec3(changed.x(), changed.y(), changed.z()),
                        transition.speed(),
                        changed.yaw(),
                        changed.pitch(),
                        transition.missingRespawnBlock(),
                        transition.postDimensionTransition()));
    }
}
