// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import com.mojang.serialization.Dynamic;
import dev.brms.eris.bridge.WorldCreation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.util.datafix.DataFixers;

/** Reading and writing the {@code level.dat} of a plugin world. Reading changes nothing. */
final class LevelDatFile {

    static final String NAME = "level.dat";
    static final String OLD_NAME = "level.dat_old";

    /** The version of the Anvil format; anything else is a world this game cannot load. */
    private static final int ANVIL = 19133;

    private LevelDatFile() {}

    /**
     * @param data the {@code Data} compound, brought to this game version
     * @param fromBackup it was read from {@code level.dat_old}
     */
    record Stored(CompoundTag data, boolean fromBackup) {}

    /** Empty when the folder has neither file. */
    static Optional<Stored> read(Path folder) throws WorldRefusal {
        Path current = folder.resolve(NAME);
        Path old = folder.resolve(OLD_NAME);
        Exception failure = null;
        for (Path file : new Path[] {current, old}) {
            if (!Files.exists(file)) {
                continue;
            }
            CompoundTag data;
            try {
                CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.create(104_857_600L));
                if (!root.contains("Data", Tag.TAG_COMPOUND)) {
                    throw new IOException(file + " has no Data");
                }
                data = root.getCompound("Data");
            } catch (IOException | RuntimeException e) {
                failure = e;
                continue;
            }
            return Optional.of(new Stored(upgrade(file, data), file.equals(old)));
        }
        if (failure == null) {
            return Optional.empty();
        }
        throw new WorldRefusal(
                WorldCreation.Reason.UNREADABLE,
                "Neither " + NAME + " nor " + OLD_NAME + " of " + folder + " can be read",
                failure);
    }

    private static CompoundTag upgrade(Path file, CompoundTag data) throws WorldRefusal {
        int version = NbtUtils.getDataVersion(data, -1);
        if (version > SharedConstants.getCurrentVersion().getDataVersion().getVersion()) {
            throw new WorldRefusal(
                    WorldCreation.Reason.UNREADABLE,
                    file + " was saved by a newer version of Minecraft");
        }
        if (data.getInt("version") != ANVIL) {
            throw new WorldRefusal(
                    WorldCreation.Reason.UNREADABLE, file + " is not in the Anvil format");
        }
        try {
            Dynamic<Tag> fixed =
                    DataFixTypes.LEVEL.updateToCurrentVersion(
                            DataFixers.getDataFixer(),
                            new Dynamic<>(NbtOps.INSTANCE, data),
                            version);
            // The player of a single-player world is written back, so it is brought up too.
            fixed =
                    fixed.update(
                            "Player",
                            player ->
                                    DataFixTypes.PLAYER.updateToCurrentVersion(
                                            DataFixers.getDataFixer(), player, version));
            fixed =
                    fixed.update(
                            "WorldGenSettings",
                            settings ->
                                    DataFixTypes.WORLD_GEN_SETTINGS.updateToCurrentVersion(
                                            DataFixers.getDataFixer(), settings, version));
            return (CompoundTag) fixed.getValue();
        } catch (RuntimeException e) {
            throw new WorldRefusal(
                    WorldCreation.Reason.UNREADABLE, file + " cannot be brought up to date", e);
        }
    }

    /** Writes as the game does: a new file, then the current one becomes the backup. */
    static void write(Path folder, CompoundTag root) throws IOException {
        Path temporary = Files.createTempFile(folder, "level", ".dat");
        NbtIo.writeCompressed(root, temporary);
        // safeReplaceFile drops the answer, and a failed write must not pass as saved.
        if (!Util.safeReplaceOrMoveFile(
                folder.resolve(NAME), temporary, folder.resolve(OLD_NAME), false)) {
            throw new IOException("Could not replace " + folder.resolve(NAME));
        }
    }
}
