// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.plibprobe;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.wrappers.EnumWrappers;
import com.comphenix.protocol.wrappers.PlayerInfoData;
import com.comphenix.protocol.wrappers.WrappedChatComponent;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-018, T1 to T5): a plugin with ProtocolLib listeners, whose behaviour is chosen by
 * {@code mode} in its {@code config.yml}. It uses only the public ProtocolLib API and the Paper
 * API, so the same jar runs on Paper build 133 and on Eris. Every observation is one console line
 * starting with {@code plibprobe:}.
 *
 * <ul>
 *   <li>{@code observe} (T1): counts {@code SYSTEM_CHAT} and {@code PLAYER_INFO} packets sent, and
 *       logs the counts when the marker text passes.
 *   <li>{@code rewrite} (T2): as observe, and rewrites the text of {@code plibprobe-hello} and the
 *       tab-list display name of every entry.
 *   <li>{@code noop-payload} (T3): a listener on {@code CUSTOM_PAYLOAD} of the configuration phase
 *       (both directions) that only records the payload ids, in order.
 *   <li>{@code noop-disconnect} (ADR-018 E.8-1): a synchronous listener on the configuration
 *       disconnect packet, which only records it.
 *   <li>{@code cancel-register} (T3 negative control): cancels {@code c:register} payloads.
 *   <li>{@code spigot} (G2): logs {@code Util.isUsingSpigot()}, nothing else.
 *   <li>{@code chunk} (T5): a listener on an inbound play packet that asks for a chunk, which runs
 *       on a Netty thread, and logs what happened.
 * </ul>
 */
public final class PlibProbePlugin extends JavaPlugin implements Listener {

    static final String HELLO = "plibprobe-hello";
    static final String MARKER = "plibprobe-end";

    private final AtomicInteger chat = new AtomicInteger();
    private final AtomicInteger info = new AtomicInteger();
    private final Set<String> infoShapes = new TreeSet<>();
    private final List<String> payloads = java.util.Collections.synchronizedList(new ArrayList<>());
    private final List<String> threads = java.util.Collections.synchronizedList(new ArrayList<>());
    private String mode = "observe";

    @Override
    public void onEnable() {
        saveDefaultConfig();
        mode = getConfig().getString("mode", "observe");
        if (getConfig().getBoolean("prewarm", true)) {
            // Eris gap G1 (see ProtocolLibFirstJoinTest): the first use of org.bukkit.Registry on a
            // Netty thread fails for good, so the probe touches it here, on the server thread,
            // unless a test asks for the raw behaviour with "prewarm: false".
            getLogger().info("prewarm " + org.bukkit.Material.AIR.isAir());
        }
        getServer().getPluginManager().registerEvents(this, this);
        switch (mode) {
            case "observe" -> registerChat(false);
            case "rewrite" -> registerChat(true);
            case "noop-payload" -> registerPayloads(false, false, true);
            case "noop-payload-out" -> registerPayloads(false, false, false);
            case "noop-payload-async" -> registerPayloads(false, true, true);
            case "noop-disconnect" -> registerDisconnect();
            case "payload-phases" -> registerPhases();
            case "cancel-register" -> registerPayloads(true, false, true);
            case "chunk" -> registerChunk();
            case "spigot" ->
                    // ADR-035 Amendment E (G2): ProtocolLib's own view of the server brand.
                    out("spigot=" + com.comphenix.protocol.utility.Util.isUsingSpigot());
            default -> getLogger().warning("unknown mode " + mode);
        }
        out("enabled mode=" + mode);
    }

    private void out(String text) {
        getServer().getConsoleSender().sendMessage("plibprobe: " + text);
    }

    // ---- T1 and T2: system chat and player info -------------------------------------------------

    private void registerChat(boolean rewrite) {
        ListenerPriority priority = rewrite ? ListenerPriority.NORMAL : ListenerPriority.MONITOR;
        ProtocolLibrary.getProtocolManager()
                .addPacketListener(
                        new PacketAdapter(
                                this,
                                priority,
                                PacketType.Play.Server.SYSTEM_CHAT,
                                PacketType.Play.Server.PLAYER_INFO) {
                            @Override
                            public void onPacketSending(PacketEvent event) {
                                PacketContainer packet = event.getPacket();
                                if (event.getPacketType() == PacketType.Play.Server.SYSTEM_CHAT) {
                                    chat(packet, rewrite);
                                } else {
                                    info(packet, rewrite);
                                }
                            }
                        });
    }

