// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.tree.CommandNode;
import dev.brms.eris.api.permission.ErisPermissions;
import dev.brms.eris.bridge.PermissionDefaults;
import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionOrder;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.command.CommandTreeResender;
import dev.brms.eris.mc1211.platform.command.ErisCommandDispatcher;
import dev.brms.eris.mc1211.platform.command.ErisRootNode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PermissionsChangedEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The permission authority of the server (ADR-014): one registry of nodes, ordered providers per
 * {@link ProviderKind} and the vanilla op list, resolved by {@link PermissionOrder}.
 *
 * <p>Publication: the node registry and the provider table are immutable snapshots replaced under a
 * lock and read through volatile fields, so {@link #check} (any thread) never sees a half-built
 * state. Providers are wrapped so an exception becomes {@link Tri#UNDEFINED}.
 *
 * <p>Threads: the op list and the player list are plain collections owned by the server thread. On
 * the server thread {@link #isOp} reads them directly; on other threads it reads an immutable
 * snapshot that is refreshed when a player's permission level changes, when {@link #setOp} runs,
 * when a main-thread read finds a difference and every {@link #OP_REFRESH_TICKS} ticks (so an
 * {@code /op} of an offline player reaches asynchronous callers within five seconds). Online
 * players for providers come from a concurrent map fed by the login, logout and respawn events.
 *
 * <p>No answer cache: the providers are in-memory lookups, and a cache would serve stale answers to
 * attachment changes that never call {@link #invalidate}. {@code invalidate} is therefore a no-op.
 */
final class McPermissions implements PermissionsBridge {

    /** Ticks between two refreshes of the op snapshot. */
    static final int OP_REFRESH_TICKS = 100;

    private final MinecraftServer server;
    private final System.Logger logger;
    private final PermissionOrder pluginOrder;
    private final PermissionOrder modOrder;
    private final Object lock = new Object();
    private final Map<UUID, ServerPlayer> online = new ConcurrentHashMap<>();
    private final NeoForgePermissions neoForge;

    private volatile Map<String, PermissionNodeSpec> nodes = Map.of();
    private volatile Map<ProviderKind, List<PermissionProvider>> providers = emptyProviders();
    private volatile Set<UUID> opSnapshot = Set.of();
    private final java.util.concurrent.atomic.AtomicInteger asyncOps =
            new java.util.concurrent.atomic.AtomicInteger();
    // MOD and PLUGIN providers added from outside (plugins, FTB Ranks); the built-in ones
    // (PermissionAPI mirror, the public API mirror) are not counted, see hasModOrPluginProvider().
    private final java.util.concurrent.atomic.AtomicInteger externalProviders =
            new java.util.concurrent.atomic.AtomicInteger();
    // Whether vanilla commands follow Paper's defaults: a plugin binding declared its tree.
    private volatile boolean paperDefaults;
    private final CommandTreeResender resender;
    private final Subscription invalidationSubscription;

    private final Consumer<PlayerEvent.PlayerLoggedInEvent> loginListener =
            e -> trackPlayer(e.getEntity());
    private final Consumer<PlayerEvent.PlayerLoggedOutEvent> logoutListener =
            e -> online.remove(e.getEntity().getUUID());
    private final Consumer<PlayerEvent.PlayerRespawnEvent> respawnListener =
            e -> trackPlayer(e.getEntity());
    private final Consumer<PermissionsChangedEvent> levelListener = this::onLevelChanged;
    private final Consumer<ServerTickEvent.Post> tickListener = this::onTick;
    // /reload swaps the dispatcher and vanilla does not resend the command tree afterwards.
    private final Consumer<net.neoforged.neoforge.event.OnDatapackSyncEvent> reloadListener =
            event -> {
                if (event.getPlayer() == null) {
                    onReload();
                }
            };

    McPermissions(MinecraftServer server, System.Logger logger) {
        this(server, logger, PermissionOrder.FOR_PLUGIN_NODES, PermissionOrder.FOR_MOD_NODES);
    }

    McPermissions(
            MinecraftServer server,
            System.Logger logger,
            PermissionOrder pluginOrder,
            PermissionOrder modOrder) {
        this.server = server;
        this.logger = logger;
        this.pluginOrder = pluginOrder;
        this.modOrder = modOrder;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            online.put(player.getUUID(), player);
        }
        refreshOps();
        NeoForge.EVENT_BUS.addListener(loginListener);
        NeoForge.EVENT_BUS.addListener(logoutListener);
        NeoForge.EVENT_BUS.addListener(respawnListener);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, levelListener);
        NeoForge.EVENT_BUS.addListener(tickListener);
        NeoForge.EVENT_BUS.addListener(reloadListener);

        this.resender = new CommandTreeResender(server, this::hasModOrPluginProvider);
        this.invalidationSubscription =
                ErisPermissions.get().addInvalidationListener(resender::request);
        this.neoForge = new NeoForgePermissions(this, logger);
        // DEFAULT: a mod node's own default resolver first, then the node defaults and op status.
        install(ProviderKind.DEFAULT, neoForge.defaults());
        install(ProviderKind.DEFAULT, this::nodeDefault);
        install(ProviderKind.MOD, neoForge.mod());
        // Mods that manage permissions register through the public API (ADR-014, Amendment A).
        install(ProviderKind.MOD, new ModApiProvider(logger));
        installFtbRanks();
    }

    /**
     * Starts refreshing the op snapshot every {@link #OP_REFRESH_TICKS} ticks. Only needed while
     * something asks {@link #isOp} off the server thread (plugins), so a server without plugins
     * does no per-tick work here.
     */
    void setAsyncOps(boolean enabled) {
        if (enabled) {
            asyncOps.incrementAndGet();
        } else {
            asyncOps.updateAndGet(n -> Math.max(0, n - 1));
        }
    }

    /** Removes every NeoForge listener and drops the providers. */
    void close() {
        NeoForge.EVENT_BUS.unregister(loginListener);
        NeoForge.EVENT_BUS.unregister(logoutListener);
        NeoForge.EVENT_BUS.unregister(respawnListener);
        NeoForge.EVENT_BUS.unregister(levelListener);
        NeoForge.EVENT_BUS.unregister(tickListener);
        NeoForge.EVENT_BUS.unregister(reloadListener);
        invalidationSubscription.close();
        neoForge.close();
        online.clear();
        synchronized (lock) {
            providers = emptyProviders();
            nodes = Map.of();
            paperDefaults = false;
        }
    }

    /** The server's online player with this UUID, safe on any thread; {@code null} if offline. */
    ServerPlayer onlinePlayer(UUID uuid) {
        return online.get(uuid);
    }

    MinecraftServer server() {
        return server;
    }

    private void onReload() {
        resender.requestAll();
    }

    boolean isFor(MinecraftServer other) {
        return server == other;
    }

    System.Logger logger() {
        return logger;
    }

    // ---- resolution ------------------------------------------------------------------------

    /** Paper's permission scheme for vanilla and mod commands (ADR-034 Amendment A). */
    private static final String PAPER_PREFIX = "minecraft.command.";

    private static final String PAPER_ROOT = "minecraft.command";

    private static final String GATE_PREFIX = "command.";

    /**
     * The explicit answer for the gate of a command node (ADR-034 Amendment A, gate direction).
     * {@code command.<label>} of a root command and {@code minecraft.command.<target>} are two
     * names for one gate, so each family of providers is asked for both before the next family: a
     * permission plugin that manages Paper's names governs the real command even where a mod has an
     * opinion on the gate (ADR-014, Amendment D). Providers only (never {@link #check}), so the
     * lookups cannot recurse into each other; a node below the root asks nothing more.
     */
    Tri commandAnswer(UUID subject, String node) {
        String paperNode = null;
        if (node.startsWith(GATE_PREFIX)
                && node.indexOf('.', GATE_PREFIX.length()) < 0
                && node.indexOf(':', GATE_PREFIX.length()) < 0) {
            paperNode = paperNodeOf(node);
        }
        return paperNode == null
                ? checkExplicit(subject, node)
                : explicitOfEither(subject, node, paperNode, node);
    }

    /**
     * The first defined answer for either name, family by family in the order of {@code owner},
     * {@code first} before {@code second} inside a family; DEFAULT is never asked.
     */
    private Tri explicitOfEither(UUID subject, String first, String second, String owner) {
        PermissionNodeSpec spec = nodes.get(key(owner));
        List<ProviderKind> kinds =
                (spec != null && spec.owner() == ProviderKind.MOD ? modOrder : pluginOrder).order();
        for (int k = 0; k < kinds.size(); k++) {
            ProviderKind kind = kinds.get(k);
            if (kind == ProviderKind.DEFAULT) {
                continue;
            }
            Tri answer = checkKind(kind, subject, first);
            if (answer.isDefined()) {
                return answer;
            }
            answer = checkKind(kind, subject, second);
            if (answer.isDefined()) {
                return answer;
            }
        }
        return Tri.UNDEFINED;
    }

    /** The gate node of a root command to its Paper name; one entry per tree, no allocation. */
    private record PaperNames(ErisRootNode root, Map<String, String> byGate) {}

    private static final String NONE = "";

    private volatile PaperNames paperNames = new PaperNames(null, Map.of());

    /**
     * {@code minecraft.command.<target>} for the root gate node {@code command.<label>}, or null
     * when the label is no child of the Eris tree. Cached per tree (a reload builds a new root), so
     * the lookup on the "no opinion" path of {@code canUse} allocates nothing once warm.
     */
    private String paperNodeOf(String gate) {
        ErisRootNode root = erisRoot();
        if (root == null) {
            return null;
        }
        PaperNames names = paperNames;
        if (names.root() != root) {
            names = new PaperNames(root, new ConcurrentHashMap<>());
            paperNames = names;
        }
        String cached = names.byGate().get(gate);
        if (cached == null) {
            String target = root.redirectTarget(gate.substring(GATE_PREFIX.length()));
            cached = target == null ? NONE : PAPER_PREFIX + target;
            names.byGate().put(gate, cached);
        }
        return cached == NONE || cached.isEmpty() ? null : cached;
    }

    private ErisRootNode erisRoot() {
        return server.getCommands().getDispatcher().getRoot() instanceof ErisRootNode root
                ? root
                : null;
    }

    /**
     * The query direction (ADR-034 Amendment A): a plugin's {@code hasPermission} of {@code
     * minecraft.command.<x>}, with no definition and no provider answer, reads the real gate of the
     * root command {@code x}: on the server thread for an online player the {@code canUse} of the
     * node (a level-0 command is true for everybody), otherwise the answer of {@code command.<x>}
     * with its defaults. Returns null when the name is not that case.
     *
     * <p>Under Amendment F the vanilla names are declared: for a vanilla command the query asks
     * both names, in the gate's order, then the registered default. A level-0 player also reads
     * true where the gate is open to it although the default is not (a mod opened the command). A
     * vanilla label that a mod extended keeps the live gate, since the game's rule decides it.
     */
    private Tri paperNameAnswer(UUID subject, String node) {
        ErisRootNode root = erisRoot();
        return root == null
                ? stockNameAnswer(subject, node, server.getCommands().getDispatcher().getRoot())
                : paperNameAnswer(subject, node, root);
    }

    /** The label of the Paper name {@code node}, or {@code null} when it names no root command. */
    private static String paperLabel(String node) {
        String label = key(node).substring(PAPER_PREFIX.length());
        return label.isEmpty() || label.indexOf('.') >= 0 ? null : label;
    }

    /** {@link #paperNameAnswer} over the Eris tree {@code root}. */
    Tri paperNameAnswer(UUID subject, String node, ErisRootNode root) {
        String label = paperLabel(node);
        if (label == null || root.rawChild(label) == null) {
            return null;
        }
        if (nodes.containsKey(key(node))) {
            if (!paperDefaults) {
                return null;
            }
            if (root.ownerOf(label) == ErisRootNode.Owner.VANILLA) {
                return vanillaNameAnswer(subject, node, root, label);
            }
            if (!root.vanillaLabels().contains(label)) {
                return null;
            }
        }
        Tri explicit = explicitOfEither(subject, node, GATE_PREFIX + label, GATE_PREFIX + label);
        if (explicit.isDefined()) {
            return explicit;
        }
        ServerPlayer player = online.get(subject);
        if (player != null && server.isSameThread()) {
            return root.rawChild(label).canUse(player.createCommandSourceStack())
                    ? Tri.TRUE
                    : Tri.FALSE;
        }
        return check(subject, GATE_PREFIX + label);
    }

    private Tri vanillaNameAnswer(UUID subject, String node, ErisRootNode root, String label) {
        String gate = GATE_PREFIX + label;
        Tri answer = explicitOfEither(subject, gate, node, gate);
        if (answer.isDefined()) {
            return answer;
        }
        answer = checkKind(ProviderKind.DEFAULT, subject, node);
        ServerPlayer player = online.get(subject);
        if (answer != Tri.TRUE && player != null && server.isSameThread()) {
            CommandSourceStack source = player.createCommandSourceStack();
            if (!source.hasPermission(1) && root.rawChild(label).canUse(source)) {
                return Tri.TRUE;
            }
        }
        return answer;
    }

    /**
     * The query with the stock dispatcher ({@code eris.command-nodes=false}), whose gates ask no
     * provider: for a declared name of a root command an explicit answer, else the node's own
     * requirement for an online player on the server thread. Otherwise null, and the registered
     * default answers.
     */
    Tri stockNameAnswer(UUID subject, String node, CommandNode<CommandSourceStack> root) {
        String label = paperLabel(node);
        if (label == null || !nodes.containsKey(key(node))) {
            return null;
        }
        CommandNode<CommandSourceStack> command = root.getChild(label);
        if (command == null) {
            return null;
        }
        Tri explicit = explicitOfEither(subject, node, GATE_PREFIX + label, GATE_PREFIX + label);
        if (explicit.isDefined()) {
            return explicit;
        }
        ServerPlayer player = online.get(subject);
        if (player == null || !server.isSameThread()) {
            return null;
        }
        return command.canUse(player.createCommandSourceStack()) ? Tri.TRUE : Tri.FALSE;
    }

    /**
     * {@code hasPermission} of the gate name of a root command (ADR-014, Amendment D.9): the
     * explicit answer covers both names of the gate, as the gate itself does, then the node default
     * as for any node. Null for every other name, which takes the ordinary check.
     */
    private Tri gateNameAnswer(UUID subject, String node) {
        String gate = key(node);
        if (gate.indexOf('.', GATE_PREFIX.length()) >= 0
                || gate.indexOf(':', GATE_PREFIX.length()) >= 0
                || !isRootCommand(gate)) {
            return null;
        }
        Tri explicit = commandAnswer(subject, gate);
        return explicit.isDefined() ? explicit : checkKind(ProviderKind.DEFAULT, subject, node);
    }

    /**
     * Checked before {@link #paperNodeOf}, which caches every name it is given: made-up names must
     * not grow it. A cached Paper name already proves the child, without cutting the label out.
     */
    private boolean isRootCommand(String gate) {
        ErisRootNode root = erisRoot();
        if (root == null) {
            return false;
        }
        PaperNames names = paperNames;
        if (names.root() == root) {
            String cached = names.byGate().get(gate);
            if (cached != null && !cached.isEmpty()) {
                return true;
            }
        }
        return root.rawChild(gate.substring(GATE_PREFIX.length())) != null;
    }

    /** How many gate names {@link #paperNodeOf} remembers; for tests. */
    int cachedPaperNames() {
        return paperNames.byGate().size();
    }

    @Override
    public Tri check(UUID subject, String node) {
        if (node.regionMatches(true, 0, PAPER_PREFIX, 0, PAPER_PREFIX.length())) {
            Tri real = paperNameAnswer(subject, node);
            if (real != null) {
                return real;
            }
        }
        if (node.regionMatches(true, 0, GATE_PREFIX, 0, GATE_PREFIX.length())) {
            Tri gate = gateNameAnswer(subject, node);
            if (gate != null) {
                return gate;
            }
        }
        Optional<PermissionNodeSpec> spec = Optional.ofNullable(nodes.get(key(node)));
        PermissionOrder order = PermissionDefaults.orderFor(spec, pluginOrder, modOrder);
        Map<ProviderKind, List<PermissionProvider>> table = providers;
        return order.resolve(subject, node, table::get);
    }

    @Override
    public Tri checkExplicit(UUID subject, String node) {
        // Hand-rolled instead of PermissionOrder#resolveExplicit: every Eris command node asks this
        // from canUse, so it must not allocate (the generic form creates closures per call). The
        // result is the same: the providers of the owner's order, DEFAULT never asked.
        PermissionNodeSpec spec = nodes.get(key(node));
        PermissionOrder order =
                spec != null && spec.owner() == ProviderKind.MOD ? modOrder : pluginOrder;
        Map<ProviderKind, List<PermissionProvider>> table = providers;
        List<ProviderKind> kinds = order.order();
        for (int k = 0; k < kinds.size(); k++) {
            ProviderKind kind = kinds.get(k);
            if (kind == ProviderKind.DEFAULT) {
                continue;
            }
            Tri answer = firstAnswer(table.get(kind), subject, node);
            if (answer.isDefined()) {
                return answer;
            }
        }
        return Tri.UNDEFINED;
    }

    @Override
    public Tri checkKind(ProviderKind kind, UUID subject, String node) {
        return firstAnswer(providers.get(kind), subject, node);
    }

    /** Indexed on purpose: this runs from permission checks and must not allocate. */
    private static Tri firstAnswer(List<PermissionProvider> list, UUID subject, String node) {
        for (int i = 0; i < list.size(); i++) {
            Tri answer = list.get(i).check(subject, node);
            if (answer != null && answer.isDefined()) {
                return answer;
            }
        }
        return Tri.UNDEFINED;
    }

    /** The built-in DEFAULT answer: the node default, or op status for an unregistered node. */
    private Tri nodeDefault(UUID subject, String node) {
        return PermissionDefaults.answer(Optional.ofNullable(nodes.get(key(node))), isOp(subject));
    }

    @Override
    public Subscription addProvider(ProviderKind kind, PermissionProvider provider) {
        if (kind == ProviderKind.DEFAULT) {
            return install(kind, provider);
        }
        externalProviders.incrementAndGet();
        Subscription installed = install(kind, provider);
        java.util.concurrent.atomic.AtomicBoolean closed =
                new java.util.concurrent.atomic.AtomicBoolean();
        return () -> {
            installed.close();
            if (closed.compareAndSet(false, true)) {
                externalProviders.decrementAndGet();
            }
        };
    }

    /**
     * Whether some mod or plugin can have an opinion about a command: a plugin or mod provider
     * added to the bridge, a provider registered through the public API, the FTB Ranks adapter, or
     * a non-default {@code PermissionAPI} handler. It gates the provider layer of every command
     * node, so it only reads volatile fields and allocates nothing.
     */
    boolean hasModOrPluginProvider() {
        return externalProviders.get() != 0
                || !ErisPermissions.get().providers().isEmpty()
                || neoForge.customHandler();
    }

    private Subscription install(ProviderKind kind, PermissionProvider provider) {
        PermissionProvider guarded = new Guarded(provider, logger);
        synchronized (lock) {
            EnumMap<ProviderKind, List<PermissionProvider>> next = new EnumMap<>(providers);
            List<PermissionProvider> list = new ArrayList<>(next.get(kind));
            list.add(guarded);
            next.put(kind, List.copyOf(list));
            providers = next;
        }
        return () -> {
            synchronized (lock) {
                EnumMap<ProviderKind, List<PermissionProvider>> next = new EnumMap<>(providers);
                List<PermissionProvider> list = new ArrayList<>(next.get(kind));
                list.remove(guarded);
                next.put(kind, List.copyOf(list));
                providers = next;
            }
        };
    }

    private void installFtbRanks() {
        try {
            ModList mods = ModList.get();
            if (mods != null && mods.isLoaded(FtbRanksProvider.MOD_ID)) {
                install(ProviderKind.MOD, new FtbRanksProvider(this::onlinePlayer));
                externalProviders.incrementAndGet();
            }
        } catch (Exception | LinkageError t) {
            logger.log(System.Logger.Level.WARNING, "FTB Ranks adapter not installed", t);
        }
    }

    private static Map<ProviderKind, List<PermissionProvider>> emptyProviders() {
        EnumMap<ProviderKind, List<PermissionProvider>> map = new EnumMap<>(ProviderKind.class);
        for (ProviderKind kind : ProviderKind.values()) {
            map.put(kind, List.of());
        }
        return map;
    }

    // ---- nodes -----------------------------------------------------------------------------

    @Override
    public void registerNode(PermissionNodeSpec spec) {
        boolean switchedOn = false;
        synchronized (lock) {
            Map<String, PermissionNodeSpec> next = new HashMap<>(nodes);
            next.put(key(spec.node()), spec);
            nodes = Map.copyOf(next);
            if (PAPER_ROOT.equals(key(spec.node()))) {
                // With the stock dispatcher no command gate is Eris's, so the rule is not on.
                boolean on = spec.owner() == ProviderKind.PLUGIN && ErisCommandDispatcher.enabled();
                switchedOn = on && !paperDefaults;
                paperDefaults = on;
            }
        }
        if (switchedOn) {
            reportOperatorLevels();
        }
        notifyRegistered(spec);
    }

    // ---- Paper's defaults for vanilla commands (ADR-014, Amendment F) ---------------------------

    /** Whether the bridge holds Paper's tree of vanilla command permissions. */
    boolean paperDefaults() {
        return paperDefaults;
    }

    /**
     * The registered default of {@code paperNode} for this player, the operator status for a name
     * nothing declares. Reads the spec directly: {@code canUse} asks it.
     */
    boolean paperDefault(UUID subject, String paperNode) {
        PermissionNodeSpec spec = nodes.get(key(paperNode));
        if (spec == null) {
            return isOp(subject);
        }
        return switch (spec.defaultValue()) {
            case TRUE -> true;
            case FALSE -> false;
            case OP -> isOp(subject);
            case NOT_OP -> !isOp(subject);
        };
    }

    /** One line when the rule gives an operator more than the configured level does. */
    private void reportOperatorLevels() {
        boolean below = server.getOperatorUserPermissionLevel() < 4;
        for (ServerOpListEntry entry : server.getPlayerList().getOps().getEntries()) {
            below |= entry.getLevel() < 4;
        }
        if (below) {
            logger.log(
                    System.Logger.Level.INFO,
                    "Plugins are present: vanilla commands follow Paper's permissions, so every"
                            + " operator may use all of them whatever the operator level.");
        }
    }

    private volatile java.util.function.Consumer<PermissionNodeSpec> lateNodeListener = spec -> {};

    /** The NeoForge side, told of nodes registered once PermissionAPI has gathered its own. */
    void onLateNode(java.util.function.Consumer<PermissionNodeSpec> listener) {
        this.lateNodeListener = listener;
    }

    private void notifyRegistered(PermissionNodeSpec spec) {
        try {
            lateNodeListener.accept(spec);
        } catch (Exception | LinkageError e) {
            // The mirror of a late node never blocks the registration itself.
        }
        for (List<PermissionProvider> list : providers.values()) {
            for (PermissionProvider provider : list) {
                try {
                    provider.onNodeRegistered(spec);
                } catch (Exception | LinkageError e) {
                    // A provider's notification never blocks the registration itself.
                }
            }
        }
        for (PermissionProvider provider : ErisPermissions.get().providers()) {
            try {
                provider.onNodeRegistered(spec);
            } catch (Exception | LinkageError e) {
                // Same.
            }
        }
    }

    /** Bukkit treats permission names case-insensitively, and the NeoForge mirror lower-cases. */
    private static String key(String node) {
        return node.toLowerCase(java.util.Locale.ROOT);
    }

    @Override
    public void unregisterNode(String node) {
        synchronized (lock) {
            Map<String, PermissionNodeSpec> next = new HashMap<>(nodes);
            next.remove(key(node));
            nodes = Map.copyOf(next);
            if (PAPER_ROOT.equals(key(node))) {
                paperDefaults = false;
            }
        }
    }

    /** {@link #node} without the {@code Optional}, for the paths that must not allocate. */
    PermissionNodeSpec spec(String node) {
        return nodes.get(key(node));
    }

    @Override
    public Optional<PermissionNodeSpec> node(String node) {
        return Optional.ofNullable(nodes.get(key(node)));
    }

    /** Registers many nodes with one copy of the registry (the command nodes are thousands). */
    void registerNodes(Collection<PermissionNodeSpec> specs) {
        synchronized (lock) {
            Map<String, PermissionNodeSpec> next = new HashMap<>(nodes);
            for (PermissionNodeSpec spec : specs) {
                next.putIfAbsent(key(spec.node()), spec);
            }
            nodes = Map.copyOf(next);
        }
    }

    @Override
    public Collection<PermissionNodeSpec> nodes() {
        return nodes.values();
    }

    @Override
    public void invalidate(UUID subject) {
        // Answers are not cached (see the class comment); the client command tree is resent.
        resender.request(subject);
    }

    // ---- ops -------------------------------------------------------------------------------

    @Override
    public boolean isOp(UUID subject) {
        if (!server.isSameThread()) {
            return opSnapshot.contains(subject);
        }
        ServerPlayer player = online.get(subject);
        GameProfile profile =
                player != null ? player.getGameProfile() : new GameProfile(subject, "");
        boolean op = server.getPlayerList().isOp(profile);
        if (op != opSnapshot.contains(subject)) {
            refreshOps();
        }
        return op;
    }

    @Override
    public void setOp(UUID subject, boolean op) {
        GameProfile profile = profileOf(subject);
        if (op) {
            server.getPlayerList().op(profile);
        } else {
            server.getPlayerList().deop(profile);
        }
        refreshOps();
    }

    private GameProfile profileOf(UUID uuid) {
        ServerPlayer player = online.get(uuid);
        if (player != null) {
            return player.getGameProfile();
        }
        var cache = server.getProfileCache(); // null on a server that never created one
        Optional<GameProfile> cached = cache == null ? Optional.empty() : cache.get(uuid);
        return cached.orElseGet(() -> new GameProfile(uuid, uuid.toString()));
    }

    private void refreshOps() {
        Set<UUID> ops = new HashSet<>();
        for (ServerOpListEntry entry : server.getPlayerList().getOps().getEntries()) {
            // Like PlayerList.isOp, any entry of ops.json makes an operator, whatever its level.
            if (entry.getUser() != null) {
                ops.add(entry.getUser().getId());
            }
        }
        opSnapshot = Set.copyOf(ops);
    }

    private void onLevelChanged(PermissionsChangedEvent event) {
        // Fired before the change and only for online players: apply it to the snapshot at once.
        UUID id = event.getEntity().getUUID();
        Set<UUID> next = new HashSet<>(opSnapshot);
        if (event.getNewLevel() > 0) {
            next.add(id);
        } else {
            next.remove(id);
        }
        opSnapshot = Set.copyOf(next);
    }

    private void onTick(ServerTickEvent.Post event) {
        if (asyncOps.get() > 0 && server.getTickCount() % OP_REFRESH_TICKS == 0) {
            refreshOps();
        }
    }

    private void trackPlayer(net.minecraft.world.entity.Entity entity) {
        if (entity instanceof ServerPlayer player) {
            online.put(player.getUUID(), player);
        }
    }

    /** Turns a provider exception into "no answer" so it never reaches a caller. */
    private static final class Guarded implements PermissionProvider {
        private final PermissionProvider delegate;
        private final System.Logger logger;
        private volatile boolean reported;

        Guarded(PermissionProvider delegate, System.Logger logger) {
            this.delegate = delegate;
            this.logger = logger;
        }

        @Override
        public Tri check(UUID subject, String node) {
            try {
                Tri answer = delegate.check(subject, node);
                return answer == null ? Tri.UNDEFINED : answer;
            } catch (Exception | LinkageError t) {
                if (!reported) {
                    reported = true;
                    logger.log(
                            System.Logger.Level.WARNING,
                            "A permission provider failed; its answers are ignored when it throws",
                            t);
                }
                return Tri.UNDEFINED;
            }
        }
    }

    /**
     * The MOD provider over {@link ErisPermissions}: asks the providers that mods registered
     * through the public API, in registration order, first defined answer wins. A failing provider
     * is skipped and reported once. With no registration it is an empty loop.
     */
    private static final class ModApiProvider implements PermissionProvider {
        private final System.Logger logger;
        private final Set<PermissionProvider> reported = ConcurrentHashMap.newKeySet();

        ModApiProvider(System.Logger logger) {
            this.logger = logger;
        }

        @Override
        public Tri check(UUID subject, String node) {
            List<PermissionProvider> registered = ErisPermissions.get().providers();
            for (int i = 0; i < registered.size(); i++) {
                PermissionProvider provider = registered.get(i);
                try {
                    Tri answer = provider.check(subject, node);
                    if (answer != null && answer.isDefined()) {
                        return answer;
                    }
                } catch (Exception | LinkageError t) {
                    if (reported.add(provider)) {
                        logger.log(
                                System.Logger.Level.WARNING,
                                "A mod permission provider failed; its answers are ignored when"
                                        + " it throws",
                                t);
                    }
                }
            }
            return Tri.UNDEFINED;
        }
    }
}
