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
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.permissions.Permission;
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
    private final ConcurrentHashMap<String, Permission> permissions = new ConcurrentHashMap<>();
    private final ClassValue<Class<?>> registrationClasses =
            new ClassValue<>() {
                @Override
                protected Class<?> computeValue(Class<?> type) {
                    return findRegistrationClass(type.asSubclass(Event.class));
                }
            };
    private volatile PluginRuntime runtime;

    ErisPluginManager(ErisServer server, EventBus bus) {
        this.server = server;
        this.bus = bus;
        this.logger = server.getLogger();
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
        return runtime.plugin(name).map(ErisPluginManager::bukkitPlugin).orElse(null);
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
        return runtime.plugin(name).map(p -> p.state() == PluginState.ENABLED).orElse(false);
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
        bus.post(registrationClasses.get(event.getClass()), event);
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

    // --- Permissions: a flat in-memory registry, enough for descriptors and PluginCommand. ---

    @Override
    public Permission getPermission(String name) {
        return permissions.get(name.toLowerCase(Locale.ROOT));
    }

    @Override
    public void addPermission(Permission permission) {
        permissions.put(permission.getName().toLowerCase(Locale.ROOT), permission);
    }

    @Override
    public void removePermission(Permission permission) {
        permissions.remove(permission.getName().toLowerCase(Locale.ROOT));
    }

    @Override
    public void removePermission(String name) {
        permissions.remove(name.toLowerCase(Locale.ROOT));
    }

    @Override
    public Set getPermissions() {
        return Set.copyOf(permissions.values());
    }
}
