// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A plugin version as ADR-036 Amendment A2 reads it: a numeric core {@code \d+(\.\d+){0,3}},
 * optionally followed by {@code +build} metadata, which is ignored. Anything else after the core (a
 * suffix, letters) is not comparable. Segments compare numerically, missing ones as 0.
 */
record CompatVersion(long[] segments) implements Comparable<CompatVersion> {

    private static final Pattern FORMAT =
            Pattern.compile("(\\d+(?:\\.\\d+){0,3}).*", Pattern.DOTALL);

    /** Parses the version, or returns empty when it is not comparable. */
    static Optional<CompatVersion> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        Matcher m = FORMAT.matcher(text.strip());
        if (!m.lookingAt()) {
            return Optional.empty();
        }
        String[] parts = m.group(1).split("\\.");
        long[] segments = new long[4];
        try {
            for (int i = 0; i < parts.length; i++) {
                segments[i] = Long.parseLong(parts[i]);
            }
        } catch (NumberFormatException tooBig) {
            return Optional.empty();
        }
        return Optional.of(new CompatVersion(segments));
    }

    /** The next major version ({@code 1.2.3} to {@code 2}), or the next minor for {@code 0.x}. */
    CompatVersion defaultBound() {
        long[] next = new long[4];
        if (segments[0] == 0) {
            next[1] = segments[1] + 1;
        } else {
            next[0] = segments[0] + 1;
        }
        return new CompatVersion(next);
    }

    @Override
    public int compareTo(CompatVersion other) {
        for (int i = 0; i < segments.length; i++) {
            int c = Long.compare(segments[i], other.segments[i]);
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof CompatVersion v && Arrays.equals(segments, v.segments);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(segments);
    }

    @Override
    public String toString() {
        return Arrays.toString(segments);
    }
}
