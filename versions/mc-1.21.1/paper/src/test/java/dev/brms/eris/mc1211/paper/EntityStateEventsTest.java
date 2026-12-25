// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.entity.EntityZapEvent;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.CreeperPower;
import dev.brms.eris.bridge.EntityCombust;
import dev.brms.eris.bridge.EntityConversion;
import dev.brms.eris.bridge.EntityTame;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.bridge.LocationRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreeperPowerEvent;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.PigZapEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The entity state binding of ADR-050 against the fake bridge. */
class EntityStateEventsTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0);

    private FakeBridge bridge;

    /** One test: a JVM publishes one server, so the class boots one binding. */
    @Test
    void theEventsFollowTheHooks(@TempDir Path tmp) throws Exception {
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
            eachIgnitionFiresItsClassAndCarriesDurationAndCancel();
            HandlerList.unregisterAll();
            tamingCarriesTheCancel();
            HandlerList.unregisterAll();
            aPigFiresOnlyPigZap();
            HandlerList.unregisterAll();
            aStruckVillagerFiresZapThenTransform();
            HandlerList.unregisterAll();
            eachTransformListenerWorksAlone();
            HandlerList.unregisterAll();
            aCreeperCanStayUncharged();
            HandlerList.unregisterAll();
            aTargetCarriesReasonCancelAndReplacement();
            HandlerList.unregisterAll();
            binding.reconcileHooks();
            hooksAreSubscribedOnlyWhileSomebodyListens();
        }
    }

    private static <T extends Event> void listen(Class<T> type, Consumer<T> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    private FakeWorlds.FakeLiving living(String type) {
        return new FakeWorlds.FakeLiving(bridge, type, AT);
    }

    private FakeWorlds.FakeBolt bolt() {
        return new FakeWorlds.FakeBolt(bridge, AT, false);
    }

    private void eachIgnitionFiresItsClassAndCarriesDurationAndCancel() {
        List<String> seen = new ArrayList<>();
        listen(
                EntityCombustEvent.class,
                event -> {
                    String detail = "";
                    if (event instanceof EntityCombustByBlockEvent byBlock) {
                        detail =
                                byBlock.getCombuster() == null
                                        ? " none"
                                        : " " + byBlock.getCombuster().getX();
                    } else if (event instanceof EntityCombustByEntityEvent byEntity) {
                        detail = " " + byEntity.getCombuster().getType().name();
                    }
                    seen.add(event.getClass().getSimpleName() + " " + event.getDuration() + detail);
                    if (event.getDuration() == 8f) {
                        event.setDuration(2.5f);
                    } else {
                        event.setCancelled(true);
                    }
                });

        var plain = EntityCombust.plain(living("minecraft:zombie"), 8f);
        var block =
                EntityCombust.byBlock(
                        living("minecraft:cow"),
                        Optional.of(new BlockRef(AT.worldKey(), new BlockCoord(4, 64, 1))),
                        15f);
        var lava = EntityCombust.byBlock(living("minecraft:cow"), Optional.empty(), 15f);
        var arrow = EntityCombust.byEntity(living("minecraft:cow"), living("minecraft:arrow"), 5f);
        for (EntityCombust combust : List.of(plain, block, lava, arrow)) {
            bridge.combust.fire(combust);
        }

        assertThat(seen)
                .containsExactly(
                        "EntityCombustEvent 8.0",
                        "EntityCombustByBlockEvent 15.0 4",
                        "EntityCombustByBlockEvent 15.0 none",
                        "EntityCombustByEntityEvent 5.0 ARROW");
        assertThat(plain.seconds()).isEqualTo(2.5f);
        assertThat(plain.cancelled()).isFalse();
        assertThat(List.of(block, lava, arrow)).allMatch(EntityCombust::cancelled);
    }

    private void tamingCarriesTheCancel() {
        FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Tamer");
        bridge.online.add(player);
        List<String> seen = new ArrayList<>();
        listen(
                EntityTameEvent.class,
                event -> {
                    seen.add(event.getEntity().getType().name() + " " + event.getOwner().getName());
                    event.setCancelled(true);
                });
        var tame = new EntityTame(living("minecraft:wolf"), player);

        bridge.tame.fire(tame);

        assertThat(seen).containsExactly("WOLF Tamer");
        assertThat(tame.cancelled()).isTrue();
    }

    private EntityConversion convert(String from, String to, EntityConversion.Reason reason) {
        Optional<dev.brms.eris.bridge.EntityBridge> bolt =
                reason == EntityConversion.Reason.LIGHTNING
                        ? Optional.of(bolt())
                        : Optional.empty();
        var conversion = new EntityConversion(living(from), living(to), reason, bolt);
        bridge.convert.fire(conversion);
        return conversion;
    }

    private void aPigFiresOnlyPigZap() {
        List<String> seen = new ArrayList<>();
        listen(EntityTransformEvent.class, event -> seen.add("transform"));
        listen(EntityZapEvent.class, event -> seen.add(event.getClass().getSimpleName()));
        listen(PigZapEvent.class, event -> event.setCancelled(true));

        var pig =
                convert(
                        "minecraft:pig",
                        "minecraft:zombified_piglin",
                        EntityConversion.Reason.LIGHTNING);
        // A mod's subclass of the pig has a key of its own and still gets the event.
        var modded =
                convert(
                        "mod:boar",
                        "minecraft:zombified_piglin",
                        EntityConversion.Reason.LIGHTNING);

        assertThat(seen).containsExactly("PigZapEvent", "PigZapEvent");
        assertThat(pig.cancelled()).isTrue();
        assertThat(modded.cancelled()).isTrue();
    }

    private void aStruckVillagerFiresZapThenTransform() {
        List<String> seen = new ArrayList<>();
        boolean[] refuseZap = {false};
        listen(
                EntityZapEvent.class,
                event -> {
                    seen.add("zap " + event.getReplacementEntity().getType().name());
                    event.setCancelled(refuseZap[0]);
                });
        listen(
                EntityTransformEvent.class,
                event -> seen.add("transform " + event.getTransformReason()));

        var allowed =
                convert("minecraft:villager", "minecraft:witch", EntityConversion.Reason.LIGHTNING);
        refuseZap[0] = true;
        var refused =
                convert("minecraft:villager", "minecraft:witch", EntityConversion.Reason.LIGHTNING);

        assertThat(seen).containsExactly("zap WITCH", "transform LIGHTNING", "zap WITCH");
        assertThat(allowed.cancelled()).isFalse();
        assertThat(refused.cancelled()).isTrue();
    }

    private void eachTransformListenerWorksAlone() {
        List<String> seen = new ArrayList<>();
        listen(
                EntityTransformEvent.class,
                event -> {
                    seen.add(event.getTransformReason().name());
                    event.setCancelled(true);
                });
        for (EntityConversion.Reason reason : EntityConversion.Reason.values()) {
            assertThat(convert("minecraft:zombie", "minecraft:drowned", reason).cancelled())
                    .isTrue();
        }
        assertThat(seen)
                .containsExactlyElementsOf(
                        java.util.Arrays.stream(EntityConversion.Reason.values())
                                .map(Enum::name)
                                .toList());
    }

    private void aCreeperCanStayUncharged() {
        List<String> seen = new ArrayList<>();
        listen(
                CreeperPowerEvent.class,
                event -> {
                    seen.add(event.getCause() + " " + (event.getLightning() != null));
                    event.setCancelled(true);
                });
        var power = new CreeperPower(living("minecraft:creeper"), bolt());
        var modded = new CreeperPower(living("mod:creeper"), bolt());

        bridge.creeperPower.fire(power);
        bridge.creeperPower.fire(modded);

        assertThat(seen).containsExactly("LIGHTNING true", "LIGHTNING true");
        assertThat(power.cancelled()).isTrue();
        assertThat(modded.cancelled()).isTrue();
    }

    private void aTargetCarriesReasonCancelAndReplacement() {
        List<String> seen = new ArrayList<>();
        var change =
                new java.util.concurrent.atomic.AtomicReference<
                        Consumer<EntityTargetLivingEntityEvent>>(event -> {});
        listen(
                EntityTargetLivingEntityEvent.class,
                event -> {
                    seen.add(
                            event.getReason()
                                    + " "
                                    + (event.getTarget() == null
                                            ? "none"
                                            : event.getTarget().getType().name()));
                    change.get().accept(event);
                });
        // A listener of the plain class hears the subclass.
        listen(EntityTargetEvent.class, event -> seen.add("plain"));
        var victim = living("minecraft:pig");

        var untouched = target(victim, EntityTarget.Reason.CLOSEST_ENTITY);
        assertThat(untouched.targetChanged()).isFalse();
        assertThat(untouched.cancelled()).isFalse();

        // Naming the same entity again is no change.
        change.set(event -> event.setTarget(event.getTarget()));
        assertThat(target(victim, EntityTarget.Reason.TEMPT).targetChanged()).isFalse();

        change.set(event -> event.setCancelled(true));
        assertThat(target(victim, EntityTarget.Reason.UNKNOWN).cancelled()).isTrue();

        change.set(event -> event.setTarget(null));
        var cleared = target(victim, EntityTarget.Reason.TEMPT);
        assertThat(cleared.targetChanged()).isTrue();
        assertThat(cleared.target()).isEmpty();

        var other = living("minecraft:cow");
        var wrapper = new org.bukkit.entity.LivingEntity[1];
        change.set(event -> wrapper[0] = (org.bukkit.entity.LivingEntity) event.getEntity());
        bridge.target.fire(
                new EntityTarget(other, Optional.empty(), EntityTarget.Reason.FORGOT_TARGET));
        change.set(event -> event.setTarget(wrapper[0]));
        var replaced = target(victim, EntityTarget.Reason.TARGET_ATTACKED_ENTITY);
        assertThat(replaced.targetChanged()).isTrue();
        assertThat(replaced.target())
                .hasValueSatisfying(t -> assertThat(t.uuid()).isEqualTo(other.uuid()));

        assertThat(seen)
                .containsSubsequence(
                        "CLOSEST_ENTITY PIG",
                        "plain",
                        "TEMPT PIG",
                        "plain",
                        "UNKNOWN PIG",
                        "plain",
                        "TEMPT PIG",
                        "plain",
                        "FORGOT_TARGET none",
                        "plain",
                        "TARGET_ATTACKED_ENTITY PIG");
    }

    private EntityTarget target(FakeWorlds.FakeLiving victim, EntityTarget.Reason reason) {
        var target = new EntityTarget(living("minecraft:zombie"), Optional.of(victim), reason);
        bridge.target.fire(target);
        return target;
    }

    private void hooksAreSubscribedOnlyWhileSomebodyListens() {
        assertThat(bridge.combust.hasSubscribers()).isFalse();
        assertThat(bridge.tame.hasSubscribers()).isFalse();
        assertThat(bridge.convert.hasSubscribers()).isFalse();
        assertThat(bridge.creeperPower.hasSubscribers()).isFalse();
        assertThat(bridge.target.hasSubscribers()).isFalse();

        listen(EntityCombustByEntityEvent.class, event -> {});
        assertThat(bridge.combust.hasSubscribers()).isTrue();
        assertThat(bridge.convert.hasSubscribers()).isFalse();

        listen(PigZapEvent.class, event -> {});
        assertThat(bridge.convert.hasSubscribers()).isTrue();

        listen(EntityTargetLivingEntityEvent.class, event -> {});
        assertThat(bridge.target.hasSubscribers()).isTrue();

        listen(EntityTameEvent.class, event -> {});
        listen(CreeperPowerEvent.class, event -> {});
        assertThat(bridge.tame.hasSubscribers()).isTrue();
        assertThat(bridge.creeperPower.hasSubscribers()).isTrue();

        Bukkit.getPluginManager().disablePlugin(Bukkit.getPluginManager().getPlugin("Hello"));
        assertThat(bridge.combust.hasSubscribers()).isFalse();
        assertThat(bridge.tame.hasSubscribers()).isFalse();
        assertThat(bridge.convert.hasSubscribers()).isFalse();
        assertThat(bridge.creeperPower.hasSubscribers()).isFalse();
        assertThat(bridge.target.hasSubscribers()).isFalse();
    }
}
