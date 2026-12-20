// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A reader of the Tiny v2 mapping format, restricted to the file Paper ships as {@code
 * META-INF/mappings/reobf.tiny}: namespaces {@code mojang+yarn} then {@code spigot}, descriptors in
 * the first namespace, no parameters or locals that matter here.
 *
 * <p>Format reference: the Tiny v2 specification of FabricMC (a public format description); this
 * reader is written from it, not from any implementation. Comments (a {@code c} line one level
 * down), parameters and local variables (two levels down) are skipped. When the header carries the
 * {@code escaped-names} property, {@code \t \n \r \0 \\} in names are unescaped.
 */
public final class TinyMappings {

    /** The namespace holding the game's own names and the descriptors of every member. */
    public static final String MOJANG = "mojang+yarn";

    /** The namespace of the plugins Eris remaps. */
    public static final String SPIGOT = "spigot";

    /** A field or method, its descriptor in the Mojang namespace. */
    public record Member(String mojangDescriptor, String mojangName, String spigotName) {}

    /** A class and its declared members that have a name in each namespace. */
    public record ClassEntry(
            String mojangName, String spigotName, List<Member> fields, List<Member> methods) {}

    private final List<ClassEntry> classes;

    private TinyMappings(List<ClassEntry> classes) {
        this.classes = classes;
    }

    /** Every class in file order. */
    public List<ClassEntry> classes() {
        return classes;
    }

    /**
     * Parses a file. The stream is read to its end and not closed.
     *
     * @throws IOException when the header is not Tiny v2 with the two expected namespaces, or a
     *     line is malformed
     */
    public static TinyMappings read(InputStream in) throws IOException {
        BufferedReader reader =
                new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16);
        String header = reader.readLine();
        if (header == null) {
            throw new IOException("Empty mapping file");
        }
        String[] head = header.split("\t", -1);
        if (head.length < 5
                || !head[0].equals("tiny")
                || !head[1].equals("2")
                || !head[3].equals(MOJANG)
                || !head[4].equals(SPIGOT)
                || head.length != 5) {
            throw new IOException(
                    "Not a Tiny v2 file with the namespaces "
                            + MOJANG
                            + " and "
                            + SPIGOT
                            + ": "
                            + header);
        }
        List<ClassEntry> classes = new ArrayList<>(8192);
        ClassEntry current = null;
        List<Member> fields = null;
        List<Member> methods = null;
        boolean escaped = false;
        int number = 1;
        String line;
        while ((line = reader.readLine()) != null) {
            number++;
            if (line.isEmpty()) {
                continue;
            }
            char first = line.charAt(0);
            if (first != '\t') {
                if (first != 'c' || line.length() < 2 || line.charAt(1) != '\t') {
                    throw new IOException("Line " + number + ": unexpected " + abbreviate(line));
                }
                if (current != null) {
                    classes.add(current);
                }
                String[] names = split(line, 0, escaped, 2, number);
                fields = new ArrayList<>();
                methods = new ArrayList<>();
                current =
                        new ClassEntry(
                                names[0],
                                names[1].isEmpty() ? names[0] : names[1],
                                fields,
                                methods);
                continue;
            }
            if (line.length() < 2) {
                continue;
            }
            char second = line.charAt(1);
            if (second == '\t') {
                continue; // parameters, locals and their comments
            }
            if (current == null) {
                // A property of the header, such as "escaped-names".
                if (line.startsWith("\tescaped-names")) {
                    escaped = true;
                }
                continue;
            }
            if (second == 'f' || second == 'm') {
                String[] parts = split(line, 1, escaped, 3, number);
                Member member =
                        new Member(parts[0], parts[1], parts[2].isEmpty() ? parts[1] : parts[2]);
                (second == 'f' ? fields : methods).add(member);
            }
            // A "c" line one level down is the class comment.
        }
        if (current != null) {
            classes.add(current);
        }
        return new TinyMappings(classes);
    }

    private static String[] split(String line, int tagIndex, boolean escaped, int count, int number)
            throws IOException {
        // line.charAt(tagIndex) is the tag; the first value starts after the tab that follows it.
        String[] out = new String[count];
        int start = tagIndex + 2;
        for (int i = 0; i < count; i++) {
            int end = i == count - 1 ? line.length() : line.indexOf('\t', start);
            if (end < 0 || start > line.length()) {
                throw new IOException("Line " + number + ": expected " + count + " values");
            }
            String value = line.substring(start, end);
            out[i] = escaped ? unescape(value) : value;
            start = end + 1;
        }
        return out;
    }

    private static String unescape(String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                char n = value.charAt(++i);
                out.append(
                        switch (n) {
                            case 't' -> '\t';
                            case 'n' -> '\n';
                            case 'r' -> '\r';
                            case '0' -> '\0';
                            default -> n;
                        });
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String abbreviate(String line) {
        return line.length() > 60 ? line.substring(0, 60) + "..." : line;
    }
}
