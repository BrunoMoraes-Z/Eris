// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * A just-enough Minecraft 1.21.1 (protocol 767) client for offline-mode servers. It behaves like a
 * vanilla client: it answers no mod-specific payloads, so a server that refuses vanilla clients
 * refuses this one. It speaks the status, login and configuration phases and stops at the first
 * play packet, which is {@code Login (play)} when the join worked.
 *
 * <p>Packet ids are those of protocol 767 (Minecraft 1.21 and 1.21.1); the join test is what
 * verifies them against a real server.
 */
public final class MinimalClient implements AutoCloseable {

    /** Protocol number shared by Minecraft 1.21 and 1.21.1. */
    public static final int PROTOCOL = 767;

    private static final int PLAY_LOGIN = 0x2B;
    private static final int MAX_PLAY_PACKETS = 20;
    // Protocol 767 play ids, from PrismarineJS minecraft-data (pc/1.21.1/protocol.json).
    private static final int PLAY_KEEP_ALIVE_CLIENTBOUND = 0x26;
    private static final int PLAY_KEEP_ALIVE_SERVERBOUND = 0x18;
    private static final int PLAY_SYSTEM_CHAT = 0x6C;
    // Boss event, the tenth packet of the clientbound play protocol (GameProtocols of 1.21.1).
    private static final int PLAY_BOSS_EVENT = 0x0A;
    // Chunk batch finished (clientbound) and received (serverbound), minecraft-data pc/1.21.1.
    private static final int PLAY_CHUNK_BATCH_FINISHED = 0x0C;
    private static final int PLAY_CHUNK_BATCH_RECEIVED = 0x08;
    // Serverbound chat_command (unsigned), protocol 767 (minecraft-data pc/1.21.1/protocol.json).
    private static final int PLAY_CHAT_COMMAND = 0x04;
    private static final int PLAY_CLIENT_COMMAND = 0x09;
    // Serverbound chat_command_signed, the next entry of the 1.21.1 serverbound play table.
    private static final int PLAY_CHAT_COMMAND_SIGNED = 0x05;
    // Command completion, 1.21.1 play tables (GameProtocols): request and answer.
    private static final int PLAY_COMMAND_SUGGESTION = 0x0B;
    private static final int PLAY_COMMAND_SUGGESTIONS = 0x10;
    private static final int PLAY_COMMANDS = 0x11;

    // Protocol 767 play ids for movement (minecraft-data pc/1.21.1/protocol.json): the server's
    // position packet, the client's confirmation of it, and the client's position packet.
    private static final int PLAY_POSITION_CLIENTBOUND = 0x40;
    private static final int PLAY_TELEPORT_CONFIRM = 0x00;
    private static final int PLAY_POSITION_SERVERBOUND = 0x1A;
    // Serverbound player_action (block dig): the 37th entry of the 1.21.1 serverbound play table
    // (GameProtocols), id 0x24; the same table puts keep_alive at 0x18 and move_player_pos at 0x1A.
    private static final int PLAY_PLAYER_ACTION = 0x24;
    // Serverbound container_click, the 15th entry of the same table.
    private static final int PLAY_CONTAINER_CLICK = 0x0E;
    // The 51st entry of the 1.21.1 serverbound play table (GameProtocols).
    private static final int PLAY_SET_CREATIVE_MODE_SLOT = 0x32;
    private static final int CLOSE_WINDOW = -1;
    private static final int RAW_PACKET = -1000;
    private static final int CREATIVE_CLEAR = -2;

    private static final int PLAY_CONTAINER_CLOSE = 0x0F;
    // Serverbound move_vehicle in the same 1.21.1 table.
    private static final int PLAY_MOVE_VEHICLE = 0x1E;
    // Serverbound container_button_click, one before it in the same 1.21.1 table.
    private static final int PLAY_CONTAINER_BUTTON_CLICK = 0x0D;
    // Serverbound select_trade in the same 1.21.1 table.
    private static final int PLAY_SELECT_TRADE = 0x2D;
    // Serverbound interact (an entity) in the same 1.21.1 GameProtocols table.
    private static final int PLAY_INTERACT = 0x16;
    // Serverbound use_item_on (right click on a block): 0x38 in the same 1.21.1 GameProtocols
    // table.
    private static final int PLAY_USE_ITEM_ON = 0x38;
    // Serverbound use_item (right click with the item itself), the next entry of the same table.
    private static final int PLAY_USE_ITEM = 0x39;
    // Serverbound sign_update, the 1.21.1 table entry between set_structure_block and swing.
    private static final int PLAY_SIGN_UPDATE = 0x35;

    // Play custom payload ids, protocol 767: serverbound is the 19th entry of GameProtocols'
    // serverbound table (0x12), clientbound the 25th with the bundle delimiter as 0x00 (0x19).
    private static final int PLAY_CUSTOM_PAYLOAD_SERVERBOUND = 0x12;
    private static final int PLAY_CUSTOM_PAYLOAD_CLIENTBOUND = 0x19;

    /** The distance of one movement packet; vanilla walking is about 0.22 blocks per tick. */
    private static final double STEP = 0.2;

    /** Disconnect (play), protocol 767. */
    private static final int PLAY_DISCONNECT = 0x1D;

    /** The result of a join attempt. */
    public record JoinResult(
            boolean joined,
            String disconnectReason,
            List<String> trace,
            List<String> configurationChannels) {

        public JoinResult {
            trace = List.copyOf(trace);
            configurationChannels = List.copyOf(configurationChannels);
        }
    }

    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;
    private int compressionThreshold = -1;
    private int entityId = -1;

    /** After a successful {@link #join}: the entity id the server gave this player. */
    public int entityId() {
        return entityId;
    }

    private MinimalClient(Socket socket) throws IOException {
        this.socket = socket;
        this.in = new DataInputStream(socket.getInputStream());
        this.out = new DataOutputStream(socket.getOutputStream());
    }

