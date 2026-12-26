// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.meta.config.ErisConfigDefaults;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.logging.Level;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.yaml.snakeyaml.external.biz.base64Coder.Base64Coder;

/**
 * ADR-061: makes EssentialsX's {@code /createkit} store every item in its NBT serialization form,
 * through EssentialsX's own public API ({@code IItemDb#registerResolver}); neither its config nor
 * its classes are touched. EssentialsX asks the resolvers to serialize an item before writing its
 * human-readable form, and decodes a kit line that starts with {@code @} whatever its settings. The
 * resolver resolves no names, so {@code /give}, {@code /item} and {@code /worth} are unchanged.
 */
final class EssentialsKitNbt {

    static final String PLUGIN = "Essentials";
    static final String KEY = "essentials-nbt-createkit";
    private static final String NAME = "eris-nbt-createkit";

    private EssentialsKitNbt() {}

    /** Called after a plugin's {@code onEnable}. Never throws. */
    static void afterEnable(ErisServer server, Plugin plugin) {
        if (!PLUGIN.equals(plugin.getName())
                || !PluginsConfig.flag(
                        server.getPluginsFolder().toPath(),
                        KEY,
                        ErisConfigDefaults.ESSENTIALS_NBT_CREATEKIT)) {
            return;
        }
        try {
            register(plugin);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
            Throwable cause =
                    failed instanceof InvocationTargetException wrapped
                            ? wrapped.getCause()
                            : failed;
            server.getLogger()
                    .log(
                            Level.WARNING,
                            "Could not make /createkit of "
                                    + plugin.getName()
                                    + " store items as NBT; it keeps its own format",
                            cause);
        }
    }

    private static void register(Plugin essentials) throws ReflectiveOperationException {
        ClassLoader loader = essentials.getClass().getClassLoader();
        Class<?> itemDb = Class.forName("net.ess3.api.IItemDb", false, loader);
        Class<?> resolver = Class.forName("net.ess3.api.IItemDb$ItemResolver", false, loader);
        Object db = essentials.getClass().getMethod("getItemDb").invoke(essentials);
        boolean present =
                (boolean)
                        itemDb.getMethod("isResolverPresent", Plugin.class, String.class)
                                .invoke(db, essentials, NAME);
        if (present) {
            return;
        }
        itemDb.getMethod("registerResolver", Plugin.class, String.class, resolver)
                .invoke(
                        db,
                        essentials,
                        NAME,
                        Proxy.newProxyInstance(loader, new Class<?>[] {resolver}, handler()));
    }

    /** {@code ItemResolver}: resolves no name, serializes to {@code @<base64>}. */
    private static InvocationHandler handler() {
        return (proxy, method, args) ->
                switch (method.getName()) {
                    case "apply" -> null;
                    case "serialize" -> serialize((ItemStack) args[0]);
                    case "getNames" -> List.of();
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> NAME;
                    default ->
                            method.isDefault()
                                    ? InvocationHandler.invokeDefault(proxy, method, args)
                                    : null;
                };
    }

    /** The line of an item, or null to leave it to EssentialsX. */
    static String serialize(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return null;
        }
        try {
            return "@" + Base64Coder.encodeLines(item.serializeAsBytes());
        } catch (RuntimeException unavailable) {
            return null; // for example off the server thread: EssentialsX's own format
        }
    }
}
