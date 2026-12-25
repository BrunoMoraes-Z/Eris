// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

/**
 * The byte form of plugin data (ADR-019): uncompressed binary NBT, one compound with an empty name,
 * and a zero-length array for no data. Shared by entities and block entities.
 */
final class PluginDataBytes {

    private static final byte[] NONE = new byte[0];

    // What a compound of a given size may allocate while it is read: the accounter charges about 52
    // bytes for each byte of the cheapest input (an empty compound in a list).
    private static final long QUOTA_PER_BYTE = 128;
    private static final long QUOTA_FLOOR = 1L << 20;

    private PluginDataBytes() {}

    /** The bytes of {@code values}, empty for {@code null}. */
    static byte[] write(CompoundTag values) {
        if (values == null) {
            return NONE;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            NbtIo.write(values, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    /**
     * Parses the form of {@link #write}: {@code null} for no data (zero length or an empty
     * compound). {@code owner} names what the data belongs to in the messages.
     *
     * @throws IllegalArgumentException when the bytes are not exactly one compound
     */
    static CompoundTag parse(byte[] nbt, String owner) {
        String data = owner.toLowerCase(Locale.ROOT) + " persistent data";
        if (nbt == null) {
            throw new IllegalArgumentException(owner + " persistent data is null");
        }
        if (nbt.length == 0) {
            return null;
        }
        CompoundTag parsed;
        ByteArrayInputStream bytes = new ByteArrayInputStream(nbt);
        try {
            parsed =
                    NbtIo.read(
                            new DataInputStream(bytes),
                            NbtAccounter.create(QUOTA_FLOOR + QUOTA_PER_BYTE * nbt.length));
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException(owner + " persistent data is not a compound tag", e);
        }
        if (bytes.available() != 0) {
            throw new IllegalArgumentException("Bytes after the " + data);
        }
        return parsed.isEmpty() ? null : parsed;
    }
}