    public static MinimalClient connect(String host, int port, Duration timeout)
            throws IOException {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), (int) timeout.toMillis());
        socket.setSoTimeout((int) timeout.toMillis());
        return new MinimalClient(socket);
    }

    /** Asks for the server status and returns the raw JSON. */
    public String status(String host, int port) throws IOException, DataFormatException {
        handshake(host, port, 1);
        send(0x00, new byte[0]);
        Packet response = read();
        if (response.id() != 0x00) {
            throw new IOException(
                    "Unexpected status packet 0x" + Integer.toHexString(response.id()));
        }
        return readString(new DataInputStream(new ByteArrayInputStream(response.data())));
    }

    /**
     * How the client behaves in the configuration phase.
     *
     * @param commonNegotiation announce {@code c:version} and {@code c:register} in a {@code
     *     minecraft:register} payload and answer the server's two payloads the way NeoForge's own
     *     client does (the version list {@code [1]} and an empty set of play channels); this is the
     *     part of NeoForge's mod negotiation that does not need a mod
     * @param silentOn a payload channel the client never answers (a negotiation that cannot end),
     *     or null; the connection stays alive, because keep-alives and pings are still answered
     * @param giveUp how long the configuration phase may last before the client gives up and
     *     returns a not-joined result, or null for the socket timeout only
     * @param channels plugin-message channels announced in {@code minecraft:register} besides the
     *     two common ones (a server only sends a plugin message on a channel the client registered)
     * @param moddedChannel a mandatory play channel the client declares when the server sends
     *     NeoForge's mod query ({@code neoforge:register}), as a NeoForge client with a mod the
     *     server lacks does, or null for a client that ignores the query
     */
    public record Behaviour(
            boolean commonNegotiation,
            String silentOn,
            Duration giveUp,
            List<String> channels,
            String moddedChannel) {

        public Behaviour {
            channels = List.copyOf(channels);
        }

        public Behaviour(boolean commonNegotiation, String silentOn, Duration giveUp) {
            this(commonNegotiation, silentOn, giveUp, List.of(), null);
        }

        /**
         * A NeoForge client that has a mod the server does not: it answers the mod query with the
         * mandatory play channel {@code channel}, so the negotiation fails.
         */
        public static Behaviour moddedWith(String channel) {
            return new Behaviour(false, null, null, List.of(), channel);
        }

        /** Like {@link #COMMON}, and registers these plugin-message channels too. */
        public static Behaviour registering(String... channels) {
            return new Behaviour(true, null, null, List.of(channels), null);
        }

        /** A vanilla client: answers nothing but keep-alives, pings and known packs. */
        public static final Behaviour VANILLA = new Behaviour(false, null, null);

        /** A client that takes part in {@code c:version} and {@code c:register}. */
        public static final Behaviour COMMON = new Behaviour(true, null, null);

        /**
         * Like {@link #COMMON}, but never answers {@code channel}, and gives up after {@code
         * giveUp}.
         */
        public static Behaviour silentOn(String channel, Duration giveUp) {
            return new Behaviour(true, channel, giveUp);
        }

        /** Like {@link #COMMON}, but gives up after {@code giveUp}. */
        public static Behaviour commonGivingUp(Duration giveUp) {
            return new Behaviour(true, null, giveUp);
        }
    }

    private Behaviour behaviour = Behaviour.VANILLA;
    private byte[] configurationSettings;

    /**
     * Before {@link #join}: sends these client settings in the configuration phase, as a vanilla
     * client does. The body is that of the play packet {@code client_information}.
     */
    public void settingsOnJoin(byte[] clientInformation) {
        configurationSettings = clientInformation.clone();
    }

    /** Logs in as {@code name} and follows the configuration phase until the first play packet. */
    public JoinResult join(String host, int port, String name)
            throws IOException, DataFormatException {
        return join(host, port, name, Behaviour.VANILLA);
    }

    /** Like {@link #join(String, int, String)} with the given configuration-phase behaviour. */
    public JoinResult join(String host, int port, String name, Behaviour behaviour)
            throws IOException, DataFormatException {
        this.behaviour = behaviour;
        List<String> trace = new ArrayList<>();
        List<String> channels = new ArrayList<>();
        handshake(host, port, 2);
        ByteArrayOutputStream login = new ByteArrayOutputStream();
        DataOutputStream loginOut = new DataOutputStream(login);
        writeString(loginOut, name);
        UUID uuid =
                UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        loginOut.writeLong(uuid.getMostSignificantBits());
        loginOut.writeLong(uuid.getLeastSignificantBits());
        send(0x00, login.toByteArray());

        // Login phase.
        while (true) {
            Packet packet = read();
            trace.add("login 0x" + Integer.toHexString(packet.id()));
            switch (packet.id()) {
                case 0x00 -> {
                    return new JoinResult(false, plainJson(reason(packet)), trace, channels);
                }
                case 0x01 -> {
                    return new JoinResult(
                            false,
                            "The server asked for encryption (online mode)",
                            trace,
                            channels);
                }
                case 0x02 -> {
                    send(0x03, new byte[0]); // Login Acknowledged
                    if (configurationSettings != null) {
                        send(0x00, configurationSettings); // Client Information (configuration)
                    }
                    if (behaviour.commonNegotiation()) {
                        // Before the server's ping is answered, as NeoForge's client does: the
                        // server decides which tasks to run from what the client listed here.
                        List<String> announced =
                                new ArrayList<>(List.of("c:version", "c:register"));
                        announced.addAll(behaviour.channels());
                        sendPayload(
                                "minecraft:register",
                                registerBody(announced.toArray(String[]::new)));
                    }
                    return configuration(trace, channels);
                }
                case 0x03 -> compressionThreshold = varInt(packet.data(), 0);
                case 0x04 -> {
                    // Login plugin request: answer "not understood", like a vanilla client.
                    ByteArrayOutputStream response = new ByteArrayOutputStream();
                    DataOutputStream responseOut = new DataOutputStream(response);
                    writeVarInt(responseOut, varInt(packet.data(), 0));
                    responseOut.writeBoolean(false);
                    send(0x02, response.toByteArray());
                }
                default -> throw new IOException("Unexpected login packet " + trace);
            }
        }
    }

    private JoinResult configuration(List<String> trace, List<String> channels)
            throws IOException, DataFormatException {
        long deadline =
                behaviour.giveUp() == null
                        ? Long.MAX_VALUE
                        : System.nanoTime() + behaviour.giveUp().toNanos();
        while (true) {
            Packet packet;
            if (deadline != Long.MAX_VALUE) {
                long remaining = (deadline - System.nanoTime()) / 1_000_000;
                if (remaining <= 0) {
                    return stalled(trace, channels);
                }
                socket.setSoTimeout((int) Math.max(50, remaining));
            }
            try {
                packet = read();
            } catch (java.net.SocketTimeoutException e) {
                if (deadline == Long.MAX_VALUE) {
                    throw e;
                }
                return stalled(trace, channels);
            }
            trace.add("config 0x" + Integer.toHexString(packet.id()));
            switch (packet.id()) {
                case 0x01 -> {
                    DataInputStream data =
                            new DataInputStream(new ByteArrayInputStream(packet.data()));
                    String channel = readString(data);
                    channels.add(channel);
                    if (channel.equals("neoforge:register") && behaviour.moddedChannel() != null) {
                        sendPayload("neoforge:register", moddedQuery(behaviour.moddedChannel()));
                    } else if (channel.equals("neoforge:modded_network_setup_failed")) {
                        readSetupFailure(data);
                    }
                    if (behaviour.commonNegotiation() && !channel.equals(behaviour.silentOn())) {
                        answerCommon(channel);
                    }
                }
                case 0x02 -> {
                    // Disconnect (configuration): the reason is a network-NBT component.
                    String reason = nbtText(packet);
                    if (behaviour.moddedChannel() != null) {
                        awaitClose();
                    }
                    return new JoinResult(false, reason, trace, channels);
                }
                case 0x03 -> {
                    send(0x03, new byte[0]); // Acknowledge Finish Configuration
                    return play(trace, channels);
                }
                case 0x04 -> send(0x04, packet.data()); // Keep Alive echo
                case 0x05 -> send(0x05, packet.data()); // Ping -> Pong
                case 0x0E -> {
                    // Known packs: say we have none, so the server sends full registry data.
                    ByteArrayOutputStream none = new ByteArrayOutputStream();
                    writeVarInt(new DataOutputStream(none), 0);
                    send(0x07, none.toByteArray());
                }
                default -> {
                    // Registry data, tags, feature flags, server links...: nothing to answer.
                }
            }
        }
    }

    private final List<String> setupFailures = new ArrayList<>();
    private long closedAfterMillis = -1;

    /**
     * The entries of the last {@code neoforge:modded_network_setup_failed} payload, as {@code mod
     * channel: reason}: the list of missing or incompatible mods the player is shown. Empty when no
     * such payload arrived.
     */
    public List<String> setupFailures() {
        return List.copyOf(setupFailures);
    }

    /**
     * For a {@link Behaviour#moddedWith} client that was disconnected: how long after the
     * disconnect packet the server closed the connection, or -1 when it did not within 20 s.
     */
    public long closedAfterMillis() {
        return closedAfterMillis;
    }

    private void awaitClose() throws IOException {
        long start = System.nanoTime();
        socket.setSoTimeout(20_000);
        try {
            while (in.read() >= 0) {
                // whatever still arrives is of no interest: only the end of the stream is
            }
        } catch (java.net.SocketTimeoutException e) {
            return;
        } catch (IOException reset) {
            // closed all the same
        }
        closedAfterMillis = (System.nanoTime() - start) / 1_000_000;
    }

    private void readSetupFailure(DataInputStream data) throws IOException {
        int count = readVarInt(data);
        for (int i = 0; i < count; i++) {
            String id = readString(data);
            setupFailures.add(id + ": " + NbtText.read(data));
        }
    }

    /** NeoForge's {@code ModdedNetworkQueryPayload}: one mandatory play component. */
    private static byte[] moddedQuery(String channel) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeVarInt(data, 1); // one protocol
        writeVarInt(data, 1); // ConnectionProtocol.PLAY (its ordinal)
        writeVarInt(data, 1); // one component
        writeString(data, channel);
        writeString(data, "1"); // version
        data.writeBoolean(false); // no flow
        data.writeBoolean(false); // not optional
        return bytes.toByteArray();
    }

    /** NeoForge's replies to the two common payloads (see {@code NetworkRegistry}). */
    private void answerCommon(String channel) throws IOException {
        if (channel.equals("c:version")) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(body);
            writeVarInt(data, 1); // one version
            writeVarInt(data, 1); // version 1
            sendPayload("c:version", body.toByteArray());
        } else if (channel.equals("c:register")) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(body);
            writeVarInt(data, 1); // declared version
            writeString(data, "play");
            writeVarInt(data, 0); // no play channels
            sendPayload("c:register", body.toByteArray());
        }
    }

    private JoinResult stalled(List<String> trace, List<String> channels) {
        return new JoinResult(
                false,
                "stalled: the configuration phase did not finish within "
                        + behaviour.giveUp().toSeconds()
                        + " s",
                trace,
                channels);
    }

    /** A serverbound custom payload of the configuration phase (id 0x02). */
    private void sendPayload(String channel, byte[] body) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeString(data, channel);
        data.write(body);
        send(0x02, bytes.toByteArray());
    }

    /** The body of {@code minecraft:register}: the channel ids, each followed by a NUL byte. */
    private static byte[] registerBody(String... channels) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (String channel : channels) {
            bytes.writeBytes(channel.getBytes(StandardCharsets.UTF_8));
            bytes.write(0);
        }
        return bytes.toByteArray();
    }

    private JoinResult play(List<String> trace, List<String> channels)
            throws IOException, DataFormatException {
        // The server may send a few packets (such as channel registration) before Login (play).
        for (int i = 0; i < MAX_PLAY_PACKETS; i++) {
            Packet packet;
            try {
                packet = read();
            } catch (java.io.EOFException closed) {
                return new JoinResult(
                        false, "Connection closed before Login (play)", trace, channels);
            }
            trace.add("play 0x" + Integer.toHexString(packet.id()));
            if (packet.id() == PLAY_LOGIN) {
                // The first field of Login (play) is the player's own entity id.
                entityId = java.nio.ByteBuffer.wrap(packet.data()).getInt();
                return new JoinResult(true, "", trace, channels);
            }
            if (packet.id() == PLAY_DISCONNECT) {
                // The server refused the player after configuration ended (the outbound protocol
                // had already switched to play): the reason is a network-NBT component.
                return new JoinResult(false, nbtText(packet), trace, channels);
            }
        }
        return new JoinResult(false, "No Login (play) packet arrived", trace, channels);
    }

    /**
     * After {@link #join}: keeps reading play packets until every text in {@code expected} was
     * received as a system chat message (or the timeout passes) and returns all system chat texts
     * seen, in order. Keep-alives are echoed. Plugin messages ({@code Player#sendMessage}) arrive
     * as system chat; the text is the flattened component (see {@link NbtText}).
     */
    public List<String> collectChat(java.util.Collection<String> expected, Duration timeout)
            throws IOException, DataFormatException {
        long deadline = System.nanoTime() + timeout.toNanos();
        List<String> chat = new ArrayList<>();
        try {
            while (!expected.stream()
                    .allMatch(text -> chat.stream().anyMatch(c -> c.contains(text)))) {
                long remaining = (deadline - System.nanoTime()) / 1_000_000;
                if (remaining <= 0) {
                    break;
                }
                socket.setSoTimeout((int) Math.max(50, remaining));
                Packet packet = read();
                if (packet.id() == PLAY_KEEP_ALIVE_CLIENTBOUND) {
                    send(PLAY_KEEP_ALIVE_SERVERBOUND, packet.data());
                } else if (packet.id() == PLAY_SYSTEM_CHAT) {
                    chat.add(
                            NbtText.read(
                                    new DataInputStream(new ByteArrayInputStream(packet.data()))));
                }
            }
        } catch (java.net.SocketTimeoutException e) {
            // The window is over; the caller judges what was received.
        }
        return chat;
    }

    /**
     * After {@link #join}: reads play packets for the whole {@code window} (keep-alives answered)
     * and returns every system chat text received, in order. Unlike {@link #collectChat} it does
     * not stop early, so it can show that a line did not come.
     */
    public List<String> listen(Duration window) throws IOException, DataFormatException {
        long deadline = System.nanoTime() + window.toNanos();
        List<String> chat = new ArrayList<>();
        try {
            while (true) {
                long remaining = (deadline - System.nanoTime()) / 1_000_000;
                if (remaining <= 0) {
                    break;
                }
                socket.setSoTimeout((int) Math.max(50, remaining));
                Packet packet = read();
                if (packet.id() == PLAY_KEEP_ALIVE_CLIENTBOUND) {
                    send(PLAY_KEEP_ALIVE_SERVERBOUND, packet.data());
                } else if (packet.id() == PLAY_SYSTEM_CHAT) {
                    chat.add(
                            NbtText.read(
                                    new DataInputStream(new ByteArrayInputStream(packet.data()))));
                }
            }
        } catch (java.net.SocketTimeoutException e) {
            // The window is over.
        }
        return chat;
    }

    /**
     * What the client does when a cue text arrives: walk to the block-centre {@code (x, z)} and
     * then send {@code doneCommand}, or, for {@link #dig}, start breaking one block, or, for {@link
     * #use} and {@link #useItem}, right click one.
     */
    public record Walk(
            double x,
            double z,
            String doneCommand,
            int[] dig,
            int[] use,
            float[] look,
            int[] attack,
            float[] shoot,
            Double fallTo,
            boolean respawn,
            int[] click,
            SignLines sign) {
        public Walk(double x, double z, String doneCommand) {
            this(x, z, doneCommand, null, null, null, null, null, null, false, null, null);
        }

        /**
         * A client that falls straight down to the height {@code y}, landing there: movement
         * packets in the air, the last one on the ground, as a vanilla client sends a fall.
         */
        public static Walk fall(double y) {
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    y,
                    false,
                    null,
                    null);
        }

        /**
         * A client that left clicks the entity {@code entityId} {@code times} times, or with {@code
         * times} zero right clicks it once with the main hand.
         */
        public static Walk attack(int entityId, int times) {
            int[] target = {entityId, times};
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    null,
                    null,
                    target,
                    null,
                    null,
                    false,
                    null,
                    null);
        }

        /**
         * A client driving its vehicle from {@code (x, y, z)} towards {@code (toX, toZ)}. Kept in
         * the {@code shoot} field as five numbers, where a shot has two.
         */
        public static Walk drive(double x, double y, double z, double toX, double toZ) {
            float[] path = {(float) x, (float) y, (float) z, (float) toX, (float) toZ};
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    null,
                    null,
                    null,
                    path,
                    null,
                    false,
                    null,
                    null);
        }

        /**
         * A client that presses the button {@code button} of the open screen {@code window}. Kept
         * in the {@code attack} field as a negative count, which a click never has.
         */
        public static Walk button(int window, int button) {
            return attack(window, -1 - button);
        }

        /**
         * A client that picks the trade {@code index} of the open merchant window. Kept in the
         * {@code attack} field with a count no button or click has.
         */
        public static Walk trade(int index) {
            return attack(index, Integer.MIN_VALUE);
        }

        /** A client that sends the four front lines of the sign at {@code (x, y, z)}. */
        public static Walk sign(int x, int y, int z, String[] lines) {
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    false,
                    null,
                    new SignLines(new int[] {x, y, z}, java.util.List.of(lines)));
        }

        /**
         * A client that sends one play packet as given: its id and its body. Kept in the {@code
         * click} field with a mode no click has.
         */
        public static Walk packet(int id, byte[] body) {
            int[] raw = new int[body.length + 3];
            raw[0] = id;
            raw[2] = RAW_PACKET;
            for (int i = 0; i < body.length; i++) {
                raw[i + 3] = body[i];
            }
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    false,
                    raw,
                    null);
        }

        /** A client that shift clicks one slot of its own inventory menu. */
        public static Walk shiftClick(int slot) {
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    false,
                    new int[] {0, slot, 1},
                    null);
        }

        /**
         * A client that left clicks one slot of the open window {@code window}, in the click mode
         * {@code mode} (0 picks up, 1 is a shift click).
         */
        public static Walk clickSlot(int window, int slot, int mode) {
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    false,
                    new int[] {window, slot, mode},
                    null);
        }

        /**
         * A client that clicks one slot of the window {@code window} with the button {@code button}
         * in the click mode {@code mode}, as {@code container_click} carries them: 0 pick up, 1
         * shift, 2 swap with a hotbar slot (40 the off hand), 4 drop, 5 drag, 6 collect.
         */
        public static Walk windowClick(int window, int slot, int mode, int button) {
            return clickArray(new int[] {window, slot, mode, button});
        }

        /** A client that closes the window {@code window}. */
        public static Walk closeWindow(int window) {
            return clickArray(new int[] {window, 0, CLOSE_WINDOW, 0});
        }

        /** A creative client that empties the slot {@code slot} of its inventory menu. */
        public static Walk creativeClear(int slot) {
            return clickArray(new int[] {0, slot, CREATIVE_CLEAR, 0});
        }

        private static Walk clickArray(int[] click) {
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    false,
                    click,
                    null);
        }

        /** A dead client that presses the respawn button. */
        public static Walk pressRespawn() {
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    true,
                    null,
                    null);
        }

        /** A client that draws the bow in its main hand fully and releases it. */
        public static Walk shoot(float yaw, float pitch) {
            float[] aim = {yaw, pitch};
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    null,
                    null,
                    null,
                    aim,
                    null,
                    false,
                    null,
                    null);
        }

        /**
         * A client that right clicks the face {@code face} (a direction index, 1 is up) of the
         * block at {@code (x, y, z)} with the item in its main hand.
         */
        public static Walk use(int x, int y, int z, int face) {
            return use(x, y, z, face, false);
        }

        /** {@link #use(int, int, int, int)} with the main or the off hand. */
        public static Walk use(int x, int y, int z, int face, boolean offHand) {
            int[] target = {x, y, z, face, offHand ? 1 : 0};
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    target,
                    null,
                    null,
                    null,
                    null,
                    false,
                    null,
                    null);
        }

        /**
         * A right click as a vanilla client sends it for an item that acts by itself, such as a
         * bucket: {@code use_item_on} for the block face, then {@code use_item} with the look
         * direction, from which the server traces the target itself.
         */
        public static Walk useItem(
                int x, int y, int z, int face, boolean offHand, float yaw, float pitch) {
            int[] target = {x, y, z, face, offHand ? 1 : 0};
            float[] aim = {yaw, pitch};
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    null,
                    target,
                    aim,
                    null,
                    null,
                    null,
                    false,
                    null,
                    null);
        }

        /**
         * A client that sends "start destroying" for the block at {@code (x, y, z)}, as a vanilla
         * client does on a left click: instantly for creative mode and for a block that breaks in
         * one hit (a torch).
         */
        public static Walk dig(int x, int y, int z) {
            int[] block = {x, y, z};
            return new Walk(
                    Double.NaN,
                    Double.NaN,
                    null,
                    block,
                    null,
                    null,
                    null,
                    null,
                    null,
                    false,
                    null,
                    null);
        }
    }

    /** The front lines a client writes on the sign at a block position. */
    public record SignLines(int[] position, List<String> lines) {}

    /** Where the server last put this client. */
    public record Position(double x, double y, double z) {}

    private double posX;
    private double posY;
    private double posZ;
    private boolean positioned;

    /** The position the server last told this client, or null before the first position packet. */
    public Position position() {
        return positioned ? new Position(posX, posY, posZ) : null;
    }

    /**
     * Like {@link #collectChat}, and a client that moves (ADR-030): every position packet of the
     * server is confirmed (the server drops movement packets until it is) and tracked, and a chat
     * text for which {@code cues} returns a {@link Walk} makes the client walk there in {@link
     * #STEP}-block packets, one per game tick, then send the walk's chat command. A position packet
     * that arrives during the walk (the server put the player back) is confirmed and ends the walk,
     * as a vanilla client would stop at a wall.
     */
    public List<String> play(
            java.util.Collection<String> expected,
            Duration timeout,
            java.util.function.Function<String, Walk> cues)
            throws IOException, DataFormatException, InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        List<String> chat = new ArrayList<>();
        int handled = 0;
        try {
            while (!expected.stream()
                    .allMatch(text -> chat.stream().anyMatch(c -> c.contains(text)))) {
                long remaining = (deadline - System.nanoTime()) / 1_000_000;
                if (remaining <= 0) {
                    break;
                }
                socket.setSoTimeout((int) Math.max(50, remaining));
                Packet packet = read();
                String text = handlePlay(packet);
                if (text != null) {
                    chat.add(text);
                }
                // A walk, a dig or a use reads packets of its own: a cue that arrived meanwhile
                // is in the list already and is acted on here, not lost.
                while (handled < chat.size()) {
                    Walk walk = cues.apply(chat.get(handled++));
                    if (walk != null) {
                        walk(walk, chat);
                    }
                }
            }
        } catch (java.net.SocketTimeoutException e) {
            // The window is over; the caller judges what was received.
        }
        return chat;
    }

    /**
     * The chat line that makes the play loop acknowledge chunk batches from then on, as a real
     * client does. Off otherwise: the game then sends one batch and waits, which keeps the chunk
     * traffic of the other scripts as it always was.
     */
    private static final String ACK_CHUNKS_CUE = "wg: ack chunks";

    private boolean ackChunks;

    private void acknowledgeChunkBatch() throws IOException {
        send(PLAY_CHUNK_BATCH_RECEIVED, java.nio.ByteBuffer.allocate(4).putFloat(25f).array());
    }

    /** Answers keep-alives, confirms position packets; returns the text of a system chat. */
    private String handlePlay(Packet packet) throws IOException, DataFormatException {
        switch (packet.id()) {
            case PLAY_KEEP_ALIVE_CLIENTBOUND -> send(PLAY_KEEP_ALIVE_SERVERBOUND, packet.data());
            case PLAY_SYSTEM_CHAT -> {
                DataInputStream data = new DataInputStream(new ByteArrayInputStream(packet.data()));
                String text = wholeChat ? NbtText.readWhole(data) : NbtText.read(data);
                if (ACK_CHUNKS_CUE.equals(text) && !ackChunks) {
                    ackChunks = true;
                    acknowledgeChunkBatch(); // the one batch that is waiting
                }
                return text;
            }
            case PLAY_CHUNK_BATCH_FINISHED -> {
                if (ackChunks) {
                    acknowledgeChunkBatch();
                }
            }
            case PLAY_BOSS_EVENT -> {
                if (bossBars != null) {
                    bossBars.accept(bossEvent(packet.data()));
                }
            }
            case PLAY_POSITION_CLIENTBOUND -> {
                DataInputStream data = new DataInputStream(new ByteArrayInputStream(packet.data()));
                double x = data.readDouble();
                double y = data.readDouble();
                double z = data.readDouble();
                data.readFloat(); // yaw
                data.readFloat(); // pitch
                int flags = data.readUnsignedByte();
                int teleportId = readVarInt(data);
                // A set flag bit makes the coordinate relative (X, Y, Z are bits 0 to 2).
                posX = (flags & 1) != 0 ? posX + x : x;
                posY = (flags & 2) != 0 ? posY + y : y;
                posZ = (flags & 4) != 0 ? posZ + z : z;
                positioned = true;
                ByteArrayOutputStream confirm = new ByteArrayOutputStream();
                writeVarInt(new DataOutputStream(confirm), teleportId);
                send(PLAY_TELEPORT_CONFIRM, confirm.toByteArray());
                positionPackets++;
            }
            default -> {}
        }
        return null;
    }

    /**
     * A boss event packet: the bar's random id, the operation and what it carries, the title as
     * plain text.
     */
    public record BossEventPacket(UUID bar, String operation, String content) {}

    private java.util.function.Consumer<BossEventPacket> bossBars;

    /** Hands every boss event packet that {@link #play} reads from now on to {@code sink}. */
    public void onBossEvent(java.util.function.Consumer<BossEventPacket> sink) {
        bossBars = sink;
    }

    private static final String[] BOSS_OPERATIONS = {
        "add", "remove", "progress", "name", "style", "flags"
    };

    private static BossEventPacket bossEvent(byte[] bytes) throws IOException {
        DataInputStream data = new DataInputStream(new ByteArrayInputStream(bytes));
        UUID bar = new UUID(data.readLong(), data.readLong());
        int operation = readVarInt(data);
        String content =
                switch (operation) {
                    case 0 ->
                            "title="
                                    + NbtText.read(data)
                                    + " progress="
                                    + data.readFloat()
                                    + " color="
                                    + readVarInt(data)
                                    + " overlay="
                                    + readVarInt(data)
                                    + " flags="
                                    + data.readUnsignedByte();
                    case 2 -> "progress=" + data.readFloat();
                    case 3 -> "title=" + NbtText.read(data);
                    case 4 -> "color=" + readVarInt(data) + " overlay=" + readVarInt(data);
                    case 5 -> "flags=" + data.readUnsignedByte();
                    default -> "";
                };
        return new BossEventPacket(bar, BOSS_OPERATIONS[operation], content);
    }

    private int positionPackets;

    private boolean wholeChat;
    private boolean deferred;

    private void walk(Walk walk, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        if (walk.respawn()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            writeVarInt(new DataOutputStream(bytes), 0); // action: PERFORM_RESPAWN
            send(PLAY_CLIENT_COMMAND, bytes.toByteArray());
            drain(chat);
            return;
        }
        if (walk.sign() != null) {
            signUpdate(walk.sign(), chat);
            return;
        }
        if (walk.click() != null) {
            int[] click = walk.click();
            if (click[2] == RAW_PACKET) {
                byte[] body = new byte[click.length - 3];
                for (int i = 0; i < body.length; i++) {
                    body[i] = (byte) click[i + 3];
                }
                play(click[0], body, chat);
            } else if (click[2] == CLOSE_WINDOW) {
                play(PLAY_CONTAINER_CLOSE, new byte[] {(byte) click[0]}, chat);
            } else if (click[2] == CREATIVE_CLEAR) {
                // set_creative_mode_slot: the slot and an empty item stack (a count of 0).
                play(
                        PLAY_SET_CREATIVE_MODE_SLOT,
                        new byte[] {(byte) (click[1] >> 8), (byte) click[1], 0},
                        chat);
            } else {
                click(click[0], click[1], click[2], click.length > 3 ? click[3] : 0, chat);
            }
            return;
        }
        if (walk.attack() != null && walk.attack()[1] == Integer.MIN_VALUE) {
            selectTrade(walk.attack()[0], chat);
            return;
        }
        if (walk.attack() != null && walk.attack()[1] < 0) {
            button(walk.attack()[0], -1 - walk.attack()[1], chat);
            return;
        }
        if (walk.attack() != null) {
            attack(walk.attack()[0], walk.attack()[1], chat);
            return;
        }
        if (walk.shoot() != null && walk.shoot().length == 5) {
            drive(walk.shoot(), chat);
            return;
        }
        if (walk.shoot() != null) {
            shoot(walk.shoot()[0], walk.shoot()[1], chat);
            return;
        }
        if (walk.dig() != null) {
            dig(walk.dig()[0], walk.dig()[1], walk.dig()[2], chat);
            return;
        }
        if (walk.fallTo() != null) {
            fall(walk.fallTo(), chat);
            return;
        }
        if (walk.use() != null) {
            useOn(walk.use(), chat);
            if (walk.look() != null) {
                useItem(walk.use()[4], walk.look()[0], walk.look()[1], chat);
            }
            return;
        }
        // Packets still on their way (the push-back of the previous walk) are read first, so a
        // late position packet cannot end this walk before it starts.
        drain(chat);
        int before = positionPackets;
        double dx = walk.x() - posX;
        double dz = walk.z() - posZ;
        int steps = (int) Math.ceil(Math.hypot(dx, dz) / STEP);
        double startX = posX;
        double startZ = posZ;
        double y = posY;
        double x = posX;
        double z = posZ;
        for (int i = 1; i <= steps && positionPackets == before; i++) {
            x = startX + dx * i / steps;
            z = startZ + dz * i / steps;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(bytes);
            data.writeDouble(x);
            data.writeDouble(y);
            data.writeDouble(z);
            data.writeByte(1); // on ground
            send(PLAY_POSITION_SERVERBOUND, bytes.toByteArray());
            // This client's own state follows what it sent, until the server says otherwise.
            posX = x;
            posZ = z;
            Thread.sleep(50);
            while (in.available() > 0) {
                String text = handlePlay(read());
                if (text != null) {
                    chat.add(text);
                }
            }
        }
        // Let the server finish the last tick, and read what it sent, before the cue's answer.
        drain(chat);
        if (walk.doneCommand() != null) {
            sendChatCommand(walk.doneCommand());
        }
    }

    /** See {@link Walk#fall}. */
    private void fall(double target, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        // The teleport that lifted the player is confirmed first.
        drain(chat);
        int before = positionPackets;
        double y = posY;
        while (y > target && positionPackets == before) {
            y = Math.max(target, y - 0.5);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(bytes);
            data.writeDouble(posX);
            data.writeDouble(y);
            data.writeDouble(posZ);
            data.writeByte(y == target ? 1 : 0);
            send(PLAY_POSITION_SERVERBOUND, bytes.toByteArray());
            posY = y;
            Thread.sleep(50);
        }
        drain(chat);
    }

    /**
     * Play packet {@code move_vehicle}, protocol 767: position and look, a quarter block a tick.
     * Stops early when the server moves the player, as a client stops driving when it is put off.
     */
    private void drive(float[] path, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        drain(chat);
        double x = path[0];
        double z = path[2];
        double dx = path[3] - x;
        double dz = path[4] - z;
        int steps = (int) Math.ceil(Math.hypot(dx, dz) / 0.25);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        int moved = positionPackets;
        for (int i = 1; i <= steps && positionPackets == moved; i++) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(bytes);
            data.writeDouble(x + dx * i / steps);
            data.writeDouble(path[1]);
            data.writeDouble(z + dz * i / steps);
            data.writeFloat(yaw);
            data.writeFloat(0);
            send(PLAY_MOVE_VEHICLE, bytes.toByteArray());
            Thread.sleep(50);
            while (in.available() > 0) {
                String text = handlePlay(read());
                if (text != null) {
                    chat.add(text);
                }
            }
        }
        drain(chat);
    }

    /** Play packet {@code container_button_click}, protocol 767: the window and the button. */
    private void button(int window, int button, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        drain(chat);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeVarInt(data, window);
        writeVarInt(data, button);
        send(PLAY_CONTAINER_BUTTON_CLICK, bytes.toByteArray());
        drain(chat);
    }

    /** Play packet {@code select_trade}, protocol 767: the index of the trade. */
    private void selectTrade(int index, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        drain(chat);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        writeVarInt(new DataOutputStream(bytes), index);
        send(PLAY_SELECT_TRADE, bytes.toByteArray());
        drain(chat);
    }

    /** Sends one play packet and reads what the server answers. */
    private void play(int id, byte[] body, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        drain(chat);
        send(id, body);
        drain(chat);
    }

    /**
     * Shift clicks one slot of the player's own inventory menu (play packet {@code
     * container_click}, protocol 767: window, state id, slot, button, mode 1, no predicted slots
     * and an empty cursor). The server runs the click and sends back what differs.
     */
    private void click(int window, int slot, int mode, int button, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        drain(chat);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        data.writeByte(window); // 0 is the player's inventory menu
        writeVarInt(data, 0); // state id
        data.writeShort(slot);
        data.writeByte(button);
        writeVarInt(data, mode);
        writeVarInt(data, 0); // changed slots
        writeVarInt(data, 0); // carried: empty
        send(PLAY_CONTAINER_CLICK, bytes.toByteArray());
        drain(chat);
    }

    private int digSequence;

    /**
     * Sends one right click on a block face with one hand (play packet {@code use_item_on},
     * protocol 767), the cursor in the middle of the face, and reads what the server answers.
     *
     * @param target x, y, z, face and hand (0 main, 1 off)
     */
    private void useOn(int[] target, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        int x = target[0];
        int y = target[1];
        int z = target[2];
        int face = target[3];
        drain(chat);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeVarInt(data, target[4]); // hand
        data.writeLong(
                ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF));
        writeVarInt(data, face);
        // Direction order: down, up, north, south, west, east.
        data.writeFloat(face == 4 ? 0f : face == 5 ? 1f : 0.5f);
        data.writeFloat(face == 0 ? 0f : face == 1 ? 1f : 0.5f);
        data.writeFloat(face == 2 ? 0f : face == 3 ? 1f : 0.5f);
        data.writeBoolean(false); // not inside the block
        writeVarInt(data, ++digSequence);
        send(PLAY_USE_ITEM_ON, bytes.toByteArray());
        drain(chat);
    }

    /** Play packet {@code sign_update}, protocol 767: position, front side, four lines. */
    private void signUpdate(SignLines sign, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        drain(chat);
        int[] at = sign.position();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        data.writeLong(
                ((long) (at[0] & 0x3FFFFFF) << 38)
                        | ((long) (at[2] & 0x3FFFFFF) << 12)
                        | (at[1] & 0xFFF));
        data.writeBoolean(true); // front side
        for (String line : sign.lines()) {
            byte[] utf = line.getBytes(StandardCharsets.UTF_8);
            writeVarInt(data, utf.length);
            data.write(utf);
        }
        send(PLAY_SIGN_UPDATE, bytes.toByteArray());
        drain(chat);
    }

    /** Play packet {@code use_item}, protocol 767: hand, sequence, yaw and pitch. */
    private void useItem(int hand, float yaw, float pitch, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeVarInt(data, hand);
        writeVarInt(data, ++digSequence);
        data.writeFloat(yaw);
        data.writeFloat(pitch);
        send(PLAY_USE_ITEM, bytes.toByteArray());
        drain(chat);
    }

    /** Left clicks one entity (play packet {@code interact}, type attack), one per tick. */
    private void attack(int entityId, int times, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        drain(chat);
        if (times == 0) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(bytes);
            writeVarInt(data, entityId);
            writeVarInt(data, 0); // interact
            writeVarInt(data, 0); // main hand
            data.writeBoolean(false); // not sneaking
            send(PLAY_INTERACT, bytes.toByteArray());
        }
        for (int i = 0; i < times; i++) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(bytes);
            writeVarInt(data, entityId);
            writeVarInt(data, 1); // attack
            data.writeBoolean(false); // not sneaking
            send(PLAY_INTERACT, bytes.toByteArray());
            Thread.sleep(50);
        }
        drain(chat);
    }

    /** Draws the bow in the main hand for more than a full draw, then releases it. */
    private void shoot(float yaw, float pitch, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        drain(chat);
        useItem(0, yaw, pitch, chat);
        Thread.sleep(1500);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeVarInt(data, 5); // action: RELEASE_USE_ITEM
        data.writeLong(0);
        data.writeByte(0); // face: down
        writeVarInt(data, 0);
        send(PLAY_PLAYER_ACTION, bytes.toByteArray());
        drain(chat);
    }

    /**
     * Sends {@code START_DESTROY_BLOCK} for the top face of one block (play packet {@code
     * player_action}, protocol 767) and reads what the server answers for a quarter of a second.
     */
    private void dig(int x, int y, int z, List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        drain(chat);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeVarInt(data, 0); // action: START_DESTROY_BLOCK
        data.writeLong(
                ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF));
        data.writeByte(1); // face: up
        writeVarInt(data, ++digSequence);
        send(PLAY_PLAYER_ACTION, bytes.toByteArray());
        drain(chat);
    }

    /**
     * After {@link #join}: reads play packets for {@code window} (keep-alives answered, position
     * packets confirmed), so the join teleport and the chunks settle before the first step.
     */
    public void idle(Duration window)
            throws IOException, DataFormatException, InterruptedException {
        long deadline = System.nanoTime() + window.toNanos();
        try {
            while (true) {
                long remaining = (deadline - System.nanoTime()) / 1_000_000;
                if (remaining <= 0) {
                    return;
                }
                socket.setSoTimeout((int) Math.max(50, remaining));
                handlePlay(read());
            }
        } catch (java.net.SocketTimeoutException e) {
            // The window is over.
        }
    }

    /**
     * After {@link #join}: walks to the block centre {@code (x, z)} with movement packets, at the
     * height the server last gave. Returns the number of position packets the server sent during
     * the walk: zero when it accepted every step.
     */
    public int walkTo(double x, double z)
            throws IOException, DataFormatException, InterruptedException {
        int before = positionPackets;
        walk(new Walk(x, z, null), new ArrayList<>());
        return positionPackets - before;
    }

    /** The number of position packets the server has sent (the join teleport counts). */
    public int positionPackets() {
        return positionPackets;
    }

    /** Reads what the server sent for a quarter of a second, confirming positions. */
    private void drain(List<String> chat)
            throws IOException, DataFormatException, InterruptedException {
        for (int i = 0; i < 5 && !deferred; i++) {
            Thread.sleep(50);
            while (in.available() > 0) {
                String text = handlePlay(read());
                if (text != null) {
                    chat.add(text);
                }
            }
        }
    }

    /** A play custom payload: the channel id and the bytes after it. */
    public record Payload(String channel, byte[] data) {}

    /**
     * After {@link #join}: left clicks one slot of an open container (play packet {@code
     * container_click}, protocol 767: mode 0, no predicted slots, empty cursor).
     *
     * @param window the id of the open screen
     * @param state the state id of the last content the server sent for it
     */
    public void clickContainer(int window, int state, int slot) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        data.writeByte(window);
        writeVarInt(data, state);
        data.writeShort(slot);
        data.writeByte(0); // left button
        writeVarInt(data, 0); // mode: pickup
        writeVarInt(data, 0); // changed slots
        writeVarInt(data, 0); // carried: empty
        send(PLAY_CONTAINER_CLICK, bytes.toByteArray());
    }

    /**
     * After {@link #join}: sends a serverbound custom payload of the play phase, as a proxy would
     * (ADR-037 D1).
     */
    public void sendCustomPayload(String channel, byte[] body) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeString(data, channel);
        data.write(body);
        send(PLAY_CUSTOM_PAYLOAD_SERVERBOUND, bytes.toByteArray());
    }

    /** After {@link #join}: sends {@code minecraft:register} of the channels, in the play phase. */
    public void sendRegister(String... channels) throws IOException {
        sendCustomPayload("minecraft:register", registerBody(channels));
    }

    /** The clientbound play custom payloads among {@code packets}, in order. */
    public static List<Payload> payloads(List<PlayPacket> packets) throws IOException {
        List<Payload> found = new ArrayList<>();
        for (PlayPacket packet : packets) {
            if (packet.id() == PLAY_CUSTOM_PAYLOAD_CLIENTBOUND) {
                DataInputStream in = new DataInputStream(new ByteArrayInputStream(packet.data()));
                String channel = readString(in);
                found.add(new Payload(channel, in.readAllBytes()));
            }
        }
        return found;
    }

    /** A play packet as it came off the wire: the id and the body that follows it. */
    public record PlayPacket(int id, byte[] data) {}

    /**
     * After {@link #join}: reads play packets for {@code window} and returns them in order, with
     * the keep-alives answered. Used by the scenarios that compare what a client is sent (the tab
     * list entries of another player) between two servers.
     */
    public List<PlayPacket> collectPackets(Duration window)
            throws IOException, DataFormatException {
        return collectPackets(window, packet -> false);
    }

    /**
     * Like {@link #collectPackets(Duration)}, but returns as soon as a packet matches {@code last}:
     * for a scenario the server runs on its own tick clock, which a busy machine stretches, and
     * that ends with a recognisable packet. {@code window} is only the limit.
     */
    public List<PlayPacket> collectPackets(
            Duration window, java.util.function.Predicate<PlayPacket> last)
            throws IOException, DataFormatException {
        long deadline = System.nanoTime() + window.toNanos();
        List<PlayPacket> packets = new ArrayList<>();
        try {
            while (true) {
                long remaining = (deadline - System.nanoTime()) / 1_000_000;
                if (remaining <= 0) {
                    break;
                }
                socket.setSoTimeout((int) Math.max(50, remaining));
                Packet packet = read();
                if (packet.id() == PLAY_KEEP_ALIVE_CLIENTBOUND) {
                    send(PLAY_KEEP_ALIVE_SERVERBOUND, packet.data());
                } else {
                    if (packet.id() == PLAY_CHUNK_BATCH_FINISHED) {
                        // A real client acknowledges each batch; the server sends the next one,
                        // and pairs entities with the player, only after that.
                        send(
                                PLAY_CHUNK_BATCH_RECEIVED,
                                java.nio.ByteBuffer.allocate(4).putFloat(25f).array());
                    }
                    packets.add(new PlayPacket(packet.id(), packet.data()));
                    if (last.test(packets.get(packets.size() - 1))) {
                        break;
                    }
                }
            }
        } catch (java.net.SocketTimeoutException e) {
            // The window is over; the caller judges what was received.
        }
        return packets;
    }

    /**
     * Like {@link #collectPackets(Duration)}, and answers every position packet as a vanilla client
     * does: the confirmation, then a movement packet at the new position. The server ignores block
     * use while a teleport is unconfirmed, and vanilla moves the player's chunk tickets (and so
     * keeps ticking the player) only on a movement packet.
     */
    public List<PlayPacket> settle(Duration window) throws IOException, DataFormatException {
        List<PlayPacket> packets = collectPackets(window);
        for (PlayPacket packet : packets) {
            if (packet.id() == PLAY_POSITION_CLIENTBOUND) {
                handlePlay(new Packet(packet.id(), packet.data()));
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DataOutputStream data = new DataOutputStream(bytes);
                data.writeDouble(posX);
                data.writeDouble(posY);
                data.writeDouble(posZ);
                data.writeByte(1); // on ground
                send(PLAY_POSITION_SERVERBOUND, bytes.toByteArray());
            }
        }
        return packets;
    }

    /**
     * Sends the packets of one {@link Walk} action (a use, a sign text or a dig) and reads nothing,
     * so that the caller sees every packet of the answer, screens included.
     */
    public void send(Walk walk) throws IOException, DataFormatException, InterruptedException {
        deferred = true;
        try {
            walk(walk, new ArrayList<>());
        } finally {
            deferred = false;
        }
    }

    /** After {@link #join}: closes the open screen, as a client does (play packet 0x0F). */
    public void closeContainer(int window) throws IOException {
        send(PLAY_CONTAINER_CLOSE, new byte[] {(byte) window});
    }

    /** Serverbound client_information in the play phase, protocol 767 (minecraft-data). */
    private static final int PLAY_CLIENT_INFORMATION = 0x0A;

    /**
     * After {@link #join}: sends the client settings with the language {@code code}, as a vanilla
     * client does when the player changes it in the options screen.
     */
    public void sendClientInformation(String code) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeString(data, code);
        data.writeByte(10); // view distance
        writeVarInt(data, 0); // chat mode: enabled
        data.writeBoolean(true); // chat colours
        data.writeByte(0x7F); // skin parts
        writeVarInt(data, 1); // main hand: right
        data.writeBoolean(false); // text filtering
        data.writeBoolean(true); // server listings
        send(PLAY_CLIENT_INFORMATION, bytes.toByteArray());
    }

    /**
     * After {@link #join}: sends one play packet with the id of protocol 767 and its body, for the
     * packets without a method of their own.
     */
    public void sendPlayPacket(int id, byte[] body) throws IOException {
        send(id, body);
    }

    /**
     * After {@link #join}: reads play packets until the connection ends, answering keep-alives and
     * position packets and handing every system chat text, whole ({@link NbtText#readWhole}), to
     * {@code chat}. Meant for a background thread; {@link #hangUp} ends it.
     */
    public void pump(java.util.function.Consumer<String> chat)
            throws IOException, DataFormatException {
        socket.setSoTimeout(0);
        wholeChat = true;
        try {
            while (true) {
                String text = handlePlay(read());
                if (text != null) {
                    chat.accept(text);
                }
            }
        } catch (java.io.EOFException closed) {
            // The server closed its side.
        }
    }

    /** Half-closes the connection so the server sees a clean leave; {@link #pump} then returns. */
    public void hangUp() throws IOException {
        socket.shutdownOutput();
    }

    /**
     * After {@link #join}: sends {@code command} (without the slash) the way a client sends a line
     * typed in the chat box, so it goes through the server's command dispatcher and not through
     * {@code Server#dispatchCommand}. Only commands without signed arguments can be sent this way.
     */
    public void sendChatCommand(String command) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        writeString(new DataOutputStream(bytes), command);
        send(PLAY_CHAT_COMMAND, bytes.toByteArray());
    }

    /**
     * After {@link #join}: sends {@code command} (without the slash) as {@code
     * chat_command_signed}, the packet of a command with a signed argument, but without any
     * signature: a time stamp, a salt, no argument signatures and an empty "last seen" update
     * (layout read from {@code ServerboundChatCommandSignedPacket} of 1.21.1). An offline server
     * accepts it.
     */
    public void sendSignedChatCommand(String command) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeString(data, command);
        data.writeLong(System.currentTimeMillis());
        data.writeLong(0L);
        data.writeByte(0); // argument signatures
        data.writeByte(0); // messages seen since the last update
        data.write(new byte[3]); // the fixed bit set of 20 acknowledged messages
        send(PLAY_CHAT_COMMAND_SIGNED, bytes.toByteArray());
    }

    /** One {@code command_suggestions} answer. */
    public record Suggestions(int id, int start, int length, List<String> entries) {}

    /**
     * After {@link #join}: asks for the completions of {@code line}, typed up to the cursor with
     * its slash, under the transaction {@code id} ({@code command_suggestion}).
     */
    public void requestSuggestions(int id, String line) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeVarInt(data, id);
        writeString(data, line);
        send(PLAY_COMMAND_SUGGESTION, bytes.toByteArray());
    }

    /** The {@code command_suggestions} answers among {@code packets}; tooltips are skipped. */
    public static List<Suggestions> suggestions(List<PlayPacket> packets)
            throws IOException, DataFormatException {
        List<Suggestions> found = new ArrayList<>();
        for (PlayPacket packet : packets) {
            if (packet.id() != PLAY_COMMAND_SUGGESTIONS) {
                continue;
            }
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(packet.data()));
            int id = readVarInt(in);
            int start = readVarInt(in);
            int length = readVarInt(in);
            int count = readVarInt(in);
            List<String> entries = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                entries.add(readString(in));
                if (in.readBoolean()) {
                    NbtText.read(in);
                }
            }
            found.add(new Suggestions(id, start, length, List.copyOf(entries)));
        }
        return found;
    }

    /**
     * The labels below the root of the last command tree ({@code commands}, layout of protocol 767)
     * among {@code packets}, or {@code null} when there is none. Only vanilla argument types can be
     * read, which is all a server sends to a client without mods.
     */
    public static java.util.SortedSet<String> commandRoots(List<PlayPacket> packets)
            throws IOException {
        java.util.SortedSet<String> roots = null;
        for (PlayPacket packet : packets) {
            if (packet.id() != PLAY_COMMANDS) {
                continue;
            }
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(packet.data()));
            int count = readVarInt(in);
            String[] names = new String[count];
            int[][] children = new int[count][];
            for (int i = 0; i < count; i++) {
                int flags = in.readUnsignedByte();
                children[i] = new int[readVarInt(in)];
                for (int child = 0; child < children[i].length; child++) {
                    children[i][child] = readVarInt(in);
                }
                if ((flags & 8) != 0) {
                    readVarInt(in); // redirect
                }
                int type = flags & 3;
                if (type != 0) {
                    names[i] = readString(in);
                }
                if (type == 2) {
                    skipArgumentProperties(in, readVarInt(in));
                    if ((flags & 16) != 0) {
                        readString(in); // suggestion provider
                    }
                }
            }
            roots = new java.util.TreeSet<>();
            for (int child : children[readVarInt(in)]) {
                roots.add(names[child]);
            }
        }
        return roots;
    }

    /** The properties of one {@code command_argument_type} id, in registry order of 1.21.1. */
    private static void skipArgumentProperties(DataInputStream in, int parser) throws IOException {
        switch (parser) {
            case 1 -> skipBounds(in, 4);
            case 2, 4 -> skipBounds(in, 8);
            case 3 -> skipBounds(in, 4);
            case 5 -> readVarInt(in); // string
            case 6, 30 -> in.readByte(); // entity, score_holder
            case 42 -> in.readInt(); // time
            case 43, 44, 45, 46 -> readString(in); // resource and tag keys
            default -> {
                if (parser > 53) {
                    throw new IOException("Unknown command argument type " + parser);
                }
            }
        }
    }

    private static void skipBounds(DataInputStream in, int width) throws IOException {
        int flags = in.readUnsignedByte();
        int bytes = ((flags & 1) != 0 ? width : 0) + ((flags & 2) != 0 ? width : 0);
        in.skipNBytes(bytes);
    }

    /** The texts of the system chat packets among {@code packets}, in order. */
    public static List<String> systemChat(List<PlayPacket> packets) throws IOException {
        List<String> chat = new ArrayList<>();
        for (PlayPacket packet : packets) {
            if (packet.id() == PLAY_SYSTEM_CHAT) {
                chat.add(
                        NbtText.read(new DataInputStream(new ByteArrayInputStream(packet.data()))));
            }
        }
        return chat;
    }

    /** Whether {@code word} is in the bytes of a packet that is not system chat. */
    public static boolean outsideSystemChat(List<PlayPacket> packets, String word) {
        return packets.stream()
                .filter(packet -> packet.id() != PLAY_SYSTEM_CHAT)
                .anyMatch(packet ->
                        new String(packet.data(), java.nio.charset.StandardCharsets.ISO_8859_1)
                                .contains(word));
    }

    /**
     * After {@link #join}: reads play packets until the server disconnects the player and returns
     * the reason as the player reads it; keep-alives are echoed. When nothing ends the connection
     * within {@code timeout}, or the stream closes without a reason, the text says so.
     */
    public String awaitDisconnect(Duration timeout) throws IOException, DataFormatException {
        long deadline = System.nanoTime() + timeout.toNanos();
        try {
            while (true) {
                long remaining = (deadline - System.nanoTime()) / 1_000_000;
                if (remaining <= 0) {
                    return "(still connected)";
                }
                socket.setSoTimeout((int) Math.max(50, remaining));
                Packet packet = read();
                if (packet.id() == PLAY_KEEP_ALIVE_CLIENTBOUND) {
                    send(PLAY_KEEP_ALIVE_SERVERBOUND, packet.data());
                } else if (packet.id() == PLAY_DISCONNECT) {
                    return nbtText(packet);
                }
            }
        } catch (java.net.SocketTimeoutException e) {
            return "(still connected)";
        } catch (java.io.EOFException e) {
            return "(connection closed without a reason)";
        }
    }

    private void handshake(String host, int port, int nextState) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        writeVarInt(data, PROTOCOL);
        writeString(data, host);
        data.writeShort(port);
        writeVarInt(data, nextState);
        send(0x00, bytes.toByteArray());
    }

    private record Packet(int id, byte[] data) {}

    private synchronized void send(int id, byte[] data) throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        writeVarInt(new DataOutputStream(payload), id);
        payload.write(data);
        byte[] body = payload.toByteArray();
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        DataOutputStream frameOut = new DataOutputStream(frame);
        if (compressionThreshold < 0) {
            writeVarInt(frameOut, body.length);
            frameOut.write(body);
        } else if (body.length < compressionThreshold) {
            writeVarInt(frameOut, body.length + 1);
            writeVarInt(frameOut, 0);
            frameOut.write(body);
        } else {
            Deflater deflater = new Deflater();
            deflater.setInput(body);
            deflater.finish();
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            while (!deflater.finished()) {
                compressed.write(buffer, 0, deflater.deflate(buffer));
            }
            deflater.end();
            ByteArrayOutputStream lengthBytes = new ByteArrayOutputStream();
            writeVarInt(new DataOutputStream(lengthBytes), body.length);
            writeVarInt(frameOut, lengthBytes.size() + compressed.size());
            frameOut.write(lengthBytes.toByteArray());
            frameOut.write(compressed.toByteArray());
        }
        out.write(frame.toByteArray());
        out.flush();
    }

    private Packet read() throws IOException, DataFormatException {
        int length = readVarInt(in);
        byte[] frame = in.readNBytes(length);
        if (frame.length != length) {
            throw new IOException("Connection closed in the middle of a packet");
        }
        byte[] body = frame;
        if (compressionThreshold >= 0) {
            DataInputStream frameIn = new DataInputStream(new ByteArrayInputStream(frame));
            int uncompressed = readVarInt(frameIn);
            byte[] rest = frameIn.readAllBytes();
            if (uncompressed == 0) {
                body = rest;
            } else {
                Inflater inflater = new Inflater();
                inflater.setInput(rest);
                body = new byte[uncompressed];
                int total = 0;
                while (total < uncompressed) {
                    int count = inflater.inflate(body, total, uncompressed - total);
                    if (count == 0 && (inflater.finished() || inflater.needsInput())) {
                        break;
                    }
                    total += count;
                }
                inflater.end();
            }
        }
        DataInputStream bodyIn = new DataInputStream(new ByteArrayInputStream(body));
        int id = readVarInt(bodyIn);
        return new Packet(id, bodyIn.readAllBytes());
    }

    /**
     * The text of a JSON component as a player would read it, so that a refusal compares equal
     * whichever phase delivered it: {@code text} as is, a translation as {@code <key args>}.
     */
    static String plainJson(String json) {
        return english(plainJsonRaw(json));
    }

    /**
     * What a vanilla client would show for the refusals the game sends as translation keys; Paper
     * translates them on the server instead, so both must compare as the player reads them.
     */
    private static String english(String text) {
        return text.replace(
                        "<multiplayer.disconnect.not_whitelisted>",
                        "You are not whitelisted on this server!")
                .replace("<multiplayer.disconnect.server_full>", "The server is full!")
                .replace("<multiplayer.disconnect.banned>", "You are banned from this server.");
    }

    private static String plainJsonRaw(String json) {
        if (json.length() >= 2 && json.startsWith("\"") && json.endsWith("\"")) {
            return json.substring(1, json.length() - 1); // a JSON string is a plain text component
        }
        java.util.regex.Matcher text =
                java.util.regex.Pattern.compile("\"text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                        .matcher(json);
        java.util.regex.Matcher translate =
                java.util.regex.Pattern.compile("\"translate\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        if (text.find()) {
            return text.group(1);
        }
        if (translate.find()) {
            return "<" + translate.group(1) + ">";
        }
        return json;
    }

    private static String nbtText(Packet packet) {
        try {
            return english(
                    NbtText.read(new DataInputStream(new ByteArrayInputStream(packet.data()))));
        } catch (IOException unreadable) {
            return "(unreadable reason)";
        }
    }

    private static String reason(Packet packet) throws IOException {
        return readString(new DataInputStream(new ByteArrayInputStream(packet.data())));
    }

    private static int varInt(byte[] data, int offset) throws IOException {
        return readVarInt(
                new DataInputStream(new ByteArrayInputStream(data, offset, data.length - offset)));
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int value = 0;
        int shift = 0;
        while (true) {
            int b = in.readUnsignedByte();
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return value;
            }
            shift += 7;
            if (shift > 35) {
                throw new IOException("VarInt too long");
            }
        }
    }

    private static void writeVarInt(DataOutputStream out, int value) throws IOException {
        int v = value;
        while ((v & ~0x7F) != 0) {
            out.writeByte((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.writeByte(v);
    }

    private static String readString(DataInputStream in) throws IOException {
        int length = readVarInt(in);
        return new String(in.readNBytes(length), StandardCharsets.UTF_8);
    }

    private static void writeString(DataOutputStream out, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        writeVarInt(out, bytes.length);
        out.write(bytes);
    }

    @Override
    public void close() throws IOException {
        // A real client closes the connection with a FIN and reads what is still in flight. A bare
        // close() with unread bytes in the receive buffer makes the OS send an RST instead, which
        // the server logs as an ERROR ("connection aborted", Netty read failure) from
        // net.minecraft.network.Connection. So: half-close, drain until the server closes its
        // side (bounded), then release the socket.
        try {
            if (!socket.isClosed() && !socket.isInputShutdown() && !socket.isOutputShutdown()) {
                socket.shutdownOutput();
                socket.setSoTimeout(DRAIN_TIMEOUT_MILLIS);
                long deadline = System.nanoTime() + DRAIN_TIMEOUT_MILLIS * 1_000_000L;
                byte[] sink = new byte[8192];
                try {
                    while (System.nanoTime() < deadline && in.read(sink) >= 0) {
                        // discard: the server's last packets are of no interest any more
                    }
                } catch (IOException ignored) {
                    // Timeout or reset while draining: nothing more to do than close.
                }
            }
        } catch (IOException ignored) {
            // The peer is already gone; close below.
        } finally {
            socket.close();
        }
    }

    private static final int DRAIN_TIMEOUT_MILLIS = 2_000;
}
