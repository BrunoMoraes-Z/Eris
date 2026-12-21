// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.reflect;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Member;
import java.util.Properties;
import java.util.concurrent.Callable;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture for the reflection differential (ADR-017 Amendment C). A Spigot-mapped plugin (its
 * manifest has no mappings namespace) that performs reflective lookups with Spigot names at enable
 * and prints one normalised line per probe: {@code reflect: <id> <OK|FAIL> <value>}, where the
 * value is a class simple name, a member name with its declaring class, or an exception class.
 *
 * <p>The Spigot names are not in this source. The test harness generates {@code names.properties}
 * from the real {@code reobf.tiny} of the Paper jar and adds it to this jar as a resource; the one
 * literal name below is the single constant-name probe.
 */
public final class ReflectPlugin extends JavaPlugin {

    private Properties names;

    @Override
    public void onEnable() {
        names = new Properties();
        try (InputStream in = getResource("names.properties")) {
            if (in == null) {
                emit("P00", "FAIL", "names.properties missing");
                return;
            }
            names.load(in);
        } catch (IOException e) {
            emit("P00", "FAIL", e.getClass().getSimpleName());
            return;
        }
        ClassLoader loader = getClass().getClassLoader();
        String level = names.getProperty("class.level");
        String token = names.getProperty("cb.token");

        // Class names.
        probe("P01", () -> simple(Class.forName("net.minecraft.world.level.World")));
        probe("P02", () -> simple(Class.forName(level)));
        probe(
                "P03",
                () ->
                        simple(
                                Class.forName(
                                        "org.bukkit.craftbukkit."
                                                + versionFromPackage()
                                                + "CraftServer")));
        probe(
                "P04",
                () -> simple(Class.forName("org.bukkit.craftbukkit." + token + ".CraftServer")));
        probe(
                "P05",
                () ->
                        simple(
                                Class.forName(
                                        "org.bukkit.craftbukkit."
                                                + token
                                                + ".NoSuchClassAnywhere")));
        probe("P06", () -> simple(Class.forName("[L" + level + ";")));
        probe("P07", () -> simple(Class.forName(level, true, loader)));
        probe("P08", () -> simple(loader.loadClass(level)));
        probe("P09", () -> onOtherThread(() -> simple(Class.forName(level))));

        // Members, on a receiver known only at run time: the handle of the first world.
        Class<?> receiver;
        Object handle;
        try {
            Object world = Bukkit.getWorlds().get(0);
            handle = world.getClass().getMethod("getHandle").invoke(world);
            receiver = handle.getClass();
        } catch (ReflectiveOperationException | RuntimeException e) {
            emit("P10", "FAIL", "no receiver " + e.getClass().getSimpleName());
            return;
        }
        // A parameter type for P15; when it cannot be loaded only that probe is affected.
        Class<?> blockPos = null;
        try {
            blockPos = Class.forName(names.getProperty("class.blockpos"));
        } catch (ClassNotFoundException e) {
            // P15 reports the failure through the null argument.
        }
        Class<?> parameter = blockPos;
        probe("P10", () -> member(receiver.getDeclaredField(names.getProperty("field.declared"))));
        probe("P11", () -> member(receiver.getDeclaredField(names.getProperty("field.inherited"))));
        probe("P12", () -> member(receiver.getField(names.getProperty("field.inherited"))));
        probe("P13", () -> member(receiver.getMethod(names.getProperty("method.inherited"))));
        probe(
                "P14",
                () -> member(receiver.getDeclaredMethod(names.getProperty("method.declared"))));
        probe(
                "P15",
                () -> member(receiver.getMethod(names.getProperty("method.params"), parameter)));
        probe("P16", () -> member(receiver.getDeclaredMethod("noSuchMethodAnywhere")));
        probe("P17", () -> member(String.class.getMethod("length")));
        probe("P18", () -> Bukkit.getServer().getClass().getPackage().getName());

        // Phase 2 groups, each in a class of its own so that a failure to process one cannot hide
        // the others. A group that throws before its probes is reported as one line.
        group("P20", () -> new LookupProbes(this, names, loader, handle).run());
        group("P50", () -> new RefProbes(this, names, loader, receiver).run());
        group("P60", () -> new DefineProbes(this, names, loader).run());
        emit("P99", "OK", "done");
    }

    private static String versionFromPackage() {
        String[] parts = Bukkit.getServer().getClass().getPackage().getName().split("\\.");
        return parts.length > 3 ? parts[3] + "." : "";
    }

    private void group(String firstId, ThrowingRunnable body) {
        try {
            body.run();
        } catch (Throwable t) {
            emit(firstId, "FAIL", "group " + t.getClass().getSimpleName());
        }
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static String simple(Class<?> type) {
        return type.getSimpleName();
    }

    static String member(Member member) {
        return member.getName() + "/" + member.getDeclaringClass().getSimpleName();
    }

    private static String onOtherThread(Callable<String> task) throws Exception {
        String[] result = new String[1];
        Throwable[] failure = new Throwable[1];
        Thread thread =
                new Thread(
                        () -> {
                            try {
                                result[0] = task.call();
                            } catch (Throwable t) {
                                failure[0] = t;
                            }
                        },
                        "reflect-fixture-async");
        thread.start();
        thread.join();
        if (failure[0] instanceof Exception e) {
            throw e;
        }
        if (failure[0] != null) {
            throw new IllegalStateException(failure[0]);
        }
        return result[0];
    }

    void probe(String id, Callable<String> body) {
        try {
            emit(id, "OK", body.call());
        } catch (Throwable t) {
            emit(id, "FAIL", t.getClass().getSimpleName());
        }
    }

    private void emit(String id, String status, String value) {
        getServer().getConsoleSender().sendMessage("reflect: " + id + " " + status + " " + value);
    }
}
