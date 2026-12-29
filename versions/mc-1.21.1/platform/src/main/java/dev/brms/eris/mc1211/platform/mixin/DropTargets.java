// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

/** Injection targets shared by the drop Mixins. */
final class DropTargets {

    private static final String DROP_DESCRIPTOR =
            "drop(Lnet/minecraft/world/item/ItemStack;Z)"
                    + "Lnet/minecraft/world/entity/item/ItemEntity;";

    static final String DROP = "Lnet/minecraft/world/entity/player/Player;" + DROP_DESCRIPTOR;

    static final String SERVER_DROP = "Lnet/minecraft/server/level/ServerPlayer;" + DROP_DESCRIPTOR;

    static final String SET_CARRIED =
            "Lnet/minecraft/world/inventory/AbstractContainerMenu;"
                    + "setCarried(Lnet/minecraft/world/item/ItemStack;)V";

    static final String PLACE =
            "Lnet/minecraft/world/entity/player/Inventory;"
                    + "placeItemBackInInventory(Lnet/minecraft/world/item/ItemStack;)V";

    private DropTargets() {}
}
