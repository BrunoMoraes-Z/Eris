// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.bridge.WorldCreation;
import dev.brms.eris.bridge.WorldEnvironment;
import dev.brms.eris.bridge.WorldLifecycle;
import dev.brms.eris.bridge.WorldRequest;
import dev.brms.eris.mc1211.platform.world.PluginWorld;
import dev.brms.eris.mc1211.platform.world.RuntimeLevel;
import dev.brms.eris.mc1211.platform.world.RuntimeLevels;
import dev.brms.eris.mc1211.platform.world.ServerContext;
import dev.brms.eris.mc1211.platform.world.WorldNameRules;
import dev.brms.eris.mc1211.platform.world.WorldRefusal;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Creates the worlds of plugins (ADR-068 section 6): every check before anything is written, then
 * {@link RuntimeLevels}. Unloading is not built yet.
 */
final class ErisWorldLifecycle implements WorldLifecycle {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    private final MinecraftServer server;
    private final McWorlds worlds;
    private final ErisWorldHooks hooks;
    private final Path container;
    private final BooleanSupplier enabled;

    ErisWorldLifecycle(
            MinecraftServer server,
            McWorlds worlds,
            ErisWorldHooks hooks,
            Path container,
            BooleanSupplier enabled) {
        this.server = server;
        this.worlds = worlds;
        this.hooks = hooks;
        this.container = container;
        this.enabled = enabled;
    }

    @Override
    public WorldCreation create(WorldRequest request) {
        if (!server.isSameThread()) {
            throw new IllegalStateException("A world can only be created on the server thread");
        }
        if (!enabled.getAsBoolean()) {
            return refused(
                    WorldCreation.Reason.SWITCHED_OFF,
                    "Creating worlds is switched off: set create-worlds = true in [plugins] of"
                            + " eris.toml");
        }
        if (server.overworld() == null) {
            return refused(WorldCreation.Reason.NO_WORLDS_YET, "No world is loaded yet");
        }
        // The server walks its map of levels while it saves them.
        if (server.isCurrentlySaving()) {
            return refused(
                    WorldCreation.Reason.SAVING,
                    "A world cannot be created while worlds are saved");
        }
        if (request.environment() == WorldEnvironment.CUSTOM) {
            return refused(
                    WorldCreation.Reason.FAILED,
                    "A world cannot be created with the CUSTOM environment");
        }
        ResourceLocation id = ResourceLocation.tryParse(request.key());
        if (id == null || id.getPath().isEmpty()) {
            return refused(WorldCreation.Reason.NAME, "Not a world key: " + request.key());
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        ServerLevel sameKey = server.getLevel(key);
        Optional<WorldBridge> sameName = worlds.byName(request.name());
        if (sameKey != null || sameName.isPresent()) {
            boolean same =
                    sameKey != null
                            && sameName.isPresent()
                            && sameName.get().key().equals(id.toString())
                            && !(sameKey instanceof RuntimeLevel made && made.creating());
            return same
                    ? new WorldCreation.Ready(sameName.get())
                    : refused(
                            WorldCreation.Reason.NAME_OR_KEY_TAKEN,
                            "A loaded world already has the name "
                                    + request.name()
                                    + " or the key "
                                    + id);
        }
        // Still to be loaded: a plugin can ask while the server is making its own levels.
        if (server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).containsKey(id)) {
            return refused(
                    WorldCreation.Reason.NAME_OR_KEY_TAKEN,
                    "The key " + id + " is that of a dimension of the server");
        }
        try {
            List<Path> loaded = loadedFolders();
            Path folder = WorldNameRules.folder(request.name(), container, loaded);
            if (uidInUse(folder)) {
                return refused(
                        WorldCreation.Reason.DUPLICATE_UID,
                        "The uid.dat of " + folder + " is that of a loaded world");
            }
            PluginWorld world =
                    PluginWorld.open(ServerContext.of(server), request, container, loaded);
            return new WorldCreation.Ready(build(world, request));
        } catch (WorldRefusal refusal) {
            return refusal.asCreation();
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable t) {
            // A mod's listener can throw anything, a LinkageError included.
            LOGGER.error("Failed to create the world {}", request.name(), t);
            return refused(
                    WorldCreation.Reason.FAILED,
                    "The world " + request.name() + " could not be created: " + t);
        }
    }

    private WorldBridge build(PluginWorld world, WorldRequest request) {
        McWorld[] made = new McWorld[1];
        boolean done = false;
        try {
            RuntimeLevels.create(
                    server,
                    world,
                    request,
                    new RuntimeLevels.Creation() {
                        @Override
                        public void registered(RuntimeLevel level) {
                            made[0] = worlds.attachCreated(level);
                            hooks.fireInit(made[0]);
                        }

                        @Override
                        public void ready(RuntimeLevel level) {
                            hooks.fireLoad(made[0]);
                        }
                    });
            done = true;
            return made[0];
        } finally {
            if (!done && made[0] != null) {
                worlds.forget(made[0]);
            }
        }
    }

    /** The main world, which holds the vanilla and mod dimensions, and every created world. */
    private List<Path> loadedFolders() {
        List<Path> folders = new ArrayList<>();
        folders.add(server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize());
        for (ServerLevel level : server.getAllLevels()) {
            if (level instanceof RuntimeLevel made) {
                folders.add(made.folder());
            }
        }
        return folders;
    }

    /** Reading only: a folder without the file gets its UUID when the world is attached. */
    private boolean uidInUse(Path folder) {
        Path file = folder.resolve(WorldNames.UID_FILE);
        if (!Files.isRegularFile(file)) {
            return false;
        }
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
            return worlds.byUuid(new UUID(in.readLong(), in.readLong())).isPresent();
        } catch (IOException e) {
            return false;
        }
    }

    private static WorldCreation refused(WorldCreation.Reason reason, String detail) {
        return new WorldCreation.Refused(reason, detail);
    }

    @Override
    public boolean canUnload(String worldKey) {
        return false;
    }

    @Override
    public boolean unload(String worldKey, boolean save) {
        throw new UnsupportedOperationException("WorldLifecycle#unload");
    }
}
