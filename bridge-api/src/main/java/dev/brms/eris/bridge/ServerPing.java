// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A client asked for the entry of the server list, before the game's answer goes out (ADR-069).
 *
 * <p>It fires <b>not</b> on the main thread but on a small platform pool (ADR-009 Amendment G):
 * handlers may block and must not touch game state. The instance is confined to the thread that
 * fires the hook and must not be retained. The platform builds it before handing it to the pool and
 * reads the outcome on that same thread after the handlers returned, so plain fields are safe.
 *
 * <p>The writable members start with the values of the game's own answer. After the handlers
 * return:
 *
 * <ul>
 *   <li>{@link #cancelled()}: the connection is closed without an answer;
 *   <li>else not {@link #edited()}: the game's answer goes out untouched;
 *   <li>otherwise only the members for which {@link #edited(Member)} is true are changed in it.
 *       Everything else, fields of mods included, stays.
 * </ul>
 *
 * <p>A member is edited when its value differs from the one it started with: writing an equal value
 * is no edit, and restoring the old value takes the edit back.
 */
public final class ServerPing {

    /** The writable parts of the answer. */
    public enum Member {
        MOTD,
        ONLINE,
        MAX,
        HIDE_PLAYERS,
        SAMPLE,
        VERSION_NAME,
        PROTOCOL,
        ICON
    }

    /** One line of the player list the client shows when it points at the player count. */
    public record Listed(UUID uuid, String name) {
        public Listed {
            Objects.requireNonNull(uuid, "uuid");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * The game's own answer, in neutral values.
     *
     * @param motdJson a Minecraft JSON text component
     * @param online 0 when the answer has no players part
     * @param max 0 when the answer has no players part
     * @param hidePlayers whether the answer has no players part. The game's own {@code
     *     hide-online-players} is not that: it only empties the sample
     * @param versionName empty when the answer names no version
     * @param protocol 0 when the answer names no version
     * @param iconPng the PNG file, or null for none
     */
    public record Answer(
            String motdJson,
            int online,
            int max,
            boolean hidePlayers,
            List<Listed> sample,
            String versionName,
            int protocol,
            byte[] iconPng) {
        public Answer {
            Objects.requireNonNull(motdJson, "motdJson");
            sample = List.copyOf(sample);
            Objects.requireNonNull(versionName, "versionName");
            iconPng = copy(iconPng);
        }

        /** A copy, or null for none. */
        @Override
        public byte[] iconPng() {
            return copy(iconPng);
        }
    }

    private final InetSocketAddress address;
    private final String hostname;
    private final int port;
    private final int clientProtocol;
    private final Answer start;
    private String motdJson;
    private int online;
    private int max;
    private boolean hidePlayers;
    private List<Listed> sample;
    private String versionName;
    private int protocol;
    private byte[] iconPng;
    private boolean cancelled;

    /**
     * @param address the remote address, or null for a connection without one
     * @param hostname the host of the handshake, empty when unknown
     * @param port the port of the handshake, 0 when unknown
     * @param clientProtocol the protocol version of the handshake
     */
    public ServerPing(
            InetSocketAddress address,
            String hostname,
            int port,
            int clientProtocol,
            Answer start) {
        this.address = address;
        this.hostname = Objects.requireNonNull(hostname, "hostname");
        this.port = port;
        this.clientProtocol = clientProtocol;
        this.start = Objects.requireNonNull(start, "start");
        this.motdJson = start.motdJson;
        this.online = start.online;
        this.max = start.max;
        this.hidePlayers = start.hidePlayers;
        this.sample = start.sample;
        this.versionName = start.versionName;
        this.protocol = start.protocol;
        this.iconPng = start.iconPng;
    }

    private static byte[] copy(byte[] bytes) {
        return bytes == null ? null : bytes.clone();
    }

    /** The remote address, or null for a connection without one. */
    public InetSocketAddress address() {
        return address;
    }

    /** The host as the client sent it in the handshake, unchecked; empty when unknown. */
    public String hostname() {
        return hostname;
    }

    /** The port the client sent in the handshake, 0 when unknown. */
    public int port() {
        return port;
    }

    public int clientProtocol() {
        return clientProtocol;
    }

    /** A Minecraft JSON text component. */
    public String motdJson() {
        return motdJson;
    }

    /**
     * Compared as text, so write it only when a plugin changed the message: the same component
     * written in another way counts as an edit. The platform keeps the game's message when the text
     * is not a valid component.
     */
    public void motdJson(String motdJson) {
        this.motdJson = Objects.requireNonNull(motdJson, "motdJson");
    }

    public int online() {
        return online;
    }

    public void online(int online) {
        this.online = online;
    }

    public int max() {
        return max;
    }

    public void max(int max) {
        this.max = max;
    }

    /**
     * Whether the answer has no players part at all; the client then shows {@code ???}. While true,
     * the platform sends neither the counts nor the sample. Showing players the game's answer left
     * out sends all three.
     */
    public boolean hidePlayers() {
        return hidePlayers;
    }

    public void hidePlayers(boolean hidePlayers) {
        this.hidePlayers = hidePlayers;
    }

    /** Unmodifiable. */
    public List<Listed> sample() {
        return sample;
    }

    public void sample(List<Listed> sample) {
        this.sample = List.copyOf(sample);
    }

    /** The version text a client of another protocol shows; the game's, not Paper's. */
    public String versionName() {
        return versionName;
    }

    public void versionName(String versionName) {
        this.versionName = Objects.requireNonNull(versionName, "versionName");
    }

    /** The protocol version the server claims. */
    public int protocol() {
        return protocol;
    }

    public void protocol(int protocol) {
        this.protocol = protocol;
    }

    /** A copy of the PNG file, or null for none. */
    public byte[] iconPng() {
        return copy(iconPng);
    }

    /** Null removes the icon. The caller checks the size; the platform sends what it gets. */
    public void iconPng(byte[] iconPng) {
        this.iconPng = copy(iconPng);
    }

    /** Whether the member differs from the game's own answer. */
    public boolean edited(Member member) {
        return switch (member) {
            case MOTD -> !motdJson.equals(start.motdJson);
            case ONLINE -> online != start.online;
            case MAX -> max != start.max;
            case HIDE_PLAYERS -> hidePlayers != start.hidePlayers;
            case SAMPLE -> !sample.equals(start.sample);
            case VERSION_NAME -> !versionName.equals(start.versionName);
            case PROTOCOL -> protocol != start.protocol;
            case ICON -> !Arrays.equals(iconPng, start.iconPng);
        };
    }

    /** Whether any member differs from the game's own answer. A cancel is not an edit. */
    public boolean edited() {
        for (Member member : Member.values()) {
            if (edited(member)) {
                return true;
            }
        }
        return false;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
