// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Bounds how much of a plugin jar Eris reads on its own initiative, before any plugin code runs
 * (ADR-036 Amendment D): a small jar can declare gigabytes of class bytes. One instance covers one
 * pass over one jar; it is not thread-safe.
 *
 * <p>{@link #checkDeclared} rejects a jar from its central directory, so the verdict does not
 * depend on the order of the entries; {@link #read} enforces the same limits on the bytes that
 * really come out, because declared sizes can lie.
 */
public final class ClassReadLimits {

    /** One class entry. The largest class seen in the surveyed plugins is under 400 KiB. */
    public static final int ENTRY_BYTES = 4 << 20;

    /** All class entries of one jar. The largest surveyed plugin holds about 31 MiB of classes. */
    public static final long JAR_BYTES = 128L << 20;

    /** The jar is over a limit. */
    public static final class TooLarge extends IOException {

        private static final long serialVersionUID = 1L;

        TooLarge(String message) {
            super(message);
        }
    }

    private final int entryBytes;
    private final long jarBytes;
    private long declared;
    private long total;

    public ClassReadLimits() {
        this(ENTRY_BYTES, JAR_BYTES);
    }

    public ClassReadLimits(int entryBytes, long jarBytes) {
        this.entryBytes = entryBytes;
        this.jarBytes = jarBytes;
    }

    /** Adds the declared size of a class entry that is going to be read. */
    public void checkDeclared(ZipEntry entry) throws TooLarge {
        long size = entry.getSize();
        if (size > entryBytes) {
            throw entryOver(entry);
        }
        declared += Math.max(size, 0);
        if (declared > jarBytes) {
            throw jarOver();
        }
    }

    /**
     * The Java release a class file was compiled for, from its first eight bytes; 0 when they are
     * not the header of a class file.
     */
    public static int requiredJava(byte[] header) {
        if (header.length < 8
                || header[0] != (byte) 0xCA
                || header[1] != (byte) 0xFE
                || header[2] != (byte) 0xBA
                || header[3] != (byte) 0xBE) {
            return 0;
        }
        return ((header[6] & 0xFF) << 8 | header[7] & 0xFF) - 44;
    }

    /** Reads one class entry within the limits. */
    public byte[] read(ZipFile zip, ZipEntry entry) throws IOException {
        byte[] bytes;
        try (InputStream in = zip.getInputStream(entry)) {
            bytes = in.readNBytes(entryBytes + 1);
        }
        if (bytes.length > entryBytes) {
            throw entryOver(entry);
        }
        total += bytes.length;
        if (total > jarBytes) {
            throw jarOver();
        }
        return bytes;
    }

    private TooLarge entryOver(ZipEntry entry) {
        return new TooLarge(
                "the class entry "
                        + entry.getName()
                        + " is over the limit of "
                        + entryBytes
                        + " bytes");
    }

    private TooLarge jarOver() {
        return new TooLarge("its classes are over the limit of " + jarBytes + " bytes in total");
    }
}
