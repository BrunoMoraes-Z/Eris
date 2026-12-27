// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.boundary.ThrowingRunnable;
import io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.permissions.Permissible;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;

/**
 * The plugin side of the permission bridge (ADR-014). Bukkit's {@code Permissible} API is kept
 * exactly as Bukkit defines it (attachments, children, defaults come from the API's own {@link
 * PermissibleBase}); what changes is where the answer comes from: {@code hasPermission} asks the
 * {@link PermissionsBridge}, which orders PLUGIN, MOD and DEFAULT answers.
 *
 * <p>What this class contributes to the bridge:
 *
 * <ul>
 *   <li>one PLUGIN provider that answers only <em>explicit</em> values, those set through
 *       attachments (children expanded); never plugin.yml defaults, so a MOD provider such as FTB
 *       Ranks can still override a plugin node (the default lives in the node's {@link
 *       PermissionNodeSpec#defaultValue});
 *   <li>one PLUGIN provider that asks every {@link PermissionProvider} a plugin registered through
 *       the {@code ServicesManager} (the contract type is shared with plugins through the bridge
 *       package, so a LuckPerms or Vault style plugin needs no other Eris API);
 *   <li>the node registry: every {@code Permission} the plugin manager knows is registered as a
 *       PLUGIN-owned {@link PermissionNodeSpec}.
 * </ul>
 *
 * <p>A default is not an explicit answer (Amendment D): the {@linkplain ExpandedDefaults expanded
 * defaults} are rebuilt from the live registry after every change, feed the node specs, and tell
 * what a replaced permissible says by default apart from what it was explicitly given.
 *
 * <p>Thread safety: {@code check} runs on any thread. The attachment answer is an immutable
 * snapshot replaced on every change; service providers are a copy-on-write list, guarded against
 * re-entrance (a provider that calls {@code hasPermission} gets no answer from the provider chain
 * on the nested call instead of recursing forever).
 */
final class ErisPermissions {

    /** The state of one online player. */
    static final class Subject {
        final UUID uuid;
        final PermissibleBase base;
        volatile Map<String, Boolean> explicit = Map.of();

        /** The operator state the permissible was last calculated with. */
        volatile boolean seenOp;

        /** Where the player's current permissible comes from; null until a facade sets it. */
        volatile java.util.function.Supplier<PermissibleBase> source;

        Subject(UUID uuid, PermissibleBase base) {
            this.uuid = uuid;
            this.base = base;
        }
    }

    private final ErisServer server;
    private final PermissionsBridge bridge;
    private final MainQueue main;
    private final ConcurrentHashMap<UUID, Subject> subjects = new ConcurrentHashMap<>();
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final java.util.Set<String> reportedMod = ConcurrentHashMap.newKeySet();
    private final ThreadLocal<ProviderCall> inProvider = ThreadLocal.withInitial(ProviderCall::new);
    private volatile List<RegisteredServiceProvider<PermissionProvider>> serviceProviders =
            List.of();

    // The expanded defaults, replaced whole; the version keeps an older rebuild from winning.
    private final java.util.concurrent.atomic.AtomicReference<ExpandedDefaults> defaults =
            new java.util.concurrent.atomic.AtomicReference<>(ExpandedDefaults.EMPTY);
    private final java.util.concurrent.atomic.AtomicLong requested =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.Set<String> touched = ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.atomic.AtomicBoolean syncPending =
            new java.util.concurrent.atomic.AtomicBoolean();
    // Main thread only: what the specs were last computed from, and the names Eris registered.
    private ExpandedDefaults applied = ExpandedDefaults.EMPTY;
    private final java.util.Set<String> registered = new java.util.HashSet<>();

    ErisPermissions(ErisServer server, PermissionsBridge bridge, MainQueue main) {
        this.server = server;
        this.bridge = bridge;
        this.main = main;
        subscriptions.add(bridge.addProvider(ProviderKind.PLUGIN, this::explicitAnswer));
        subscriptions.add(bridge.addProvider(ProviderKind.PLUGIN, this::serviceAnswer));
    }

