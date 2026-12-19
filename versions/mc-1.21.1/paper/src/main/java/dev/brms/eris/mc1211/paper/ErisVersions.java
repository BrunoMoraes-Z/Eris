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
 * <p>Version sniffers that read {@code Bukkit.getServer().getClass().getPackage().getName()}: that
 * is {@code dev.brms.eris.mc1211.paper} today, whose fourth segment ({@code mc1211}) exists, so a
 * {@code split("\\.")[3]} does not throw. It is not a {@code vX_Y_RZ} name, so a plugin that
 * insists on that shape falls back to its unknown-version path. The CraftBukkit-named package
 * arrives with the facade module (ADR-012).
 */
final class ErisVersions {

    /** The Paper API this binding is compiled against (gradle/libs.versions.toml). */
    static final String COMPILED_BUKKIT_VERSION = "1.21.1-R0.1-SNAPSHOT";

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
