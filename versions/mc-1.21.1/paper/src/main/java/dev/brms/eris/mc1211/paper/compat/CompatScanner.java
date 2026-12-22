// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import dev.brms.eris.plugin.compat.CompatPolicy;
import dev.brms.eris.plugin.compat.CompatPolicy.ScanResult;
import dev.brms.eris.plugin.loader.ClassReadLimits;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * The conservative bytecode scan of ADR-036 item 4: it can only ever grant NMS, never the Paper
 * identity.
 *
 * <p>Signals (strong only):
 *
 * <ul>
 *   <li>S1: a constant-pool class owner or descriptor type in the live CraftBukkit package {@code
 *       org.bukkit.craftbukkit.v1_21_R1.} (or the unversioned {@code org.bukkit.craftbukkit.}), or
 *       a Mojang-named {@code net.minecraft.} or {@code com.mojang.authlib.} type;
 *   <li>S2: a literal string passed to {@code Class.forName} or {@code ClassLoader#loadClass} that
 *       names one of those. A name only inside {@code org.bukkit.craftbukkit.} is the facade-only
 *       tier, which is not built (ADR-036 item 5): it is reported as a note, never a grant.
 * </ul>
 *
 * <p>Ignored: classes that sit in a package of another game version (dead adapters), owners of
 * another version, the exempt names (the {@code CraftServer} gate stub and the two Paper identity
 * markers), and every name the plugin layer already serves to every plugin ({@code
 * com.mojang.brigadier.*}: a literal Brigadier probe is not a signal).
 *
 * <p>A class compiled for a Java newer than the running one can never load, so it is skipped
 * without a message.
 *
 * <p>The constant pool of each class is read first; code is parsed only for a class that mentions
 * {@code forName} or {@code loadClass}. The verdict is cached in {@code
 * <cache>/<sha256>-<VERSION>.properties}, written to a temp file and renamed; it holds only for the
 * Java release that made it.
 */
public final class CompatScanner implements CompatPolicy.Scanner {

    /** Bumped with any change of the rules above: it is part of the cache file name. */
    public static final String VERSION = "3";

    private static final Set<String> EXEMPT =
            Set.of(
                    "org/bukkit/craftbukkit/CraftServer",
                    "io/papermc/paper/configuration/Configuration",
                    "com/destroystokyo/paper/PaperConfig");
    // A game version inside a package or class name: v1_20_R3, paper_v1_20_6, v121_3, and the
    // revision form without the v (Wrapper1_19_R1). Inner classes ($1) are covered.
    private static final Pattern VERSION_TOKEN =
            Pattern.compile(
                    "(?:(?<![A-Za-z0-9])v(\\d{1,3})_(\\d{1,2})(?:_(\\d{1,2}))?(?:_R(\\d{1,2}))?"
                            + "|(?<![0-9])(1)_(\\d{1,2})(?:_(\\d{1,2}))?_R(\\d{1,2}))"
                            + "(?![A-Za-z0-9])");
    // Fabric intermediary names (net/minecraft/class_3222) are not Mojang names.
    private static final Pattern INTERMEDIARY = Pattern.compile("[/$]class_\\d+(?![A-Za-z0-9_])");
    // The class-file release of the server's Java; later META-INF/versions are never loaded.
    private static final int MAX_RELEASE = 21;
    private static final Pattern RELEASE_ENTRY = Pattern.compile("META-INF/versions/(\\d{1,9})/.*");
    private static final int MAX_SIGNALS = 3;
    private static final int LDC_WINDOW = 4;

    private final Path cacheDirectory;
    private final Consumer<String> warn;
    private final Supplier<ClassReadLimits> limits;
    private final int java;

    /**
     * @param cacheDirectory {@code .eris/compat}, created on the first write; null for no cache
     */
    public CompatScanner(Path cacheDirectory) {
        this(cacheDirectory, message -> {});
    }

    /**
     * @param warn receives one message for each jar that was not, or not fully, scanned
     */
    public CompatScanner(Path cacheDirectory, Consumer<String> warn) {
        this(cacheDirectory, warn, ClassReadLimits::new);
    }

    CompatScanner(Path cacheDirectory, Consumer<String> warn, Supplier<ClassReadLimits> limits) {
        this(cacheDirectory, warn, limits, Runtime.version().feature());
    }

    /**
     * @param java the Java release the server runs on; tests change it
     */
    CompatScanner(
            Path cacheDirectory,
            Consumer<String> warn,
            Supplier<ClassReadLimits> limits,
            int java) {
        this.java = java;
        this.cacheDirectory = cacheDirectory;
        this.warn = warn;
        this.limits = limits;
    }

    @Override
    public ScanResult scan(Path jar, String sha256) throws IOException {
        Path cached = cacheDirectory == null || sha256 == null ? null : cache(sha256);
        if (cached != null) {
            ScanResult hit = readCache(cached, java);
            if (hit != null) {
                return hit;
            }
        }
        Outcome outcome;
        try {
            outcome = inspect(jar, limits.get(), java);
        } catch (ClassReadLimits.TooLarge over) {
            return notScanned(jar, over.getMessage());
        } catch (IOException | RuntimeException | Error e) {
            return notScanned(jar, e.toString());
        }
        if (outcome.damaged() != null) {
            // Not cached: a warm start must warn again.
            warn.accept(
                    "Eris could not read every class of "
                            + jar.getFileName()
                            + " while scanning it; the other classes still count: "
                            + outcome.damaged());
        } else if (cached != null) {
            writeCache(cached, outcome.result());
        }
        return outcome.result();
    }

    private ScanResult notScanned(Path jar, String why) {
        warn.accept(
                "Eris did not scan "
                        + jar.getFileName()
                        + " and grants it nothing by scan: "
                        + why);
        return new ScanResult(false, List.of("not scanned: " + why));
    }

    private record Outcome(ScanResult result, String damaged) {}

    /** Scans a jar without touching the cache. */
    public static ScanResult scanJar(Path jar) throws IOException {
        return inspect(jar, new ClassReadLimits(), Runtime.version().feature()).result();
    }

    private static Outcome inspect(Path jar, ClassReadLimits limits, int java) throws IOException {
        Hits hits = new Hits();
        int damaged = 0;
        String first = null;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            List<ZipEntry> classes = new ArrayList<>();
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!entry.isDirectory() && scanned(entry.getName())) {
                    limits.checkDeclared(entry);
                    classes.add(entry);
                }
            }
            for (ZipEntry entry : classes) {
                if (hits.full()) {
                    break;
                }
                try {
                    byte[] bytes = limits.read(zip, entry);
                    if (requiredJava(bytes) <= java) {
                        scanClass(bytes, hits);
                    }
                } catch (ClassReadLimits.TooLarge over) {
                    throw over;
                } catch (IOException | RuntimeException | StackOverflowError unreadable) {
                    damaged++;
                    if (first == null) {
                        first = entry.getName() + " (" + unreadable + ")";
                    }
                }
            }
        }
        List<String> signals = new ArrayList<>(hits.full);
        if (signals.size() > MAX_SIGNALS) {
            signals = new ArrayList<>(signals.subList(0, MAX_SIGNALS));
        }
        if (signals.isEmpty() && !hits.craftOnly.isEmpty()) {
            signals.add(
                    "no grant (the facade-only tier comes from the database only): Class.forName(\""
                            + hits.craftOnly.iterator().next()
                            + "\")");
        }
        return new Outcome(
                new ScanResult(!hits.full.isEmpty(), signals),
                damaged == 0 ? null : damaged + " unreadable, first " + first);
    }

    /**
     * The Java release a class file was compiled for, from its first eight bytes; 0 when they are
     * not the header of a class file.
     */
    static int requiredJava(byte[] header) {
        if (header.length < 8
                || header[0] != (byte) 0xCA
                || header[1] != (byte) 0xFE
                || header[2] != (byte) 0xBA
                || header[3] != (byte) 0xBE) {
            return 0;
        }
        return ((header[6] & 0xFF) << 8 | header[7] & 0xFF) - 44;
    }

    private static boolean scanned(String name) {
        if (!name.endsWith(".class") || name.endsWith("module-info.class")) {
            return false;
        }
        var release = RELEASE_ENTRY.matcher(name);
        return !release.matches() || Integer.parseInt(release.group(1)) <= MAX_RELEASE;
    }

    /** Scans one class file; exposed for the unit tests. */
    static ScanResult scanClassBytes(byte[] bytes) {
        Hits hits = new Hits();
        scanClass(bytes, hits);
        return new ScanResult(!hits.full.isEmpty(), new ArrayList<>(hits.full));
    }

    private static final class Hits {
        final Set<String> full = new LinkedHashSet<>();
        final Set<String> craftOnly = new LinkedHashSet<>();

        boolean full() {
            return full.size() >= MAX_SIGNALS;
        }
    }

    private static void scanClass(byte[] bytes, Hits hits) {
        ClassReader reader = new ClassReader(bytes);
        if (!live(reader.getClassName())) {
            return; // an adapter of another game version
        }
        char[] buffer = new char[reader.getMaxStringLength()];
        boolean mentionsLookup = false;
        int count = reader.getItemCount();
        for (int i = 1; i < count; i++) {
            int offset = reader.getItem(i);
            if (offset == 0) {
                continue;
            }
            switch (reader.readByte(offset - 1)) {
                case 7 -> owner(reader.readUTF8(offset, buffer), hits);
                case 12 -> descriptor(reader.readUTF8(offset + 2, buffer), hits);
                case 1 -> mentionsLookup |= lookupName(reader, offset);
                default -> {}
            }
        }
        if (mentionsLookup && !hits.full()) {
            reader.accept(
                    new LiteralLookups(hits), ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
    }

    private static boolean lookupName(ClassReader reader, int offset) {
        int length = reader.readUnsignedShort(offset);
        return (length == 7 && ascii(reader, offset + 2, "forName"))
                || (length == 9 && ascii(reader, offset + 2, "loadClass"));
    }

    private static boolean ascii(ClassReader reader, int at, String text) {
        for (int i = 0; i < text.length(); i++) {
            if (reader.readByte(at + i) != text.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static void owner(String internal, Hits hits) {
        if (internal == null) {
            return;
        }
        String name = internal;
        if (name.startsWith("[")) {
            int l = name.indexOf('L');
            if (l < 0 || !name.endsWith(";")) {
                return;
            }
            name = name.substring(l + 1, name.length() - 1);
        }
        if (strong(name)) {
            hits.full.add(name.replace('/', '.'));
        }
    }

    private static void descriptor(String descriptor, Hits hits) {
        int from = 0;
        while (true) {
            int l = descriptor.indexOf('L', from);
            if (l < 0) {
                return;
            }
            int end = descriptor.indexOf(';', l);
            if (end < 0) {
                return;
            }
            String name = descriptor.substring(l + 1, end);
            if (strong(name)) {
                hits.full.add(name.replace('/', '.'));
            }
            from = end + 1;
        }
    }

    /** Whether a class owner (internal name) is a strong signal. */
    static boolean strong(String internal) {
        if (EXEMPT.contains(internal)) {
            return false;
        }
        if (internal.startsWith("org/bukkit/craftbukkit/")) {
            return live(internal);
        }
        if (internal.startsWith("net/minecraft/")) {
            return live(internal) && !INTERMEDIARY.matcher(internal).find();
        }
        return internal.startsWith("com/mojang/authlib/");
    }

    /** Whether the name does not belong to an adapter of another game version. */
    private static boolean live(String internalName) {
        var token = VERSION_TOKEN.matcher(internalName);
        while (token.find()) {
            int at = token.group(1) != null ? 1 : 5;
            if (otherVersion(
                    Integer.parseInt(token.group(at)),
                    Integer.parseInt(token.group(at + 1)),
                    number(token.group(at + 2)),
                    number(token.group(at + 3)))) {
                return false;
            }
        }
        return true;
    }

    private static int number(String digits) {
        return digits == null ? -1 : Integer.parseInt(digits);
    }

    /**
     * Whether the token names a Minecraft version other than 1.21 or 1.21.1 ({@code v1_21}, {@code
     * v1_21_0}, {@code v1_21_1}, {@code v1_21_R1}). A token that is no Minecraft version at all
     * ({@code v2_0}, an API package) is not one.
     *
     * @param patch the third number, or -1
     * @param revision the {@code _R} number, or -1
     */
    private static boolean otherVersion(int major, int minor, int patch, int revision) {
        if (major == 1 && (revision >= 0 || minor >= 7 && minor <= 21)) {
            return minor != 21 || patch > 1 || revision >= 0 && revision != 1;
        }
        if (major >= 25 && major <= 40) {
            return true; // year versions (26_1)
        }
        if (major >= 107 && major <= 121) {
            return major != 121 || minor > 1; // v121_3 is 1.21.3
        }
        return false;
    }

    /**
     * Classifies a literal passed to a class lookup. {@code net.minecraft.} and {@code
     * com.mojang.authlib.} names are full signals; {@code org.bukkit.craftbukkit.} names are the
     * unbuilt facade-only tier. Everything else is ignored, in particular the packages the plugin
     * layer already serves to every plugin: {@code com.mojang.brigadier.*} and the other
     * game-library prefixes of the Paper API.
     */
    static void literal(String name, Hits hits) {
        String internal = name.replace('.', '/');
        if (!strong(internal)) {
            return;
        }
        if (internal.startsWith("org/bukkit/craftbukkit/")) {
            hits.craftOnly.add(name);
        } else {
            hits.full.add("Class.forName(\"" + name + "\")");
        }
    }

    private static final class LiteralLookups extends ClassVisitor {
        private final Hits hits;

        LiteralLookups(Hits hits) {
            super(Opcodes.ASM9);
            this.hits = hits;
        }

        @Override
        public MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String[] exceptions) {
            return new MethodVisitor(Opcodes.ASM9) {
                private String literal;
                private int age;

                private void tick() {
                    if (literal != null && ++age > LDC_WINDOW) {
                        literal = null;
                    }
                }

                @Override
                public void visitLdcInsn(Object value) {
                    if (value instanceof String s) {
                        literal = s;
                        age = 0;
                    } else {
                        tick();
                    }
                }

                @Override
                public void visitInvokeDynamicInsn(
                        String n, String d, org.objectweb.asm.Handle bsm, Object... args) {
                    literal = null;
                }

                @Override
                public void visitInsn(int opcode) {
                    tick();
                }

                @Override
                public void visitIntInsn(int opcode, int operand) {
                    tick();
                }

                @Override
                public void visitVarInsn(int opcode, int varIndex) {
                    tick();
                }

                @Override
                public void visitTypeInsn(int opcode, String type) {
                    tick();
                }

                @Override
                public void visitFieldInsn(int opcode, String owner, String n, String d) {
                    tick();
                }

                @Override
                public void visitMethodInsn(
                        int opcode, String owner, String n, String d, boolean itf) {
                    if (literal != null
                            && (n.equals("forName") || n.equals("loadClass"))
                            && d.startsWith("(Ljava/lang/String;")) {
                        literal(literal, hits);
                        literal = null;
                    } else if (d.contains("Ljava/lang/String;")) {
                        // The literal went into some other call (StringBuilder#append, concat):
                        // it is no longer the lookup's own argument.
                        literal = null;
                    } else {
                        tick();
                    }
                }
            };
        }
    }

    // ---- cache ---------------------------------------------------------------------------

    private Path cache(String sha256) {
        return cacheDirectory.resolve(sha256 + "-" + VERSION + ".properties");
    }

    private static ScanResult readCache(Path file, int java) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try (InputStream in = Files.newInputStream(file)) {
            Properties p = new Properties();
            p.load(in);
            String grant = p.getProperty("grant");
            if (!"true".equals(grant) && !"false".equals(grant)) {
                return null; // corrupt: regenerated
            }
            if (!Integer.toString(java).equals(p.getProperty("java"))) {
                return null; // another Java reads other classes: scanned again
            }
            String signals = p.getProperty("signals", "");
            List<String> list = signals.isEmpty() ? List.of() : List.of(signals.split("\\|", -1));
            return new ScanResult(grant.equals("true"), list);
        } catch (IOException | RuntimeException corrupt) {
            return null;
        }
    }

    private void writeCache(Path file, ScanResult result) {
        try {
            Files.createDirectories(cacheDirectory);
            Path temp = Files.createTempFile(cacheDirectory, "scan-", ".tmp");
            try {
                Properties p = new Properties();
                p.setProperty("grant", Boolean.toString(result.grant()));
                p.setProperty("signals", String.join("|", result.signals()));
                p.setProperty("java", Integer.toString(java));
                try (OutputStream out = Files.newOutputStream(temp)) {
                    p.store(out, "Eris compat scan, scanner version " + VERSION);
                }
                try {
                    Files.move(
                            temp,
                            file,
                            StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            // The cache is an optimisation; the verdict stands.
        }
    }
}