    PermissionsBridge bridge() {
        return bridge;
    }

    void close() {
        subscriptions.forEach(Subscription::close);
        subscriptions.clear();
    }

    // --- Subjects -------------------------------------------------------------------------

    /** Creates the permissible state of an online player. */
    Subject attach(UUID uuid, Permissible player) {
        Subject subject = new Subject(uuid, new PermissibleBase(player));
        subject.seenOp = bridge.isOp(uuid);
        subjects.put(uuid, subject);
        refresh(subject);
        return subject;
    }

    /** Drops the state of a player who left, unsubscribing it from the default permissions. */
    void detach(UUID uuid) {
        Subject subject = subjects.remove(uuid);
        if (subject != null) {
            subject.base.clearPermissions();
            main.execute(() -> bridge.invalidate(uuid));
        }
    }

    /** Recomputes a player's permissible state after an attachment or default change. */
    void recalculate(Subject subject) {
        subject.base.recalculatePermissions();
        refresh(subject);
        invalidate(subject.uuid);
    }

    /**
     * Re-reads every online player's attachment snapshot after the permission registry changed. The
     * permissibles themselves were recalculated through their default subscriptions already, so
     * only the snapshots and the bridge cache are refreshed here.
     */
    void refreshAll() {
        for (Subject subject : subjects.values()) {
            refresh(subject);
            invalidate(subject.uuid);
        }
    }

    private void refresh(Subject subject) {
        Map<String, Boolean> explicit = new HashMap<>();
        for (PermissionAttachmentInfo info : subject.base.getEffectivePermissions()) {
            if (info.getAttachment() != null) {
                explicit.put(info.getPermission(), info.getValue());
            }
        }
        subject.explicit = Map.copyOf(explicit);
    }

    void invalidate(UUID uuid) {
        main.execute(() -> bridge.invalidate(uuid));
    }

    // --- Queries --------------------------------------------------------------------------

    /**
     * {@code hasPermission}: the bridge answers for every node (DEFAULT never says "undefined"); a
     * missing answer would only happen without a DEFAULT provider and then falls back to op.
     */
    boolean has(UUID uuid, String name) {
        return bridge.check(uuid, name.toLowerCase(Locale.ROOT)).orElse(bridge.isOp(uuid));
    }

    /**
     * {@code hasPermission(Permission)}: a declared or mod-owned node goes through the bridge like
     * a string. An undeclared name is answered by an explicit mod or plugin answer, else by the
     * expanded defaults, else by the object's own default, never by operator status alone and never
     * by the node spec implied for the bridge (Amendment D.3.7).
     */
    boolean has(UUID uuid, Permission permission) {
        String name = permission.getName().toLowerCase(Locale.ROOT);
        if (bridge.node(name).isPresent()
                && (ownedByMod(name) || server.getPluginManager().getPermission(name) != null)) {
            return has(uuid, name);
        }
        Tri explicit = bridge.checkExplicit(uuid, name);
        if (explicit.isDefined()) {
            return explicit == Tri.TRUE;
        }
        boolean op = bridge.isOp(uuid);
        Boolean byDefault = defaults.get().value(op, name);
        return byDefault != null ? byDefault : permission.getDefault().getValue(op);
    }

    // --- Without a provider (ADR-040 section 6, item 4) -----------------------------------

    boolean isOperator(UUID uuid) {
        return bridge.isOp(uuid);
    }

    /**
     * The default of the node {@code name} for an operator or not: of the registered permission, or
     * {@code op} itself for an unregistered node. No provider and no attachment is asked.
     */
    boolean byDefault(boolean op, String name) {
        String key = name.toLowerCase(Locale.ROOT);
        Permission registered = server.getPluginManager().getPermission(key);
        Boolean expanded = defaults.get().value(op, key);
        if (expanded != null) {
            return expanded;
        }
        return registered != null ? registered.getDefault().getValue(op) : op;
    }

