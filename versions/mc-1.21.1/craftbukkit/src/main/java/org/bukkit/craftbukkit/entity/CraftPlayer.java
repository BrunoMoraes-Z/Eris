// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.PlayerBridge;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Player;

/**
 * The {@code Player} of a server with the CraftBukkit facade (ADR-012). Plugins cast a {@code
 * Player} to this class and call {@link #getHandle()}, which returns the live {@code ServerPlayer}
 * (Paper 1.21.1: {@code public ServerPlayer getHandle()}). The class is not final, as in Paper.
 *
 * <p>Off the main thread {@code getHandle()} returns the last handle seen on the main thread, and
 * after a respawn the new player object the platform handed over (ADR-009 Amendment J).
 *
 * <p>The object is the one the Paper binding created for the player, so identity holds: one wrapper
 * per live player.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
@org.bukkit.configuration.serialization.SerializableAs("Player")
public class CraftPlayer extends CraftHumanEntity implements Player {

    public CraftPlayer(CraftServer server, PlayerBridge player) {
        super(server, player);
    }

    /**
     * The live game object. The game replaces it on respawn and dimension change, so it is read
     * from the game each time; after the player left, the last one is returned, as Paper does.
     *
     * @throws IllegalStateException when the player has no handle yet and the game has none
     */
    @Override
    public ServerPlayer getHandle() {
        return (ServerPlayer) super.getHandle();
    }

    /**
     * Paper's {@code private void refreshPlayer()} (build 133), which SkinsRestorer 15.12.7 probes
     * with {@code getDeclaredMethod("refreshPlayer")} before it takes its Paper path ({@code
     * SRBukkitInit#hasPaperMethods}) and its legacy Paper refresher invokes after {@code
     * setAccessible}. Paper's body, read with {@code javap -c}: a respawn packet with keep byte 3,
     * abilities, a teleport to the current location, permission level, level info, all player info,
     * experience, then one effect packet per effect. Here the call re-applies the live profile
     * through {@link #setPlayerProfile}, which runs that same sequence for the player and also
     * hides and shows it to the players who see it (ADR-035). Known difference: Paper's method does
     * only the self part; the extra viewer refresh is harmless when the profile is unchanged.
     */
    private void refreshPlayer() {
        setPlayerProfile(getPlayerProfile());
    }

    // The generated base forwards only the abstract methods of Player. These are default methods
    // of Audience that do nothing, so without an override the call would be lost (ADR-053).

    @Override
    public void showBossBar(net.kyori.adventure.bossbar.BossBar bar) {
        playerDelegate().showBossBar(bar);
    }

    @Override
    public void hideBossBar(net.kyori.adventure.bossbar.BossBar bar) {
        playerDelegate().hideBossBar(bar);
    }

    @Override
    public void openBook(net.kyori.adventure.inventory.Book book) {
        playerDelegate().openBook(book);
    }

    // Action bar, titles, tab list texts and sounds (ADR-056).

    @Override
    public void sendActionBar(net.kyori.adventure.text.Component message) {
        playerDelegate().sendActionBar(message);
    }

    @Override
    public void showTitle(net.kyori.adventure.title.Title title) {
        playerDelegate().showTitle(title);
    }

    @Override
    public <T> void sendTitlePart(net.kyori.adventure.title.TitlePart<T> part, T value) {
        playerDelegate().sendTitlePart(part, value);
    }

    @Override
    public void clearTitle() {
        playerDelegate().clearTitle();
    }

    @Override
    public void sendPlayerListHeader(net.kyori.adventure.text.Component header) {
        playerDelegate().sendPlayerListHeader(header);
    }

    @Override
    public void sendPlayerListFooter(net.kyori.adventure.text.Component footer) {
        playerDelegate().sendPlayerListFooter(footer);
    }

    @Override
    public void sendPlayerListHeaderAndFooter(
            net.kyori.adventure.text.Component header, net.kyori.adventure.text.Component footer) {
        playerDelegate().sendPlayerListHeaderAndFooter(header, footer);
    }

    @Override
    public void playSound(net.kyori.adventure.sound.Sound sound) {
        playerDelegate().playSound(sound);
    }

    @Override
    public void playSound(net.kyori.adventure.sound.Sound sound, double x, double y, double z) {
        playerDelegate().playSound(sound, x, y, z);
    }

    @Override
    public void playSound(
            net.kyori.adventure.sound.Sound sound,
            net.kyori.adventure.sound.Sound.Emitter emitter) {
        playerDelegate().playSound(sound, emitter);
    }

    @Override
    public void stopSound(net.kyori.adventure.sound.SoundStop stop) {
        playerDelegate().stopSound(stop);
    }

    // These have a default in the API that would lose the component or ban another player
    // (ADR-055); FacadeDefaultsTest fails when a new override of ErisPlayer has no forward here.

    @Override
    public void sendMessage(net.kyori.adventure.text.Component message) {
        playerDelegate().sendMessage(message);
    }

    @Override
    public void sendMessage(
            net.kyori.adventure.identity.Identity source,
            net.kyori.adventure.text.Component message,
            net.kyori.adventure.audience.MessageType type) {
        playerDelegate().sendMessage(source, message, type);
    }

    @SuppressWarnings("rawtypes") // the raw return type of the API
    @Override
    public org.bukkit.BanEntry banPlayer(
            String reason, java.util.Date expires, String source, boolean kickIfOnline) {
        return playerDelegate().banPlayer(reason, expires, source, kickIfOnline);
    }

    @SuppressWarnings("rawtypes") // the raw return type of the API
    @Override
    public org.bukkit.BanEntry banPlayerFull(String reason, java.util.Date expires, String source) {
        return playerDelegate().banPlayerFull(reason, expires, source);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof org.bukkit.OfflinePlayer player
                && !(player instanceof dev.brms.eris.mc1211.paper.ErisMachinePlayer)
                && getUniqueId().equals(player.getUniqueId());
    }

    @Override
    public int hashCode() {
        return getUniqueId().hashCode();
    }

    @Override
    public String toString() {
        return "CraftPlayer{name=" + getName() + "}";
    }
}
