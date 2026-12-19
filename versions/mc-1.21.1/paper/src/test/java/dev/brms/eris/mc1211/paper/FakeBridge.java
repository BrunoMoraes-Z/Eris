// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandBridge;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.EntityHooks;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.OfflinePlayerDirectory;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerChangedWorld;
import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.PlayerJoin;
import dev.brms.eris.bridge.PlayerKick;
import dev.brms.eris.bridge.PlayerLogin;
import dev.brms.eris.bridge.PlayerPreLogin;
import dev.brms.eris.bridge.PlayerQuit;
import dev.brms.eris.bridge.PlayerRespawn;
import dev.brms.eris.bridge.ProfileBridge;
import dev.brms.eris.bridge.ServerInfoBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.bridge.TickSource;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.bridge.WorldDirectory;
import dev.brms.eris.bridge.WorldHooks;
import dev.brms.eris.bridge.WorldLoad;
import dev.brms.eris.bridge.WorldUnload;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** A game bridge with no game behind it: records messages, runs ticks and fires hooks on demand. */
final class FakeBridge implements GameBridge {

    /** A sender that records what it is sent. */
    static class FakeSender implements CommandSenderBridge {
        final String name;
        final List<String> messages = new CopyOnWriteArrayList<>();

        FakeSender(String name) {
            this.name = name;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void sendMessage(String legacyText) {
            messages.add(legacyText);
        }

        @Override
        public void sendComponent(String componentJson) {
            messages.add("json:" + componentJson);
        }

        @Override
        public boolean hasPermission(String permission) {
            return true;
        }
    }

    static final class FakePlayer extends FakeSender implements PlayerBridge {
        private final UUID uuid;
        final List<String> kicked = new CopyOnWriteArrayList<>();

        FakePlayer(String name) {
            super(name);
            this.uuid =
                    UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        @Override
        public UUID uuid() {
            return uuid;
        }

        @Override
        public Object nativeHandle() {
            return null;
        }

        @Override
        public int entityId() {
            throw new UnsupportedOperationException("M2 fake: entityId");
        }

        @Override
        public String typeKey() {
            throw new UnsupportedOperationException("M2 fake: typeKey");
        }

        @Override
        public LocationRecord location() {
            throw new UnsupportedOperationException("M2 fake: location");
        }

        @Override
        public Vec3d velocity() {
            throw new UnsupportedOperationException("M2 fake: velocity");
        }

        @Override
        public void setVelocity(Vec3d velocity) {
            throw new UnsupportedOperationException("M2 fake: setVelocity");
        }

        @Override
        public String worldKey() {
            throw new UnsupportedOperationException("M2 fake: worldKey");
        }

        @Override
        public Optional<WorldBridge> world() {
            throw new UnsupportedOperationException("M2 fake: world");
        }

        @Override
        public boolean isAlive() {
            throw new UnsupportedOperationException("M2 fake: isAlive");
        }

        @Override
        public Optional<String> customName() {
            throw new UnsupportedOperationException("M2 fake: customName");
        }

        @Override
        public void setCustomName(String legacyText) {
            throw new UnsupportedOperationException("M2 fake: setCustomName");
        }

        @Override
        public void remove() {
            throw new UnsupportedOperationException("M2 fake: remove");
        }

        @Override
        public List<EntityBridge> passengers() {
            throw new UnsupportedOperationException("M2 fake: passengers");
        }

        @Override
        public Optional<EntityBridge> vehicle() {
            throw new UnsupportedOperationException("M2 fake: vehicle");
        }

        @Override
        public boolean teleport(TeleportRequest request) {
            throw new UnsupportedOperationException("M2 fake: teleport");
        }

        @Override
        public CompletableFuture<Boolean> teleportAsync(TeleportRequest request) {
            throw new UnsupportedOperationException("M2 fake: teleportAsync");
        }

        @Override
        public double health() {
            throw new UnsupportedOperationException("M2 fake: health");
        }

        @Override
        public double maxHealth() {
            throw new UnsupportedOperationException("M2 fake: maxHealth");
        }

        @Override
        public void setHealth(double health) {
            throw new UnsupportedOperationException("M2 fake: setHealth");
        }

        @Override
        public GameModeKind gameMode() {
            throw new UnsupportedOperationException("M2 fake: gameMode");
        }

        @Override
        public void setGameMode(GameModeKind mode) {
            throw new UnsupportedOperationException("M2 fake: setGameMode");
        }

        @Override
        public int foodLevel() {
            throw new UnsupportedOperationException("M2 fake: foodLevel");
        }

        @Override
        public void setFoodLevel(int level) {
            throw new UnsupportedOperationException("M2 fake: setFoodLevel");
        }

        @Override
        public float saturation() {
            throw new UnsupportedOperationException("M2 fake: saturation");
        }

        @Override
        public void setSaturation(float saturation) {
            throw new UnsupportedOperationException("M2 fake: setSaturation");
        }

        @Override
        public boolean allowFlight() {
            throw new UnsupportedOperationException("M2 fake: allowFlight");
        }

        @Override
        public void setAllowFlight(boolean allow) {
            throw new UnsupportedOperationException("M2 fake: setAllowFlight");
        }

        @Override
        public boolean isFlying() {
            throw new UnsupportedOperationException("M2 fake: isFlying");
        }

        @Override
        public void setFlying(boolean flying) {
            throw new UnsupportedOperationException("M2 fake: setFlying");
        }

        @Override
        public void kick(String legacyReason) {
            kicked.add(legacyReason);
        }

        @Override
        public Optional<LocationRecord> respawnPoint() {
            throw new UnsupportedOperationException("M2 fake: respawnPoint");
        }
    }