    /** As {@link #byDefault(boolean, String)}, with the object's own default when unregistered. */
    boolean byDefault(boolean op, Permission permission) {
        String key = permission.getName().toLowerCase(Locale.ROOT);
        Boolean expanded = defaults.get().value(op, key);
        if (expanded != null) {
            return expanded;
        }
        Permission registered = server.getPluginManager().getPermission(key);
        return (registered != null ? registered : permission).getDefault().getValue(op);
    }

    // --- A replaced permissible (Amendment D.5) -------------------------------------------

    /**
     * The bridge's answer for a player whose permissible was replaced, or undefined when the
     * replacement is to answer by itself: a mod-owned node goes through the whole chain (the
     * replacement is the explicit plugin answer there); any other node only when a mod provider or
     * a plugin's permission service has something to say.
     */
    private Tri beyondReplacement(UUID uuid, String name) {
        String key = name.toLowerCase(Locale.ROOT);
        if (ownedByMod(key)) {
            return bridge.check(uuid, key);
        }
        if (!bridge.checkKind(ProviderKind.MOD, uuid, key).isDefined()
                && serviceProviders.isEmpty()) {
            return Tri.UNDEFINED;
        }
        return bridge.checkExplicit(uuid, key);
    }

    boolean replacedHas(UUID uuid, PermissibleBase replacement, String name) {
        if (name != null) {
            Tri answer = beyondReplacement(uuid, name);
            if (answer.isDefined()) {
                return answer == Tri.TRUE;
            }
        }
        return replacement.hasPermission(name);
    }

    boolean replacedHas(UUID uuid, PermissibleBase replacement, Permission permission) {
        if (permission != null) {
            Tri answer = beyondReplacement(uuid, permission.getName());
            if (answer.isDefined()) {
                return answer == Tri.TRUE;
            }
        }
        return replacement.hasPermission(permission);
    }

    boolean replacedIsSet(UUID uuid, PermissibleBase replacement, String name) {
        return replacement.isPermissionSet(name) || (name != null && othersSet(uuid, name));
    }

    boolean replacedIsSet(UUID uuid, PermissibleBase replacement, Permission permission) {
        return replacement.isPermissionSet(permission)
                || (permission != null && othersSet(uuid, permission.getName()));
    }

    /** Whether a mod provider or a plugin's permission service has an opinion. */
    private boolean othersSet(UUID uuid, String name) {
        String key = name.toLowerCase(Locale.ROOT);
        return bridge.checkKind(ProviderKind.MOD, uuid, key).isDefined()
                || serviceAnswer(uuid, key).isDefined();
    }

    /** {@code isPermissionSet}: Bukkit's own tracking, or an explicit mod or plugin answer. */
    boolean isSet(Subject subject, String name) {
        return subject.base.isPermissionSet(name)
                || bridge.checkExplicit(subject.uuid, name.toLowerCase(Locale.ROOT)).isDefined();
    }

    boolean isOp(UUID uuid) {
        return bridge.isOp(uuid);
    }

    void setOp(UUID uuid, boolean op) {
        main.execute(() -> {
            bridge.setOp(uuid, op);
            Subject subject = subjects.get(uuid);
            if (subject != null) {
                operatorChanged(subject);
            }
        });
    }

    /**
     * Once per tick on the main thread: recalculates the players whose operator state changed
     * without Eris being told ({@code /op}, {@code /deop}, a mod), at most one tick late (Amendment
     * D.4).
     */
    void tick() {
        if (subjects.isEmpty()) {
            return;
        }
        for (Subject subject : subjects.values()) {
            if (bridge.isOp(subject.uuid) != subject.seenOp) {
                operatorChanged(subject);
            }
        }
    }

    /**
     * Recalculates the permissible the player has now, as Paper's {@code PlayerList#op} does. A
     * replacement is a plugin's code, so it runs inside that plugin's failure boundary (and not at
     * all once the plugin is disabled).
     */
    private void operatorChanged(Subject subject) {
        subject.seenOp = bridge.isOp(subject.uuid);
        java.util.function.Supplier<PermissibleBase> source = subject.source;
        PermissibleBase current = source == null ? null : source.get();
        if (current == null || current == subject.base) {
            recalculate(subject);
            return;
        }
        FailureBoundary boundary = boundaryOf(current);
        if (boundary != null) {
            boundary.guarded("operator change", current::recalculatePermissions);
        }
        invalidate(subject.uuid);
    }

