// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import dev.brms.eris.meta.config.ErisConfigFile.Edit;
import dev.brms.eris.meta.config.ErisConfigFile.Value;
import dev.brms.eris.meta.config.ErisConfigTemplate;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * First-start handling of {@code eris.toml} (ADR-032), run once before the platform is launched:
 *
 * <ol>
 *   <li>a missing file is created from the commented default, silently;
 *   <li>the old files {@code config/eris/commands.toml}, {@code libraries.toml} and {@code
 *       nms-plugins.txt} are folded into their tables (a key already in {@code eris.toml} wins),
 *       renamed to {@code *.migrated} and reported with one INFO line each;
 *   <li>a migration that fails prints one WARN, changes nothing and leaves the old file where it
 *       is, so it is tried again at the next start;
 *   <li>unknown keys and lines that could not be read are reported once, as warnings.
 * </ol>
 *
 * <p>An existing {@code bukkit.yml} is never read; the INFO line of a migration only says so when
 * it holds a spawn radius. This step never throws: every failure is a warning.
 */
final class ErisConfigSetup {

    private static final String OLD_DIR = "config/eris";

    private final ServerDirectory server;
    private final PrintStream out;
    private final Mover mover;

    /**
     * The rename of a migrated file; a test seam for a failure between the write and the rename.
     */
    @FunctionalInterface
    interface Mover {
        void move(Path from, Path to) throws IOException;
    }

    ErisConfigSetup(ServerDirectory server, PrintStream out) {
        this(server, out, Files::move);
    }

    ErisConfigSetup(ServerDirectory server, PrintStream out, Mover mover) {
        this.server = server;
        this.out = out;
        this.mover = mover;
    }

    void run() {
        Path file = server.root().resolve(ErisConfigFile.FILE_NAME);
        if (Files.exists(file) && !Files.isRegularFile(file)) {
            out.println(
                    "[Eris] WARN " + file + " is not a regular file; Eris settings are not read.");
            return;
        }
        ErisConfigFile user;
        try {
            user = ErisConfigFile.read(file);
        } catch (IOException | RuntimeException e) {
            out.println("[Eris] WARN could not read " + file + ": " + e);
            return;
        }
        boolean created = false;
        if (!Files.exists(file)) {
            try {
                created = ErisConfigTemplate.writeIfAbsent(file);
            } catch (IOException | RuntimeException e) {
                out.println("[Eris] WARN could not create " + file + ": " + e);
                return;
            }
        }
        boolean migrated = false;
        for (Old old : Old.values()) {
            migrated |= migrate(old, file, user);
        }
        if (migrated) {
            bukkitNotice();
        }
        report(file, created || migrated);
    }

    /** One old file and the table it is folded into. */
    private enum Old {
        COMMANDS("commands.toml", ErisConfigDefaults.COMMANDS),
        LIBRARIES("libraries.toml", ErisConfigDefaults.LIBRARIES),
        NMS_PLUGINS("nms-plugins.txt", ErisConfigDefaults.PLUGINS);

        private final String fileName;
        private final String table;

        Old(String fileName, String table) {
            this.fileName = fileName;
            this.table = table;
        }
    }

    private boolean migrate(Old old, Path file, ErisConfigFile user) {
        Path source = server.root().resolve(OLD_DIR).resolve(old.fileName);
        if (!Files.isRegularFile(source)) {
            return false;
        }
        String name = OLD_DIR + "/" + old.fileName;
        try {
            List<Edit> edits =
                    old == Old.NMS_PLUGINS ? nmsEdits(source, user) : tomlEdits(old, source, user);
            // Write first, rename second. A crash between the two leaves the old file in place and
            // the keys in eris.toml; the next start finds every key already there (existing keys
            // win), writes nothing and completes the rename. The other order could lose the keys.
            if (!edits.isEmpty()) {
                ErisConfigFile.applyOrThrow(file, edits);
            }
            mover.move(source, free(source));
            out.println("[Eris] INFO migrated " + name + " into eris.toml");
            return true;
        } catch (IOException | RuntimeException e) {
            out.println(
                    "[Eris] WARN could not migrate "
                            + name
                            + " into eris.toml ("
                            + e
                            + "). Its settings are NOT applied: nothing reads "
                            + name
                            + " any more. Fix the problem named above, or copy its keys into the"
                            + " matching table of eris.toml by hand, then restart; the migration is"
                            + " tried again at every start.");
            return false;
        }
    }

    /**
     * {@code name.migrated}, or {@code name.migrated.1}, ... : an old file is never overwritten.
     */
    private static Path free(Path source) {
        String base = source.getFileName() + ".migrated";
        Path target = source.resolveSibling(base);
        for (int n = 1; Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS); n++) {
            target = source.resolveSibling(base + "." + n);
        }
        return target;
    }

    private static List<Edit> tomlEdits(Old old, Path source, ErisConfigFile user)
            throws IOException {
        ErisConfigFile config = ErisConfigFile.read(source);
        if (!config.problems().isEmpty()) {
            throw new IOException("malformed: " + config.problems().get(0));
        }
        List<Edit> edits = new ArrayList<>();
        for (ErisConfigFile.Entry entry : config.entries()) {
            if (!entry.table().isEmpty()) {
                continue;
            }
            if (!entry.supported()) {
                throw new IOException("unsupported value for " + entry.key() + ": " + entry.raw());
            }
            if (!user.contains(old.table, entry.key())) {
                edits.add(new Edit(old.table, entry.key(), Value.ofRaw(entry.raw())));
            }
        }
        return edits;
    }

    private static List<Edit> nmsEdits(Path source, ErisConfigFile user) throws IOException {
        if (user.contains(ErisConfigDefaults.PLUGINS, "nms-plugins")) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<String> raw = Files.readAllLines(source, StandardCharsets.UTF_8);
        if (!raw.isEmpty() && raw.get(0).startsWith("\uFEFF")) {
            raw.set(0, raw.get(0).substring(1));
        }
        for (String line : raw) {
            int comment = line.indexOf('#');
            String name = (comment >= 0 ? line.substring(0, comment) : line).strip();
            if (!name.isEmpty() && seen.add(name.toLowerCase(Locale.ROOT))) {
                names.add(name);
            }
        }
        return List.of(
                new Edit(ErisConfigDefaults.PLUGINS, "nms-plugins", Value.ofStringList(names)));
    }

    private void bukkitNotice() {
        Path bukkit = server.root().resolve("bukkit.yml");
        try {
            if (Files.isRegularFile(bukkit)
                    && Files.readString(bukkit, StandardCharsets.UTF_8).contains("spawn-radius")) {
                out.println(
                        "[Eris] INFO bukkit.yml is ignored: Eris keeps its settings in eris.toml,"
                                + " and its spawn-radius is not migrated.");
            }
        } catch (IOException | RuntimeException e) {
            // An unreadable bukkit.yml changes nothing: it is never read for settings.
        }
    }

    /** One WARN per unknown key and per line that could not be read, whenever the file changed. */
    private void report(Path file, boolean changed) {
        try {
            ErisConfigFile config = ErisConfigFile.read(file);
            for (String problem : config.problems()) {
                out.println("[Eris] WARN eris.toml: " + problem + "; ignored");
            }
            for (String key : config.unknownKeys()) {
                out.println("[Eris] WARN eris.toml: unknown key " + key + "; ignored");
            }
        } catch (IOException | RuntimeException e) {
            if (changed) {
                out.println("[Eris] WARN could not read back " + file + ": " + e);
            }
        }
    }
}
