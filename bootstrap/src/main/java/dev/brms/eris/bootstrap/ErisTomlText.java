// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ErisException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the text of {@code eris.toml} for the bootstrap. A file that cannot be read stops the start
 * (running with ignored settings would be worse); a file in another encoding, typically one
 * accented character saved as ANSI on Windows, is reported in words the server owner can act on.
 */
final class ErisTomlText {

    private ErisTomlText() {}

    /**
     * @throws ErisException.UsageError when the file cannot be read or is not UTF-8
     */
    static String read(Path file) {
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            throw new ErisException.UsageError("Cannot read " + file + ": " + e);
        }
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder(); // reports, never replaces
        ByteBuffer in = ByteBuffer.wrap(bytes);
        CharBuffer out = CharBuffer.allocate(bytes.length); // never more chars than bytes
        CoderResult result = decoder.decode(in, out, true);
        if (result.isError()) {
            throw new ErisException.UsageError(
                    file
                            + " is not valid UTF-8 (first bad byte on line "
                            + lineOf(bytes, in.position())
                            + "), so Eris cannot read your settings. This usually means an accented"
                            + " character was saved as ANSI. Open the file in a text editor, save it"
                            + " with the UTF-8 encoding and start the server again.");
        }
        return out.flip().toString();
    }

    private static int lineOf(byte[] bytes, int offset) {
        int line = 1;
        for (int i = 0; i < offset; i++) {
            if (bytes[i] == '\n') {
                line++;
            }
        }
        return line;
    }
}
