// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ArmorChange;
import dev.brms.eris.bridge.ArmorStandManipulate;
import dev.brms.eris.bridge.BlockHarvest;
import dev.brms.eris.bridge.BlockShear;
import dev.brms.eris.bridge.BookEdit;
import dev.brms.eris.bridge.BucketEntity;
import dev.brms.eris.bridge.CrossbowLoad;
import dev.brms.eris.bridge.EntityNaming;
import dev.brms.eris.bridge.EntityPlacement;
import dev.brms.eris.bridge.FlowerPot;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemBreak;
import dev.brms.eris.bridge.ItemCooldown;
import dev.brms.eris.bridge.ItemDamage;
import dev.brms.eris.bridge.ItemFrameChange;
import dev.brms.eris.bridge.ItemUseHooks;
import dev.brms.eris.bridge.LecternInsert;
import dev.brms.eris.bridge.LecternPage;
import dev.brms.eris.bridge.PickItem;
import dev.brms.eris.bridge.ProjectileLaunch;
import dev.brms.eris.bridge.ReadyArrow;
import dev.brms.eris.bridge.Riptide;
import dev.brms.eris.bridge.ShieldDisable;
import dev.brms.eris.bridge.SwapHands;

/**
 * The one {@link ItemUseHooks} of the platform: it only hands each hook to the class of its track.
 */
final class ErisPlayerItemHooks implements ItemUseHooks {

    private final ErisGameBridge bridge;

    ErisPlayerItemHooks(ErisGameBridge bridge) {
        this.bridge = bridge;
    }

    // ADR-071 track I1: hands, stands, frames, pots, lecterns and books.

    @Override
    public HookPoint<SwapHands> swapHands() {
        return bridge.handItems().swapHands();
    }

    @Override
    public HookPoint<PickItem> pickItem() {
        return bridge.handItems().pickItem();
    }

    @Override
    public HookPoint<ArmorChange> armorChange() {
        return bridge.handItems().armorChange();
    }

    @Override
    public HookPoint<ArmorStandManipulate> armorStand() {
        return bridge.handItems().armorStand();
    }

    @Override
    public HookPoint<ItemFrameChange> frame() {
        return bridge.handItems().frame();
    }

    @Override
    public HookPoint<FlowerPot> flowerPot() {
        return bridge.handItems().flowerPot();
    }

    @Override
    public HookPoint<LecternInsert> lecternInsert() {
        return bridge.handItems().lecternInsert();
    }

    @Override
    public HookPoint<LecternPage> lecternPage() {
        return bridge.handItems().lecternPage();
    }

    @Override
    public HookPoint<BookEdit> editBook() {
        return bridge.handItems().editBook();
    }

    // ADR-071 track I4: items used on entities and blocks.

    @Override
    public HookPoint<BucketEntity> bucketEntity() {
        return bridge.itemUse().bucketEntity();
    }

    @Override
    public HookPoint<BlockHarvest> harvest() {
        return bridge.itemUse().harvest();
    }

    @Override
    public HookPoint<BlockShear> shearBlock() {
        return bridge.itemUse().shearBlock();
    }

    @Override
    public HookPoint<EntityNaming> nameEntity() {
        return bridge.itemUse().nameEntity();
    }

    @Override
    public HookPoint<EntityPlacement> placeEntity() {
        return bridge.itemUse().placeEntity();
    }

    // ADR-071 track I3: shots.

    @Override
    public HookPoint<ProjectileLaunch> launch() {
        return bridge.shots().launch();
    }

    @Override
    public HookPoint<ReadyArrow> readyArrow() {
        return bridge.shots().readyArrow();
    }

    @Override
    public HookPoint<CrossbowLoad> loadCrossbow() {
        return bridge.shots().loadCrossbow();
    }

    // ADR-071 track I2: wear.

    @Override
    public HookPoint<ItemDamage> itemDamage() {
        return bridge.wear().itemDamage();
    }

    @Override
    public HookPoint<ItemBreak> itemBreak() {
        return bridge.wear().itemBreak();
    }

    @Override
    public HookPoint<ItemCooldown> cooldown() {
        return bridge.wear().cooldown();
    }

    @Override
    public HookPoint<ShieldDisable> shieldDisable() {
        return bridge.wear().shieldDisable();
    }

    @Override
    public HookPoint<Riptide> riptide() {
        return bridge.wear().riptide();
    }
}