    private void chat(PacketContainer packet, boolean rewrite) {
        chat.incrementAndGet();
        WrappedChatComponent content = packet.getChatComponents().read(0);
        String json = content == null ? "" : content.getJson();
        if (rewrite && json.contains(HELLO)) {
            packet.getChatComponents()
                    .write(0, WrappedChatComponent.fromText("plibprobe-REWRITTEN"));
        }
        if (json.contains(MARKER)) {
            out(
                    "counts chat="
                            + chat.get()
                            + " info="
                            + info.get()
                            + " shapes="
                            + synchronizedShapes());
        }
    }

    private String synchronizedShapes() {
        synchronized (infoShapes) {
            return infoShapes.toString();
        }
    }

    private void info(PacketContainer packet, boolean rewrite) {
        info.incrementAndGet();
        Set<EnumWrappers.PlayerInfoAction> actions = packet.getPlayerInfoActions().read(0);
        List<PlayerInfoData> entries = packet.getPlayerInfoDataLists().read(1);
        synchronized (infoShapes) {
            infoShapes.add(
                    new TreeSet<>(actions.stream().map(Enum::name).toList())
                            + "x"
                            + entries.size());
        }
        if (!rewrite) {
            return;
        }
        Set<EnumWrappers.PlayerInfoAction> widened = EnumSet.copyOf(actions);
        widened.add(EnumWrappers.PlayerInfoAction.UPDATE_DISPLAY_NAME);
        List<PlayerInfoData> rewritten = new ArrayList<>();
        for (PlayerInfoData entry : entries) {
            String name = entry.getProfile() == null ? "?" : entry.getProfile().getName();
            rewritten.add(
                    new PlayerInfoData(
                            entry.getProfileId(),
                            entry.getLatency(),
                            entry.isListed(),
                            entry.getGameMode(),
                            entry.getProfile(),
                            WrappedChatComponent.fromText("plib-tab-" + name),
                            entry.getRemoteChatSessionData()));
        }
        packet.getPlayerInfoActions().write(0, widened);
        packet.getPlayerInfoDataLists().write(1, rewritten);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (mode.equals("payload-phases")) {
            Player player = event.getPlayer();
            Bukkit.getScheduler()
                    .runTaskLater(
                            this,
                            () ->
                                    player.sendPluginMessage(
                                            this, "plibprobe:ping", new byte[] {1, 2, 3}),
                            20L);
            return;
        }
        if (!mode.equals("observe") && !mode.equals("rewrite")) {
            return;
        }
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(this, () -> player.sendMessage(HELLO), 20L);
        Bukkit.getScheduler().runTaskLater(this, () -> player.sendMessage(MARKER), 60L);
    }

    // ---- T3: configuration-phase payloads
    // ---------------------------------------------------------

    private static PacketType[] payloadTypes(boolean inbound) {
        return inbound
                ? new PacketType[] {
                    PacketType.Configuration.Server.CUSTOM_PAYLOAD,
                    PacketType.Configuration.Client.CUSTOM_PAYLOAD
                }
                : new PacketType[] {PacketType.Configuration.Server.CUSTOM_PAYLOAD};
    }

    private void registerPayloads(boolean cancelRegister, boolean async, boolean inbound) {
        PacketAdapter adapter =
                new PacketAdapter(
                        async
                                ? PacketAdapter.params()
                                        .plugin(this)
                                        .types(payloadTypes(inbound))
                                        .optionAsync()
                                : PacketAdapter.params()
                                        .plugin(this)
                                        .types(payloadTypes(inbound))
                                        .optionSync()) {
                    @Override
                    public void onPacketSending(PacketEvent event) {
                        payload("out", event, cancelRegister);
                    }

                    @Override
                    public void onPacketReceiving(PacketEvent event) {
                        payload("in", event, cancelRegister);
                    }
                };
        if (async) {
            ProtocolLibrary.getProtocolManager()
                    .getAsynchronousManager()
                    .registerAsyncHandler(adapter)
                    .start();
        } else {
            ProtocolLibrary.getProtocolManager().addPacketListener(adapter);
        }
    }

