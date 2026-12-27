// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * What the plugin layer may see of the game layer (ADR-007, ADR-013).
 *
 * <p>Two decisions live here and nowhere else, so the security-sensitive gate is touched in one
 * place:
 *
 * <ul>
 *   <li>the allow-list of class-name prefixes served by the game layer ({@link #shared}); every
 *       other class that is not a JDK class is invisible to the whole layer;
 *   <li>a per-plugin {@link Overlay}, an extra, narrower source of classes for one plugin only (the
 *       future per-plugin NMS grant of ADR-013). The default policy has none, so default behaviour
 *       is exactly the allow-list.
 * </ul>
 *
 * <p>Instances are immutable.
 */
public final class ParentPolicy {

    /**
     * The prefixes the game layer shares with the plugin layer today (ADR-007). {@code
     * org.apache.logging.log4j.} (api, spi and core; log4j 2.22.1 in NeoForge 1.21.1) is the
     * server's own logging, as on Paper: a plugin that extends a core class (ChestShop's log
     * filter) acts on the real log, and no second logger context exists in the layer.
     */
    public static final List<String> DEFAULT_SHARED_PREFIXES =
            List.of("dev.brms.eris.bridge.", "dev.brms.eris.plugin.", "org.apache.logging.log4j.");

    /**
     * The binding's own copy of {@code eris-meta} (ADR-032): it rewrites {@code eris.toml}, so no
     * plugin or library class loader may resolve a class or resource under it, whatever the layer
     * holds. The layer loader itself still serves it to the binding.
     */
    public static final String HIDDEN_CLASS_PREFIX = "dev.brms.eris.meta.";

    /** The resource form of {@link #HIDDEN_CLASS_PREFIX}. */
    public static final String HIDDEN_RESOURCE_PREFIX = "dev/brms/eris/meta/";

    /** Whether a class name is hidden from plugin code. */
    public static boolean hiddenClass(String name) {
        return name.startsWith(HIDDEN_CLASS_PREFIX);
    }

    /** Whether a resource name is hidden from plugin code. */
    public static boolean hiddenResource(String name) {
        return name.startsWith(HIDDEN_RESOURCE_PREFIX)
                || name.startsWith("/" + HIDDEN_RESOURCE_PREFIX);
    }

    /**
     * Minecraft and its own libraries: what a plugin that holds the NMS grant (ADR-013) sees from
     * the game layer. Never visible to a plugin without the grant.
     */
    public static final List<String> NMS_PREFIXES =
            List.of("net.minecraft.", "com.mojang.", "io.netty.");

    /**
     * The NeoForge classes the facade itself links, by exact name: its shim of {@code
     * LevelChunk#setBlockState} reads the snapshots NeoForge captures, and closing WorldEdit's
     * temporary level drops the fake players of it (ADR-059). Only the facade loader consults this;
     * no overlay does, so a plugin sees NeoForge no more than before.
     */
    static final List<String> FACADE_GAME_CLASSES =
            List.of(
                    "net.neoforged.neoforge.common.util.BlockSnapshot",
                    "net.neoforged.neoforge.common.util.FakePlayerFactory");

    /** The CraftBukkit facade (ADR-012), served by the facade loader to granted plugins only. */
    public static final List<String> FACADE_PREFIXES =
            List.of("org.bukkit.craftbukkit.", "dev.brms.eris.craftbukkit.");

    /**
     * The one server class outside {@link #FACADE_PREFIXES} that the facade jar holds (ADR-059):
     * WorldEdit reads it by name. Served to full grants only, by exact name, never to the
     * facade-only tier.
     */
    public static final String WATCHDOG_CLASS = "org.spigotmc.WatchdogThread";

    /**
     * Libraries whose types appear in Minecraft signatures and in the Paper API. While the facade
     * is active the whole plugin layer takes them from the game layer, so a {@code Multimap} from
     * {@code GameProfile#getProperties()} is the same class the plugin and the Paper API see (one
     * copy, as on Paper). Verified by the NMS GameTest; see ADR-013 amendment.
     */
    public static final List<String> GAME_LIBRARY_PREFIXES =
            List.of(
                    "com.google.common.",
                    "com.google.thirdparty.",
                    "com.google.gson.",
                    "it.unimi.dsi.fastutil.",
                    "com.mojang.brigadier.",
                    "org.joml.");

    /**
     * The one facade name served to plugins without the grant, as a stub with no Minecraft link
     * (ADR-012 amendment: EssentialsX loads it by name to recognise Paper's CraftBukkit).
     */
    public static final String GATE_STUB = "org.bukkit.craftbukkit.CraftServer";

    /** Where the layer keeps the bytes of {@link #GATE_STUB}, outside its own class path. */
    public static final String GATE_STUB_RESOURCE_ROOT = "eris-gate-stubs/";

    /**
     * The two marker names served to a plugin the admin listed in {@code [plugins] paper-identity}
     * (ADR-035 item 2), as stubs with no Minecraft link from the same resource root: plugins such
     * as SkinsRestorer ({@code ClassInfo#paper}) load one of them by name to decide that the server
     * is Paper. Never served to another plugin and never on a shared path.
     */
    public static final List<String> PAPER_IDENTITY_STUBS =
            List.of(
                    "io.papermc.paper.configuration.Configuration",
                    "com.destroystokyo.paper.PaperConfig");

    /**
     * The one marker name served to a plugin whose compatibility decision says "spigot-config"
     * (ADR-035 Amendment E), as a stub with no Minecraft link from the same resource root:
     * ProtocolLib loads it by name to decide that the server is Spigot. Never served to another
     * plugin and never on a shared path.
     */
    public static final String SPIGOT_CONFIG_STUB = "org.spigotmc.SpigotConfig";

    private static final ParentPolicy STANDARD =
            new ParentPolicy(DEFAULT_SHARED_PREFIXES, null, null, null);

    /** Extra classes visible to one plugin only; consulted after the layer and before its jar. */
    @FunctionalInterface
    public interface Overlay {
        /**
         * @param className binary class name
         * @return the class, or null when this overlay does not grant it
         */
        Class<?> find(String className);
    }

    private final List<String> sharedPrefixes;
    private final Function<String, Overlay> overlays;
    private final Predicate<String> paperIdentity;
    private final Predicate<String> spigotConfig;

    private ParentPolicy(
            List<String> sharedPrefixes,
            Function<String, Overlay> overlays,
            Predicate<String> paperIdentity,
            Predicate<String> spigotConfig) {
        this.sharedPrefixes = sharedPrefixes;
        this.overlays = overlays;
        this.paperIdentity = paperIdentity;
        this.spigotConfig = spigotConfig;
    }

    /** The ADR-007 policy: bridge and runtime packages shared, no overlay. */
    public static ParentPolicy standard() {
        return STANDARD;
    }

    /** A policy with the given allow-list and no overlay. */
    public static ParentPolicy of(List<String> sharedPrefixes) {
        return new ParentPolicy(List.copyOf(sharedPrefixes), null, null, null);
    }

    /** A copy of this policy that also shares {@code extraPrefixes} from the game layer. */
    public ParentPolicy withShared(List<String> extraPrefixes) {
        List<String> all = new java.util.ArrayList<>(sharedPrefixes);
        all.addAll(extraPrefixes);
        return new ParentPolicy(List.copyOf(all), overlays, paperIdentity, spigotConfig);
    }

    /**
     * A copy of this policy with a per-plugin overlay.
     *
     * @param overlays plugin name to overlay; may return null for a plugin without a grant
     */
    public ParentPolicy withOverlays(Function<String, Overlay> overlays) {
        return new ParentPolicy(
                sharedPrefixes, Objects.requireNonNull(overlays), paperIdentity, spigotConfig);
    }

    /**
     * A copy of this policy that serves {@link #PAPER_IDENTITY_STUBS} to the plugins for which
     * {@code listed} returns true (ADR-035 item 2).
     */
    public ParentPolicy withPaperIdentity(Predicate<String> listed) {
        return new ParentPolicy(
                sharedPrefixes, overlays, Objects.requireNonNull(listed), spigotConfig);
    }

    /**
     * A copy of this policy that serves {@link #SPIGOT_CONFIG_STUB} to the plugins for which {@code
     * decided} returns true (ADR-035 Amendment E).
     */
    public ParentPolicy withSpigotConfig(Predicate<String> decided) {
        return new ParentPolicy(
                sharedPrefixes, overlays, paperIdentity, Objects.requireNonNull(decided));
    }

    /** Whether the plugin {@code pluginName} is told that the server is Spigot (ADR-035 E). */
    public boolean spigotConfig(String pluginName) {
        return spigotConfig != null && spigotConfig.test(pluginName);
    }

    /** Whether the plugin {@code pluginName} is told that the server is Paper (ADR-035). */
    public boolean paperIdentity(String pluginName) {
        return paperIdentity != null && paperIdentity.test(pluginName);
    }

    /** Whether {@code className} is served by the game layer rather than the layer's own jars. */
    public boolean shared(String className) {
        for (String prefix : sharedPrefixes) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code className} belongs to Minecraft or its libraries (the NMS grant, ADR-013). */
    public static boolean isNms(String className) {
        return startsWithAny(className, NMS_PREFIXES);
    }

    /** Whether {@code className} belongs to the CraftBukkit facade (ADR-012). */
    public static boolean isFacade(String className) {
        return startsWithAny(className, FACADE_PREFIXES);
    }

    /**
     * Why {@code className} is invisible to a plugin without the NMS grant, or null when the name
     * is not grant-gated. Used for the message of the {@code ClassNotFoundException} so a plugin
     * author and a server admin see what to do.
     */
    public static String grantHint(String className, String pluginName) {
        if (!isNms(className) && !isFacade(className) && !WATCHDOG_CLASS.equals(className)) {
            return null;
        }
        return "plugin "
                + pluginName
                + " has no NMS access: Minecraft and the CraftBukkit facade are visible only to"
                + " plugins the server admin lists in nms-plugins in the [plugins] table of eris.toml";
    }

    private static boolean startsWithAny(String name, List<String> prefixes) {
        for (String prefix : prefixes) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** The overlay of {@code pluginName}, or null (the common case). */
    public Overlay overlayFor(String pluginName) {
        return overlays == null ? null : overlays.apply(pluginName);
    }
}
