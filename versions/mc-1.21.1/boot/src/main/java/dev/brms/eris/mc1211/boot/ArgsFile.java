// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.boot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The parts of a JVM argument file ({@code unix_args.txt} / {@code win_args.txt}) that NeoForge
 * uses, parsed without I/O.
 *
 * @param modulePath entries of {@code -p}/{@code --module-path}, in order
 * @param addModules values of {@code --add-modules}
 * @param addOpens {@code --add-opens} directives
 * @param addExports {@code --add-exports} directives
 * @param systemProperties {@code -Dkey=value} properties, in order ({@code -Dkey} maps to "")
 * @param mainClass the first non-option token
 * @param programArguments every token after the main class
 * @param unrecognised options this parser does not model, kept so callers can report them
 */
public record ArgsFile(
        List<String> modulePath,
        List<String> addModules,
        List<ModuleDirective> addOpens,
        List<ModuleDirective> addExports,
        Map<String, String> systemProperties,
        String mainClass,
        List<String> programArguments,
        List<String> unrecognised) {

    /**
     * One {@code --add-opens}/{@code --add-exports} directive: {@code source/package=target,...}.
     *
     * @param sourceModule module that owns the package
     * @param packageName the package
     * @param targets target module names ({@code ALL-UNNAMED} is kept verbatim)
     */
    public record ModuleDirective(String sourceModule, String packageName, List<String> targets) {

        /** Parses {@code module/package=target1,target2}. */
        public static ModuleDirective parse(String value) {
            int slash = value.indexOf('/');
            int equals = value.indexOf('=');
            if (slash <= 0 || equals < slash + 2 || equals == value.length() - 1) {
                throw new IllegalArgumentException(
                        "Malformed module directive (expected module/package=target): " + value);
            }
            return new ModuleDirective(
                    value.substring(0, slash),
                    value.substring(slash + 1, equals),
                    List.of(value.substring(equals + 1).split(",")));
        }
    }

    public ArgsFile {
        modulePath = List.copyOf(modulePath);
        addModules = List.copyOf(addModules);
        addOpens = List.copyOf(addOpens);
        addExports = List.copyOf(addExports);
        systemProperties =
                java.util.Collections.unmodifiableMap(new LinkedHashMap<>(systemProperties));
        Objects.requireNonNull(mainClass, "mainClass");
        programArguments = List.copyOf(programArguments);
        unrecognised = List.copyOf(unrecognised);
    }

    /**
     * Parses the content of an argument file.
     *
     * @param content the file content
     * @param pathSeparator separator inside module-path values ({@code ;} on Windows files, {@code
     *     :} on Unix files)
     */
    public static ArgsFile parse(String content, String pathSeparator) {
        List<String> tokens = tokenize(content);
        List<String> modulePath = new ArrayList<>();
        List<String> addModules = new ArrayList<>();
        List<ModuleDirective> addOpens = new ArrayList<>();
        List<ModuleDirective> addExports = new ArrayList<>();
        Map<String, String> properties = new LinkedHashMap<>();
        List<String> unrecognised = new ArrayList<>();
        int i = 0;
        for (; i < tokens.size(); i++) {
            String token = tokens.get(i);
            if (!token.startsWith("-")) {
                break;
            }
            if (token.startsWith("-D")) {
                String body = token.substring(2);
                int eq = body.indexOf('=');
                if (eq < 0) {
                    properties.put(body, "");
                } else {
                    properties.put(body.substring(0, eq), body.substring(eq + 1));
                }
                continue;
            }
            String name = token;
            String value = null;
            int eq = token.indexOf('=');
            if (token.startsWith("--") && eq > 0) {
                name = token.substring(0, eq);
                value = token.substring(eq + 1);
            }
            switch (name) {
                case "-p", "--module-path", "--add-modules", "--add-opens", "--add-exports" -> {
                    if (value == null) {
                        if (i + 1 >= tokens.size()) {
                            throw new IllegalArgumentException("Option " + name + " has no value");
                        }
                        value = tokens.get(++i);
                    }
                    switch (name) {
                        case "-p", "--module-path" -> {
                            for (String entry :
                                    value.split(java.util.regex.Pattern.quote(pathSeparator))) {
                                if (!entry.isEmpty()) {
                                    modulePath.add(entry);
                                }
                            }
                        }
                        case "--add-modules" -> addModules.addAll(List.of(value.split(",")));
                        case "--add-opens" -> addOpens.add(ModuleDirective.parse(value));
                        default -> addExports.add(ModuleDirective.parse(value));
                    }
                }
                default -> unrecognised.add(token);
            }
        }
        if (i >= tokens.size()) {
            throw new IllegalArgumentException("Argument file has no main class");
        }
        String mainClass = tokens.get(i++);
        return new ArgsFile(
                modulePath,
                addModules,
                addOpens,
                addExports,
                properties,
                mainClass,
                tokens.subList(i, tokens.size()),
                unrecognised);
    }

    /**
     * Splits like the JVM's {@code @argfile} reader: whitespace separates tokens, single or double
     * quotes group (a backslash escapes inside quotes), and {@code #} starts a comment when it is
     * the first character of a token outside quotes.
     */
    static List<String> tokenize(String content) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inToken = false;
        char quote = 0;
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else if (c == '\\' && i + 1 < content.length()) {
                    char n = content.charAt(++i);
                    switch (n) {
                        case 'n' -> current.append('\n');
                        case 't' -> current.append('\t');
                        case 'r' -> current.append('\r');
                        case 'f' -> current.append('\f');
                        default -> current.append(n);
                    }
                } else {
                    current.append(c);
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
                inToken = true;
            } else if (c == '#' && !inToken) {
                while (i < content.length() && content.charAt(i) != '\n') {
                    i++;
                }
            } else if (Character.isWhitespace(c)) {
                if (inToken) {
                    tokens.add(current.toString());
                    current.setLength(0);
                    inToken = false;
                }
            } else {
                current.append(c);
                inToken = true;
            }
        }
        if (quote != 0) {
            throw new IllegalArgumentException("Unterminated quote in argument file");
        }
        if (inToken) {
            tokens.add(current.toString());
        }
        return tokens;
    }
}