    /** The boundary of the plugin whose class loader defined the permissible, or null. */
    private FailureBoundary boundaryOf(PermissibleBase permissible) {
        ConfiguredPluginClassLoader loader = owningLoader(permissible.getClass().getClassLoader());
        return loader == null || loader.getPlugin() == null ? null : boundaryOf(loader.getPlugin());
    }

    /** The value an attachment gave a non-player sender (console, command block), if any. */
    static Boolean explicitValue(PermissibleBase base, String name) {
        String key = name.toLowerCase(Locale.ROOT);
        for (PermissionAttachmentInfo info : base.getEffectivePermissions()) {
            if (info.getAttachment() != null && info.getPermission().equals(key)) {
                return info.getValue();
            }
        }
        return null;
    }

    // --- Providers ------------------------------------------------------------------------

    /** The PLUGIN provider for attachments and a replaced permissible (tests measure it). */
    Tri explicitAnswer(UUID subject, String node) {
        Subject state = subjects.get(subject);
        if (state == null) {
            return Tri.UNDEFINED;
        }
        java.util.function.Supplier<PermissibleBase> source = state.source;
        if (source != null) {
            PermissibleBase current = source.get();
            if (current != null && current != state.base) {
                // A plugin (LuckPerms style) replaced the permissible: its answer is the explicit
                // one for this player, also for checks that come from mods.
                return replacementAnswer(subject, current, node);
            }
        }
        Boolean value = state.explicit.get(node);
        return value == null ? Tri.UNDEFINED : Tri.of(value);
    }

    /**
     * The plugin class loader that owns {@code loader}: the loader itself, or the nearest plugin
     * loader up its parent chain. LuckPerms defines its classes in a jar-in-jar child loader of its
     * plugin loader, so the class of its permissible is not defined by the plugin loader itself.
     */
    private static ConfiguredPluginClassLoader owningLoader(ClassLoader loader) {
        for (ClassLoader l = loader; l != null; l = l.getParent()) {
            if (l instanceof ConfiguredPluginClassLoader plugin) {
                return plugin;
            }
        }
        return null;
    }

    /**
     * Asks a permissible a plugin swapped in for an <em>explicit</em> answer. This runs on whatever
     * thread a mod's permission check runs on, and the code is a plugin's, so it goes through the
     * owning plugin's failure boundary like a service provider does. The owner is the plugin whose
     * class loader defined the class; a permissible that no plugin owns is never called. A failure,
     * an unknown owner or a nested call from inside the replacement answers "undefined", and so
     * does a value that the expanded defaults can give (Amendment D.4): a default is not an
     * explicit answer.
     */
    private Tri replacementAnswer(UUID uuid, PermissibleBase current, String node) {
        FailureBoundary boundary = boundaryOf(current);
        ProviderCall call = inProvider.get();
        if (boundary == null || call.busy) {
            return Tri.UNDEFINED;
        }
        call.busy = true;
        call.uuid = uuid;
        call.current = current;
        call.node = node;
        call.answer = Tri.UNDEFINED;
        try {
            boundary.guarded("replaced permissible", call);
            return call.answer;
        } finally {
            call.busy = false;
            call.current = null;
            call.node = null;
        }
    }

    /**
     * One per thread, reused: it keeps a provider from being entered again from inside itself, and
     * carries the arguments and the answer of a call into a replaced permissible, so that the call
     * allocates nothing (it runs for every permission check of a player LuckPerms manages).
     */
    private final class ProviderCall implements ThrowingRunnable {
        private boolean busy;
        private UUID uuid;
        private PermissibleBase current;
        private String node;
        private Tri answer;