    static final class FakeHook<E> implements HookPoint<E> {
        private final List<Consumer<? super E>> handlers = new CopyOnWriteArrayList<>();

        @Override
        public Subscription subscribe(Consumer<? super E> handler) {
            handlers.add(handler);
            return () -> handlers.remove(handler);
        }

        @Override
        public boolean hasSubscribers() {
            return !handlers.isEmpty();
        }

        void fire(E event) {
            handlers.forEach(h -> h.accept(event));
        }
    }

    private final Thread mainThread = Thread.currentThread();
    private final List<Runnable> tickSubscribers = new CopyOnWriteArrayList<>();
    private long ticks;

    final FakePermissions permissions = new FakePermissions();
    final FakeDirectory directory = new FakeDirectory(this, permissions);
    final FakeProfiles profiles = new FakeProfiles();
    final FakeServerInfo serverInfo = new FakeServerInfo(this);
    final FakeSender console = new FakeSender("CONSOLE");
    final List<FakePlayer> online = new ArrayList<>();
    final Map<String, CommandHandler> commands = new ConcurrentHashMap<>();
    final FakeHook<PlayerJoin> join = new FakeHook<>();
    final FakeHook<PlayerQuit> quit = new FakeHook<>();
    final FakeHook<PlayerChat> chat = new FakeHook<>();
    final FakeHook<PlayerChangedWorld> changedWorld = new FakeHook<>();
    final FakeHook<PlayerRespawn> respawn = new FakeHook<>();
    final FakeHook<PlayerPreLogin> preLogin = new FakeHook<>();
    final FakeHook<PlayerLogin> login = new FakeHook<>();
    final FakeHook<PlayerKick> kick = new FakeHook<>();
    final FakeHook<WorldLoad> worldLoad = new FakeHook<>();
    final FakeHook<WorldUnload> worldUnload = new FakeHook<>();
    final FakeHook<EntitySpawn> entitySpawn = new FakeHook<>();
    final FakeHook<EntityDeath> entityDeath = new FakeHook<>();
    final FakeHook<EntityTeleport> entityTeleport = new FakeHook<>();

    void tick(int count) {
        for (int i = 0; i < count; i++) {
            ticks++;
            tickSubscribers.forEach(Runnable::run);
        }
    }

