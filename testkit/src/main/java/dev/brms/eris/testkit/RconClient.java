// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * A minimal client of the game's remote console (Source RCON), for one command and its answer at a
 * time. Answers longer than one packet are not reassembled.
 */
public final class RconClient implements AutoCloseable {

    private static final int LOGIN = 3;
    private static final int COMMAND = 2;

    private final Socket socket;
    private int id;

    public RconClient(int port, String password) throws IOException {
        socket = new Socket("127.0.0.1", port);
        try {
            socket.setSoTimeout(30_000);
            exchange(LOGIN, password);
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    /** Runs {@code command} on the server and returns what it answered. */
    public String command(String command) throws IOException {
        return exchange(COMMAND, command);
    }

    private String exchange(int type, String body) throws IOException {
        byte[] text = body.getBytes(StandardCharsets.UTF_8);
        ByteBuffer out = ByteBuffer.allocate(14 + text.length).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(10 + text.length).putInt(++id).putInt(type).put(text).put((byte) 0);
        out.put((byte) 0);
        OutputStream stream = socket.getOutputStream();
        stream.write(out.array());
        stream.flush();
        DataInputStream in = new DataInputStream(socket.getInputStream());
        byte[] length = in.readNBytes(4);
        if (length.length < 4) {
            throw new IOException("The remote console closed the connection");
        }
        byte[] packet =
                in.readNBytes(ByteBuffer.wrap(length).order(ByteOrder.LITTLE_ENDIAN).getInt());
        ByteBuffer answer = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        if (answer.getInt() != id) {
            throw new IOException("The remote console refused the password");
        }
        answer.getInt();
        return new String(packet, 8, packet.length - 10, StandardCharsets.UTF_8);
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
