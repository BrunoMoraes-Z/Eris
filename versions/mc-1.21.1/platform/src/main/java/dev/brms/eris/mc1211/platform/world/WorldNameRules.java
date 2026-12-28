// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import dev.brms.eris.bridge.WorldCreation;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Which names a plugin may give a world (ADR-068 section 4). A plugin deletes a world by deleting
 * its folder, so a name must never reach a folder the server or a loaded world owns, nor one that
 * holds something else than a world. Folders are compared without regard to case, as written and as
 * they resolve on disk (links, junctions, short names).
 */
public final class WorldNameRules {

    /** Folders of the server itself, direct children of the container. */
    static final Set<String> RESERVED =
            Set.of(
                    "mods",
                    "config",
                    "plugins",
                    "libraries",
                    "logs",
                    "crash-reports",
                    "defaultconfigs",
                    "versions",
                    "cache",
                    ".eris");

    private static final Set<String> DEVICES =
            Set.of(
                    "con", "prn", "aux", "nul", "com0", "com1", "com2", "com3", "com4", "com5",
                    "com6", "com7", "com8", "com9", "lpt0", "lpt1", "lpt2", "lpt3", "lpt4", "lpt5",
                    "lpt6", "lpt7", "lpt8", "lpt9", "conin$", "conout$");

    private static final String INVALID = "<>:\"\\|?*";

    /** Files that only a world has. */
    private static final List<String> WORLD_FILES = List.of("level.dat", "level.dat_old");

    /** What a failed or interrupted creation can leave besides them. */
    private static final List<String> LOCK_FILES = List.of("session.lock", "uid.dat");

    private static final List<String> REGION_FOLDERS =
            List.of("region", "DIM-1/region", "DIM1/region");

    /** The folders a world writes into, checked for links that leave the container. */
    private static final List<String> STORED_FOLDERS =
            Stream.of("", "DIM-1/", "DIM1/")
                    .flatMap(dimension ->
                            Stream.of("region", "entities", "poi", "data").map(dimension::concat))
                    .toList();

    /** A level.dat that was being written when the server died. */
    private static final Pattern TEMPORARY = Pattern.compile("level\\d+\\.dat");

    private WorldNameRules() {}

    /**
     * The folder of a world named {@code name}, which may not exist yet.
     *
     * @param container the folder that holds the worlds
     * @param loadedFolders the folders of every loaded world
     */
    public static Path folder(String name, Path container, Collection<Path> loadedFolders)
            throws WorldRefusal {
        for (String segment : name.split("/", -1)) {
            checkSegment(name, segment);
        }
        Path base = container.toAbsolutePath().normalize();
        Path folder;
        try {
            folder = base.resolve(name).normalize();
        } catch (InvalidPathException e) {
            throw refused(name, "is not a valid path");
        }
        if (!folder.startsWith(base) || folder.equals(base)) {
            throw refused(name, "is outside the world container");
        }
        checkPlace(name, folder, base, loadedFolders);
        // A link inside the folder must not lead the world's files elsewhere either.
        for (String stored : STORED_FOLDERS) {
            Path child = folder.resolve(stored);
            if (Files.exists(child, LinkOption.NOFOLLOW_LINKS)) {
                checkPlace(name, child, base, loadedFolders);
            }
        }
        for (Path at = folder; at != null && !at.equals(base); at = at.getParent()) {
            if (Files.exists(at) && !Files.isDirectory(at)) {
                throw new WorldRefusal(
                        WorldCreation.Reason.NOT_A_FOLDER, at + " exists and is not a folder");
            }
        }
        for (Path at = folder.getParent(); !at.equals(base); at = at.getParent()) {
            if (looksLikeAWorld(at)) {
                throw refused(name, "is inside the folder of a world (" + at + ")");
            }
        }
        if (Files.isDirectory(folder) && !looksLikeAWorld(folder) && !hasOnlyLeftovers(folder)) {
            throw refused(name, "is a folder with other content than a world");
        }
        return folder;
    }

