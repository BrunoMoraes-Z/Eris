// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BossBarBridge;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.bossevents.CustomBossEvent;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.BossEvent;

/**
 * One {@link ServerBossEvent}. Its viewers are {@code ServerPlayer} objects, and the game makes a
 * new one at each respawn and each login, so here a viewer is known by UUID and a session by its
 * {@code connection} (ADR-053). A player leaves the server without any listener of ours: every
 * write first drops the entries of those who did.
 */
final class McBossBar implements BossBarBridge {

    private final ErisGameBridge bridge;
    private final ServerBossEvent event;

    McBossBar(ErisGameBridge bridge, ServerBossEvent event) {
        this.bridge = bridge;
        this.event = event;
    }

    @Override
    public UUID id() {
        return event.getId();
    }

    @Override
    public Optional<String> key() {
        return event instanceof CustomBossEvent custom
                ? Optional.of(custom.getTextId().toString())
                : Optional.empty();
    }

    @Override
    public String titleJson() {
        return Texts.toJson(event.getName(), bridge.server().registryAccess());
    }

    @Override
    public void setTitleJson(String componentJson) {
        beforeWrite("boss bar title");
        Component title = Texts.json(componentJson, bridge.server().registryAccess());
        event.setName(title);
    }

    @Override
    public Color color() {
        return Color.valueOf(event.getColor().name());
    }

    @Override
    public void setColor(Color color) {
        beforeWrite("boss bar color");
        event.setColor(color(color));
    }

    @Override
    public Overlay overlay() {
        return Overlay.valueOf(event.getOverlay().name());
    }

    @Override
    public void setOverlay(Overlay overlay) {
        beforeWrite("boss bar overlay");
        event.setOverlay(overlay(overlay));
    }

    @Override
    public float progress() {
        return event.getProgress();
    }

    @Override
    public void setProgress(float progress) {
        beforeWrite("boss bar progress");
        event.setProgress(progress);
    }

    @Override
    public boolean hasFlag(Flag flag) {
        return switch (flag) {
            case DARKEN_SCREEN -> event.shouldDarkenScreen();
            case PLAY_BOSS_MUSIC -> event.shouldPlayBossMusic();
            case CREATE_WORLD_FOG -> event.shouldCreateWorldFog();
        };
    }

    @Override
    public void setFlag(Flag flag, boolean set) {
        beforeWrite("boss bar flag");
        apply(event, flag, set);
    }

    @Override
    public boolean visible() {
        return event.isVisible();
    }

    @Override
    public void setVisible(boolean visible) {
        beforeWrite("boss bar visibility");
        event.setVisible(visible);
    }

    @Override
    public List<PlayerBridge> viewers() {
        PlayerList list = bridge.server().getPlayerList();
        Map<UUID, PlayerBridge> viewers = new LinkedHashMap<>();
        for (ServerPlayer entry : entries()) {
            ServerPlayer current = list.getPlayer(entry.getUUID());
            if (current != null && current.connection == entry.connection) {
                viewers.put(current.getUUID(), bridge.wrap(current));
            }
        }
        return List.copyOf(viewers.values());
    }

    @Override
    public void addViewer(PlayerBridge player) {
        beforeWrite("boss bar viewer");
        if (player.machine().isPresent()) {
            return; // by UUID this would be the owner of the machine
        }
        ServerPlayer current = bridge.server().getPlayerList().getPlayer(player.uuid());
        if (current == null || current.connection == null) {
            return;
        }
        for (ServerPlayer entry : entries()) {
            // Left over after beforeWrite: the same session, the player died since it was added.
            if (entry.getUUID().equals(current.getUUID())) {
                return;
            }
        }
        event.addPlayer(current);
    }

    @Override
    public void removeViewer(PlayerBridge player) {
        beforeWrite("boss bar viewer");
        if (player.machine().isPresent()) {
            return;
        }
        UUID uuid = player.uuid();
        boolean found = false;
        for (ServerPlayer entry : entries()) {
            if (entry.getUUID().equals(uuid)) {
                event.removePlayer(entry);
                found = true;
            }
        }
        // A keyed bar remembers UUIDs apart from the objects: forget this one too. The UUID of a
        // player who is offline cannot be reached.
        if (!found && event instanceof CustomBossEvent) {
            ServerPlayer current = bridge.server().getPlayerList().getPlayer(uuid);
            if (current != null && current.connection != null) {
                event.removePlayer(current);
            }
        }
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof McBossBar bar && bar.event == event;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(event);
    }

    @Override
    public String toString() {
        return "BossBar{" + key().orElseGet(() -> id().toString()) + "}";
    }

    /** A copy of the viewer objects. */
    private List<ServerPlayer> entries() {
        return McBossBars.read(() -> McBossBars.copy(event.getPlayers()), List.of());
    }

    /**
     * Demands the server thread and drops the viewers who left. {@code PlayerList#getPlayer} still
     * answers the old object, with the same connection, while a respawn runs; {@code getPlayers()}
     * does not list the player then.
     */
    private void beforeWrite(String operation) {
        bridge.requireMainThread(operation);
        PlayerList list = bridge.server().getPlayerList();
        for (ServerPlayer entry : entries()) {
            ServerPlayer current = list.getPlayer(entry.getUUID());
            if (current != null && current.connection == entry.connection) {
                continue;
            }
            if (event instanceof CustomBossEvent custom) {
                // Keeps the remembered UUID, so the bar comes back when the player does.
                custom.onPlayerDisconnect(entry);
            } else {
                event.removePlayer(entry);
            }
        }
    }

    static BossEvent.BossBarColor color(Color color) {
        return BossEvent.BossBarColor.valueOf(color.name());
    }

    static BossEvent.BossBarOverlay overlay(Overlay overlay) {
        return BossEvent.BossBarOverlay.valueOf(overlay.name());
    }

    static void apply(BossEvent event, Flag flag, boolean set) {
        switch (flag) {
            case DARKEN_SCREEN -> event.setDarkenScreen(set);
            case PLAY_BOSS_MUSIC -> event.setPlayBossMusic(set);
            case CREATE_WORLD_FOG -> event.setCreateWorldFog(set);
        }
    }
}
