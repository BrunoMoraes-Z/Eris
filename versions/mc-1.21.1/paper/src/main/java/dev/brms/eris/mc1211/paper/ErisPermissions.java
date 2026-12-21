// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.plugin.boundary.FailureBoundary;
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
    private final ThreadLocal<boolean[]> inProvider = ThreadLocal.withInitial(() -> new boolean[1]);
    private volatile List<RegisteredServiceProvider<PermissionProvider>> serviceProviders =
            List.of();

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
     * {@code hasPermission(Permission)}: Bukkit uses the given object's own default when the node
     * is not set. An unregistered object is answered from the explicit attachment value, else from
     * the object's default; a registered node goes through the bridge like a string.
     */
    boolean has(UUID uuid, Permission permission) {
        String name = permission.getName().toLowerCase(Locale.ROOT);
        if (bridge.node(name).isPresent()) {
            return has(uuid, name);
        }
        // Mod and plugin providers may still have an opinion; only then fall back to the object's
        // own default, never to operator status alone.
        Tri explicit = bridge.checkExplicit(uuid, name);
        if (explicit.isDefined()) {
            return explicit == Tri.TRUE;
        }
        return permission.getDefault().getValue(bridge.isOp(uuid));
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
                recalculate(subject);
            }
        });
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

    private Tri explicitAnswer(UUID subject, String node) {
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
                return replacementAnswer(current, node);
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
     * Asks a permissible a plugin swapped in. This runs on whatever thread a mod's permission check
     * runs on, and the code is a plugin's, so it goes through the owning plugin's failure boundary
     * like a service provider does. The owner is the plugin whose class loader defined the class; a
     * permissible that no plugin owns is never called. A failure, an unknown owner or a nested call
     * from inside the replacement answers "undefined".
     */
    private Tri replacementAnswer(PermissibleBase current, String node) {
        ConfiguredPluginClassLoader loader = owningLoader(current.getClass().getClassLoader());
        if (loader == null || loader.getPlugin() == null) {
            return Tri.UNDEFINED;
        }
        FailureBoundary boundary = boundaryOf(loader.getPlugin());
        boolean[] guard = inProvider.get();
        if (boundary == null || guard[0]) {
            return Tri.UNDEFINED;
        }
        guard[0] = true;
        try {
            Tri[] answer = {Tri.UNDEFINED};
            boundary.guarded(
                    "replaced permissible",
                    () ->
                            answer[0] =
                                    current.isPermissionSet(node)
                                            ? Tri.of(current.hasPermission(node))
                                            : Tri.UNDEFINED);
            return answer[0];
        } finally {
            guard[0] = false;
        }
    }

    private Tri serviceAnswer(UUID subject, String node) {
        List<RegisteredServiceProvider<PermissionProvider>> providers = serviceProviders;
        if (providers.isEmpty()) {
            return Tri.UNDEFINED;
        }
        boolean[] guard = inProvider.get();
        if (guard[0]) {
            return Tri.UNDEFINED;
        }
        guard[0] = true;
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
            guard[0] = false;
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

    // --- Node registry --------------------------------------------------------------------

    /** Registers (or refreshes) a plugin-owned node; a node a mod already owns keeps its owner. */
    void registerNode(Permission permission) {
        main.execute(() -> {
            registerNodeNow(permission);
            scheduleDefaultsRefresh();
        });
    }

    private final java.util.concurrent.atomic.AtomicBoolean defaultsPending =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** One refresh for any number of registrations in the same pass of the queue. */
    private void scheduleDefaultsRefresh() {
        if (defaultsPending.compareAndSet(false, true)) {
            main.execute(this::refreshDefaults);
        }
    }

    /**
     * Bukkit gives a player every permission that is a default for them <em>and every child of one
     * with a true value</em> (PermissibleBase#recalculatePermissions expands the children of the
     * default permissions): a plugin that declares {@code shop.*} as default true with children
     * {@code shop.buy} and {@code shop.sell} grants those to every player without declaring them
     * default itself. The bridge's DEFAULT provider answers from one default per node, so the node
     * keeps the union of its own default and the ones it inherits (non-operators and operators
     * tracked separately, then mapped back to one {@link PermissionDefault}). Verified against
     * Paper with ChestShop, whose {@code ChestShop.shop.buy} has no default of its own.
     */
    private void refreshDefaults() {
        defaultsPending.set(false);
        org.bukkit.plugin.PluginManager manager = server.getPluginManager();
        Map<String, Integer> granted = new java.util.HashMap<>();
        for (Object root : manager.getDefaultPermissions(false)) {
            spreadDefault((Permission) root, 1, granted, new java.util.HashSet<>());
        }
        for (Object root : manager.getDefaultPermissions(true)) {
            spreadDefault((Permission) root, 2, granted, new java.util.HashSet<>());
        }
        for (Permission permission : manager.getPermissions()) {
            String name = permission.getName().toLowerCase(Locale.ROOT);
            Optional<PermissionNodeSpec> spec = bridge.node(name);
            if (spec.isEmpty() || spec.get().owner() != ProviderKind.PLUGIN) {
                continue;
            }
            dev.brms.eris.bridge.PermissionDefault effective =
                    switch (granted.getOrDefault(name, 0)) {
                        case 3 -> dev.brms.eris.bridge.PermissionDefault.TRUE;
                        case 2 -> dev.brms.eris.bridge.PermissionDefault.OP;
                        case 1 -> dev.brms.eris.bridge.PermissionDefault.NOT_OP;
                        default -> dev.brms.eris.bridge.PermissionDefault.FALSE;
                    };
            if (effective != spec.get().defaultValue()) {
                bridge.registerNode(
                        new PermissionNodeSpec(
                                name, spec.get().description(), effective, ProviderKind.PLUGIN));
            }
        }
    }

    private void spreadDefault(
            Permission permission,
            int bits,
            Map<String, Integer> granted,
            java.util.Set<String> visited) {
        String name = permission.getName().toLowerCase(Locale.ROOT);
        granted.merge(name, bits, (a, b) -> a | b);
        if (!visited.add(name)) {
            return;
        }
        for (Map.Entry<String, Boolean> child : permission.getChildren().entrySet()) {
            if (!child.getValue()) {
                continue;
            }
            Permission known = server.getPluginManager().getPermission(child.getKey());
            if (known != null) {
                spreadDefault(known, bits, granted, visited);
            } else {
                granted.merge(child.getKey().toLowerCase(Locale.ROOT), bits, (a, b) -> a | b);
            }
        }
    }

    private void registerNodeNow(Permission permission) {
        String name = permission.getName().toLowerCase(Locale.ROOT);
        Optional<PermissionNodeSpec> existing = bridge.node(name);
        if (existing.isPresent() && existing.get().owner() == ProviderKind.MOD) {
            if (reportedMod.add(name)) {
                server.getLogger()
                        .log(
                                Level.INFO,
                                "Permission {0} is already registered by a mod; the mod keeps it"
                                        + " and the plugin declaration is ignored",
                                name);
            }
            return;
        }
        bridge.registerNode(
                new PermissionNodeSpec(
                        name,
                        permission.getDescription(),
                        defaultOf(permission.getDefault()),
                        ProviderKind.PLUGIN));
    }

    /** Whether a mod already owns the node (ADR-014); such a node is never overridden. */
    boolean ownedByMod(String name) {
        return bridge.node(name.toLowerCase(Locale.ROOT))
                .filter(spec -> spec.owner() == ProviderKind.MOD)
                .isPresent();
    }

    void unregisterNode(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        main.execute(() -> {
            Optional<PermissionNodeSpec> existing = bridge.node(key);
            if (existing.isPresent() && existing.get().owner() == ProviderKind.PLUGIN) {
                bridge.unregisterNode(key);
            }
        });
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
