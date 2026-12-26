// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import dev.brms.eris.bridge.MappingsProvider;
import dev.brms.eris.plugin.loader.ClassReadLimits;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * The per-jar stage that makes a Spigot-mapped plugin loadable on a Mojang-mapped server (ADR-017,
 * roadmap L1). It runs before the plugin's class loader exists and before the legacy API rewrite:
 * {@link #prepare} returns the jar the loader should open, either the original or a remapped copy
 * in the cache.
 *
 * <p>Order of decisions, cheapest first, so a server without a Spigot-mapped plugin that holds the
 * NMS grant never asks for the mapping file:
 *
 * <ol>
 *   <li>the switch ({@code [plugins] remap-spigot}): off means the jar is returned untouched, no
 *       file is opened;
 *   <li>the detection table ({@link MappingNamespace}) from the manifest;
 *   <li>a byte scan for names of the game or the CraftBukkit package: a jar that never mentions
 *       them has nothing to remap (the many {@code plugin.yml} jars with no namespace key fall
 *       here);
 *   <li>the grant (ADR-013): an ungranted plugin gets one INFO line and is left alone;
 *   <li>only then {@link MappingsProvider#reobfTiny()}, the cache lookup, and, on a miss, the
 *       remap.
 * </ol>
 *
 * <p>A class compiled for a Java newer than the running one can never load: it is copied into the
 * output unchanged, under its original name, instead of being given to the engine. The cache entry
 * is therefore also keyed by the running Java release.
 *
 * <p>A failure while remapping throws {@link IOException}: the plugin fails to load with that
 * message and nothing half-remapped is loaded. The original jar is never modified. Not thread-safe;
 * the runtime loads plugins on one thread.
 */
public final class SpigotRemapStage {

    /** Part of every cache file name: bump it when the remapper's output changes. */
    public static final String REMAPPER_VERSION = "3";

    // A golden test in the Paper binding (SpigotRemapGoldenTest) fails when the engine's output
    // for a fixed jar changes while this constant stays the same.

    /** Fixed entry time, as in Paper's output (2000-01-01 UTC), so the output is reproducible. */
    private static final long ENTRY_TIME = 946_684_800_000L;

    private static final byte[][] GAME_NAMES = {
        ascii("net/minecraft/"),
        ascii("org/bukkit/craftbukkit/"),
        ascii("net.minecraft."),
        ascii("org.bukkit.craftbukkit.")
    };

    private final boolean enabled;
    private final NmsGrants grants;
    private final MappingsProvider provider;
    private final ClassHierarchy game;
    private final ClassSetRemapper remapper;
    private final Path cacheDirectory;
    private final System.Logger log;

    private final boolean publishIndex;
    private volatile java.util.function.Function<Path, String> jarHashes;
    private java.util.function.Predicate<String> refused = name -> false;
    private final Path localTiny; // where the provider keeps the file; null: not known
    private boolean offlineWarned;
    private java.util.function.Supplier<ClassReadLimits> limits = ClassReadLimits::new;
    private int java = Runtime.version().feature();

    private Optional<Path> tinyFile; // null until asked
    private String tinySha;
    private TinyMappings tiny; // null until parsed; dropped by release()
    private SpigotMappings parsed;
    private boolean indexTried;

    /**
     * @param enabled {@code [plugins] remap-spigot}
     * @param grants the NMS grants (ADR-013); only granted plugins are remapped
     * @param provider the source of {@code reobf.tiny}; called at most once, and only when a
     *     granted plugin needs remapping
     * @param game the game's class hierarchy; may be {@link ClassHierarchy#NONE} when no plugin is
     *     granted
     * @param remapper the bytecode engine
     * @param cacheDirectory {@code .eris/remapped}; created on the first write
     */
    public SpigotRemapStage(
            boolean enabled,
            NmsGrants grants,
            MappingsProvider provider,
            ClassHierarchy game,
            ClassSetRemapper remapper,
            Path cacheDirectory,
            System.Logger log) {
        this(enabled, false, grants, provider, game, remapper, cacheDirectory, log);
    }

    /**
     * As the shorter constructor, with the run-time reflection index (ADR-017 Amendment C).
     *
     * @param publishIndex {@code [plugins] reflection-remap}: when true, the first time the stage
     *     obtains the mapping file it also parses it, builds the {@link ReflectionIndex} and
     *     publishes it in {@link ReflectionIndexHolder}, on a cache hit as well as on a miss (the
     *     proxy needs the member tables in every run, not only in the run that remapped). The index
     *     is built only here, so it is never built, and nothing is downloaded, for a server with no
     *     granted Spigot-mapped plugin
     */
    public SpigotRemapStage(
            boolean enabled,
            boolean publishIndex,
            NmsGrants grants,
            MappingsProvider provider,
            ClassHierarchy game,
            ClassSetRemapper remapper,
            Path cacheDirectory,
            System.Logger log) {
        this(enabled, publishIndex, grants, provider, game, remapper, cacheDirectory, null, log);
    }

    /**
     * As the longer constructor, with the place where the mapping file lives once it was fetched.
     *
     * @param localTiny the mapping file's local path ({@code .eris/mappings/reobf.tiny}), or null.
     *     When it is given and the file is absent, a jar that already has a cache entry is served
     *     from it without calling the provider, so a cache hit never downloads (ADR-017 Amendment
     *     D, ruling 1): member mapping is then off for the run, with one WARN
     */
    public SpigotRemapStage(
            boolean enabled,
            boolean publishIndex,
            NmsGrants grants,
            MappingsProvider provider,
            ClassHierarchy game,
            ClassSetRemapper remapper,
            Path cacheDirectory,
            Path localTiny,
            System.Logger log) {
        this.localTiny = localTiny;
        this.publishIndex = publishIndex;
        this.enabled = enabled;
        this.grants = Objects.requireNonNull(grants, "grants");
        this.provider = Objects.requireNonNull(provider, "provider");
        this.game = Objects.requireNonNull(game, "game");
        this.remapper = Objects.requireNonNull(remapper, "remapper");
        this.cacheDirectory = Objects.requireNonNull(cacheDirectory, "cacheDirectory");
        this.log = Objects.requireNonNull(log, "log");
    }

    /**
     * Takes the jar hashes computed once per start by the compatibility pass (ADR-036 item 4), so
     * this stage does not hash a jar a second time. A jar the function does not know is hashed
     * here.
     */
    public void jarHashes(java.util.function.Function<Path, String> hashes) {
        this.jarHashes = hashes;
    }

    /**
     * The plugins whose missing grant is a verdict of the compatibility database (ADR-036): for
     * them the hint to add them to {@code nms-plugins} is not printed, because the database says
     * they must not be granted. The compatibility pass already reports that verdict.
     */
    public void refusedByDatabase(java.util.function.Predicate<String> refused) {
        this.refused = Objects.requireNonNull(refused, "refused");
    }

    private String jarSha(Path jar) throws IOException {
        java.util.function.Function<Path, String> shared = jarHashes;
        String known = shared == null ? null : shared.apply(jar);
        return known != null ? known : sha256(jar);
    }

    /**
     * @param pluginName the plugin's name, for the cache file and the log
     * @param jar the plugin jar as found in {@code plugins/}
     * @return the jar to load: {@code jar} itself, or a remapped copy
     * @throws IOException when the plugin needs remapping and that failed, or its manifest names an
     *     unknown namespace
     */
    public Path prepare(String pluginName, Path jar) throws IOException {
        return prepare(pluginName, jar, MappingNamespace.Kind.PLUGIN);
    }

    /**
     * As {@link #prepare(String, Path)} for a jar that is a plugin or a library. Paper treats a
     * library that declares {@code paperweight-mappings-namespace: spigot} like a plugin (it is
     * remapped; read with {@code javap} in {@code PluginRemapper}, build 133), and skips a library
     * with no namespace or a Mojang one. Eris passes the name the cache and the grant are keyed by.
     */
    public Path prepare(String pluginName, Path jar, MappingNamespace.Kind kind)
            throws IOException {
        if (!enabled) {
            return jar;
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            String namespace;
            try {
                namespace = readNamespace(zip);
            } catch (ClassReadLimits.TooLarge over) {
                return tooLarge(pluginName, jar, over);
            }
            boolean paperPlugin = zip.getEntry("paper-plugin.yml") != null;
            MappingNamespace.Action action = MappingNamespace.decide(namespace, kind, paperPlugin);
            switch (action) {
                case UNKNOWN ->
                        throw new IOException(
                                "Unknown "
                                        + MappingNamespace.MANIFEST_KEY
                                        + " '"
                                        + namespace
                                        + "' in the jar of plugin "
                                        + pluginName);
                case REMAP -> {
                    // fall through to the work below
                }
                default -> {
                    return jar;
                }
            }
            try {
                if (!mentionsGame(zip, limits.get(), java)) {
                    return jar;
                }
            } catch (ClassReadLimits.TooLarge over) {
                return tooLarge(pluginName, jar, over);
            }
            if (!grants.granted(pluginName)) {
                if (refused.test(pluginName)) {
                    return jar;
                }
                log.log(
                        System.Logger.Level.INFO,
                        "Plugin "
                                + pluginName
                                + " looks Spigot-mapped (it names net.minecraft or"
                                + " org.bukkit.craftbukkit classes) but is not remapped: add it to"
                                + " nms-plugins in the [plugins] table of eris.toml to grant it Minecraft access and"
                                + " remap it");
                return jar;
            }
            return remapGranted(pluginName, jar, zip);
        }
    }

    /** Over a read limit: the jar is not inspected, so it is not remapped (ADR-036 Amendment D). */
    private Path tooLarge(String pluginName, Path jar, ClassReadLimits.TooLarge over) {
        log.log(
                System.Logger.Level.WARNING,
                "Plugin "
                        + pluginName
                        + " is not checked for Spigot names and is not remapped: "
                        + over.getMessage());
        return jar;
    }

    /** Tests lower the read limits. */
    void readLimits(java.util.function.Supplier<ClassReadLimits> supplier) {
        this.limits = supplier;
    }

    /** Tests change the Java release the server runs on. */
    void javaRelease(int release) {
        this.java = release;
    }

    /** The end of a cache file name: what, besides the jar and the mappings, shaped the output. */
    private String cacheVersion() {
        return REMAPPER_VERSION + "-java" + java;
    }

    /**
     * Drops the parsed mappings; call after the last plugin has been prepared. The published {@link
     * ReflectionIndex} stays: the run-time proxy needs it for as long as the server runs.
     */
    public void release() {
        jarHashes = null;
        parsed = null;
        tiny = null;
        game.release();
    }

    // ---- the work --------------------------------------------------------------------------

    private Path remapGranted(String pluginName, Path jar, ZipFile zip) throws IOException {
        if (tinyFile == null && localTiny != null && !Files.isRegularFile(localTiny)) {
            Path cached = cachedWithoutMappings(pluginName, jar);
            if (cached != null) {
                if (publishIndex && !offlineWarned) {
                    offlineWarned = true;
                    log.log(
                            System.Logger.Level.WARNING,
                            "Reflection remapping of member names is off: the mapping file "
                                    + localTiny
                                    + " is not on disk, and it is not downloaded for a plugin that"
                                    + " is already remapped ("
                                    + pluginName
                                    + " loads from its cached copy)");
                }
                return cached;
            }
        }
        if (tinyFile == null) {
            tinyFile = provider.reobfTiny();
            tinySha = tinyFile.isPresent() ? sha256(tinyFile.get()) : "";
        }
        if (tinyFile.isEmpty()) {
            // Fall back to the ADR-013 behaviour: the plugin loads as it is and fails on the first
            // Spigot name it touches, with the usual linkage message.
            log.log(
                    System.Logger.Level.WARNING,
                    "Plugin "
                            + pluginName
                            + " is Spigot-mapped but the mapping file is not available (see the"
                            + " earlier log lines): it is loaded unremapped");
            return jar;
        }
        publishIndex(pluginName);
        String jarSha = jarSha(jar);
        // Two raw names can sanitise to the same string; the hash of the raw name keeps their
        // entries (and the stale-entry cleanup) apart.
        String safe = pluginName.replaceAll("[^A-Za-z0-9._-]", "_") + "-" + nameHash(pluginName);
        Path target =
                cacheDirectory.resolve(
                        safe + "-" + jarSha + "-" + tinySha + "-" + cacheVersion() + ".jar");
        if (validEntry(target)) {
            return target;
        }
        long start = System.nanoTime();
        log.log(System.Logger.Level.INFO, "Remapping Spigot-mapped plugin " + pluginName + "...");
        try {
            if (parsed == null) {
                parsed = SpigotMappings.of(tiny());
            }
            Files.createDirectories(cacheDirectory);
            Path temp = Files.createTempFile(cacheDirectory, safe + "-", ".tmp");
            try {
                int classes = write(zip, temp, parsed);
                move(temp, target);
                deleteStale(safe, target);
                log.log(
                        System.Logger.Level.INFO,
                        "Remapped "
                                + pluginName
                                + " ("
                                + classes
                                + " classes) in "
                                + (System.nanoTime() - start) / 1_000_000
                                + " ms");
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new IOException(
                    "Could not remap plugin " + pluginName + ": " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new IOException("Could not remap plugin " + pluginName + ": " + e, e);
        }
        return target;
    }

    /** The parsed file, read at most once per stage. */
    private TinyMappings tiny() throws IOException {
        if (tiny == null) {
            try (InputStream in = Files.newInputStream(tinyFile.get())) {
                tiny = TinyMappings.read(in);
            }
        }
        return tiny;
    }

    /**
     * Builds and publishes the reflection index the first time the file is available. A failure
     * leaves member mapping off, with one warning; the remap itself reports a bad file again.
     */
    private void publishIndex(String pluginName) {
        if (!publishIndex || indexTried) {
            return;
        }
        indexTried = true;
        try {
            ReflectionIndexHolder.publish(ReflectionIndex.of(tiny()));
        } catch (IOException | RuntimeException e) {
            log.log(
                    System.Logger.Level.WARNING,
                    "Reflection remapping of member names is off: could not read the mapping file"
                            + " for plugin "
                            + pluginName
                            + ": "
                            + e);
        }
    }

    /** The cache entry of this jar under any mappings hash, or null; reads no mapping file. */
    private Path cachedWithoutMappings(String pluginName, Path jar) throws IOException {
        if (!Files.isDirectory(cacheDirectory)) {
            return null;
        }
        String safe = pluginName.replaceAll("[^A-Za-z0-9._-]", "_") + "-" + nameHash(pluginName);
        Pattern mine =
                Pattern.compile(
                        Pattern.quote(safe)
                                + "-"
                                + jarSha(jar)
                                + "-[0-9a-f]{64}-"
                                + Pattern.quote(cacheVersion())
                                + "\\.jar");
        try (DirectoryStream<Path> files = Files.newDirectoryStream(cacheDirectory)) {
            for (Path file : files) {
                if (mine.matcher(file.getFileName().toString()).matches() && validEntry(file)) {
                    return file;
                }
            }
        }
        return null;
    }

    private int write(ZipFile zip, Path out, SpigotMappings mappings) throws IOException {
        Map<String, byte[]> classes = new LinkedHashMap<>();
        Map<String, byte[]> newer = new LinkedHashMap<>();
        ClassReadLimits read = limits.get();
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry e = entries.nextElement();
            if (!e.isDirectory() && isClass(e.getName())) {
                byte[] bytes = read.read(zip, e);
                (ClassReadLimits.requiredJava(bytes) > java ? newer : classes)
                        .put(e.getName(), bytes);
            }
        }
        Map<String, byte[]> remapped = remapper.remap(mappings, game, classes);
        try (OutputStream file = Files.newOutputStream(out);
                ZipOutputStream zos = new ZipOutputStream(file)) {
            entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String name = e.getName();
                if (e.isDirectory()) {
                    put(zos, name, new byte[0]);
                } else if (isClass(name)) {
                    continue; // written below, under the new names
                } else if (name.equals(JarFile.MANIFEST_NAME)) {
                    put(zos, name, manifest(zip, e));
                } else if (isSignature(name)) {
                    continue; // the signature no longer matches the bytes
                } else {
                    try (InputStream in = zip.getInputStream(e)) {
                        put(zos, name, in.readAllBytes());
                    }
                }
            }
            if (zip.getEntry(JarFile.MANIFEST_NAME) == null) {
                Manifest m = new Manifest();
                m.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
                m.getMainAttributes()
                        .putValue(MappingNamespace.MANIFEST_KEY, MappingNamespace.REMAPPED_VALUE);
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                m.write(b);
                put(zos, JarFile.MANIFEST_NAME, b.toByteArray());
            }
            for (Map.Entry<String, byte[]> c : remapped.entrySet()) {
                put(zos, c.getKey(), c.getValue());
            }
            for (Map.Entry<String, byte[]> c : newer.entrySet()) {
                put(zos, c.getKey(), c.getValue());
            }
        }
        return remapped.size();
    }

    private static byte[] manifest(ZipFile zip, ZipEntry entry) throws IOException {
        Manifest m;
        try (InputStream in = zip.getInputStream(entry)) {
            m = new Manifest(in);
        }
        m.getMainAttributes()
                .putValue(MappingNamespace.MANIFEST_KEY, MappingNamespace.REMAPPED_VALUE);
        // Per-entry digests belong to the signature that is dropped.
        m.getEntries().clear();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        m.write(out);
        return out.toByteArray();
    }

    private static void put(ZipOutputStream zos, String name, byte[] data) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(ENTRY_TIME);
        zos.putNextEntry(entry);
        zos.write(data);
        zos.closeEntry();
    }

    private static boolean isClass(String name) {
        return name.endsWith(".class") && !name.endsWith("module-info.class");
    }

    private static boolean isSignature(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        return upper.startsWith("META-INF/")
                && upper.indexOf('/', 9) < 0
                && (upper.endsWith(".SF")
                        || upper.endsWith(".RSA")
                        || upper.endsWith(".DSA")
                        || upper.endsWith(".EC"));
    }

    // ---- detection helpers -----------------------------------------------------------------

    private static String readNamespace(ZipFile zip) throws IOException {
        ZipEntry entry = zip.getEntry(JarFile.MANIFEST_NAME);
        if (entry == null) {
            return null;
        }
        byte[] bytes = new ClassReadLimits().read(zip, entry);
        return new Manifest(new java.io.ByteArrayInputStream(bytes))
                .getMainAttributes()
                .getValue(MappingNamespace.MANIFEST_KEY);
    }

    /**
     * Whether any class file the running Java can load mentions the game's or CraftBukkit's
     * package. Stops at the first.
     */
    private static boolean mentionsGame(ZipFile zip, ClassReadLimits read, int java)
            throws IOException {
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry e = entries.nextElement();
            if (e.isDirectory() || !e.getName().endsWith(".class")) {
                continue;
            }
            byte[] bytes = read.read(zip, e);
            if (ClassReadLimits.requiredJava(bytes) > java) {
                continue;
            }
            for (byte[] needle : GAME_NAMES) {
                if (indexOf(bytes, needle) >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    static int indexOf(byte[] hay, byte[] needle) {
        int last = hay.length - needle.length;
        byte first = needle[0];
        outer:
        for (int i = 0; i <= last; i++) {
            if (hay[i] != first) {
                continue;
            }
            for (int j = 1; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    // ---- cache -----------------------------------------------------------------------------

    /** A cache entry is used only when it opens as a jar that carries the remapped marker. */
    private static boolean validEntry(Path file) {
        if (!Files.isRegularFile(file)) {
            return false;
        }
        try (ZipFile zip = new ZipFile(file.toFile())) {
            return MappingNamespace.REMAPPED_VALUE.equals(readNamespace(zip));
        } catch (IOException | RuntimeException e) {
            return false; // corrupt: regenerated
        }
    }

    private void deleteStale(String safeName, Path keep) {
        Pattern mine =
                Pattern.compile(
                        Pattern.quote(safeName) + "-[0-9a-f]{64}-[0-9a-f]{64}-[^/\\\\]+\\.jar");
        try (DirectoryStream<Path> files = Files.newDirectoryStream(cacheDirectory)) {
            for (Path file : files) {
                if (!file.equals(keep) && mine.matcher(file.getFileName().toString()).matches()) {
                    Files.deleteIfExists(file);
                }
            }
        } catch (IOException e) {
            // A stale entry that cannot be deleted costs disk only; it is never read.
        }
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(
                    from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Eight hex digits of the SHA-256 of the raw name. */
    static String nameHash(String name) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(name.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 16];
            int n;
            while ((n = in.read(buffer)) > 0) {
                digest.update(buffer, 0, n);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
