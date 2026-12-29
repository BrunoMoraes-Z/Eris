// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedPluginManager;
import dev.brms.eris.plugin.LoadedPlugin;
import dev.brms.eris.plugin.PluginRuntime;
import dev.brms.eris.plugin.PluginState;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.event.EventInvoker;
import dev.brms.eris.plugin.event.ListenerInvokers;
import dev.brms.eris.plugin.event.ListenerRegistry;
import io.papermc.paper.plugin.configuration.PluginMeta;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.permissions.Permissible;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;

/**
 * {@code PluginManager} over Bukkit's {@code HandlerList}, which is the only listener registry
 * (ADR-042), so {@code HandlerList.unregisterAll} and {@code getRegisteredListeners} behave as on
 * Paper. Listener scanning follows {@code SimplePluginManager.createRegisteredListeners} (public
 * and declared methods annotated {@code \@EventHandler}); handlers are bound with {@code
 * LambdaMetafactory}. Dispatch follows Paper's {@code PaperEventManager#callEvent}: the baked array
 * of the event's list, listeners of disabled plugins skipped, each call through the plugin's
 * failure boundary.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
final class ErisPluginManager extends UnsupportedPluginManager implements ListenerRegistry {

    private final ErisServer server;
    private final java.util.logging.Logger logger;
    private final java.util.concurrent.atomic.AtomicBoolean recancelWarned =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * The {@code SimplePluginManager} plugins are handed. Its four public fields <em>are</em> the
     * permission registry (ADR-014, Amendment D.3): a permission plugin replaces them by
     * reflection, so every operation reads the field again.
     */
    @SuppressWarnings("removal") // deprecated for removal in the API; plugins still cast to it
    private final org.bukkit.plugin.SimplePluginManager simple;

    private final Map<String, Permission> ownPermissions;

    private Map<?, ?> seenPermissions;
    private Map<?, ?> seenDefaults;
    private final ClassValue<Class<?>> registrationClasses =
            new ClassValue<>() {
                @Override
                protected Class<?> computeValue(Class<?> type) {
                    return findRegistrationClass(type.asSubclass(Event.class));
                }
            };
    private final ClassValue<HandlerList> registrationLists =
            new ClassValue<>() {
                @Override
                protected HandlerList computeValue(Class<?> type) {
                    return handlerList(registrationClasses.get(type));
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

    private final ServerExceptions exceptions;

    @SuppressWarnings({"removal", "this-escape"})
    ErisPluginManager(ErisServer server) {
        this.server = server;
        this.logger = server.getLogger();
        this.exceptions = new ServerExceptions(this, logger);
        this.commandMap = server.simpleCommandMap();
        // Paper hands plugins a real SimplePluginManager that delegates to its own manager through
        // the public field paperPluginManager (SkinsRestorer casts to SimplePluginManager, and the
        // class is final, so a subclass cannot stand in); Eris does the same with this manager.
        this.simple = new org.bukkit.plugin.SimplePluginManager(server, server.simpleCommandMap());
        this.simple.paperPluginManager = this;
        this.ownPermissions = simple.permissions;
        this.seenPermissions = simple.permissions;
        this.seenDefaults = simple.defaultPerms;
    }

    /** What {@code Server#getPluginManager} returns. */
    @SuppressWarnings("removal")
    org.bukkit.plugin.SimplePluginManager simple() {
        return simple;
    }

    void attach(PluginRuntime runtime) {
        this.runtime = runtime;
    }

    FailureBoundary boundaryOf(Plugin plugin) {
        // No Optional and no lambda: permission checks of a replaced permissible come through here.
        LoadedPlugin loaded = runtime.find(plugin.getName());
        if (loaded == null) {
            throw new IllegalPluginAccessException("Unknown plugin " + plugin.getName());
        }
        return loaded.boundary();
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
     * event is marked cancelled first and the cancel is re-asserted after every handler, so a
     * plugin cannot lift the veto. The event must be {@link Cancellable} in that case.
     */
    void dispatch(Event event, boolean vetoed) {
        dispatch(event, vetoed, null);
    }

    /** {@link #callEvent}, with {@code after} run after each listener, to tell them apart. */
    void dispatch(Event event, java.util.function.Consumer<RegisteredListener> after) {
        dispatch(event, false, after);
    }

    private void dispatch(
            Event event, boolean vetoed, java.util.function.Consumer<RegisteredListener> after) {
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
        }
        // One volatile read of an array that is rebuilt only after a registration changed.
        for (RegisteredListener registered : event.getHandlers().getRegisteredListeners()) {
            if (!registered.getPlugin().isEnabled()
                    || registered.isIgnoringCancelled()
                            && event instanceof Cancellable cancellable
                            && cancellable.isCancelled()) {
                continue;
            }
            if (registered instanceof ErisRegisteredListener own) {
                own.boundary().invoke(own, event);
            } else {
                callByHand(registered, event);
            }
            if (vetoed && !((Cancellable) event).isCancelled()) {
                recancel(event);
            }
            if (after != null) {
                after.accept(registered);
            }
        }
    }

    /** Where the failures of handlers, tasks, commands and enables are reported. */
    ServerExceptions exceptions() {
        return exceptions;
    }

    private LoadedPlugin loaded(RegisteredListener registered) {
        return runtime.find(registered.getPlugin().getName());
    }

    /**
     * A {@code RegisteredListener} a plugin put on a list itself. A plugin Eris does not know (one
     * a plugin implemented) has no boundary, so its failures are only logged.
     */
    private void callByHand(RegisteredListener registered, Event event) {
        EventInvoker call =
                e -> {
                    try {
                        registered.callEvent((Event) e);
                    } catch (Throwable t) {
                        if (loaded(registered) != null) {
                            exceptions.eventFailed(registered, (Event) e, t);
                        }
                        throw t;
                    }
                };
        LoadedPlugin loaded = loaded(registered);
        if (loaded != null) {
            loaded.boundary().invoke(call, event);
            return;
        }
        try {
            call.invoke(event);
        } catch (Throwable t) {
            exceptions.eventFailed(registered, event, t);
            logger.log(
                    Level.SEVERE,
                    "Could not pass event "
                            + event.getEventName()
                            + " to "
                            + registered.getPlugin().getName(),
                    t);
        }
    }

    /**
     * Re-asserts a mod's veto after a plugin listener lifted it. A custom event whose {@code
     * setCancelled} throws must not break the dispatch, so the failure is logged once.
     */
    private void recancel(Event event) {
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
        for (RegisteredListener registered : registrationLists.get(type).getRegisteredListeners()) {
            if (!registered.isIgnoringCancelled()) {
                return true;
            }
        }
        return false;
    }

    /** Whether a hook must build its event: any listener, or a cancel-aware one when vetoed. */
    boolean wants(Class<? extends Event> type, boolean vetoed) {
        return vetoed ? hasCancelAwareListeners(type) : hasListeners(type);
    }

    /** Whether any handler listens to {@code type}; lets hooks skip building events. */
    boolean hasListeners(Class<? extends Event> type) {
        return registrationLists.get(type).getRegisteredListeners().length != 0;
    }

    /**
     * Drops the listeners of the plugin whose boundary is {@code owner}. It is what {@code
     * HandlerList.unregisterAll(plugin)} does, and it releases the plugin's class loader.
     */
    @Override
    public void unregisterAll(Object owner) {
        for (LoadedPlugin loaded : runtime.plugins()) {
            if (loaded.boundary() == owner) {
                Plugin plugin = bukkitPlugin(loaded);
                if (plugin != null) {
                    removeListeners(plugin);
                }
                return;
            }
        }
    }

    /**
     * {@code HandlerList.unregisterAll(plugin)}, which asks every registration of every list for
     * its plugin's {@code equals}: a registration another plugin made by hand with a null or broken
     * {@code Plugin} makes it throw, and must not stop this plugin's cleanup.
     */
    private void removeListeners(Plugin plugin) {
        try {
            HandlerList.unregisterAll(plugin);
        } catch (Throwable t) {
            logger.log(
                    Level.SEVERE,
                    "A broken listener registration stopped HandlerList.unregisterAll for "
                            + plugin.getName()
                            + "; removing its listeners one by one",
                    t);
            for (HandlerList list : HandlerList.getHandlerLists()) {
                removeFrom(list, plugin);
            }
        }
    }

    private void removeFrom(HandlerList list, Plugin plugin) {
        for (RegisteredListener registered : list.getRegisteredListeners()) {
            try {
                if (plugin.equals(registered.getPlugin())) {
                    // The bulk removal may have dropped it already and left the baked array stale;
                    // registering forces a new bake, and the unregister removes it either way.
                    list.unregister(registered);
                    list.register(registered);
                    list.unregister(registered);
                }
            } catch (Throwable t) {
                logger.log(Level.SEVERE, "Could not remove a listener of " + plugin.getName(), t);
            }
        }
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
                registrationLists
                        .get(parameter)
                        .register(
                                ErisRegisteredListener.handler(
                                        listener,
                                        parameter,
                                        ListenerInvokers.create(listener, method),
                                        handler.priority(),
                                        plugin,
                                        handler.ignoreCancelled(),
                                        boundary,
                                        exceptions));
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
        registrationLists
                .get(event)
                .register(
                        ErisRegisteredListener.executor(
                                listener,
                                executor,
                                priority,
                                plugin,
                                ignoreCancelled,
                                boundary,
                                exceptions));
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

    /** The static {@code getHandlerList} of a registration class, as Paper reads it. */
    private static HandlerList handlerList(Class<?> registration) {
        try {
            Method method = registration.getDeclaredMethod("getHandlerList");
            method.setAccessible(true);
            return (HandlerList) method.invoke(null);
        } catch (Exception e) {
            // As Paper's getEventListeners: a non-static getHandlerList fails here with an NPE.
            throw new IllegalPluginAccessException(e.toString());
        }
    }

    // --- Permission registry and default subscriptions (Bukkit's SimplePluginManager) ----------
    //
    // The maps are read from the fields of the SimplePluginManager on every operation and used
    // with exactly the calls Paper's PaperPermissionManager makes: a permission plugin that
    // replaces them (LuckPerms) supports no other (ADR-014, Amendment D.2).

    /**
     * Whether {@code container} is one of the plain JDK classes Eris and Bukkit create. Only those
     * are synchronised on: a plugin's container is foreign code that takes its own locks and may
     * call back, so it is called without any Eris lock (Amendment D.3.5).
     */
    private static boolean plain(Object container) {
        Class<?> type = container.getClass();
        return type == java.util.HashMap.class
                || type == java.util.LinkedHashMap.class
                || type == java.util.LinkedHashSet.class
                || type == java.util.WeakHashMap.class;
    }

    private static <T> T guarded(Object container, java.util.function.Supplier<T> body) {
        if (plain(container)) {
            synchronized (container) {
                return body.get();
            }
        }
        return body.get();
    }

    private static String lower(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** Whether a plugin replaced the permission or default map since the last look. */
    @SuppressWarnings("removal")
    boolean registryTakenOver() {
        return simple.permissions != ownPermissions;
    }

    synchronized boolean registryReplaced() {
        if (simple.permissions == seenPermissions && simple.defaultPerms == seenDefaults) {
            return false;
        }
        seenPermissions = simple.permissions;
        seenDefaults = simple.defaultPerms;
        return true;
    }

    private void changed(java.util.Collection<String> names) {
        registryReplaced(); // this change is read from the current maps
        server.permissions().registryChanged(names);
    }

    /**
     * One new permission. A rebuild of the expanded defaults walks every default tree, and a plugin
     * may register one permission per material (EssentialsX, its hat nodes), so it is skipped when
     * the permission cannot change them.
     */
    private void added(String name, Permission permission) {
        boolean isDefault = defaultFor(permission, true) || defaultFor(permission, false);
        boolean replaced = registryReplaced();
        server.permissions()
                .registryAdded(name, replaced || isDefault, !permission.getChildren().isEmpty());
    }

    @Override
    @SuppressWarnings("removal")
    public Permission getPermission(String name) {
        Map<String, Permission> map = simple.permissions;
        String key = lower(name);
        return guarded(map, () -> map.get(key));
    }

    @Override
    public void addPermission(Permission permission) {
        String name = define(permission);
        added(name, permission);
        dirtyDefaults(permission);
    }

    @Override
    public void addPermissions(List perms) {
        List<String> names = new ArrayList<>();
        try {
            for (Object permission : perms) {
                names.add(define((Permission) permission));
            }
        } finally {
            changed(names);
        }
        dirtyPermissibles();
    }

    /** Puts one permission into the registry; a duplicate is an error, as in Bukkit. */
    @SuppressWarnings("removal")
    private String define(Permission permission) {
        String name = lower(permission.getName());
        Map<String, Permission> map = simple.permissions;
        boolean added =
                guarded(
                        map,
                        () -> {
                            if (map.containsKey(name)) {
                                return false;
                            }
                            map.put(name, permission);
                            return true;
                        });
        if (!added) {
            throw new IllegalArgumentException("The permission " + name + " is already defined!");
        }
        addDefault(permission);
        return name;
    }

    /**
     * Declares a server-owned tree of two levels below {@code top}, as Paper's {@code
     * DefaultPermissions#registerPermission(perm, parent)} does: a name that is already defined is
     * kept silently and still becomes a child. One rebuild of the defaults for the whole tree.
     */
    void addCorePermissions(Permission top, Permission parent, List<Permission> leaves) {
        List<String> names = new ArrayList<>(leaves.size() + 2);
        Permission root = defineIfAbsent(top, names);
        Permission middle = defineIfAbsent(parent, names);
        root.getChildren().put(lower(middle.getName()), true);
        for (Permission leaf : leaves) {
            middle.getChildren().put(lower(leaf.getName()), true);
            defineIfAbsent(leaf, names);
        }
        changed(names);
        dirtyPermissibles();
    }

    /**
     * The registered permission of that name, defining it first when there is none. The name is
     * reported as changed either way, so the node specs follow new children.
     */
    private Permission defineIfAbsent(Permission permission, List<String> changed) {
        String name = lower(permission.getName());
        changed.add(name);
        Permission existing = getPermission(name);
        if (existing != null) {
            return existing;
        }
        define(permission);
        return permission;
    }

    /** Registers the permissions a plugin declares, logging (not throwing) on a duplicate. */
    void addPluginPermissions(Plugin plugin, List<Permission> declared) {
        List<String> names = new ArrayList<>();
        for (Permission permission : declared) {
            try {
                names.add(define(permission));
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
        changed(names);
        dirtyPermissibles();
    }

    @Override
    public void removePermission(Permission permission) {
        removePermission(permission.getName());
    }

    /**
     * Only the permission map changes, as on Paper: a removed permission that was a default stays
     * one and nobody is recalculated (Amendment D.3.4).
     */
    @Override
    @SuppressWarnings("removal")
    public void removePermission(String name) {
        String key = lower(name);
        Map<String, Permission> map = simple.permissions;
        if (guarded(map, () -> map.remove(key)) != null) {
            changed(List.of(key));
        }
    }

    @Override
    @SuppressWarnings("removal")
    public void clearPermissions() {
        Map<String, Permission> map = simple.permissions;
        List<String> names = new ArrayList<>();
        guarded(
                map,
                () -> {
                    for (Permission permission : map.values()) {
                        names.add(lower(permission.getName()));
                    }
                    map.clear();
                    return null;
                });
        Map<Boolean, Set<Permission>> defaults = simple.defaultPerms;
        guarded(
                defaults,
                () -> {
                    defaults.get(true).clear();
                    defaults.get(false).clear();
                    return null;
                });
        changed(names);
    }

    @Override
    @SuppressWarnings("removal")
    public Set getPermissions() {
        Map<String, Permission> map = simple.permissions;
        return guarded(map, () -> com.google.common.collect.ImmutableSet.copyOf(map.values()));
    }

    @Override
    @SuppressWarnings("removal")
    public Set getDefaultPermissions(boolean op) {
        Map<Boolean, Set<Permission>> defaults = simple.defaultPerms;
        return guarded(
                defaults, () -> com.google.common.collect.ImmutableSet.copyOf(defaults.get(op)));
    }

    @Override
    @SuppressWarnings("removal")
    public void recalculatePermissionDefaults(Permission permission) {
        if (permission == null) {
            return;
        }
        String name = lower(permission.getName());
        Map<String, Permission> map = simple.permissions;
        if (!guarded(map, () -> map.containsKey(name))) {
            return;
        }
        Map<Boolean, Set<Permission>> defaults = simple.defaultPerms;
        guarded(
                defaults,
                () -> {
                    defaults.get(true).remove(permission);
                    defaults.get(false).remove(permission);
                    return null;
                });
        addDefault(permission);
        changed(List.of(name));
        dirtyDefaults(permission);
    }

    private static boolean defaultFor(Permission permission, boolean op) {
        PermissionDefault value = permission.getDefault();
        return value == PermissionDefault.TRUE
                || value == (op ? PermissionDefault.OP : PermissionDefault.NOT_OP);
    }

    @SuppressWarnings("removal")
    private void addDefault(Permission permission) {
        Map<Boolean, Set<Permission>> defaults = simple.defaultPerms;
        for (boolean op : new boolean[] {true, false}) {
            if (defaultFor(permission, op)) {
                guarded(defaults, () -> defaults.get(op).add(permission));
            }
        }
    }

    private void dirtyDefaults(Permission permission) {
        for (boolean op : new boolean[] {true, false}) {
            if (defaultFor(permission, op)) {
                dirtyPermissibles(op);
            }
        }
    }

    private void dirtyPermissibles() {
        dirtyPermissibles(true);
        dirtyPermissibles(false);
    }

    private void dirtyPermissibles(boolean op) {
        // A copy: the permissibles are called with no lock held.
        for (Object permissible : getDefaultPermSubscriptions(op)) {
            ((Permissible) permissible).recalculatePermissions();
        }
        server.permissions().refreshAll();
    }

    @Override
    @SuppressWarnings("removal")
    public void subscribeToPermission(String permission, Permissible permissible) {
        Map<String, Map<Permissible, Boolean>> subs = simple.permSubs;
        String key = lower(permission);
        guarded(
                subs,
                () ->
                        subs.computeIfAbsent(key, k -> new java.util.WeakHashMap<>())
                                .put(permissible, true));
    }

    @Override
    @SuppressWarnings("removal")
    public void unsubscribeFromPermission(String permission, Permissible permissible) {
        unsubscribe(simple.permSubs, lower(permission), permissible);
    }

    @Override
    @SuppressWarnings("removal")
    public Set getPermissionSubscriptions(String permission) {
        return subscribers(simple.permSubs, lower(permission));
    }

    @Override
    @SuppressWarnings("removal")
    public void subscribeToDefaultPerms(boolean op, Permissible permissible) {
        Map<Boolean, Map<Permissible, Boolean>> subs = simple.defSubs;
        guarded(
                subs,
                () ->
                        subs.computeIfAbsent(op, k -> new java.util.WeakHashMap<>())
                                .put(permissible, true));
    }

    @Override
    @SuppressWarnings("removal")
    public void unsubscribeFromDefaultPerms(boolean op, Permissible permissible) {
        unsubscribe(simple.defSubs, op, permissible);
    }

    @Override
    @SuppressWarnings("removal")
    public Set getDefaultPermSubscriptions(boolean op) {
        return subscribers(simple.defSubs, op);
    }

    private static <K> void unsubscribe(
            Map<K, Map<Permissible, Boolean>> subs, K key, Permissible permissible) {
        guarded(
                subs,
                () -> {
                    Map<Permissible, Boolean> map = subs.get(key);
                    if (map != null) {
                        map.remove(permissible);
                        if (map.isEmpty()) {
                            subs.remove(key);
                        }
                    }
                    return null;
                });
    }

    private static <K> Set<Permissible> subscribers(Map<K, Map<Permissible, Boolean>> subs, K key) {
        return guarded(
                subs,
                () -> {
                    Map<Permissible, Boolean> map = subs.get(key);
                    return map == null
                            ? Set.of()
                            : com.google.common.collect.ImmutableSet.copyOf(map.keySet());
                });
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
