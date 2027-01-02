// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisTileState;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.TileState;

/** The {@code TileState} state of a server with the CraftBukkit facade (ADR-063). */
@SuppressWarnings({"unchecked", "deprecation", "removal", "this-escape"}) // erased stubs
public class CraftTileState extends CraftTileStateBase {

    private final ErisTileState state;

    public CraftTileState(
            CraftBlock block, ErisBlockData data, boolean placed, ErisTileState state) {
        super(block, data, placed);
        this.state = state;
    }

    @Override
    protected TileState tileStateDelegate() {
        return state;
    }

    @Override
    public StateData stateData() {
        return state.stateData();
    }

    /** The facade class of a binding tile state. */
    public static CraftBlockState of(
            CraftBlock craft, ErisBlockData data, boolean placed, ErisTileState state) {
        return switch (state) {
            case dev.brms.eris.mc1211.paper.ErisBlastFurnace typed ->
                    new CraftBlastFurnace(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisSmoker typed ->
                    new CraftSmoker(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisFurnace typed ->
                    new CraftFurnace(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisBrewingStand typed ->
                    new CraftBrewingStand(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisBarrel typed ->
                    new CraftBarrel(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisShulkerBox typed ->
                    new CraftShulkerBox(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisDispenser typed ->
                    new CraftDispenser(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisDropper typed ->
                    new CraftDropper(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisCrafter typed ->
                    new CraftCrafter(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisBed typed ->
                    new CraftBed(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisCreatureSpawner typed ->
                    new CraftCreatureSpawner(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisSkull typed ->
                    new CraftSkull(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisBanner typed ->
                    new CraftBanner(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisEndGateway typed ->
                    new CraftEndGateway(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisTrialSpawner typed ->
                    new CraftTrialSpawner(craft, data, placed, typed);
            case dev.brms.eris.mc1211.paper.ErisBeacon typed ->
                    new CraftBeacon(craft, data, placed, typed);
            default -> new CraftTileState(craft, data, placed, state);
        };
    }
}
