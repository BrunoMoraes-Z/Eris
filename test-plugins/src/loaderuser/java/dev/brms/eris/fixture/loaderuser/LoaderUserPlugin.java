// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.loaderuser;

import dev.brms.eris.test.fixturelib.Shared;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-026): reports what a plugin sees of its libraries, in one console line per phase, so
 * the same script can run on Paper and on Eris and the lines compared.
 */
public final class LoaderUserPlugin extends JavaPlugin {

    @Override
    public void onLoad() {
        getServer().getConsoleSender().sendMessage("LoaderUser load: " + libraryClassVisible());
    }

    @Override
    public void onEnable() {
        getServer().getConsoleSender().sendMessage("LoaderUser enable: " + probe());
    }

    private String libraryClassVisible() {
        try {
            Class.forName("dev.brms.eris.test.fixturelib.FixtureLib", true, getClassLoader());
            return "library class visible";
        } catch (ClassNotFoundException e) {
            return "library class missing";
        }
    }

    private String probe() {
        ClassLoader loader = getClass().getClassLoader();
        List<String> out = new ArrayList<>();
        try {
            Class<?> lib = Class.forName("dev.brms.eris.test.fixturelib.FixtureLib", true, loader);
            out.add("describe=" + lib.getMethod("describe").invoke(null));
            ClassLoader libLoader = lib.getClassLoader();
            out.add("libLoaderIsUrlLoader=" + (libLoader instanceof URLClassLoader));
            out.add("libLoaderIsPluginLoader=" + (libLoader == loader));
            out.add("libLoaderIsServerLoader=" + (libLoader == Bukkit.class.getClassLoader()));
            out.add("libJar=" + jarName(lib));
            Class<?> dep =
                    Class.forName("dev.brms.eris.test.fixturelib.dep.FixtureDep", true, loader);
            out.add("depJar=" + jarName(dep));
            out.add("pluginCopyWins=" + Shared.WHO);
            out.add("libraryOwnCopy=" + lib.getMethod("sharedAsSeenByTheLibrary").invoke(null));
            Class<?> layer = Class.forName("org.bukkit.util.NumberConversions", true, loader);
            out.add("serverClassWins=" + (layer.getClassLoader() == Bukkit.class.getClassLoader()));
            boolean libSeesPlugin = true;
            try {
                libLoader.loadClass(getClass().getName());
            } catch (ClassNotFoundException e) {
                libSeesPlugin = false;
            }
            out.add("libraryCannotSeePlugin=" + !libSeesPlugin);
            out.add(
                    "resourceOnlyInLibrary="
                            + (loader.getResource("fixture-lib-only.txt") != null));
            out.add("firstResource=" + text(loader.getResource("both.txt")));
            List<String> all = new ArrayList<>();
            Enumeration<URL> urls = loader.getResources("both.txt");
            while (urls.hasMoreElements()) {
                all.add(text(urls.nextElement()));
            }
            out.add("allResources=" + all);
            out.add(
                    "loaderFailPlugin="
                            + (getServer().getPluginManager().getPlugin("LoaderFail") != null));
            Class<?> bundled = Class.forName("dev.brms.eris.test.bundled.Bundled", true, loader);
            out.add("bundled=" + bundled.getField("NAME").get(null) + "@" + jarName(bundled));
        } catch (ReflectiveOperationException | java.io.IOException e) {
            out.add("error=" + e);
        }
        return String.join(" ", out);
    }

    private static String jarName(Class<?> type) {
        // Paper's library loader reports a jar:file:...!/ location, Eris's a plain file: URL.
        String location = type.getProtectionDomain().getCodeSource().getLocation().toString();
        java.util.regex.Matcher jar =
                java.util.regex.Pattern.compile("([^/\\\\!]+\\.jar)").matcher(location);
        String name = location;
        while (jar.find()) {
            name = jar.group(1);
        }
        return name;
    }

    private static String text(URL url) throws java.io.IOException {
        java.net.URLConnection connection = url.openConnection();
        connection.setUseCaches(
                false); // a cached JarFile would keep the jar open after a plugin unload
        try (InputStream in = connection.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        }
    }
}
