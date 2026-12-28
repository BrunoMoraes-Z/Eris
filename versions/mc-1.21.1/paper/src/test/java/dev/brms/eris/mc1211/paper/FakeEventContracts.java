// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.AnvilState;
import dev.brms.eris.bridge.EnchantOffers;
import dev.brms.eris.bridge.EnchantState;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.MerchantBridge;
import dev.brms.eris.bridge.MerchantTrade;
import dev.brms.eris.bridge.RaidBridge;
import dev.brms.eris.bridge.RecipeDirectory;
import dev.brms.eris.bridge.RecipeInfo;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Fakes of the contracts of ADR-070 and of the recipe list of ADR-069: hooks and views. */
final class FakeEventContracts {

    private FakeEventContracts() {}

    static final class FakeMenuHooks implements dev.brms.eris.bridge.MenuHooks {
        final FakeBridge.FakeHook<dev.brms.eris.bridge.MenuResult> prepare =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.EnchantOffers> enchantOffers =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.Enchanting> enchant =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.TradeSelect> tradeSelect =
                new FakeBridge.FakeHook<>();

        @Override
        public HookPoint<dev.brms.eris.bridge.MenuResult> prepare() {
            return prepare;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.EnchantOffers> enchantOffers() {
            return enchantOffers;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.Enchanting> enchant() {
            return enchant;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.TradeSelect> tradeSelect() {
            return tradeSelect;
        }
    }

    static final class FakeFurnaceHooks implements dev.brms.eris.bridge.FurnaceHooks {
        final FakeBridge.FakeHook<dev.brms.eris.bridge.FurnaceBurn> burn =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.FurnaceStart> startSmelt =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.FurnaceSmelt> smelt =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.FurnaceExtract> extract =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.BrewFuel> brewFuel =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.Brew> brew = new FakeBridge.FakeHook<>();

        @Override
        public HookPoint<dev.brms.eris.bridge.FurnaceBurn> burn() {
            return burn;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.FurnaceStart> startSmelt() {
            return startSmelt;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.FurnaceSmelt> smelt() {
            return smelt;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.FurnaceExtract> extract() {
            return extract;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BrewFuel> brewFuel() {
            return brewFuel;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.Brew> brew() {
            return brew;
        }
    }

    static final class FakeChunkHooks implements dev.brms.eris.bridge.ChunkHooks {
        final FakeBridge.FakeHook<dev.brms.eris.bridge.ChunkLoaded> load =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.ChunkUnloading> unload =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.ChunkEntities> entitiesLoad =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.ChunkEntities> entitiesUnload =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.PlayerChunk> playerChunk =
                new FakeBridge.FakeHook<>();

        @Override
        public HookPoint<dev.brms.eris.bridge.ChunkLoaded> load() {
            return load;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.ChunkUnloading> unload() {
            return unload;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.ChunkEntities> entitiesLoad() {
            return entitiesLoad;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.ChunkEntities> entitiesUnload() {
            return entitiesUnload;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.PlayerChunk> playerChunk() {
            return playerChunk;
        }
    }

    static final class FakeBorderHooks implements dev.brms.eris.bridge.BorderHooks {
        final FakeBridge.FakeHook<dev.brms.eris.bridge.BorderCenter> center =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.BorderSize> size =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.BorderFinish> finish =
                new FakeBridge.FakeHook<>();

        @Override
        public HookPoint<dev.brms.eris.bridge.BorderCenter> center() {
            return center;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BorderSize> size() {
            return size;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BorderFinish> finish() {
            return finish;
        }
    }

    static final class FakeRaidHooks implements dev.brms.eris.bridge.RaidHooks {
        final FakeBridge.FakeHook<dev.brms.eris.bridge.RaidTrigger> trigger =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.RaidWave> wave = new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.RaidFinish> finish =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.RaidStop> stop = new FakeBridge.FakeHook<>();

        @Override
        public HookPoint<dev.brms.eris.bridge.RaidTrigger> trigger() {
            return trigger;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.RaidWave> wave() {
            return wave;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.RaidFinish> finish() {
            return finish;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.RaidStop> stop() {
            return stop;
        }
    }

    static final class FakeServerHooks implements dev.brms.eris.bridge.ServerHooks {
        final FakeBridge.FakeHook<dev.brms.eris.bridge.TickStart> tickStart =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.TickEnd> tickEnd =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.Reloaded> reloaded =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.WhitelistToggle> whitelistToggle =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.WhitelistEntry> whitelistEntry =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.WhitelistCheck> whitelistCheck =
                new FakeBridge.FakeHook<>();

        @Override
        public HookPoint<dev.brms.eris.bridge.TickStart> tickStart() {
            return tickStart;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.TickEnd> tickEnd() {
            return tickEnd;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.Reloaded> reloaded() {
            return reloaded;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.WhitelistToggle> whitelistToggle() {
            return whitelistToggle;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.WhitelistEntry> whitelistEntry() {
            return whitelistEntry;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.WhitelistCheck> whitelistCheck() {
            return whitelistCheck;
        }
    }

    static final class FakeProfilesHooks implements dev.brms.eris.bridge.ProfileHooks {
        final FakeBridge.FakeHook<dev.brms.eris.bridge.ProfileLookup> lookup =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.ProfileFill> fill =
                new FakeBridge.FakeHook<>();

        @Override
        public HookPoint<dev.brms.eris.bridge.ProfileLookup> lookup() {
            return lookup;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.ProfileFill> fill() {
            return fill;
        }
    }

    static final class FakeRecipes implements RecipeDirectory {
        final List<RecipeInfo> recipes = new ArrayList<>();

        @Override
        public List<RecipeInfo> all() {
            return List.copyOf(recipes);
        }

        @Override
        public Optional<RecipeInfo> byKey(String key) {
            return recipes.stream().filter(r -> r.key().equals(key)).findFirst();
        }
    }

    static final class FakeAnvilState implements AnvilState {
        int cost;
        int itemCost;
        String renameText;

        @Override
        public int cost() {
            return cost;
        }

        @Override
        public void cost(int levels) {
            cost = levels;
        }

        @Override
        public int itemCost() {
            return itemCost;
        }

        @Override
        public void itemCost(int count) {
            itemCost = count;
        }

        @Override
        public Optional<String> renameText() {
            return Optional.ofNullable(renameText);
        }
    }

    static final class FakeEnchantState implements EnchantState {
        int seed;
        private final EnchantOffers.Offer[] offers = new EnchantOffers.Offer[3];

        @Override
        public int seed() {
            return seed;
        }

        @Override
        public void seed(int value) {
            seed = value;
        }

        @Override
        public List<EnchantOffers.Offer> offers() {
            return Arrays.asList(offers.clone());
        }

        @Override
        public void offers(List<EnchantOffers.Offer> values) {
            if (values.size() != offers.length) {
                throw new IllegalArgumentException("offers must have 3 places");
            }
            values.toArray(offers);
        }
    }

    static final class FakeMerchant implements MerchantBridge {
        final List<MerchantTrade> trades = new ArrayList<>();
        EntityBridge trader;
        int selectedIndex;

        @Override
        public List<MerchantTrade> trades() {
            return List.copyOf(trades);
        }

        @Override
        public Optional<EntityBridge> entity() {
            return Optional.ofNullable(trader);
        }

        @Override
        public int selectedIndex() {
            return selectedIndex;
        }
    }

    static final class FakeRaid implements RaidBridge {
        int id = 1;
        boolean started;
        long activeTicks;
        int badOmenLevel;
        LocationRecord location = new LocationRecord("minecraft:overworld", 0, 64, 0, 0, 0);
        Status status = Status.ONGOING;
        int spawnedGroups;
        int totalGroups;
        int totalWaves;
        float totalHealth;
        final Set<UUID> heroes = new java.util.LinkedHashSet<>();
        final List<EntityBridge> raiders = new ArrayList<>();

        @Override
        public int id() {
            return id;
        }

        @Override
        public boolean started() {
            return started;
        }

        @Override
        public long activeTicks() {
            return activeTicks;
        }

        @Override
        public int badOmenLevel() {
            return badOmenLevel;
        }

        @Override
        public LocationRecord location() {
            return location;
        }

        @Override
        public Status status() {
            return status;
        }

        @Override
        public int spawnedGroups() {
            return spawnedGroups;
        }

        @Override
        public int totalGroups() {
            return totalGroups;
        }

        @Override
        public int totalWaves() {
            return totalWaves;
        }

        @Override
        public float totalHealth() {
            return totalHealth;
        }

        @Override
        public Set<UUID> heroes() {
            return Set.copyOf(heroes);
        }

        @Override
        public List<EntityBridge> raiders() {
            return List.copyOf(raiders);
        }

        @Override
        public void badOmenLevel(int level) {
            badOmenLevel = level;
        }
    }
}
