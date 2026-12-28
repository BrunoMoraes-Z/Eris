// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-070, track V: {@code VehicleCreateEvent}, {@code VehicleUpdateEvent} and the two vehicle
 * collisions on Eris as on the pinned Paper reference. A refused dispense must leave every item in
 * the dispenser. The chunk is force loaded, since a server without players stops ticking entities.
 */
class VehicleLifeDifferentialTest {

    static final FixtureScript VEHICLES =
            FixtureScript.named("vehicle-life")
                    .plugin(TestEnvironment.vehicleLifeDrivePlugin())
                    .awaitConsole("fixture enabled", "veh: enabled")
                    .console("vehfloor", "veh: floor")
                    .console("vehspawn", "veh: spawn PIG refuse=true .*")
                    .console("vehdispense MINECART", "veh: dispense MINECART .*")
                    .console("vehdispense OAK_BOAT", "veh: dispense OAK_BOAT .*")
                    .console("vehupdate", "veh: update .*")
                    .console("vehboard kept", "veh: board refused=false .*")
                    .console("vehboard refused", "veh: board refused=true .*")
                    .console("vehwall", "veh: wall .*")
                    .stop()
                    .build();

    @Test
    void vehicleEventsBehaveTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(VEHICLES);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
    }
}
