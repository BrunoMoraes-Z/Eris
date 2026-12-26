// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.MachineIdentity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-040: the {@code Player} of a mod machine in the Paper binding, against a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MachinePlayerTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private static ErisObjects objects() {
        return ((ErisServer) Bukkit.getServer()).objects();
    }

    private FakeMachine owned(UUID owner, String name) {
        return new FakeMachine(bridge, MachineIdentity.owned("create", owner, name));
    }

    private static void assertNeverEqual(Object machine, Object owner) {
        assertThat(machine.equals(owner)).isFalse();
        assertThat(owner.equals(machine)).isFalse();
    }

    @Test
    void anOwnedMachineIsNeverItsOnlineOwner() {
        var connected = bridge.connect("Owner");
        Player owner = Bukkit.getPlayer(connected.uuid());
        FakeMachine machine = owned(connected.uuid(), "Owner");

        Player actor = objects().player(machine.bridge);

        assertThat(actor).isNotSameAs(owner);
        assertNeverEqual(actor, owner);
        assertNeverEqual(actor, Bukkit.getOfflinePlayer("Owner"));
        assertThat(actor.equals(actor)).isTrue();
        assertThat(actor.getUniqueId()).isEqualTo(connected.uuid());
        assertThat(actor.getName()).isEqualTo("Owner");
        assertThat(actor.isOnline()).isFalse();
        assertThat(actor.isOp()).isFalse();
        assertThat(actor.hasPermission("any.node")).isFalse();
        assertThat(actor.isPermissionSet("any.node")).isFalse();
        // The owner keeps his own object and his answers.
        assertThat(Bukkit.getPlayer(connected.uuid())).isSameAs(owner);
        assertThat(Bukkit.getOnlinePlayers()).noneMatch(player -> player == actor);
        assertThat(objects().bridgeOf(actor)).isNull();
    }

    @Test
    void theOwnersMetadataIsNotTheMachines() {
        var connected = bridge.connect("Tagged");
        Player owner = Bukkit.getPlayer(connected.uuid());
        var plugin = Bukkit.getPluginManager().getPlugins()[0];
        owner.setMetadata("vip", new FixedMetadataValue(plugin, true));

        Player actor = objects().player(owned(connected.uuid(), "Tagged").bridge);

        assertThat(actor.hasMetadata("vip")).isFalse();
        assertThat(actor.getMetadata("vip")).isEmpty();
        assertThat(owner.hasMetadata("vip")).isTrue();
    }

    @Test
    void everyEntryPointAnswersTheSameMachineObject() {
        FakeMachine machine = owned(UUID.randomUUID(), "Away");

        Player actor = objects().player(machine.bridge);

        assertThat(objects().entity(machine.bridge)).isSameAs(actor);
        assertThat(objects().sender(machine.bridge)).isSameAs(actor);
        assertThat(objects().admit(machine.bridge)).isSameAs(actor);
        assertThat(objects().isWrapped(actor.getUniqueId())).isFalse();
        assertThat(objects().player(owned(actor.getUniqueId(), "Away").bridge)).isNotSameAs(actor);
    }

    @Test
    void anOwnerWhoJoinsLaterGetsHisOwnObject() {
        UUID later =
                UUID.nameUUIDFromBytes("Later".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Player actor = objects().player(owned(later, "Later").bridge);

        var connected = bridge.connect("Later");

        assertThat(connected.uuid()).isEqualTo(later);
        Player owner = Bukkit.getPlayer(later);
        assertThat(owner).isNotSameAs(actor);
        assertThat(owner.isOnline()).isTrue();
        assertNeverEqual(actor, owner);
    }

    @Test
    void anActingIdentityIsTheOnlinePlayerHimself() {
        var connected = bridge.connect("Caster");
        Player owner = Bukkit.getPlayer(connected.uuid());
        FakeMachine spell =
                new FakeMachine(
                        bridge, MachineIdentity.acting("ars_nouveau", connected.uuid(), "Caster"));

        assertThat(objects().player(spell.bridge)).isSameAs(owner);
        assertThat(objects().entity(spell.bridge)).isSameAs(owner);
        assertThat(objects().sender(spell.bridge)).isSameAs(owner);
    }

    @Test
    void anActingIdentityOfAnAbsentPlayerGetsNoRights() {
        FakeMachine spell =
                new FakeMachine(
                        bridge, MachineIdentity.acting("ars_nouveau", UUID.randomUUID(), "Gone"));

        Player actor = objects().player(spell.bridge);

        assertThat(actor).isInstanceOf(ErisMachinePlayer.class);
        assertThat(actor.hasPermission("any.node")).isFalse();
    }
}
