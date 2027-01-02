// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.DataPackInfo;
import io.papermc.paper.datapack.Datapack;
import io.papermc.paper.datapack.DatapackManager;
import io.papermc.paper.datapack.DatapackSource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.FeatureFlag;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.packs.DataPack;
import org.bukkit.packs.DataPackManager;

/**
 * Both data pack managers (ADR-072), read only. A pack is a value taken when it was asked for. What
 * the bridge does not carry (formats, features, source) and every write throws.
 */
@SuppressWarnings({"removal", "deprecation"})
final class ErisDataPacks {

    private ErisDataPacks() {}

    private static List<DataPackInfo> read(ErisServer server) {
        return server.readOnMainThread(
                "data pack read", () -> server.bridge().serverInfo().dataPacks());
    }

    private static Component component(String json) {
        return GsonComponentSerializer.gson().deserialize(json);
    }

    /** Bukkit's: packs by id, as the game keeps the available ones. */
    static DataPackManager bukkit(ErisServer server) {
        return new DataPackManager() {
            private Collection<DataPack> packs(Predicate<DataPackInfo> wanted) {
                return read(server).stream()
                        .filter(wanted)
                        .sorted(Comparator.comparing(DataPackInfo::name))
                        .<DataPack>map(BukkitPack::new)
                        .toList();
            }

            @Override
            public Collection<DataPack> getDataPacks() {
                return packs(pack -> true);
            }

            /** Paper looks the pack up by the key's value alone; an unknown one is null here. */
            @Override
            public DataPack getDataPack(NamespacedKey key) {
                Preconditions.checkArgument(key != null, "namespacedKey cannot be null");
                return packs(pack -> pack.name().equals(key.getKey())).stream()
                        .findFirst()
                        .orElse(null);
            }

            @Override
            public Collection<DataPack> getEnabledDataPacks(World world) {
                Preconditions.checkArgument(world != null, "world cannot be null");
                return packs(DataPackInfo::enabled);
            }

            @Override
            public Collection<DataPack> getDisabledDataPacks(World world) {
                Preconditions.checkArgument(world != null, "world cannot be null");
                return packs(pack -> !pack.enabled());
            }

            @Override
            public boolean isEnabledByFeature(org.bukkit.Material material, World world) {
                throw Unsupported.method("DataPackManager#isEnabledByFeature");
            }

            @Override
            public boolean isEnabledByFeature(org.bukkit.inventory.ItemType type, World world) {
                throw Unsupported.method("DataPackManager#isEnabledByFeature");
            }

            @Override
            public boolean isEnabledByFeature(org.bukkit.block.BlockType type, World world) {
                throw Unsupported.method("DataPackManager#isEnabledByFeature");
            }

            @Override
            public boolean isEnabledByFeature(org.bukkit.entity.EntityType type, World world) {
                throw Unsupported.method("DataPackManager#isEnabledByFeature");
            }
        };
    }

    /** Paper's: the enabled packs in the order the game applies them. */
    static DatapackManager paper(ErisServer server) {
        return new DatapackManager() {
            private Collection<Datapack> packs(Predicate<DataPackInfo> wanted) {
                List<Datapack> result = new ArrayList<>();
                for (DataPackInfo pack : read(server)) {
                    if (wanted.test(pack)) {
                        result.add(new PaperPack(pack));
                    }
                }
                return java.util.Collections.unmodifiableList(result);
            }

            @Override
            public void refreshPacks() {
                throw Unsupported.method("DatapackManager#refreshPacks()");
            }

            @Override
            public Datapack getPack(String name) {
                Objects.requireNonNull(name, "name");
                return packs(pack -> pack.name().equals(name)).stream().findFirst().orElse(null);
            }

            @Override
            public Collection<Datapack> getPacks() {
                return packs(pack -> true).stream()
                        .sorted(Comparator.comparing(Datapack::getName))
                        .toList();
            }

            @Override
            public Collection<Datapack> getEnabledPacks() {
                return packs(DataPackInfo::enabled);
            }
        };
    }

    private record BukkitPack(DataPackInfo info) implements DataPack {

        @Override
        public NamespacedKey getKey() {
            return NamespacedKey.fromString(info.name());
        }

        @Override
        public String getTitle() {
            return LegacyComponentSerializer.legacySection().serialize(component(info.titleJson()));
        }

        @Override
        public String getDescription() {
            return LegacyComponentSerializer.legacySection()
                    .serialize(component(info.descriptionJson()));
        }

        @Override
        public boolean isEnabled() {
            return info.enabled();
        }

        @Override
        public boolean isRequired() {
            return info.required();
        }

        @Override
        public DataPack.Compatibility getCompatibility() {
            return switch (info.compatibility()) {
                case "TOO_NEW" -> DataPack.Compatibility.NEW;
                case "TOO_OLD" -> DataPack.Compatibility.OLD;
                default -> DataPack.Compatibility.COMPATIBLE;
            };
        }

        @Override
        public int getPackFormat() {
            throw Unsupported.method("DataPack#getPackFormat()");
        }

        @Override
        public int getMinSupportedPackFormat() {
            throw Unsupported.method("DataPack#getMinSupportedPackFormat()");
        }

        @Override
        public int getMaxSupportedPackFormat() {
            throw Unsupported.method("DataPack#getMaxSupportedPackFormat()");
        }

        @Override
        public java.util.Set<FeatureFlag> getRequestedFeatures() {
            throw Unsupported.method("DataPack#getRequestedFeatures()");
        }

        @Override
        public DataPack.Source getSource() {
            throw Unsupported.method("DataPack#getSource()");
        }
    }

    private record PaperPack(DataPackInfo info) implements Datapack {

        @Override
        public String getName() {
            return info.name();
        }

        @Override
        public Component getTitle() {
            return component(info.titleJson());
        }

        @Override
        public Component getDescription() {
            return component(info.descriptionJson());
        }

        @Override
        public boolean isRequired() {
            return info.required();
        }

        @Override
        public Datapack.Compatibility getCompatibility() {
            return Datapack.Compatibility.valueOf(info.compatibility());
        }

        @Override
        public boolean isEnabled() {
            return info.enabled();
        }

        @Override
        public void setEnabled(boolean enabled) {
            throw Unsupported.method("Datapack#setEnabled(boolean)");
        }

        @Override
        public java.util.Set<FeatureFlag> getRequiredFeatures() {
            throw Unsupported.method("Datapack#getRequiredFeatures()");
        }

        @Override
        public DatapackSource getSource() {
            throw Unsupported.method("Datapack#getSource()");
        }

        @Override
        public Component computeDisplayName() {
            throw Unsupported.method("Datapack#computeDisplayName()");
        }
    }
}
