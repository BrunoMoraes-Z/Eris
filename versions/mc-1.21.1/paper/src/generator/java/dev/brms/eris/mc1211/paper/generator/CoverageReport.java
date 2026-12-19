// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.generator;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * The coverage metric of the Paper binding: for every generated {@code Unsupported*} base class and
 * the hand-written class that extends it, how many API methods Eris implements and which ones still
 * throw {@code UnsupportedOperationException}.
 *
 * <p>Usage: {@code CoverageReport <report file> <GeneratedSimpleName>=<ImplSimpleName>...}. Both
 * names are in the binding's package ({@code ...paper.generated} and {@code ...paper}).
 */
public final class CoverageReport {

    private static final String GENERATED = "dev.brms.eris.mc1211.paper.generated.";
    private static final String BINDING = "dev.brms.eris.mc1211.paper.";

    private CoverageReport() {}

    public static void main(String[] args) throws Exception {
        StringBuilder out = new StringBuilder();
        StringBuilder detail = new StringBuilder();
        int totalAll = 0;
        int implementedAll = 0;
        for (int i = 1; i < args.length; i++) {
            int eq = args[i].indexOf('=');
            Class<?> generated = Class.forName(GENERATED + args[i].substring(0, eq));
            Class<?> impl = Class.forName(BINDING + args[i].substring(eq + 1));
            List<String> remaining = new ArrayList<>();
            int total = 0;
            for (Method stub : generated.getDeclaredMethods()) {
                if (stub.isSynthetic() || !Modifier.isPublic(stub.getModifiers())) {
                    continue;
                }
                total++;
                Method resolved = impl.getMethod(stub.getName(), stub.getParameterTypes());
                if (resolved.getDeclaringClass() == generated) {
                    remaining.add(stub.getName() + "(" + parameters(stub) + ")");
                }
            }
            int implemented = total - remaining.size();
            totalAll += total;
            implementedAll += implemented;
            out.append(
                    String.format(
                            Locale.ROOT,
                            "%-32s %4d / %4d implemented (%.1f%%)%n",
                            generated.getSimpleName(),
                            implemented,
                            total,
                            total == 0 ? 100.0 : 100.0 * implemented / total));
            detail.append("\n== ")
                    .append(generated.getSimpleName())
                    .append(": ")
                    .append(remaining.size())
                    .append(" still Unsupported\n");
            new TreeSet<>(remaining).forEach(m -> detail.append("  ").append(m).append('\n'));
        }
        out.insert(
                0,
                String.format(
                        Locale.ROOT,
                        "Paper API coverage: %d / %d stub methods implemented (%.1f%%)%n%n",
                        implementedAll,
                        totalAll,
                        totalAll == 0 ? 100.0 : 100.0 * implementedAll / totalAll));
        Path report = Path.of(args[0]);
        Files.createDirectories(report.getParent());
        Files.writeString(report, out.append(detail), StandardCharsets.UTF_8);
        System.out.print(out.substring(0, out.indexOf("\n== ")));
    }

    private static String parameters(Method method) {
        List<String> names = new ArrayList<>();
        for (Class<?> type : method.getParameterTypes()) {
            names.add(type.getSimpleName());
        }
        return String.join(", ", names);
    }
}
