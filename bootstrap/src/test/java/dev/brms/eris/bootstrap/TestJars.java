// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/** Builds tiny executable jars at test time. */
final class TestJars {

    private TestJars() {}

    /** A zip file with binary entries. */
    static void zip(Path file, Map<String, byte[]> entries) throws IOException {
        Files.write(file, zipBytes(entries));
    }

    static byte[] zipBytes(String entry, String text) throws IOException {
        return zipBytes(Map.of(entry, text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    static byte[] zipBytes(Map<String, byte[]> entries) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(e.getKey()));
                out.write(e.getValue());
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    /** A zip file with one text entry. */
    static void zip(Path file, String entry, String text) throws IOException {
        try (java.util.zip.ZipOutputStream out =
                new java.util.zip.ZipOutputStream(Files.newOutputStream(file))) {
            out.putNextEntry(new ZipEntry(entry));
            out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.closeEntry();
        }
    }

    /**
     * An "installer" that mimics the real one's command line: it requires {@code --installServer
     * .}, prints its arguments, writes {@code libraries/installed.marker}, and exits with {@code
     * exitCode}.
     */
    static Path fakeInstaller(Path directory, int exitCode) throws IOException {
        String source =
                """
                public class FakeInstaller {
                    public static void main(String[] args) throws Exception {
                        System.out.println("args=" + String.join(" ", args));
                        if (args.length < 2 || !args[0].equals("--installServer")
                                || !args[1].equals(".")) {
                            System.exit(3);
                        }
                        java.nio.file.Files.createDirectories(java.nio.file.Path.of("libraries"));
                        java.nio.file.Files.writeString(
                                java.nio.file.Path.of("libraries/installed.marker"), "ok");
                        System.exit(%d);
                    }
                }
                """
                        .formatted(exitCode);
        Path classes = Files.createDirectories(directory.resolve("classes-" + exitCode));
        compile("FakeInstaller", source, classes);
        Path jar = directory.resolve("installer-" + exitCode + ".jar");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "FakeInstaller");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            out.putNextEntry(new ZipEntry("FakeInstaller.class"));
            out.write(Files.readAllBytes(classes.resolve("FakeInstaller.class")));
            out.closeEntry();
        }
        return jar;
    }

    /** An "installer" that never finishes (sleeps for an hour). */
    static Path hangingInstaller(Path directory) throws IOException {
        String source =
                """
                public class HangingInstaller {
                    public static void main(String[] args) throws Exception {
                        System.out.println("started");
                        Thread.sleep(3_600_000L);
                    }
                }
                """;
        Path classes = Files.createDirectories(directory.resolve("classes-hang"));
        compile("HangingInstaller", source, classes);
        Path jar = directory.resolve("installer-hang.jar");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "HangingInstaller");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            out.putNextEntry(new ZipEntry("HangingInstaller.class"));
            out.write(Files.readAllBytes(classes.resolve("HangingInstaller.class")));
            out.closeEntry();
        }
        return jar;
    }

    private static void compile(String name, String source, Path out) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        JavaFileObject file =
                new SimpleJavaFileObject(
                        URI.create("string:///" + name + ".java"), JavaFileObject.Kind.SOURCE) {
                    @Override
                    public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                        return source;
                    }
                };
        boolean ok =
                compiler.getTask(
                                null,
                                null,
                                null,
                                List.of("-d", out.toString()),
                                null,
                                List.of(file))
                        .call();
        if (!ok) {
            throw new IOException("Cannot compile test jar source " + name);
        }
    }
}
