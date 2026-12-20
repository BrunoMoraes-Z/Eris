// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.IOException;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The call-site report of roadmap N2: which Bukkit methods a plugin's bytecode calls that Eris
 * still answers with {@link UnsupportedOperationException}. It reads a list of call sites, one
 * {@code owner.name:descriptor} per line (made with {@code javap -c -p} over the plugin jars; see
 * the command in {@code docs/PLUGIN-ROADMAP.md}), from the file named by the system property {@code
 * eris.callsites} (default {@code ../../../local/callsites/triples.txt}), and writes {@code
 * report.txt} beside it. It is a tool: with no input file the test is skipped.
 */
class CallSiteReportTest {

    private static final Map<String, String> IMPLEMENTATIONS =
            Map.ofEntries(
                    Map.entry("org.bukkit.Server", "ErisServer"),
                    Map.entry("org.bukkit.entity.Player", "ErisPlayer"),
                    Map.entry("org.bukkit.entity.HumanEntity", "ErisPlayer"),
                    Map.entry("org.bukkit.entity.LivingEntity", "ErisLivingEntity"),
                    Map.entry("org.bukkit.entity.Entity", "ErisEntity"),
                    Map.entry("org.bukkit.entity.Item", "ErisItemEntity"),
                    Map.entry("org.bukkit.command.CommandSender", "ErisPlayer"),
                    Map.entry("org.bukkit.command.ConsoleCommandSender", "ErisConsoleSender"),
                    Map.entry("org.bukkit.OfflinePlayer", "ErisOfflinePlayer"),
                    Map.entry("org.bukkit.World", "ErisWorld"),
                    Map.entry("org.bukkit.Chunk", "ErisChunk"),
                    Map.entry("org.bukkit.inventory.Inventory", "ErisInventory"),
                    Map.entry("org.bukkit.inventory.PlayerInventory", "ErisPlayerInventory"),
                    Map.entry("org.bukkit.inventory.meta.ItemMeta", "ErisItemMeta"),
                    Map.entry("org.bukkit.inventory.ItemFactory", "ErisItemFactory"),
                    Map.entry("org.bukkit.UnsafeValues", "ErisUnsafeValues"),
                    Map.entry("org.bukkit.plugin.PluginManager", "ErisPluginManager"),
                    Map.entry("org.bukkit.scheduler.BukkitScheduler", "ErisScheduler"),
                    Map.entry("org.bukkit.Registry", "ErisRegistry"),
                    Map.entry("org.bukkit.inventory.ItemType", "ErisItemType"),
                    Map.entry("org.bukkit.block.BlockType", "ErisBlockType"),
                    Map.entry("org.bukkit.block.Block", "ErisBlock"),
                    Map.entry("org.bukkit.block.BlockState", "ErisBlockState"),
                    Map.entry("org.bukkit.block.data.BlockData", "ErisBlockData"),
                    Map.entry("org.bukkit.WorldBorder", "ErisWorldBorder"),
                    Map.entry("org.bukkit.inventory.EntityEquipment", "ErisEntityEquipment"));

    @Test
    void reportsTheUnsupportedMethodsAPluginCalls() throws IOException {
        Path input =
                Path.of(
                        System.getProperty(
                                "eris.callsites", "../../../local/callsites/triples.txt"));
        Assumptions.assumeTrue(Files.isRegularFile(input), "no call-site list at " + input);
        ClassLoader loader = getClass().getClassLoader();
        Map<String, TreeSet<String>> unsupported = new TreeMap<>();
        TreeSet<String> noImplementation = new TreeSet<>();
        int resolved = 0;
        for (String line : Files.readAllLines(input)) {
            int colon = line.indexOf(':');
            int dot = line.lastIndexOf('.', colon);
            if (colon < 0 || dot < 0) {
                continue;
            }
            String owner = line.substring(0, dot).replace('/', '.');
            String name = line.substring(dot + 1, colon);
            String descriptor = line.substring(colon + 1);
            try {
                Class<?> api = Class.forName(owner, false, loader);
                if (!api.isInterface() || name.equals("<init>")) {
                    continue; // a class of the API jar: its code is Bukkit's own
                }
                Class<?>[] parameters =
                        MethodType.fromMethodDescriptorString(descriptor, loader).parameterArray();
                Method method = find(api, name, parameters);
                if (method == null || Modifier.isStatic(method.getModifiers())) {
                    continue;
                }
                resolved++;
                String implName = IMPLEMENTATIONS.get(owner);
                if (implName == null) {
                    if (!method.isDefault()) {
                        noImplementation.add(simple(owner) + "#" + name + describe(parameters));
                    }
                    continue;
                }
                Class<?> impl =
                        Class.forName("dev.brms.eris.mc1211.paper." + implName, false, loader);
                Method found = impl.getMethod(name, parameters);
                if (found.getDeclaringClass().getName().contains(".generated.Unsupported")) {
                    unsupported
                            .computeIfAbsent(simple(owner), k -> new TreeSet<>())
                            .add(name + describe(parameters));
                }
            } catch (ReflectiveOperationException | LinkageError | TypeNotPresentException e) {
                // a type of another API (Brigadier, adventure) or a method the API dropped
            }
        }
        List<String> out = new ArrayList<>();
        out.add("Call sites resolved: " + resolved);
        int total = 0;
        for (var entry : unsupported.entrySet()) {
            out.add("");
            out.add("== " + entry.getKey() + ": " + entry.getValue().size() + " unsupported");
            entry.getValue().forEach(m -> out.add("  " + m));
            total += entry.getValue().size();
        }
        out.add("");
        out.add("== types with no implementation: " + noImplementation.size() + " methods");
        noImplementation.forEach(m -> out.add("  " + m));
        out.add("");
        out.add("Unsupported on implemented types: " + total);
        Files.write(input.resolveSibling("report.txt"), out);
        System.out.println(String.join("\n", out.subList(0, Math.min(out.size(), 60))));
    }

    private static Method find(Class<?> type, String name, Class<?>[] parameters) {
        try {
            return type.getMethod(name, parameters);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static String simple(String owner) {
        return owner.substring(owner.lastIndexOf('.') + 1);
    }

    private static String describe(Class<?>[] parameters) {
        StringBuilder out = new StringBuilder("(");
        for (int i = 0; i < parameters.length; i++) {
            out.append(i > 0 ? ", " : "").append(parameters[i].getSimpleName());
        }
        return out.append(')').toString();
    }
}
