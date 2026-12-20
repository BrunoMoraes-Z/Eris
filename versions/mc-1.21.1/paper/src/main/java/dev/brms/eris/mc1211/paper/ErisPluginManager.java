// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedPluginManager;
import dev.brms.eris.plugin.LoadedPlugin;
import dev.brms.eris.plugin.PluginRuntime;
import dev.brms.eris.plugin.PluginState;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.event.EventBus;
import dev.brms.eris.plugin.event.EventInvoker;
import dev.brms.eris.plugin.event.ListenerInvokers;
import io.papermc.paper.plugin.configuration.PluginMeta;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.permissions.Permissible;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;

/**
 * {@code PluginManager} over the runtime event bus. Listener scanning follows {@code
 * SimplePluginManager.createRegisteredListeners} (public and declared methods annotated {@code
 * \@EventHandler}); handlers are bound with {@code LambdaMetafactory} and dispatched through each
 * plugin's failure boundary.
 *
 * <p>Known difference: registrations live in the runtime bus, not in Bukkit's {@code HandlerList},
 * so {@code HandlerList.getRegisteredListeners()} and {@code HandlerList.unregisterAll()} do not
 * see them. {@link #disablePlugin} removes a plugin's handlers.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
final class ErisPluginManager extends UnsupportedPluginManager {

    private final ErisServer server;
    private final EventBus bus;
    private final java.util.logging.Logger logger;
    private final java.util.concurrent.atomic.AtomicBoolean recancelWarned =
            new java.util.concurrent.atomic.AtomicBoolean();
    private final ConcurrentHashMap<String, Permission> permissions = new ConcurrentHashMap<>();
    // Permissions granted by default, keyed by "for operators" (OP, TRUE) and "for others"
    // (NOT_OP, TRUE); the subscribers are the permissibles to recalculate when they change.
    private final Map<Boolean, Set<Permission>> defaultPerms =
            Map.of(true, ConcurrentHashMap.newKeySet(), false, ConcurrentHashMap.newKeySet());
    private final Map<Boolean, Set<Permissible>> defaultSubs =
            Map.of(true, ConcurrentHashMap.newKeySet(), false, ConcurrentHashMap.newKeySet());
    private final ConcurrentHashMap<String, Set<Permissible>> permSubs = new ConcurrentHashMap<>();
    private final ClassValue<Class<?>> registrationClasses =
            new ClassValue<>() {
                @Override
                protected Class<?> computeValue(Class<?> type) {
                    return findRegistrationClass(type.asSubclass(Event.class));
                }
            };

    // Spigot's SimplePluginManager keeps its command map in a private field of this name and a
    // number of plugins read it by reflection on servers where PaperLib reports "not Paper"
    // (WorldEdit's CommandRegistration, ACF-style libraries). The field is the same map the
    // server hands out through Server#getCommandMap; nothing in Eris reads it.
    @SuppressWarnings({"unused", "FieldCanBeLocal"})
    private final org.bukkit.command.SimpleCommandMap commandMap;

    private volatile PluginRuntime runtime;
    private volatile java.util.function.Consumer<Class<?>> registrationListener = type -> {};

    ErisPluginManager(ErisServer server, EventBus bus) {
        this.server = server;
        this.bus = bus;
        this.logger = server.getLogger();
        this.commandMap = server.simpleCommandMap();
    }

    void attach(PluginRuntime runtime) {
        this.runtime = runtime;
    }

    FailureBoundary boundaryOf(Plugin plugin) {
        return runtime.plugin(plugin.getName())
                .orElseThrow(() ->
                        new IllegalPluginAccessException("Unknown plugin " + plugin.getName()))
                .boundary();
    }

    private static Plugin bukkitPlugin(LoadedPlugin loaded) {
        return loaded.instance() instanceof PaperPluginInstance instance ? instance.plugin() : null;
    }

    @Override
    public Plugin getPlugin(String name) {
        LoadedPlugin found = lookup(name);
        return found == null ? null : bukkitPlugin(found);
    }

    /**
     * Paper's lookup: the name with spaces as underscores, case-insensitive, and then the names a
     * plugin lists under {@code provides} (PaperPluginInstanceManager#loadPlugin registers each
     * with putIfAbsent, so a real plugin of that name wins). A plugin that provides WorldEdit is
     * what {@code getPlugin("WorldEdit")} returns.
     */
    private LoadedPlugin lookup(String name) {
        if (name == null) {
            return null;
        }
        LoadedPlugin exact = runtime.plugin(name).orElse(null);
        if (exact != null) {
            return exact;
        }
        String wanted = name.replace(' ', '_').toLowerCase(java.util.Locale.ROOT);
        LoadedPlugin provider = null;
        for (LoadedPlugin loaded : runtime.plugins()) {
            if (loaded.name().replace(' ', '_').toLowerCase(java.util.Locale.ROOT).equals(wanted)) {
                return loaded;
            }
            if (provider == null) {
                for (String provided : loaded.descriptor().provides()) {
                    if (provided.toLowerCase(java.util.Locale.ROOT).equals(wanted)) {
                        provider = loaded;
                        break;
                    }
                }
            }
        }
        return provider;
    }

    @Override
    public Plugin[] getPlugins() {
        List<Plugin> all = new ArrayList<>();
        for (LoadedPlugin loaded : runtime.plugins()) {
            Plugin plugin = bukkitPlugin(loaded);
            if (plugin != null) {
                all.add(plugin);
            }
        }
        return all.toArray(new Plugin[0]);
    }

    @Override
    public boolean isPluginEnabled(String name) {
        LoadedPlugin found = lookup(name);
        return found != null && found.state() == PluginState.ENABLED;
    }

    @Override
    public boolean isPluginEnabled(Plugin plugin) {
        return plugin != null && plugin.isEnabled();
    }

    @Override
    public void enablePlugin(Plugin plugin) {
        runtime.plugin(plugin.getName()).ifPresent(runtime::enable);
    }

    @Override
    public void disablePlugin(Plugin plugin) {
        runtime.plugin(plugin.getName()).ifPresent(p -> runtime.disable(p, "disablePlugin"));
        disableListener.run();
    }

    @Override
    public void disablePlugins() {
        runtime.disableAll();
    }

    @Override
    public void clearPlugins() {
        runtime.disableAll();
    }

    @Override
    public void callEvent(Event event) {
        dispatch(event, false);
    }

    /**
     * Dispatches {@code event}; when {@code vetoed} (a mod cancelled the game event, ADR-028) the
     * event is marked cancelled first and the bus re-asserts the cancel after every handler, so a
     * plugin cannot lift the veto. The event must be {@link Cancellable} in that case.
     */
    void dispatch(Event event, boolean vetoed) {
        if (event.isAsynchronous()) {
            if (server.isPrimaryThread()) {
                throw new IllegalStateException(
                        event.getEventName()
                                + " cannot be triggered asynchronously from primary server thread.");
            }
        } else if (!server.isPrimaryThread()) {
            throw new IllegalStateException(
                    event.getEventName()
                            + " cannot be triggered asynchronously from another thread.");
        }
        if (vetoed) {
            ((Cancellable) event).setCancelled(true);
            bus.postVetoed(registrationClasses.get(event.getClass()), event, this::recancel);
        } else {
            bus.post(registrationClasses.get(event.getClass()), event);
        }
    }

    /**
     * Re-asserts a mod's veto after a plugin listener lifted it. A custom event whose {@code
     * setCancelled} throws must not break the dispatch, so the failure is logged once.
     */
    private void recancel(Object event) {
        try {
            ((Cancellable) event).setCancelled(true);
        } catch (Throwable t) {
            if (recancelWarned.compareAndSet(false, true)) {
                logger.log(
                        Level.WARNING,
                        "Could not re-assert a mod's cancel on "
                                + event.getClass().getName()
                                + "; the game action stays cancelled regardless",
                        t);
            }
        }
    }

    /** Whether a handler for {@code type} would run for an event a mod cancelled (ADR-028). */
    boolean hasCancelAwareListeners(Class<? extends Event> type) {
        return bus.hasCancelAwareListeners(registrationClasses.get(type));
    }

    /** Whether a hook must build its event: any listener, or a cancel-aware one when vetoed. */
    boolean wants(Class<? extends Event> type, boolean vetoed) {
        return vetoed ? hasCancelAwareListeners(type) : hasListeners(type);
    }

    /** Whether any handler listens to {@code type}; lets hooks skip building events. */
    boolean hasListeners(Class<? extends Event> type) {
        return bus.hasListeners(registrationClasses.get(type));
    }

    @Override
    public void registerEvents(Listener listener, Plugin plugin) {
        requireEnabled(plugin, listener);
        FailureBoundary boundary = boundaryOf(plugin);
        Set<Method> methods = new LinkedHashSet<>();
        try {
            methods.addAll(List.of(listener.getClass().getMethods()));
            methods.addAll(List.of(listener.getClass().getDeclaredMethods()));
        } catch (NoClassDefFoundError e) {
            logger.log(
                    Level.SEVERE,
                    "Plugin "
                            + plugin.getName()
                            + " has failed to register events for "
                            + listener.getClass()
                            + " because "
                            + e.getMessage()
                            + " does not exist.");
            return;
        }
        for (Method method : methods) {
            EventHandler handler = method.getAnnotation(EventHandler.class);
            if (handler == null || method.isBridge() || method.isSynthetic()) {
                continue;
            }
            Class<?> parameter =
                    method.getParameterCount() == 1 ? method.getParameterTypes()[0] : null;
            if (parameter == null || !Event.class.isAssignableFrom(parameter)) {
                logger.severe(
                        plugin.getName()
                                + " attempted to register an invalid EventHandler method signature \""
                                + method.toGenericString()
                                + "\" in "
                                + listener.getClass());
                continue;
            }
            Class<?> registration = registrationClasses.get(parameter);
            try {
                EventInvoker invoker = ListenerInvokers.create(listener, method);
                if (registration != parameter) {
                    EventInvoker inner = invoker;
                    invoker =
                            event -> {
                                if (parameter.isInstance(event)) {
                                    inner.invoke(event);
                                }
                            };
                }
                bus.register(
                        registration,
                        boundary,
                        handler.priority().ordinal(),
                        handler.ignoreCancelled(),
                        boundary,
                        invoker);
                registrationListener.accept(registration);
            } catch (IllegalAccessException e) {
                logger.log(Level.SEVERE, "Cannot bind " + method + " of " + plugin.getName(), e);
            }
        }
    }

    @Override
    public void registerEvent(
            Class event,
            Listener listener,
            EventPriority priority,
            EventExecutor executor,
            Plugin plugin) {
        registerEvent(event, listener, priority, executor, plugin, false);
    }

    @Override
    public void registerEvent(
            Class event,
            Listener listener,
            EventPriority priority,
            EventExecutor executor,
            Plugin plugin,
            boolean ignoreCancelled) {
        requireEnabled(plugin, listener);
        FailureBoundary boundary = boundaryOf(plugin);
        Class<?> registration = registrationClasses.get(event);
        bus.register(
                registration,
                boundary,
                priority.ordinal(),
                ignoreCancelled,
                boundary,
                e -> {
                    if (event.isInstance(e)) {
                        executor.execute(listener, (Event) e);
                    }
                });
        registrationListener.accept(registration);
    }

    /**
     * Called with the registration class of every handler that is registered, so the binding can
     * subscribe a bridge hook only once a plugin listens for what it fires (a hook with no
     * subscribers costs the game nothing).
     */
    void onRegistration(java.util.function.Consumer<Class<?>> listener) {
        this.registrationListener = listener;
    }

    private volatile Runnable disableListener = () -> {};

    /**
     * Called after {@link #disablePlugin}, which has no registration class to pass: the binding
     * re-evaluates which hooks still have a listener, so hooks unsubscribe with the last one.
     */
    void onDisable(Runnable listener) {
        this.disableListener = listener;
    }

    private static void requireEnabled(Plugin plugin, Listener listener) {
        if (!plugin.isEnabled()) {
            throw new IllegalPluginAccessException(
                    "Plugin attempted to register " + listener + " while not enabled");
        }
    }

    /** Bukkit's "registration class": the closest class that declares {@code getHandlerList}. */
    private static Class<?> findRegistrationClass(Class<? extends Event> type) {
        try {
            type.getDeclaredMethod("getHandlerList");
            return type;
        } catch (NoSuchMethodException e) {
            Class<?> parent = type.getSuperclass();
            if (parent != null && parent != Event.class && Event.class.isAssignableFrom(parent)) {
                return findRegistrationClass(parent.asSubclass(Event.class));
            }
            throw new IllegalPluginAccessException(
                    "Unable to find handler list for event "
                            + type.getName()
                            + ". Static getHandlerList method required!");
        }
    }

    // --- Permission registry and default subscriptions (Bukkit's SimplePluginManager) ----------

    @Override
    public Permission getPermission(String name) {
        return permissions.get(name.toLowerCase(Locale.ROOT));
    }

    @Override
    public void addPermission(Permission permission) {
        define(permission, true);
    }

    @Override
    public void addPermissions(List perms) {
        for (Object permission : perms) {
            define((Permission) permission, false);
        }
        dirtyPermissibles();
    }

    /** Registers one permission; a duplicate is an error, as in Bukkit. */
    private void define(Permission permission, boolean dirty) {
        String name = permission.getName().toLowerCase(Locale.ROOT);
        if (permissions.putIfAbsent(name, permission) != null) {
            throw new IllegalArgumentException("The permission " + name + " is already defined!");
        }
        calculatePermissionDefault(permission, dirty);
        server.permissions().registerNode(permission);
    }

    /** Registers the permissions a plugin declares, logging (not throwing) on a duplicate. */
    void addPluginPermissions(Plugin plugin, List<Permission> declared) {
        for (Permission permission : declared) {
            try {
                define(permission, false);
            } catch (IllegalArgumentException duplicate) {
                logger.log(
                        Level.WARNING,
                        "Plugin "
                                + plugin.getName()
                                + " tried to register permission '"
                                + permission.getName()
                                + "' but it's already registered");
            }
        }
        dirtyPermissibles();
    }

    @Override
    public void removePermission(Permission permission) {
        removePermission(permission.getName());
    }

    @Override
    public void removePermission(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        Permission removed = permissions.remove(key);
        if (removed != null) {
            defaultPerms.get(true).remove(removed);
            defaultPerms.get(false).remove(removed);
            server.permissions().unregisterNode(key);
            dirtyPermissibles();
        }
    }

    @Override
    public void clearPermissions() {
        for (String name : List.copyOf(permissions.keySet())) {
            server.permissions().unregisterNode(name);
        }
        permissions.clear();
        defaultPerms.get(true).clear();
        defaultPerms.get(false).clear();
        dirtyPermissibles();
    }

    @Override
    public Set getPermissions() {
        return Set.copyOf(permissions.values());
    }

    @Override
    public Set getDefaultPermissions(boolean op) {
        return Set.copyOf(defaultPerms.get(op));
    }

    @Override
    public void recalculatePermissionDefaults(Permission permission) {
        if (permission != null
                && permissions.containsKey(permission.getName().toLowerCase(Locale.ROOT))) {
            defaultPerms.get(true).remove(permission);
            defaultPerms.get(false).remove(permission);
            calculatePermissionDefault(permission, true);
            server.permissions().registerNode(permission);
        }
    }

    private void calculatePermissionDefault(Permission permission, boolean dirty) {
        PermissionDefault value = permission.getDefault();
        if (value == PermissionDefault.OP || value == PermissionDefault.TRUE) {
            defaultPerms.get(true).add(permission);
            if (dirty) {
                dirtyPermissibles(true);
            }
        }
        if (value == PermissionDefault.NOT_OP || value == PermissionDefault.TRUE) {
            defaultPerms.get(false).add(permission);
            if (dirty) {
                dirtyPermissibles(false);
            }
        }
    }

    private void dirtyPermissibles() {
        dirtyPermissibles(true);
        dirtyPermissibles(false);
    }

    private void dirtyPermissibles(boolean op) {
        for (Permissible permissible : defaultSubs.get(op)) {
            permissible.recalculatePermissions();
        }
        server.permissions().refreshAll();
    }

    @Override
    public void subscribeToPermission(String permission, Permissible permissible) {
        permSubs.computeIfAbsent(
                        permission.toLowerCase(Locale.ROOT), k -> ConcurrentHashMap.newKeySet())
                .add(permissible);
    }

    @Override
    public void unsubscribeFromPermission(String permission, Permissible permissible) {
        String key = permission.toLowerCase(Locale.ROOT);
        Set<Permissible> subscribers = permSubs.get(key);
        if (subscribers != null) {
            subscribers.remove(permissible);
            if (subscribers.isEmpty()) {
                permSubs.remove(key, subscribers);
            }
        }
    }

    @Override
    public Set getPermissionSubscriptions(String permission) {
        Set<Permissible> subscribers = permSubs.get(permission.toLowerCase(Locale.ROOT));
        return subscribers == null ? Set.of() : Set.copyOf(subscribers);
    }

    @Override
    public void subscribeToDefaultPerms(boolean op, Permissible permissible) {
        defaultSubs.get(op).add(permissible);
    }

    @Override
    public void unsubscribeFromDefaultPerms(boolean op, Permissible permissible) {
        defaultSubs.get(op).remove(permissible);
    }

    @Override
    public Set getDefaultPermSubscriptions(boolean op) {
        return Set.copyOf(defaultSubs.get(op));
    }

    @Override
    public boolean useTimings() {
        return false;
    }

    @Override
    public boolean isTransitiveDependency(PluginMeta plugin, PluginMeta dependency) {
        // Whether `plugin` reaches `dependency` through depend, softdepend and provides.
        Set<String> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<PluginMeta> queue = new java.util.ArrayDeque<>();
        queue.add(plugin);
        while (!queue.isEmpty()) {
            PluginMeta current = queue.poll();
            List<String> names = new ArrayList<>(current.getPluginDependencies());
            names.addAll(current.getPluginSoftDependencies());
            for (String name : names) {
                if (name.equals(dependency.getName())
                        || dependency.getProvidedPlugins().contains(name)) {
                    return true;
                }
                if (seen.add(name)) {
                    Plugin next = getPlugin(name);
                    if (next != null) {
                        queue.add(next.getPluginMeta());
                    }
                }
            }
        }
        return false;
    }
}
