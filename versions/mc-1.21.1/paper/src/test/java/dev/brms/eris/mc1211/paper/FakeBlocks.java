// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockBridge;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.BlockTypeInfo;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.PistonReaction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/** A handful of block types and the state text rules of the game, without a game. */
final class FakeBlocks implements BlockBridge {

    /** The hooks of ADR-071, of every interface. */
    final FakeAdr071Contracts adr071 = new FakeAdr071Contracts();

    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockDestroy> destroyHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockDamage> miningHook =
            new FakeBridge.FakeHook<>();

    @Override
    public int stateRawId(String state) {
        return state.startsWith("minecraft:stone") ? 1 : state.startsWith("minecraft:") ? 77 : -1;
    }

    final FakeBridge.FakeHook<BlockBreak> breakHook = new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockDropItems> dropItemsHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockDispense> dispenseHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<BlockPlace> placeHook = new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockGrow> growHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockFade> fadeHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.LeavesDecay> decayHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.StructureGrow> structureHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockFertilize> fertilizeHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockIgnite> igniteHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockBurn> burnHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockSpread> spreadHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockFlow> flowHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockForm> formHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PlayerInteract> interactHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityInteract> interactEntityHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityDamage> damageHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ExplosionBlocks> explosionHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PistonMove> pistonHook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.SignEdit> signHook = new FakeBridge.FakeHook<>();
    private final Map<String, BlockTypeInfo> types = new LinkedHashMap<>();

    /** Piston answers by canonical state; a state without one is pushed normally. */
    final Map<String, PistonReaction> pistonReactions = new HashMap<>();

    /** Canonical states the game cannot parse back, so it has no piston answer for them. */
    final Set<String> statesWithoutPistonAnswer = new HashSet<>();

    @Override
    public Optional<PistonReaction> pistonReaction(String state) {
        if (statesWithoutPistonAnswer.contains(state)) {
            return Optional.empty();
        }
        return parseState(state).map(s -> pistonReactions.getOrDefault(s, PistonReaction.NORMAL));
    }

    FakeBlocks() {
        add("air", Map.of(), true, false, false, false, null);
        add("stone", Map.of(), false, true, true, false, "minecraft:stone");
        add("dirt", Map.of(), false, true, true, false, "minecraft:dirt");
        add("water", Map.of("level", range(0, 15)), false, false, false, false, null);
        for (String anvil : List.of("anvil", "chipped_anvil", "damaged_anvil")) {
            add(
                    anvil,
                    Map.of("facing", List.of("north", "south", "west", "east")),
                    false,
                    true,
                    false,
                    false,
                    "minecraft:" + anvil);
        }
        add("fire", Map.of("age", range(0, 15)), false, false, false, false, null);
        add(
                "tnt",
                Map.of("unstable", List.of("false", "true")),
                false,
                true,
                true,
                false,
                "minecraft:tnt");
        add(
                "oak_log",
                Map.of("axis", List.of("y", "x", "z")),
                false,
                true,
                true,
                false,
                "minecraft:oak_log");
        add(
                "oak_slab",
                Map.of(
                        "type",
                        List.of("top", "bottom", "double"),
                        "waterlogged",
                        List.of("true", "false")),
                false,
                true,
                false,
                false,
                "minecraft:oak_slab");
        add(
                "chest",
                Map.of(
                        "facing",
                        List.of("north", "south", "west", "east"),
                        "type",
                        List.of("single", "left", "right"),
                        "waterlogged",
                        List.of("true", "false")),
                false,
                true,
                false,
                true,
                "minecraft:chest");
        add(
                "oak_sign",
                Map.of("rotation", range(0, 15), "waterlogged", List.of("true", "false")),
                false,
                false,
                false,
                true,
                "minecraft:oak_sign");
        add("barrel", Map.of(), false, true, true, true, "minecraft:barrel");
        for (String plain :
                new String[] {"jukebox", "decorated_pot", "chiseled_bookshelf", "lectern"}) {
            add(plain, Map.of(), false, true, true, true, "minecraft:" + plain);
        }
        add(
                "hopper",
                Map.of(
                        "facing",
                        List.of("down", "north", "south", "west", "east"),
                        "enabled",
                        List.of("true", "false")),
                false,
                true,
                false,
                true,
                "minecraft:hopper");
        add("furnace", Map.of(), false, true, true, true, "minecraft:furnace");
        add("brewing_stand", Map.of(), false, false, true, true, "minecraft:brewing_stand");
        add("end_gateway", Map.of(), false, false, false, true, "minecraft:air");
        add("beacon", Map.of(), false, false, false, true, "minecraft:beacon");
        add(
                "powder_snow_cauldron",
                Map.of("level", List.of("1", "2", "3")),
                false,
                true,
                false,
                false,
                "minecraft:air");
        add("powder_snow", Map.of(), false, false, false, false, "minecraft:powder_snow_bucket");
    }

