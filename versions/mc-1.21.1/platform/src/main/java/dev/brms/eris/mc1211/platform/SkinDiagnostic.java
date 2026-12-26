// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The opt-in skin diagnostic of {@code eris.toml} ({@code [diagnostics] skin}): logs what each
 * connection is sent about player skins. It only reads the packets; property values and signatures
 * are never logged, only their presence, length and a short hash.
 *
 * <p>The handler sits right before the packet encoder, so it sees what plugins and mods left in the
 * packet. A library that rewrites the bytes after the encoder is not seen.
 */
final class SkinDiagnostic extends ChannelOutboundHandlerAdapter {

    private static final String HANDLER = "eris_skin_diagnostic";
    private static final Logger LOGGER = LoggerFactory.getLogger(ErisPlatform.MOD_ID);

    private final UUID viewer;
    private final String viewerName;

    private SkinDiagnostic(GameProfile viewer) {
        this.viewer = viewer.getId();
        this.viewerName = viewer.getName();
    }

    /** Whether the file asks for the diagnostic; a missing or unreadable file means no. */
    static boolean enabled(Path file, Logger logger) {
        try {
            return ErisConfigFile.read(file)
                    .getBoolean(
                            ErisConfigDefaults.DIAGNOSTICS,
                            "skin",
                            ErisConfigDefaults.DIAGNOSTICS_SKIN);
        } catch (IOException | RuntimeException e) {
            logger.warn("Eris could not read {}; the skin diagnostic stays off", file, e);
            return false;
        }
    }

    static void onRegisterConfigurationTasks(RegisterConfigurationTasksEvent event) {
        if (!(event.getListener() instanceof ServerConfigurationPacketListenerImpl listener)) {
            return;
        }
        GameProfile profile = listener.getOwner();
        LOGGER.info(
                "skin-diagnostic: {} login profile, uuid {} (version {}): {}",
                profile.getName(),
                profile.getId(),
                profile.getId().version(),
                describe(profile));
        ChannelPipeline pipeline = listener.getConnection().channel().pipeline();
        if (pipeline.get("encoder") != null && pipeline.get(HANDLER) == null) {
            pipeline.addAfter("encoder", HANDLER, new SkinDiagnostic(profile));
        }
    }

    @Override
    public void write(ChannelHandlerContext context, Object message, ChannelPromise promise)
            throws Exception {
        try {
            if (message instanceof ClientboundBundlePacket bundle) {
                bundle.subPackets().forEach(this::log);
            } else if (message instanceof Packet<?> packet) {
                log(packet);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("skin-diagnostic: could not read a packet for {}", viewerName, e);
        }
        super.write(context, message, promise);
    }

    private void log(Packet<?> packet) {
        if (packet instanceof ClientboundPlayerInfoUpdatePacket update) {
            if (!update.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER)) {
                return;
            }
            for (ClientboundPlayerInfoUpdatePacket.Entry entry : update.entries()) {
                LOGGER.info(
                        "skin-diagnostic: to {}: player-info add for {} (uuid {}): {}",
                        viewerName,
                        viewer.equals(entry.profileId()) ? "themselves" : "another entry",
                        entry.profileId(),
                        entry.profile() == null ? "no profile" : describe(entry.profile()));
            }
        } else if (packet instanceof ClientboundPlayerInfoRemovePacket remove) {
            LOGGER.info(
                    "skin-diagnostic: to {}: player-info remove {}{}",
                    viewerName,
                    remove.profileIds(),
                    remove.profileIds().contains(viewer) ? " (includes themselves)" : "");
        } else if (packet instanceof ClientboundRespawnPacket) {
            LOGGER.info("skin-diagnostic: to {}: respawn", viewerName);
        }
    }

    /** Presence and short hashes of the textures properties of a profile, never the values. */
    static String describe(GameProfile profile) {
        StringBuilder text = new StringBuilder();
        for (Property property : profile.getProperties().get("textures")) {
            if (!text.isEmpty()) {
                text.append("; ");
            }
            text.append("textures value ")
                    .append(digest(property.value()))
                    .append(", signature ")
                    .append(
                            property.signature() == null
                                    ? "absent"
                                    : "present " + digest(property.signature()));
        }
        return text.isEmpty() ? "no textures" : text.toString();
    }

    private static String digest(String value) {
        try {
            byte[] hash =
                    MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 4) + " (" + value.length() + " chars)";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