        @Override
        public void run() {
            if (!current.isPermissionSet(node)) {
                return;
            }
            boolean value = current.hasPermission(node);
            String key = node.toLowerCase(Locale.ROOT);
            ExpandedDefaults expanded = defaults.get();
            boolean forOthers = expanded.canGive(false, key, value);
            boolean forOperators = expanded.canGive(true, key, value);
            // The operator state is only asked when it changes what the defaults can give.
            boolean byDefault =
                    forOthers == forOperators || !bridge.isOp(uuid) ? forOthers : forOperators;
            if (!byDefault) {
                answer = Tri.of(value);
            }
        }
    }

    private Tri serviceAnswer(UUID subject, String node) {
        List<RegisteredServiceProvider<PermissionProvider>> providers = serviceProviders;
        if (providers.isEmpty()) {
            return Tri.UNDEFINED;
        }
        ProviderCall guard = inProvider.get();
        if (guard.busy) {
            return Tri.UNDEFINED;
        }
        guard.busy = true;
        try {
            for (RegisteredServiceProvider<PermissionProvider> registration : providers) {
                Tri[] answer = {Tri.UNDEFINED};
                FailureBoundary boundary = boundaryOf(registration.getPlugin());
                PermissionProvider provider = registration.getProvider();
                Runnable call =
                        () -> {
                            Tri result = provider.check(subject, node);
                            answer[0] = result == null ? Tri.UNDEFINED : result;
                        };
                if (boundary == null) {
                    // The owning plugin is gone or unknown: never run its code unguarded.
                    continue;
                }
                boundary.guarded("permission provider", call::run);
                if (answer[0].isDefined()) {
                    return answer[0];
                }
            }
            return Tri.UNDEFINED;
        } finally {
            guard.busy = false;
        }
    }

    private FailureBoundary boundaryOf(Plugin plugin) {
        try {
            return server.pluginBoundary(plugin);
        } catch (RuntimeException unknown) {
            return null;
        }
    }

    /** Called by the services manager whenever a service is registered or unregistered. */
    void servicesChanged() {
        serviceProviders =
                List.copyOf(server.getServicesManager().getRegistrations(PermissionProvider.class));
    }

    /**
     * Whether a plugin manages permissions: it replaced Bukkit's permission registry, as LuckPerms
     * does, or registered a {@link PermissionProvider} service. A manager that only uses
     * attachments is not recognised.
     */
    boolean managedByPlugin() {
        return !serviceProviders.isEmpty() || server.erisPluginManager().registryTakenOver();
    }

    // --- Node registry --------------------------------------------------------------------

    /**
     * Called after every change of the permission registry, with the names that changed: rebuilds
     * the expanded defaults on the calling thread and brings the node specs up to date on the main
     * thread.
     */
    void registryChanged(java.util.Collection<String> names) {
        rebuildDefaults();
        nodesChanged(names);
    }

    /**
     * Called after one permission was defined. It changes the expanded defaults only as a default
     * itself ({@code mustRebuild}, also set when the registry was replaced) or as a parent that
     * some default already reaches, whose children now count. While a rebuild runs, which may not
     * have seen this permission, the answer is not known and they are rebuilt.
     */
    void registryAdded(String name, boolean mustRebuild, boolean hasChildren) {
        ExpandedDefaults current = defaults.get();
        if (mustRebuild
                || current.version() != requested.get()
                || (hasChildren && current.reaches(name))) {
            rebuildDefaults();
        }
        nodesChanged(List.of(name));
    }

    /** How often the expanded defaults were rebuilt. */
    long defaultsVersion() {
        return defaults.get().version();
    }

    private void rebuildDefaults() {
        long version = requested.incrementAndGet();
        ExpandedDefaults next = ExpandedDefaults.of(version, server.getPluginManager());
        // A rebuild that started earlier must not replace a newer one.
        for (ExpandedDefaults current = defaults.get();
                current.version() < version && !defaults.compareAndSet(current, next);
                current = defaults.get()) {
            // lost the race: look again
        }
    }

    private void nodesChanged(java.util.Collection<String> names) {
        touched.addAll(names);
        for (Subject subject : subjects.values()) {
            invalidate(subject.uuid);
        }
        if (syncPending.compareAndSet(false, true)) {
            main.execute(this::syncNodes);
        }
    }

