// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.entity.CreeperIgniteEvent;
import com.destroystokyo.paper.event.entity.EndermanAttackPlayerEvent;
import com.destroystokyo.paper.event.entity.EndermanEscapeEvent;
import dev.brms.eris.bridge.CreeperIgnite;
import dev.brms.eris.bridge.EndermanEscape;
import dev.brms.eris.bridge.EndermanStare;
import dev.brms.eris.bridge.EntityToggle;
import dev.brms.eris.bridge.HorseJump;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.MobAnger;
import dev.brms.eris.bridge.PoseChange;
import dev.brms.eris.mc1211.paper.FakeBridge.FakePlayer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Pose;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPoseChangeEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.EntityToggleSwimEvent;
import org.bukkit.event.entity.HorseJumpEvent;
import org.bukkit.event.entity.PigZombieAngerEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ADR-071 track E2: what a listener reads of the movement events and what it writes back. */
@SuppressWarnings({"deprecation", "removal"})
class MobMovementEventsTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0);

    private final List<Event> seen = new ArrayList<>();
    private FakeBridge bridge;
    private FakePlayer player;

    /** One test: a JVM publishes one server, so the class boots one binding. */
    @Test
    void theMovementEventsCarryTheAnswersBack(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            player = bridge.connect("Flyer");
            nothingIsAnsweredWithoutAListener();
            togglesCanBeRefused();
            posesHaveTheirBukkitNames();
            aHorseJumpAndAnIgnitionCanBeRefused();
            angerCanBeEditedAndRefused();
            anEndermanLooksAndEscapes();
        }
    }

    private LivingEntityBridge mob(String type) {
        return new FakeWorlds.FakeLiving(bridge, type, AT);
    }

    private <E extends Event> void listen(Class<E> type, Consumer<E> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                seen.add(event);
                                handler.accept(type.cast(event));
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    private void forget() {
        HandlerList.unregisterAll();
        seen.clear();
    }

    private void nothingIsAnsweredWithoutAListener() {
        forget();
        EntityToggle glide = new EntityToggle(player, true);

        bridge.blocks.adr071.mobsGlide.fire(glide);

        assertThat(glide.cancelled()).isFalse();
    }

    private void togglesCanBeRefused() {
        forget();
        listen(EntityToggleGlideEvent.class, event -> event.setCancelled(true));
        listen(EntityToggleSwimEvent.class, event -> event.setCancelled(true));
        EntityToggle glide = new EntityToggle(player, true);
        EntityToggle swim = new EntityToggle(mob("minecraft:zombie"), false);

        bridge.blocks.adr071.mobsGlide.fire(glide);
        bridge.blocks.adr071.mobsSwim.fire(swim);

        assertThat(glide.cancelled()).isTrue();
        assertThat(swim.cancelled()).isTrue();
        assertThat(((EntityToggleGlideEvent) seen.get(0)).isGliding()).isTrue();
        assertThat(((EntityToggleSwimEvent) seen.get(1)).isSwimming()).isFalse();
    }

    private void posesHaveTheirBukkitNames() {
        forget();
        listen(EntityPoseChangeEvent.class, event -> {});

        bridge.blocks.adr071.mobsPose.fire(new PoseChange(player, "CROUCHING"));
        bridge.blocks.adr071.mobsPose.fire(new PoseChange(player, "SLEEPING"));
        bridge.blocks.adr071.mobsPose.fire(new PoseChange(player, "somemod_HANGING"));

        assertThat(seen)
                .extracting(event -> ((EntityPoseChangeEvent) event).getPose())
                .containsExactly(Pose.SNEAKING, Pose.SLEEPING);
    }

    private void aHorseJumpAndAnIgnitionCanBeRefused() {
        forget();
        listen(HorseJumpEvent.class, event -> event.setCancelled(true));
        listen(CreeperIgniteEvent.class, event -> event.setIgnited(false));
        HorseJump jump = new HorseJump(mob("minecraft:horse"), 0.5F);
        CreeperIgnite ignite = new CreeperIgnite(mob("minecraft:creeper"), true);

        bridge.blocks.adr071.mobsHorseJump.fire(jump);
        bridge.blocks.adr071.mobsIgnite.fire(ignite);

        assertThat(jump.cancelled()).isTrue();
        assertThat(((HorseJumpEvent) seen.get(0)).getPower()).isEqualTo(0.5F);
        assertThat(ignite.ignited()).isFalse();
        assertThat(ignite.cancelled()).isFalse();
    }

    private void angerCanBeEditedAndRefused() {
        forget();
        listen(
                PigZombieAngerEvent.class,
                event -> {
                    assertThat(event.getTarget()).isNotNull();
                    event.setNewAnger(7);
                    event.setCancelled(true);
                });
        MobAnger anger =
                new MobAnger(
                        mob("minecraft:zombified_piglin"),
                        MobAnger.Kind.ZOMBIFIED_PIGLIN,
                        Optional.of(player),
                        0,
                        400);
        MobAnger warden =
                new MobAnger(
                        mob("minecraft:warden"), MobAnger.Kind.WARDEN, Optional.empty(), 0, 35);

        bridge.blocks.adr071.mobsAnger.fire(anger);
        bridge.blocks.adr071.mobsAnger.fire(warden);

        assertThat(seen).hasSize(1);
        assertThat(anger.newAnger()).isEqualTo(7);
        assertThat(anger.cancelled()).isTrue();
        assertThat(warden.cancelled()).isFalse();
    }

    private void anEndermanLooksAndEscapes() {
        forget();
        listen(EndermanAttackPlayerEvent.class, event -> event.setCancelled(!event.isCancelled()));
        listen(EndermanEscapeEvent.class, event -> event.setCancelled(true));
        EndermanStare calm = new EndermanStare(mob("minecraft:enderman"), player, true);
        EndermanStare angry = new EndermanStare(mob("minecraft:enderman"), player, false);
        EndermanEscape escape =
                new EndermanEscape(mob("minecraft:enderman"), EndermanEscape.Reason.STARE);

        bridge.blocks.adr071.mobsStare.fire(calm);
        bridge.blocks.adr071.mobsStare.fire(angry);
        bridge.blocks.adr071.mobsEscape.fire(escape);

        assertThat(calm.cancelled()).isFalse();
        assertThat(angry.cancelled()).isTrue();
        assertThat(escape.cancelled()).isTrue();
        assertThat(((EndermanEscapeEvent) seen.get(2)).getReason())
                .isEqualTo(EndermanEscapeEvent.Reason.STARE);
    }
}
