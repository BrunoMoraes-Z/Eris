// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.plibprobe;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.events.InternalStructure;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.reflect.EquivalentConverter;
import com.comphenix.protocol.wrappers.BukkitConverters;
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
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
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
 *   <li>{@code worlds} (ADR-012, reflective members): ProtocolLib's world and world-key converters,
 *       on the server thread, on real RESPAWN packets while the player is teleported through the
 *       three worlds, and in an inbound listener on a Netty thread.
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
            case "worlds" -> registerWorlds();
            case "converters" -> converters();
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
        if (mode.equals("worlds")) {
            worldsJoin(event.getPlayer());
            return;
        }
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

    // ---- converters: the CraftBukkit classes ProtocolLib and shaded Adventure look up by name
    // ----

    private interface Probe {
        Object run() throws Throwable;
    }

    private void probe(String label, Probe probe) {
        try {
            out("converter " + label + " = " + probe.run());
        } catch (Throwable e) {
            Throwable root = e;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            out(
                    "converter "
                            + label
                            + " ! "
                            + root.getClass().getSimpleName()
                            + ": "
                            + root.getMessage());
        }
    }

    private <T> Object roundTrip(EquivalentConverter<T> converter, T value) {
        Object generic = converter.getGeneric(value);
        return generic.getClass().getSimpleName() + " -> " + converter.getSpecific(generic);
    }

    private void converters() {
        particles("");
        sounds("");
        effects("");
        probe(
                "block-data",
                () -> {
                    var data =
                            com.comphenix.protocol.wrappers.WrappedBlockData.createData(
                                    org.bukkit.Material.OAK_STAIRS);
                    var back =
                            com.comphenix.protocol.wrappers.WrappedBlockData.fromHandle(
                                    data.getHandle());
                    data.setType(org.bukkit.Material.STONE);
                    return back.getType() + " " + back.getHandle() + " then " + data.getHandle();
                });
        probe(
                "legacy-data",
                () ->
                        com.comphenix.protocol.wrappers.WrappedBlockData.createData(
                                        org.bukkit.Material.STONE)
                                .getData());
        probe(
                "advancement",
                () -> {
                    var advancement = Bukkit.getAdvancement(NamespacedKey.minecraft("story/root"));
                    var converter = BukkitConverters.getAdvancementConverter();
                    return converter.getSpecific(converter.getGeneric(advancement)).getKey();
                });
        probe("trades-generic", () -> offers(trades()));
        probe(
                "trades-specific",
                () ->
                        BukkitConverters.getMerchantRecipeListConverter()
                                .getSpecific(trades())
                                .stream()
                                .map(back -> back.getResult() + " max=" + back.getMaxUses())
                                .toList());
        // Packet listeners call these from Netty threads.
        Thread thread =
                new Thread(() -> {
                    particles("async ");
                    sounds("async ");
                    effects("async ");
                    probe("async trades-generic", () -> offers(trades()));
                });
        thread.start();
        try {
            thread.join(20_000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        adventure();
    }

    private void particles(String prefix) {
        probe(prefix + "particle", () -> particle(org.bukkit.Particle.FLAME, null));
        probe(
                prefix + "particle-dust",
                () ->
                        particle(
                                org.bukkit.Particle.DUST,
                                new org.bukkit.Particle.DustOptions(org.bukkit.Color.RED, 2f)));
        probe(
                prefix + "particle-transition",
                () ->
                        particle(
                                org.bukkit.Particle.DUST_COLOR_TRANSITION,
                                new org.bukkit.Particle.DustTransition(
                                        org.bukkit.Color.RED, org.bukkit.Color.BLUE, 1.5f)));
        probe(
                prefix + "particle-block",
                () ->
                        particle(
                                org.bukkit.Particle.BLOCK,
                                org.bukkit.Material.OAK_STAIRS.createBlockData()));
        probe(
                prefix + "particle-item",
                () ->
                        particle(
                                org.bukkit.Particle.ITEM,
                                new org.bukkit.inventory.ItemStack(org.bukkit.Material.STICK, 3)));
        probe(
                prefix + "particle-color",
                () -> particle(org.bukkit.Particle.ENTITY_EFFECT, org.bukkit.Color.LIME));
        probe(prefix + "particle-roll", () -> particle(org.bukkit.Particle.SCULK_CHARGE, 0.5f));
        probe(prefix + "particle-delay", () -> particle(org.bukkit.Particle.SHRIEK, 7));
        probe(
                prefix + "particle-vibration",
                () ->
                        particle(
                                org.bukkit.Particle.VIBRATION,
                                new org.bukkit.Vibration(
                                        new org.bukkit.Vibration.Destination.BlockDestination(
                                                new Location(Bukkit.getWorlds().get(0), 1, 2, 3)),
                                        20)));
    }

    private void sounds(String prefix) {
        probe(
                prefix + "sound",
                () -> {
                    var converter = BukkitConverters.getSoundConverter();
                    Object generic = converter.getGeneric(org.bukkit.Sound.ENTITY_PIG_AMBIENT);
                    return read(generic, "getLocation") + " -> " + converter.getSpecific(generic);
                });
    }

    private void effects(String prefix) {
        probe(
                prefix + "effect",
                () -> {
                    var converter = BukkitConverters.getEffectTypeConverter();
                    Object generic = converter.getGeneric(org.bukkit.potion.PotionEffectType.SPEED);
                    var back = converter.getSpecific(generic);
                    return read(generic, "getDescriptionId")
                            + " -> "
                            + back.getKey()
                            + " same="
                            + (back == org.bukkit.potion.PotionEffectType.SPEED);
                });
    }

    /** The named no-argument getter of a game object, by reflection: its values, not its type. */
    private static Object read(Object target, String getter) throws ReflectiveOperationException {
        return target.getClass().getMethod(getter).invoke(target);
    }

    private static String reads(Object target, String... getters) {
        StringBuilder text = new StringBuilder();
        for (String getter : getters) {
            try {
                Object value = read(target, getter);
                text.append(' ').append(getter).append('=').append(value);
            } catch (ReflectiveOperationException e) {
                // The particle has no such value.
            }
        }
        return text.toString();
    }

    private <T> Object particle(org.bukkit.Particle particle, T data) {
        var wrapped = com.comphenix.protocol.wrappers.WrappedParticle.create(particle, data);
        Object handle = wrapped.getHandle();
        String values =
                reads(
                        handle,
                        "getColor",
                        "getFromColor",
                        "getToColor",
                        "getScale",
                        "getState",
                        "getItem",
                        "getRed",
                        "getGreen",
                        "getBlue",
                        "getAlpha",
                        "roll",
                        "getDelay",
                        "getArrivalInTicks");
        probe(
                "from " + handle.getClass().getSimpleName(),
                () -> {
                    var back = com.comphenix.protocol.wrappers.WrappedParticle.fromHandle(handle);
                    return back.getParticle();
                });
        return handle.getClass().getSimpleName() + values;
    }

    private Object trades() {
        org.bukkit.inventory.MerchantRecipe recipe =
                new org.bukkit.inventory.MerchantRecipe(
                        new org.bukkit.inventory.ItemStack(org.bukkit.Material.STICK, 2),
                        1,
                        7,
                        true,
                        3,
                        0.5f,
                        2,
                        -1);
        recipe.addIngredient(new org.bukkit.inventory.ItemStack(org.bukkit.Material.EMERALD, 4));
        recipe.addIngredient(new org.bukkit.inventory.ItemStack(org.bukkit.Material.BOOK));
        org.bukkit.inventory.MerchantRecipe plain =
                new org.bukkit.inventory.MerchantRecipe(
                        new org.bukkit.inventory.ItemStack(org.bukkit.Material.DIRT), 0, 2, false);
        plain.addIngredient(new org.bukkit.inventory.ItemStack(org.bukkit.Material.STONE));
        return BukkitConverters.getMerchantRecipeListConverter().getGeneric(List.of(recipe, plain));
    }

    private static List<String> offers(Object generic) {
        List<String> out = new ArrayList<>();
        for (Object offer : (List<?>) generic) {
            out.add(
                    reads(
                            offer,
                            "getBaseCostA",
                            "getCostB",
                            "getResult",
                            "getUses",
                            "getMaxUses",
                            "shouldRewardExp",
                            "getXp",
                            "getPriceMultiplier",
                            "getDemand",
                            "getSpecialPriceDiff"));
        }
        return out;
    }

    /**
     * What the Adventure copy PlaceholderAPI shades finds through PlaceholderAPI's own class
     * loader, so with that plugin's grant (none on Eris).
     */
    private void adventure() {
        var owner = getServer().getPluginManager().getPlugin("PlaceholderAPI");
        if (owner == null) {
            out("adventure PlaceholderAPI missing");
            return;
        }
        ClassLoader loader = owner.getClass().getClassLoader();
        for (String name : List.of("CraftRegistry", "boss.CraftBossBar")) {
            boolean found = true;
            try {
                Class.forName("org.bukkit.craftbukkit." + name, false, loader);
            } catch (ClassNotFoundException e) {
                found = false;
            }
            out("adventure " + name + " found=" + found);
        }
        String base = "me.clip.placeholderapi.libs.kyori.adventure.platform.bukkit.";
        for (String name :
                List.of("MinecraftComponentSerializer", "CraftBukkitAccess$Book_1_20_5")) {
            try {
                var method =
                        Class.forName(base + name, true, loader).getDeclaredMethod("isSupported");
                method.setAccessible(true);
                out("adventure " + name + " supported=" + method.invoke(null));
            } catch (ReflectiveOperationException e) {
                out("adventure " + name + " ! " + e);
            }
        }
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

    // ---- ADR-012 (reflective members): ProtocolLib's world converters ------------------------

    private static final String[] WORLDS = {"overworld", "the_nether", "the_end"};

    private volatile PacketContainer savedRespawn;
    private volatile Object savedLevel;

    private interface Step {
        String run() throws Exception;
    }

    /** One observation; a failure prints the class of what was thrown, so later steps still run. */
    private void step(String label, Step step) {
        String outcome;
        try {
            outcome = step.run();
        } catch (Throwable t) {
            outcome = "threw " + t.getClass().getName();
        }
        out(label + " " + outcome);
    }

    private static String key(World world) {
        return world == null ? "null" : world.getKey().toString();
    }

    private static World world(String name) {
        return Bukkit.getWorld(NamespacedKey.minecraft(name));
    }

    private void registerWorlds() {
        ProtocolLibrary.getProtocolManager()
                .addPacketListener(
                        new PacketAdapter(
                                this, ListenerPriority.NORMAL, PacketType.Play.Server.RESPAWN) {
                            @Override
                            public void onPacketSending(PacketEvent event) {
                                respawn(event.getPacket());
                            }
                        });
        ProtocolLibrary.getProtocolManager()
                .addPacketListener(
                        new PacketAdapter(
                                this,
                                ListenerPriority.NORMAL,
                                PacketType.Play.Client.CHAT_COMMAND) {
                            @Override
                            public void onPacketReceiving(PacketEvent event) {
                                netty();
                            }
                        });
    }

    private void worldsJoin(Player player) {
        later(
                20L,
                () -> {
                    player.setGameMode(GameMode.CREATIVE);
                    for (String name : WORLDS) {
                        step("w14 " + name, () -> convert(name));
                    }
                    step(
                            "w17 saved",
                            () -> {
                                savedLevel =
                                        BukkitConverters.getWorldConverter()
                                                .getGeneric(world("overworld"));
                                return "level=" + (savedLevel != null);
                            });
                });
        later(40L, () -> move(player, "the_nether"));
        later(80L, () -> move(player, "the_end"));
        later(120L, () -> move(player, "overworld"));
        later(
                150L,
                () -> {
                    out("w done");
                    // The test's client waits for this before it types its command.
                    player.sendMessage("plibworlds-done");
                });
    }

    private void later(long ticks, Runnable task) {
        Bukkit.getScheduler().runTaskLater(this, task, ticks);
    }

    private void move(Player player, String name) {
        step(
                "teleport " + name,
                () -> "" + player.teleport(new Location(world(name), 0.5, 100, 0.5)));
    }

    private String convert(String name) {
        World world = world(name);
        EquivalentConverter<World> converter = BukkitConverters.getWorldConverter();
        Object level = converter.getGeneric(world);
        World back = converter.getSpecific(level);
        return "same="
                + (back == world)
                + " key="
                + key(back)
                + " handle="
                + (back != null && converter.getGeneric(back) == level);
    }

    /** Runs on the thread that sends the packet (the server thread for a teleport). */
    private void respawn(PacketContainer packet) {
        boolean first = savedRespawn == null;
        if (first) {
            savedRespawn = packet;
        }
        step(
                "w15 sizes",
                () -> {
                    InternalStructure info = packet.getStructures().read(0);
                    return "structures="
                            + packet.getStructures().size()
                            + " worldKeys="
                            + info.getWorldKeys().size()
                            + " modifier="
                            + info.getModifier().size();
                });
        step("w15 read", () -> key(packet.getStructures().read(0).getWorldKeys().read(0)));
        if (first) {
            for (String name : WORLDS) {
                write(packet, name);
            }
        }
    }

    /** Writes a world as the key, prints what reads back, and puts the raw key object back. */
    private void write(PacketContainer packet, String name) {
        InternalStructure info = packet.getStructures().read(0);
        int index = -1;
        Object raw = null;
        for (int i = 0; i < info.getModifier().size(); i++) {
            Object value = info.getModifier().read(i);
            if (value != null && value.getClass().getName().endsWith(".ResourceKey")) {
                index = i;
                raw = value;
            }
        }
        if (raw == null) {
            out("w16 write " + name + " no raw key");
            return;
        }
        try {
            step(
                    "w16 write " + name,
                    () -> {
                        info.getWorldKeys().write(0, world(name));
                        return "read back " + key(info.getWorldKeys().read(0));
                    });
        } finally {
            int at = index;
            Object original = raw;
            step(
                    "w16 restore " + name,
                    () -> {
                        info.getModifier().write(at, original);
                        return "same=" + (info.getModifier().read(at) == original);
                    });
        }
    }

    /** The inbound listener: off the server thread. */
    private void netty() {
        out("w17 primary=" + Bukkit.isPrimaryThread());
        step("w17 world", () -> key(BukkitConverters.getWorldConverter().getSpecific(savedLevel)));
        step("w17 key", () -> key(savedRespawn.getStructures().read(0).getWorldKeys().read(0)));
    }
}
