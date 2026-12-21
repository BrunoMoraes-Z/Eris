// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import io.papermc.paper.ServerBuildInfo;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import org.bukkit.Bukkit;

/**
 * The version strings of {@code Server}, in Paper's formats.
 *
 * <ul>
 *   <li>{@code getBukkitVersion()}: Paper reads {@code version} from {@code
 *       META-INF/maven/io.papermc.paper/paper-api/pom.properties} of the API jar ({@code
 *       org.bukkit.craftbukkit.util.Versioning}, ver/1.21.4). So does this class, with the
 *       compiled-against version as the fallback when the file is absent; the result is {@code
 *       1.21.1-R0.1-SNAPSHOT}.
 *   <li>{@code getVersion()}: {@code ServerBuildInfo#asString(VERSION_SIMPLE) + " (MC: " +
 *       minecraftVersion + ")"}, see {@link ErisServerBuildInfo}.
 *   <li>{@code getMinecraftVersion()}: the bridge's Minecraft version.
 * </ul>
 *
 * <p>Version sniffers that read {@code Bukkit.getServer().getClass().getPackage().getName()}: the
 * server class is {@code org.bukkit.craftbukkit.CraftServer} (the facade module, ADR-012), so the
 * package is {@code org.bukkit.craftbukkit} with no {@code vX_Y_RZ} segment, as on Paper 1.21.1
 * itself. A sniffer that insists on a versioned segment takes its unknown-version path, exactly as
 * it does on Paper (ADR-017 Amendment B). Without the facade module (a test-only path of the
 * binding; ADR-017 Amendment C section 4 asks whether any distribution omits it) the server class
 * is in {@code dev.brms.eris.mc1211.paper}. A versioned CraftBukkit name reaches the facade only
 * through a reflective lookup that {@link SpigotReflection} maps at run time, as on Paper.
 */
final class ErisVersions {

    /** The Paper API this binding is compiled against (gradle/libs.versions.toml). */
    static final String COMPILED_BUKKIT_VERSION = "1.21.1-R0.1-SNAPSHOT";

    /**
     * The value of {@code CraftMagicNumbers#getMappingsVersion} of Paper 1.21.1 build 133 (read
     * with {@code javap -c} on the server jar); it is the Spigot mappings hash of 1.21.1.
     */
    static final String MAPPINGS_VERSION = "7092ff1ff9352ad7e2260dc150e6a3ec";

    private ErisVersions() {}

    static String bukkitVersion() {
        try (InputStream in =
                Bukkit.class
                        .getClassLoader()
                        .getResourceAsStream(
                                "META-INF/maven/io.papermc.paper/paper-api/pom.properties")) {
            if (in != null) {
                Properties properties = new Properties();
                properties.load(in);
                String version = properties.getProperty("version");
                if (version != null && !version.isBlank()) {
                    return version;
                }
            }
        } catch (IOException ignored) {
            // Fall through to the compiled-against version.
        }
        return COMPILED_BUKKIT_VERSION;
    }

    static String serverVersion(String minecraftVersion) {
        return ServerBuildInfo.buildInfo()
                        .asString(ServerBuildInfo.StringRepresentation.VERSION_SIMPLE)
                + " (MC: "
                + minecraftVersion
                + ")";
    }
}