    private static void checkSegment(String name, String segment) throws WorldRefusal {
        if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
            throw refused(name, "has an empty, \".\" or \"..\" part");
        }
        if (segment.chars().anyMatch(c -> c < 32 || INVALID.indexOf(c) >= 0)) {
            throw refused(name, "has a character that a folder name cannot have");
        }
        if (segment.endsWith(".") || segment.endsWith(" ") || segment.startsWith(" ")) {
            throw refused(name, "starts with a space or ends with a space or a dot");
        }
        int dot = segment.indexOf('.');
        String stem = (dot < 0 ? segment : segment.substring(0, dot)).trim();
        if (DEVICES.contains(stem.toLowerCase(Locale.ROOT))) {
            throw refused(name, "is the name of a device");
        }
    }

    /** That {@code path} resolves to a place in the container that nothing else owns. */
    private static void checkPlace(
            String name, Path path, Path base, Collection<Path> loadedFolders) throws WorldRefusal {
        Path real = real(name, path);
        Path realBase = resolved(base);
        if (!inside(real, realBase) || inside(realBase, real)) {
            throw refused(name, "is, or has a link that leads, outside the world container");
        }
        List<Path> forms = List.of(path, real);
        for (String reserved : RESERVED) {
            Path owned = base.resolve(reserved);
            for (Path form : forms) {
                if (inside(form, owned) || inside(form, resolved(owned))) {
                    throw refused(name, "is a folder of the server");
                }
            }
        }
        for (Path loaded : loadedFolders) {
            Path owned = loaded.toAbsolutePath().normalize();
            for (Path form : forms) {
                for (Path other : List.of(owned, resolved(owned))) {
                    if (inside(form, other) || inside(other, form)) {
                        throw refused(name, "is inside or around the folder of a loaded world");
                    }
                }
            }
        }
    }

    /** The path with its existing part resolved on disk. A link that leads nowhere is refused. */
    private static Path real(String name, Path path) throws WorldRefusal {
        for (Path at = path; at != null; at = at.getParent()) {
            if (Files.exists(at, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    return at.toRealPath().resolve(at.relativize(path)).normalize();
                } catch (IOException e) {
                    throw refused(name, "has a link that cannot be followed (" + at + ")");
                }
            }
        }
        return path;
    }

    /** As {@link #real}, for the server's own folders: unchanged when it cannot be resolved. */
    private static Path resolved(Path path) {
        for (Path at = path; at != null; at = at.getParent()) {
            if (Files.exists(at)) {
                try {
                    return at.toRealPath().resolve(at.relativize(path)).normalize();
                } catch (IOException e) {
                    return path;
                }
            }
        }
        return path;
    }

    private static boolean looksLikeAWorld(Path folder) {
        return Stream.concat(WORLD_FILES.stream(), LOCK_FILES.stream())
                        .anyMatch(file -> Files.isRegularFile(folder.resolve(file)))
                || REGION_FOLDERS.stream()
                        .anyMatch(region -> Files.isDirectory(folder.resolve(region)));
    }

    /** Empty, or only what an earlier creation that died left behind. */
    private static boolean hasOnlyLeftovers(Path folder) {
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.allMatch(entry ->
                    Files.isRegularFile(entry)
                            && TEMPORARY.matcher(String.valueOf(entry.getFileName())).matches());
        } catch (IOException | UncheckedIOException e) {
            return false;
        }
    }

    /** Whether {@code path} is {@code folder} or lies in it, ignoring case. */
    private static boolean inside(Path path, Path folder) {
        List<String> outer = parts(folder);
        List<String> inner = parts(path);
        return inner.size() >= outer.size() && inner.subList(0, outer.size()).equals(outer);
    }

    private static List<String> parts(Path path) {
        List<String> parts = new ArrayList<>(path.getNameCount() + 1);
        parts.add(String.valueOf(path.getRoot()).toLowerCase(Locale.ROOT));
        for (Path part : path) {
            parts.add(part.toString().toLowerCase(Locale.ROOT));
        }
        return parts;
    }

    private static WorldRefusal refused(String name, String why) {
        return new WorldRefusal(
                WorldCreation.Reason.NAME, "The world name \"" + name + "\" " + why);
    }
}