    /** Registers, updates and drops the specs of the nodes that changed. Main thread. */
    private void syncNodes() {
        syncPending.set(false);
        ExpandedDefaults now = defaults.get();
        ExpandedDefaults before = applied;
        applied = now;
        java.util.Set<String> affected = new java.util.HashSet<>();
        for (java.util.Iterator<String> it = touched.iterator(); it.hasNext(); ) {
            affected.add(it.next());
            it.remove();
        }
        if (now != before) {
            now.differences(before, affected);
        }
        for (String name : affected) {
            syncNode(name, now);
        }
    }

    /**
     * The spec of one plugin node: the value the expanded defaults give non-operators and
     * operators, mapped to one {@link PermissionDefault}. Where they give none, a declared node has
     * its own default and an undeclared one Bukkit's {@code OP}. A name that only occurs as a child
     * of a default permission gets an implied spec, except under the command prefixes, where it
     * would take over the game's command gate. A node a mod owns is never touched.
     */
    private void syncNode(String name, ExpandedDefaults expanded) {
        Permission permission = server.getPluginManager().getPermission(name);
        Optional<PermissionNodeSpec> existing = bridge.node(name);
        if (existing.isPresent() && existing.get().owner() == ProviderKind.MOD) {
            registered.remove(name);
            if (permission != null && reportedMod.add(name)) {
                server.getLogger()
                        .log(
                                Level.INFO,
                                "Permission {0} is already registered by a mod; the mod keeps it"
                                        + " and the plugin declaration is ignored",
                                name);
            }
            return;
        }
        Boolean others = expanded.value(false, name);
        Boolean operators = expanded.value(true, name);
        boolean implied =
                permission == null
                        && (others != null || operators != null)
                        && !name.startsWith("command.")
                        && !name.startsWith("minecraft.command.");
        if (permission == null && !implied) {
            if (registered.remove(name) && existing.isPresent()) {
                bridge.unregisterNode(name);
            }
            return;
        }
        boolean forOthers =
                others != null
                        ? others
                        : permission != null && permission.getDefault().getValue(false);
        boolean forOperators =
                operators != null
                        ? operators
                        : permission == null || permission.getDefault().getValue(true);
        dev.brms.eris.bridge.PermissionDefault value =
                forOthers
                        ? defaultOf(
                                forOperators ? PermissionDefault.TRUE : PermissionDefault.NOT_OP)
                        : defaultOf(forOperators ? PermissionDefault.OP : PermissionDefault.FALSE);
        String description = permission == null ? "" : permission.getDescription();
        registered.add(name);
        if (existing.isEmpty()
                || existing.get().defaultValue() != value
                || !existing.get().description().equals(description)) {
            bridge.registerNode(
                    new PermissionNodeSpec(name, description, value, ProviderKind.PLUGIN));
        }
    }

    /** Takes the nodes Eris registered for {@code names} out of the bridge. Main thread. */
    void releaseCoreNodes(java.util.Collection<String> names) {
        for (String name : names) {
            if (registered.remove(name)) {
                bridge.unregisterNode(name);
            }
        }
    }

    /** Whether a mod already owns the node (ADR-014); such a node is never overridden. */
    boolean ownedByMod(String name) {
        Optional<PermissionNodeSpec> spec = bridge.node(name.toLowerCase(Locale.ROOT));
        return spec.isPresent() && spec.get().owner() == ProviderKind.MOD;
    }

    private static dev.brms.eris.bridge.PermissionDefault defaultOf(PermissionDefault value) {
        return switch (value) {
            case TRUE -> dev.brms.eris.bridge.PermissionDefault.TRUE;
            case FALSE -> dev.brms.eris.bridge.PermissionDefault.FALSE;
            case OP -> dev.brms.eris.bridge.PermissionDefault.OP;
            case NOT_OP -> dev.brms.eris.bridge.PermissionDefault.NOT_OP;
        };
    }
}
