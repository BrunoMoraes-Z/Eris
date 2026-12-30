// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.ClientOption;
import com.destroystokyo.paper.event.player.PlayerClientOptionsChangeEvent;
import com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent;
import dev.brms.eris.bridge.ArmSwing;
import dev.brms.eris.bridge.ClientOptions;
import dev.brms.eris.bridge.ClientOptionsChange;
import dev.brms.eris.bridge.InputToggle;
import dev.brms.eris.bridge.RecipeBookSettings;
import dev.brms.eris.bridge.ResourcePackStatus;
import dev.brms.eris.bridge.UnknownEntityUse;
import dev.brms.eris.bridge.Vec3d;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerChangedMainHandEvent;
import org.bukkit.event.player.PlayerRecipeBookSettingsChangeEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The player input events of ADR-071 track A1 over a fake bridge. */
@SuppressWarnings("deprecation") // PlayerChangedMainHandEvent
class PlayerInputEventsTest {

    private final FakeBridge bridge = new FakeBridge();

    private <E extends Event> void listen(Class<E> type, Consumer<E> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (ignored, event) -> {
                            if (type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    @Test
    void inputEventsFireAsOnPaper(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            var player = bridge.connect("Typist");
            var hooks = bridge.blocks.adr071;
            assertThat(hooks.inputToggle.hasSubscribers()).isFalse();
            assertThat(hooks.inputSwing.hasSubscribers()).isFalse();
            assertThat(hooks.inputOptions.hasSubscribers()).isFalse();

            List<String> seen = new ArrayList<>();
            listen(
                    PlayerToggleSneakEvent.class,
                    event -> {
                        seen.add("sneak " + event.isSneaking());
                        event.setCancelled(true);
                    });
            listen(PlayerToggleFlightEvent.class, event -> seen.add("fly " + event.isFlying()));
            // Animation listeners hear the arm swing.
            listen(
                    PlayerAnimationEvent.class,
                    event -> {
                        seen.add(event.getClass().getSimpleName() + " " + event.getAnimationType());
                        event.setCancelled(true);
                    });
            InputToggle sneak = new InputToggle(player, InputToggle.Kind.SNEAK, true);
            hooks.inputToggle.fire(sneak);
            InputToggle sprint = new InputToggle(player, InputToggle.Kind.SPRINT, true);
            hooks.inputToggle.fire(sprint);
            InputToggle flight = new InputToggle(player, InputToggle.Kind.FLIGHT, false);
            hooks.inputToggle.fire(flight);
            ArmSwing swing = new ArmSwing(player, true);
            hooks.inputSwing.fire(swing);
            assertThat(sneak.cancelled()).isTrue();
            assertThat(sprint.cancelled()).isFalse();
            assertThat(flight.cancelled()).isFalse();
            assertThat(swing.cancelled()).isTrue();
            assertThat(seen)
                    .containsExactly(
                            "sneak true", "fly false", "PlayerArmSwingEvent OFF_ARM_SWING");

            seen.clear();
            listen(
                    PlayerClientOptionsChangeEvent.class,
                    event -> {
                        var who = event.getPlayer();
                        seen.add(
                                "options "
                                        + event.getViewDistance()
                                        + " "
                                        + event.getMainHand()
                                        + " was "
                                        + who.getClientOption(ClientOption.VIEW_DISTANCE)
                                        + " changed="
                                        + event.hasViewDistanceChanged()
                                        + event.hasMainHandChanged()
                                        + event.hasSkinPartsChanged()
                                        + event.hasTextFilteringChanged()
                                        + " cape="
                                        + event.getSkinParts().hasCapeEnabled());
                    });
            listen(
                    PlayerChangedMainHandEvent.class,
                    event ->
                            seen.add(
                                    "hand "
                                            + event.getMainHand()
                                            + " "
                                            + event.getPlayer().getMainHand()));
            var before = options(10, 0x7E, false);
            var after = options(6, 0x01, true);
            hooks.inputOptions.fire(new ClientOptionsChange(player, before, after));
            assertThat(seen)
                    .containsExactly(
                            "options 6 LEFT was 10 changed=truetruetruefalse cape=true",
                            // Paper builds the hand event from the hand before the change.
                            "hand RIGHT RIGHT");
            seen.clear();
            hooks.inputOptions.fire(new ClientOptionsChange(player, after, after));
            assertThat(seen)
                    .containsExactly("options 6 LEFT was 6 changed=falsefalsefalsefalse cape=true");

            // The old locale answers during the change, also when the player has the new one.
            seen.clear();
            var portuguese =
                    new ClientOptions(
                            "pt_br", 6, ClientOptions.ChatMode.FULL, true, 1, true, true, false);
            listen(
                    PlayerClientOptionsChangeEvent.class,
                    event -> seen.add("locale changed=" + event.hasLocaleChanged()));
            hooks.inputOptions.fire(new ClientOptionsChange(player, portuguese, after));
            assertThat(seen).contains("locale changed=true");

            seen.clear();
            listen(
                    PlayerResourcePackStatusEvent.class,
                    event -> seen.add("pack " + event.getStatus() + " " + event.getID()));
            listen(
                    PlayerRecipeBookSettingsChangeEvent.class,
                    event ->
                            seen.add(
                                    "book "
                                            + event.getRecipeBookType()
                                            + " "
                                            + event.isOpen()
                                            + " "
                                            + event.isFiltering()));
            listen(
                    PlayerUseUnknownEntityEvent.class,
                    event ->
                            seen.add(
                                    "unknown "
                                            + event.getEntityId()
                                            + " "
                                            + event.isAttack()
                                            + " "
                                            + event.getHand()
                                            + " "
                                            + event.getClickedRelativePosition()));
            UUID pack = new UUID(1, 2);
            hooks.inputPackStatus.fire(
                    new ResourcePackStatus(player, pack, ResourcePackStatus.Status.DECLINED));
            hooks.inputRecipeBook.fire(
                    new RecipeBookSettings(
                            player, RecipeBookSettings.Book.BLAST_FURNACE, true, false));
            hooks.inputUnknownEntity.fire(
                    new UnknownEntityUse(player, 7, true, false, Optional.empty()));
            hooks.inputUnknownEntity.fire(
                    new UnknownEntityUse(player, 8, false, true, Optional.of(new Vec3d(1, 2, 3))));
            assertThat(seen)
                    .containsExactly(
                            "pack DECLINED " + pack,
                            "book BLAST_FURNACE true false",
                            "unknown 7 true HAND null",
                            "unknown 8 false OFF_HAND 1.0,2.0,3.0");
        }
    }

    private static ClientOptions options(int viewDistance, int skin, boolean leftHanded) {
        return new ClientOptions(
                "en_us",
                viewDistance,
                ClientOptions.ChatMode.FULL,
                true,
                skin,
                leftHanded,
                true,
                false);
    }
}