    private void registerDisconnect() {
        ProtocolLibrary.getProtocolManager()
                .addPacketListener(
                        new PacketAdapter(
                                this,
                                ListenerPriority.NORMAL,
                                PacketType.Configuration.Server.DISCONNECT) {
                            @Override
                            public void onPacketSending(PacketEvent event) {
                                threads.add(
                                        "thread out disconnect "
                                                + Thread.currentThread().getName());
                            }
                        });
    }

    /**
     * One listener on the play {@code CUSTOM_PAYLOAD} and one on the configuration one, each
     * recording the ids it is given, and a plugin message sent after the join (a play payload that
     * only the first listener should see).
     */
    private void registerPhases() {
        getServer().getMessenger().registerOutgoingPluginChannel(this, "plibprobe:ping");
        ProtocolLibrary.getProtocolManager()
                .addPacketListener(
                        new PacketAdapter(
                                this,
                                ListenerPriority.NORMAL,
                                PacketType.Play.Server.CUSTOM_PAYLOAD) {
                            @Override
                            public void onPacketSending(PacketEvent event) {
                                phase("play", event);
                            }
                        });
        ProtocolLibrary.getProtocolManager()
                .addPacketListener(
                        new PacketAdapter(
                                this,
                                ListenerPriority.NORMAL,
                                PacketType.Configuration.Server.CUSTOM_PAYLOAD) {
                            @Override
                            public void onPacketSending(PacketEvent event) {
                                phase("config", event);
                            }
                        });
    }

    private void phase(String phase, PacketEvent event) {
        String id = payloadId(event.getPacket().getHandle());
        payloads.add("phase " + phase + ":" + id);
        threads.add("thread " + phase + " " + id + " " + Thread.currentThread().getName());
    }

    private void payload(String direction, PacketEvent event, boolean cancelRegister) {
        String id = payloadId(event.getPacket().getHandle());
        threads.add("thread " + direction + " " + id + " " + Thread.currentThread().getName());
        // Collected and printed when the plugin is disabled: logging from a Netty thread in the
        // middle of the negotiation would be a side effect of the observer itself.
        payloads.add(direction + ":" + id);
        if (cancelRegister && id.equals("c:register")) {
            event.setCancelled(true);
            payloads.add("cancelled:" + direction + " " + id);
        }
    }

    /** The id of a custom payload packet: {@code payload().type().id()} by reflection. */
    private static String payloadId(Object packet) {
        try {
            Object payload = call(packet, "payload");
            Object type = call(payload, "type");
            return String.valueOf(call(type, "id"));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "?(" + e + ")";
        }
    }

    private static Object call(Object target, String method) throws ReflectiveOperationException {
        java.lang.reflect.Method m = target.getClass().getMethod(method);
        m.setAccessible(true);
        return m.invoke(target);
    }

    @Override
    public void onDisable() {
        List<String> seen;
        synchronized (payloads) {
            seen = new ArrayList<>(payloads);
        }
        for (String entry : threads.toArray(String[]::new)) {
            out(entry);
        }
        for (String entry : seen) {
            if (entry.startsWith("phase ")) {
                out(entry.replaceFirst(":", " "));
            } else if (entry.startsWith("cancelled:")) {
                out("cancelled " + entry.substring("cancelled:".length()));
            } else {
                int colon = entry.indexOf(':');
                out("payload " + entry.substring(0, colon) + " " + entry.substring(colon + 1));
            }
        }
    }

    // ---- T5: an inbound listener that asks for a chunk off the server thread
    // ------------------------

    private void registerChunk() {
        ProtocolLibrary.getProtocolManager()
                .addPacketListener(
                        new PacketAdapter(
                                this,
                                ListenerPriority.NORMAL,
                                PacketType.Play.Client.CHAT_COMMAND) {
                            @Override
                            public void onPacketReceiving(PacketEvent event) {
                                String thread = Thread.currentThread().getName();
                                boolean primary = Bukkit.isPrimaryThread();
                                String outcome;
                                try {
                                    org.bukkit.Chunk chunk =
                                            Bukkit.getWorlds().get(0).getChunkAt(64, 64);
                                    outcome = "loaded " + (chunk != null);
                                } catch (Throwable t) {
                                    outcome = t.getClass().getName() + ": " + t.getMessage();
                                }
                                out("chunk primary=" + primary + " outcome=" + outcome);
                            }
                        });
    }
}