    FakePlayer connect(String name) {
        FakePlayer player = new FakePlayer(name);
        online.add(player);
        directory.known(player.uuid(), name);
        join.fire(new PlayerJoin(player));
        return player;
    }

    boolean dispatch(CommandSenderBridge sender, String line) {
        String[] parts = line.split(" ");
        CommandHandler handler = commands.get(parts[0]);
        if (handler == null) {
            return false;
        }
        String[] args = java.util.Arrays.copyOfRange(parts, 1, parts.length);
        return handler.execute(sender, parts[0], args);
    }

    @Override
    public PermissionsBridge permissions() {
        return permissions;
    }

    @Override
    public OfflinePlayerDirectory offlinePlayers() {
        return directory;
    }

    @Override
    public ProfileBridge profiles() {
        return profiles;
    }

    @Override
    public ServerInfoBridge serverInfo() {
        return serverInfo;
    }

    @Override
    public String serverName() {
        return "Eris";
    }

    @Override
    public String minecraftVersion() {
        return "1.21.1";
    }

    @Override
    public String serverVersion() {
        return "test";
    }

    @Override
    public List<PlayerBridge> onlinePlayers() {
        return List.copyOf(online);
    }

    @Override
    public Optional<PlayerBridge> player(UUID uuid) {
        return online.stream()
                .filter(p -> p.uuid().equals(uuid))
                .map(p -> (PlayerBridge) p)
                .findFirst();
    }

    @Override
    public CommandSenderBridge console() {
        return console;
    }

    @Override
    public CommandBridge commands() {
        return (name, aliases, handler) -> {
            commands.put(name, handler);
            aliases.forEach(alias -> commands.put(alias, handler));
            return () -> {
                commands.remove(name, handler);
                aliases.forEach(alias -> commands.remove(alias, handler));
            };
        };
    }

    @Override
    public TickSource ticks() {
        return new TickSource() {
            @Override
            public Subscription subscribe(Runnable onTick) {
                tickSubscribers.add(onTick);
                return () -> tickSubscribers.remove(onTick);
            }

            @Override
            public long currentTick() {
                return ticks;
            }

            @Override
            public boolean isMainThread() {
                return Thread.currentThread() == mainThread;
            }
        };
    }

    @Override
    public PlayerHooks hooks() {
        return new PlayerHooks() {
            @Override
            public HookPoint<PlayerJoin> join() {
                return join;
            }

            @Override
            public HookPoint<PlayerQuit> quit() {
                return quit;
            }

            @Override
            public HookPoint<PlayerChat> chat() {
                return chat;
            }

            @Override
            public HookPoint<PlayerChangedWorld> changedWorld() {
                return changedWorld;
            }

            @Override
            public HookPoint<PlayerRespawn> respawn() {
                return respawn;
            }

            @Override
            public HookPoint<PlayerPreLogin> preLogin() {
                return preLogin;
            }

            @Override
            public HookPoint<PlayerLogin> login() {
                return login;
            }

            @Override
            public HookPoint<PlayerKick> kick() {
                return kick;
            }
        };
    }

    @Override
    public WorldDirectory worlds() {
        throw new UnsupportedOperationException("M2 fake: worlds");
    }

    @Override
    public WorldHooks worldHooks() {
        return new WorldHooks() {
            @Override
            public HookPoint<WorldLoad> load() {
                return worldLoad;
            }

            @Override
            public HookPoint<WorldUnload> unload() {
                return worldUnload;
            }
        };
    }

    @Override
    public EntityHooks entityHooks() {
        return new EntityHooks() {
            @Override
            public HookPoint<EntitySpawn> spawn() {
                return entitySpawn;
            }

            @Override
            public HookPoint<EntityDeath> death() {
                return entityDeath;
            }

            @Override
            public HookPoint<EntityTeleport> teleport() {
                return entityTeleport;
            }
        };
    }
}
