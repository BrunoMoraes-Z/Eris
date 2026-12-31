// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.bukkit.util.CachedServerIcon;

/** A server icon as PNG bytes, or none; loaded with Paper's checks and messages. */
final class ErisServerIcon implements CachedServerIcon {

    static final ErisServerIcon NONE = new ErisServerIcon(null);

    private final byte[] png;

    ErisServerIcon(byte[] png) {
        this.png = png == null ? null : png.clone();
    }

    /** A copy of the PNG file, or null for none. */
    byte[] png() {
        return png == null ? null : png.clone();
    }

    @Override
    public String getData() {
        return png == null
                ? null
                : "data:image/png;base64," + Base64.getEncoder().encodeToString(png);
    }

    static ErisServerIcon load(File file) throws IOException {
        if (file == null) {
            throw new IllegalArgumentException("File cannot be null");
        }
        if (!file.isFile()) {
            throw new IllegalArgumentException("File (" + file + ") is not a valid file");
        }
        return load(ImageIO.read(file));
    }

    static ErisServerIcon load(BufferedImage image) throws IOException {
        if (image == null) {
            throw new IllegalArgumentException("BufferedImage image cannot be null");
        }
        if (image.getWidth() != 64) {
            throw new IllegalArgumentException(
                    "BufferedImage must be 64 pixels wide (" + image.getWidth() + ")");
        }
        if (image.getHeight() != 64) {
            throw new IllegalArgumentException(
                    "BufferedImage must be 64 pixels high (" + image.getHeight() + ")");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "PNG", out);
        return new ErisServerIcon(out.toByteArray());
    }

    /** {@code server-icon.png} of the server directory; none when there is none or it is bad. */
    static ErisServerIcon ofDirectory(java.nio.file.Path directory, java.util.logging.Logger log) {
        var file = directory.resolve("server-icon.png");
        if (!Files.isRegularFile(file)) {
            return NONE;
        }
        try {
            return load(file.toFile());
        } catch (IOException | RuntimeException e) {
            log.log(java.util.logging.Level.WARNING, "Couldn't load server icon", e);
            return NONE;
        }
    }
}