    private static List<String> range(int from, int to) {
        List<String> values = new ArrayList<>();
        for (int i = from; i <= to; i++) {
            values.add(Integer.toString(i));
        }
        return values;
    }

    void add(
            String path,
            Map<String, List<String>> properties,
            boolean air,
            boolean solid,
            boolean occluding,
            boolean blockEntity,
            String itemKey) {
        Map<String, List<String>> sorted = new TreeMap<>(properties);
        String key = path.indexOf(':') < 0 ? "minecraft:" + path : path;
        StringBuilder state = new StringBuilder(key);
        if (!sorted.isEmpty()) {
            state.append('[');
            boolean first = true;
            for (var entry : sorted.entrySet()) {
                state.append(first ? "" : ",")
                        .append(entry.getKey())
                        .append('=')
                        .append(entry.getValue().get(0));
                first = false;
            }
            state.append(']');
        }
        types.put(
                key,
                new BlockTypeInfo(
                        key,
                        state.toString(),
                        sorted,
                        air,
                        solid,
                        occluding,
                        blockEntity,
                        solid ? 1.5f : 0f,
                        solid ? 6f : 0f,
                        "block.minecraft." + path,
                        itemKey));
    }

    java.util.Set<String> keys() {
        return types.keySet();
    }

    @Override
    public Optional<BlockTypeInfo> type(String key) {
        return Optional.ofNullable(types.get(key));
    }

    @Override
    public Optional<String> parseState(String text) {
        String key = text;
        String props = "";
        int open = text.indexOf('[');
        if (open >= 0) {
            if (!text.endsWith("]")) {
                return Optional.empty();
            }
            key = text.substring(0, open);
            props = text.substring(open + 1, text.length() - 1);
        }
        if (!key.contains(":")) {
            key = "minecraft:" + key;
        }
        BlockTypeInfo info = types.get(key);
        if (info == null) {
            return Optional.empty();
        }
        Map<String, String> values = new TreeMap<>();
        for (String entry : info.defaultState().replaceAll("^[^\\[]*\\[?|\\]$", "").split(",")) {
            if (!entry.isEmpty()) {
                values.put(entry.split("=")[0], entry.split("=")[1]);
            }
        }
        if (!props.isEmpty()) {
            for (String pair : props.split(",")) {
                String[] kv = pair.split("=", 2);
                List<String> allowed = info.properties().get(kv[0]);
                if (kv.length != 2 || allowed == null || !allowed.contains(kv[1])) {
                    return Optional.empty();
                }
                values.put(kv[0], kv[1]);
            }
        }
        if (values.isEmpty()) {
            return Optional.of(key);
        }
        StringBuilder out = new StringBuilder(key).append('[');
        boolean first = true;
        for (var entry : values.entrySet()) {
            out.append(first ? "" : ",")
                    .append(entry.getKey())
                    .append('=')
                    .append(entry.getValue());
            first = false;
        }
        return Optional.of(out.append(']').toString());
    }

    @Override
    public dev.brms.eris.bridge.GameplayHooks gameplay() {
        return new dev.brms.eris.bridge.GameplayHooks() {
            @Override
            public HookPoint<dev.brms.eris.bridge.PlayerInteract> interact() {
                return interactHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EntityInteract> interactEntity() {
                return interactEntityHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EntityDamage> damage() {
                return damageHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ExplosionBlocks> explosion() {
                return explosionHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PistonMove> piston() {
                return pistonHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.SignEdit> signEdit() {
                return signHook;
            }
        };
    }

    @Override
    public BlockHooks hooks() {
        return adr071.new BlockBase() {
            @Override
            public HookPoint<BlockBreak> breakBlock() {
                return breakHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BlockDropItems> dropItems() {
                return dropItemsHook;
            }

            @Override
            public HookPoint<BlockPlace> placeBlock() {
                return placeHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BlockDispense> dispense() {
                return dispenseHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BlockIgnite> ignite() {
                return igniteHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BlockBurn> burn() {
                return burnHook;
            }

            @Override
            public dev.brms.eris.bridge.GrowthHooks growth() {
                return new dev.brms.eris.bridge.GrowthHooks() {
                    @Override
                    public HookPoint<dev.brms.eris.bridge.BlockGrow> grow() {
                        return growHook;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.BlockFade> fade() {
                        return fadeHook;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.LeavesDecay> leavesDecay() {
                        return decayHook;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.StructureGrow> structure() {
                        return structureHook;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.BlockFertilize> fertilize() {
                        return fertilizeHook;
                    }
                };
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BlockSpread> spread() {
                return spreadHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BlockFlow> flow() {
                return flowHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BlockForm> form() {
                return formHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BlockDestroy> destroy() {
                return destroyHook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BlockDamage> damage() {
                return miningHook;
            }
        };
    }
}
