// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The names and UUIDs plugins see for mod machines (ADR-040), with names of real mods. */
class MachineIdentityTest {

    private static final UUID ID = UUID.fromString("d28b7061-fb92-4064-90fb-7e02b95a72a5");

    @ParameterizedTest
    @CsvSource({
        "[IF], #IF",
        "[AE2], #AE2",
        "Plough, #Plough",
        "[Modular Routers], #Modular_Routers",
        "[ImmersiveEngineering], #ImmersiveEngine",
        "fakeplayer.mob_masher, #fakeplayer_mob_",
        "[], #__",
        "'', #machine"
    })
    void aSharedNameIsNeverARealPlayersNorBracketed(String modName, String expected) {
        MachineIdentity identity = MachineIdentity.shared("somemod", ID, modName);
        assertThat(identity.name()).isEqualTo(expected).startsWith("#");
        assertThat(identity.name().length()).isLessThanOrEqualTo(MachineIdentity.MAX_SHARED_NAME);
        assertThat(identity.kind()).isEqualTo(MachineIdentity.Kind.SHARED);
        assertThat(identity.uuid()).isEqualTo(ID);
    }

    @Test
    void aMissingModNameStillGivesAName() {
        assertThat(MachineIdentity.shared("somemod", ID, null).name()).isEqualTo("#machine");
    }

    @Test
    void neoForgesSharedUuidIsShownAsAnotherOneAndNoOtherIs() {
        MachineIdentity identity =
                MachineIdentity.shared("neoforge", MachineIdentity.NEOFORGE_UUID, "[Minecraft]");
        assertThat(identity.uuid())
                .isEqualTo(UUID.fromString("9eaf227d-b3fc-319f-bbee-0e1ba1a26023"))
                .isEqualTo(MachineIdentity.NEOFORGE_PLUGIN_UUID);
        assertThat(identity.name()).isEqualTo("#Minecraft");
    }

    @Test
    void anOwnedMachineHasItsPlayersUuidAndName() {
        MachineIdentity identity = MachineIdentity.owned("ae2", ID, "Steve");
        assertThat(identity)
                .isEqualTo(new MachineIdentity(MachineIdentity.Kind.OWNED, "ae2", ID, "Steve"));
    }

    @Test
    void anActingPlayerIsToldApartFromHisMachine() {
        MachineIdentity acting = MachineIdentity.acting("ars_nouveau", ID, "Steve");
        assertThat(acting.kind()).isEqualTo(MachineIdentity.Kind.ACTING);
        assertThat(acting.uuid()).isEqualTo(ID);
        assertThat(acting.name()).isEqualTo("Steve");
        assertThat(acting).isNotEqualTo(MachineIdentity.owned("ars_nouveau", ID, "Steve"));
    }

    @Test
    void anIdentityWithoutANameIsRefused() {
        assertThatThrownBy(() -> MachineIdentity.owned("ae2", ID, " "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aBridgeWithoutMachinesAsksNobodyAndAPlayerIsNoMachine() {
        GameBridge bridge = defaults(GameBridge.class);
        assertThat(bridge.machines()).isSameAs(MachineBridge.none());
        bridge.machines().ask(true);
        assertThat(defaults(PlayerBridge.class).machine()).isEmpty();
    }

    private static <T> T defaults(Class<T> type) {
        return type.cast(
                Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) ->
                                java.lang.reflect.InvocationHandler.invokeDefault(
                                        proxy, method, args)));
    }
}
