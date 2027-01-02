// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Where system tests keep their servers, and how a prepared server directory is created. Test
 * servers live under {@code <repository>/local/systemtest} (gitignored). The harness writes {@code
 * eula=true} there, and only there: it refuses any other location.
 */
public final class TestEnvironment {

    private static final Set<String> NOT_COPIED =
            Set.of("world", "logs", "crash-reports", "test-logs");
    private static Path preparedBase;

    /**
     * The server port of this test JVM: {@code eris.test.port} if set, otherwise a free loopback
     * port chosen once per JVM, so test runs in parallel worktrees never fight over one fixed port.
     */
    public static final int PORT = defaultPort();

    private TestEnvironment() {}

    /** The distribution jar under test ({@code eris.test.jar}). */
    public static Path erisJar() {
        return required("eris.test.jar");
    }

    /**
     * The hello fixture plugin jar built by {@code :test-plugins} ({@code
     * eris.test.fixture.hello}).
     */
    public static Path helloPlugin() {
        return required("eris.test.fixture.hello");
    }

    /**
     * The lingering fixture plugin jar ({@code eris.test.fixture.lingering}): it leaves a
     * non-daemon thread running after the server stopped.
     */
    public static Path lingeringPlugin() {
        return required("eris.test.fixture.lingering");
    }

    /**
     * The async-tail fixture plugin jar ({@code eris.test.fixture.asynctail}): async tasks still
     * running when the server stops.
     */
    public static Path asyncTailPlugin() {
        return required("eris.test.fixture.asynctail");
    }

    /** The {@code vehiclelifedrive} fixture plugin: creation, tick and collisions (ADR-070). */
    public static Path vehicleLifeDrivePlugin() {
        return required("eris.test.fixture.vehiclelifedrive");
    }

    /** The {@code serverdrive} fixture plugin: the server and whitelist events (ADR-070). */
    public static Path serverdrivePlugin() {
        return required("eris.test.fixture.serverdrive");
    }

    /**
     * The login fixture plugin jar ({@code eris.test.fixture.login}): reports and steers the
     * pre-login, login and kick events by player name.
     */
    public static Path loginPlugin() {
        return required("eris.test.fixture.login");
    }

    /** The {@code sparkuser} fixture plugin: {@code depend: [spark]} and reads the spark API. */
    public static Path sparkUserPlugin() {
        return required("eris.test.fixture.sparkuser");
    }

    /** The pinned upstream spark jar (the one the distribution embeds), {@code eris.test.spark}. */
    public static Path sparkJar() {
        return required("eris.test.spark");
    }

    /** The config-probe fixture ({@code eris.test.fixture.configprobe}), ADR-032 Amendment A. */
    public static Path configProbePlugin() {
        return required("eris.test.fixture.configprobe");
    }

    /** The plugin-messaging fixture ({@code eris.test.fixture.msgprobe}), ADR-037 D1. */
    public static Path msgProbePlugin() {
        return required("eris.test.fixture.msgprobe");
    }

    /** The join and quit message fixture ({@code eris.test.fixture.joinmsg}), ADR-034 B. */
    public static Path joinMsgPlugin() {
        return required("eris.test.fixture.joinmsg");
    }

    /** The reflection fixture ({@code eris.test.fixture.reflect}), before its names are added. */
    public static Path reflectPlugin() {
        return required("eris.test.fixture.reflect");
    }

    /** The NMS fixture the admin grants NMS access to ({@code eris.test.fixture.nmsGranted}). */
    public static Path nmsGrantedPlugin() {
        return required("eris.test.fixture.nmsGranted");
    }

    /** The same NMS fixture under another name, never granted. */
    public static Path nmsUngrantedPlugin() {
        return required("eris.test.fixture.nmsUngranted");
    }

    /** The pinned Vault jar fetched by {@code :test-plugins:fetchServicePlugins}. */
    public static Path vaultPlugin() {
        return required("eris.test.service.vault");
    }

    /** The pinned PlaceholderAPI jar fetched by {@code :test-plugins:fetchServicePlugins}. */
    public static Path placeholderApiPlugin() {
        return required("eris.test.service.papi");
    }

    /** The {@code worlds} fixture plugin (M2: worlds, chunks, entities, teleports). */
    public static Path worldsPlugin() {
        return required("eris.test.fixture.worlds");
    }

    /** The pinned EssentialsX jar (black box, ADR-011 tier C). */
    public static Path essentialsPlugin() {
        return required("eris.test.service.essentials");
    }

    /** The pinned EssentialsXSpawn jar. */
    public static Path essentialsSpawnPlugin() {
        return required("eris.test.service.essentialsspawn");
    }

    /** The pinned GriefPrevention jar (black box, ADR-011 tier C). */
    public static Path griefPreventionPlugin() {
        return required("eris.test.service.griefprevention");
    }

    /** The pinned ChestShop jar (black box, ADR-011 tier C). */
    public static Path chestShopPlugin() {
        return required("eris.test.service.chestshop");
    }

    /** The pinned WorldEdit jar (black box, ADR-011 tier C). */
    public static Path worldEditPlugin() {
        return required("eris.test.service.worldedit");
    }

    /** The pinned FastAsyncWorldEdit jar (black box, ADR-011 tier C). */
    public static Path fastAsyncWorldEditPlugin() {
        return required("eris.test.service.fawe");
    }

    /** The pinned WorldGuard jar (black box, ADR-011 tier C). */
    public static Path worldGuardPlugin() {
        return required("eris.test.service.worldguard");
    }

    /** The {@code dispatchdrive} fixture plugin (ADR-034): dispatches vanilla commands. */
    public static Path dispatchDrivePlugin() {
        return required("eris.test.fixture.dispatchdrive");
    }

    /** The {@code skindrive} fixture plugin: reports each player's textures property. */
    public static Path skinDrivePlugin() {
        return required("eris.test.fixture.skindrive");
    }

    /** The ADR-018 T0 access-spike fixture ({@code eris.test.fixture.nettyspike}). */
    public static Path nettySpikePlugin() {
        return required("eris.test.fixture.nettyspike");
    }

    /**
     * The ADR-018 T1-T5 fixture, a plugin with ProtocolLib listeners ({@code
     * eris.test.fixture.plibprobe}).
     */
    public static Path plibProbePlugin() {
        return required("eris.test.fixture.plibprobe");
    }

    /** The pinned ProtocolLib jar (black box, ADR-011 tier C). */
    public static Path protocolLibPlugin() {
        return required("eris.test.service.protocollib");
    }

    /** The pinned SkinsRestorer jar (black box, ADR-011 tier C). */
    public static Path skinsRestorerPlugin() {
        return required("eris.test.service.skinsrestorer");
    }

    /** The pinned LuckPerms 5.5.106 Bukkit jar (black box, ADR-011 tier C). */
    public static Path luckPermsPlugin() {
        return required("eris.test.service.luckperms");
    }

    /** The pinned Multiverse-Core 5.9.0 jar (black box, ADR-011 tier C). */
    public static Path multiversePlugin() {
        return required("eris.test.service.multiverse");
    }

    /** The {@code lpdrive} fixture plugin: runs /lp commands and probes the bot's permissions. */
    public static Path lpDrivePlugin() {
        return required("eris.test.fixture.lpdrive");
    }

    /** The {@code weatherdrive} fixture plugin: drives weather and lightning (ADR-050). */
    public static Path weatherDrivePlugin() {
        return required("eris.test.fixture.weatherdrive");
    }

    /** The {@code worlddrive} fixture plugin: drives the world and border events (ADR-070). */
    public static Path worldDrivePlugin() {
        return required("eris.test.fixture.worlddrive");
    }

    /** The {@code cmdmapdrive} fixture plugin: the {@code commandMap} field (ADR-012). */
    public static Path cmdmapdrivePlugin() {
        return required("eris.test.fixture.cmdmapdrive");
    }

    /** The {@code cmdevdrive} fixture plugin: unknown commands and suggestions (ADR-070). */
    public static Path cmdevdrivePlugin() {
        return required("eris.test.fixture.cmdevdrive");
    }

    /** The {@code pingdrive} fixture plugin: the server list ping (ADR-069). */
    public static Path pingdrivePlugin() {
        return required("eris.test.fixture.pingdrive");
    }

    /** The {@code raiddrive} fixture plugin: drives the raid events (ADR-070). */
    public static Path raidDrivePlugin() {
        return required("eris.test.fixture.raiddrive");
    }

    /** The {@code blastdrive} fixture plugin: explosions, knockback and velocity (ADR-071). */
    public static Path blastDrivePlugin() {
        return required("eris.test.fixture.blastdrive");
    }

    /** The {@code spawndrive} fixture plugin: spawning, tracking and removal (ADR-071). */
    public static Path spawnDrivePlugin() {
        return required("eris.test.fixture.spawndrive");
    }

    /** The {@code leveldrive} fixture plugin: cauldrons, farmland, fluids, sponges (ADR-071). */
    public static Path levelDrivePlugin() {
        return required("eris.test.fixture.leveldrive");
    }

    /** The {@code handitemdrive} fixture plugin: drives the hand and item events (ADR-071). */
    public static Path handItemDrivePlugin() {
        return required("eris.test.fixture.handitemdrive");
    }

    /** The {@code signleashdrive} fixture plugin: drives the sign and leash events (ADR-071). */
    public static Path signLeashDrivePlugin() {
        return required("eris.test.fixture.signleashdrive");
    }

    /** The {@code itemusedrive} fixture plugin: buckets, berries, shears, tags, placements. */
    public static Path itemUseDrivePlugin() {
        return required("eris.test.fixture.itemusedrive");
    }

    /** The {@code cookingdrive} fixture plugin: composters, stands, campfires, crafters. */
    public static Path cookingDrivePlugin() {
        return required("eris.test.fixture.cookingdrive");
    }

    /** The {@code weardrive} fixture plugin: drives the wear and totem events (ADR-071). */
    public static Path wearDrivePlugin() {
        return required("eris.test.fixture.weardrive");
    }

    /** The {@code shotdrive} fixture plugin: drives the shot events (ADR-071). */
    public static Path shotDrivePlugin() {
        return required("eris.test.fixture.shotdrive");
    }

    /** The {@code mobmovedrive} fixture plugin: drives the movement state events (ADR-071). */
    public static Path mobMoveDrivePlugin() {
        return required("eris.test.fixture.mobmovedrive");
    }

    /** The {@code xpdrive} fixture plugin: drives the experience events (ADR-071). */
    public static Path xpDrivePlugin() {
        return required("eris.test.fixture.xpdrive");
    }

    /** The {@code momentdrive} fixture plugin: drives the player state events (ADR-071). */
    public static Path momentDrivePlugin() {
        return required("eris.test.fixture.momentdrive");
    }

    /** The {@code dispensedrive} fixture plugin: dispensers and broken blocks (ADR-071). */
    public static Path dispenseDrivePlugin() {
        return required("eris.test.fixture.dispensedrive");
    }

    /** The {@code primedrive} fixture plugin: TNT, bells, notes, placements (ADR-071). */
    public static Path primeDrivePlugin() {
        return required("eris.test.fixture.primedrive");
    }

    /** The {@code lootdrive} fixture plugin: rolls container loot (ADR-070). */
    public static Path lootDrivePlugin() {
        return required("eris.test.fixture.lootdrive");
    }

    /** The {@code ticketdrive} fixture plugin: drives the plugin chunk tickets (ADR-066). */
    public static Path ticketDrivePlugin() {
        return required("eris.test.fixture.ticketdrive");
    }

    /** The {@code profiledrive} fixture plugin: answers and records profile events (ADR-070). */
    public static Path profileDrivePlugin() {
        return required("eris.test.fixture.profiledrive");
    }

    /** The {@code statedrive} fixture plugin: stages entity state changes (ADR-050). */
    public static Path stateDrivePlugin() {
        return required("eris.test.fixture.statedrive");
    }

    /** The {@code animaldrive} fixture plugin: feeds, breeds, dyes and hives (ADR-071 E1). */
    public static Path animalDrivePlugin() {
        return required("eris.test.fixture.animaldrive");
    }

    /** The {@code horsedrive} fixture plugin: calls the AbstractHorse members (ADR-071 W2). */
    public static Path horseDrivePlugin() {
        return required("eris.test.fixture.horsedrive");
    }

    /** The {@code cartdrive} fixture plugin: calls every Minecart member (ADR-057). */
    public static Path cartDrivePlugin() {
        return required("eris.test.fixture.cartdrive");
    }

    /** The {@code bossbardrive} fixture plugin: shows and changes boss bars (ADR-053). */
    public static Path bossBarDrivePlugin() {
        return required("eris.test.fixture.bossbardrive");
    }

    /** The {@code miningdrive} fixture plugin: destroying and mining blocks (ADR-067). */
    public static Path miningDrivePlugin() {
        return required("eris.test.fixture.miningdrive");
    }

    /** The {@code pickupdrive} fixture plugin: the pickup events (ADR-067). */
    public static Path pickupDrivePlugin() {
        return required("eris.test.fixture.pickupdrive");
    }

    /** The {@code spigotdrive} fixture plugin: calls the Spigot layer of the API. */
    public static Path spigotDrivePlugin() {
        return required("eris.test.fixture.spigotdrive");
    }

    /** The {@code scoreboarddrive} fixture plugin: drives the scoreboard API (ADR-058). */
    public static Path scoreboardDrivePlugin() {
        return required("eris.test.fixture.scoreboarddrive");
    }

    /** The {@code wedrive} fixture plugin: drives WorldEdit commands as the bot. */
    public static Path wedrivePlugin() {
        return required("eris.test.fixture.wedrive");
    }

    /** The {@code chunkevdrive} fixture plugin: drives the chunk events (ADR-070). */
    public static Path chunkEventsDrivePlugin() {
        return required("eris.test.fixture.chunkevdrive");
    }

    /** The {@code chunkdrive} fixture plugin: loads a chunk from a spawn event (ADR-044). */
    public static Path chunkDrivePlugin() {
        return required("eris.test.fixture.chunkdrive");
    }

    /** The {@code firedrive} fixture plugin: stages fire and reports what is left (ADR-039). */
    public static Path fireDrivePlugin() {
        return required("eris.test.fixture.firedrive");
    }

    /** The {@code fireprobe} fixture plugin: logs the fields of the fire events. */
    public static Path fireProbePlugin() {
        return required("eris.test.fixture.fireprobe");
    }

    /** The {@code fluiddrive} fixture plugin: stages fluids and buckets (ADR-039). */
    public static Path fluidDrivePlugin() {
        return required("eris.test.fixture.fluiddrive");
    }

    /** The {@code fluidprobe} fixture plugin: logs the fields of the fluid and bucket events. */
    public static Path fluidProbePlugin() {
        return required("eris.test.fixture.fluidprobe");
    }

    /** The {@code eventsdrive} fixture plugin: growth, portal and projectile events. */
    public static Path eventsDrivePlugin() {
        return required("eris.test.fixture.eventsdrive");
    }

    /** The {@code getterdrive} fixture plugin: entity members read in fired events. */
    public static Path getterDrivePlugin() {
        return required("eris.test.fixture.getterdrive");
    }

    /** The {@code projectiledrive} fixture plugin: projectiles, eggs and falling blocks. */
    public static Path projectileDrivePlugin() {
        return required("eris.test.fixture.projectiledrive");
    }

    /** The {@code vehicledrive} fixture plugin: boats and minecarts broken or kept (ADR-062). */
    public static Path vehicleDrivePlugin() {
        return required("eris.test.fixture.vehicledrive");
    }

    /** The {@code ridedrive} fixture plugin: mounting and getting off (ADR-062). */
    public static Path rideDrivePlugin() {
        return required("eris.test.fixture.ridedrive");
    }

    /** The {@code hangingdrive} fixture plugin: stages hangings, stands and crystals (ADR-039). */
    public static Path hangingDrivePlugin() {
        return required("eris.test.fixture.hangingdrive");
    }

    /** The {@code mobgriefdrive} fixture plugin: mobs and a player changing blocks (ADR-045). */
    public static Path mobGriefDrivePlugin() {
        return required("eris.test.fixture.mobgriefdrive");
    }

    /** The {@code playerdrive} fixture plugin: stages the player state events (ADR-043). */
    public static Path playerDrivePlugin() {
        return required("eris.test.fixture.playerdrive");
    }

    /** The {@code actiondrive} fixture plugin: consume, beds, shearing and fishing (ADR-043). */
    public static Path actionDrivePlugin() {
        return required("eris.test.fixture.actiondrive");
    }

    /** The {@code healload} fixture plugin: the heal load of ADR-043 section 10. */
    public static Path healLoadPlugin() {
        return required("eris.test.fixture.healload");
    }

    /** The {@code hopperdrive} fixture plugin: stages automatic item transfers (ADR-039). */
    public static Path hopperDrivePlugin() {
        return required("eris.test.fixture.hopperdrive");
    }

    /** The {@code itemdrive} fixture plugin: item entities and death drops (ADR-044). */
    public static Path itemDrivePlugin() {
        return required("eris.test.fixture.itemdrive");
    }

    /** The {@code stationdrive} fixture plugin: windows opened without a block (ADR-069). */
    public static Path stationDrivePlugin() {
        return required("eris.test.fixture.stationdrive");
    }

    /** The {@code craftdrive} fixture plugin: recipes and crafting grids (ADR-070 track X). */
    public static Path craftDrivePlugin() {
        return required("eris.test.fixture.craftdrive");
    }

    /** The {@code owngriddrive} fixture plugin: clicks in the player's own screen (ADR-070). */
    public static Path ownGridDrivePlugin() {
        return required("eris.test.fixture.owngriddrive");
    }

    /** The {@code deathclosedrive} fixture plugin: a death with a window open (ADR-071). */
    public static Path deathCloseDrivePlugin() {
        return required("eris.test.fixture.deathclosedrive");
    }

    /** The {@code furnacedrive} fixture plugin: furnaces and brewing stands (ADR-070). */
    public static Path furnaceDrivePlugin() {
        return required("eris.test.fixture.furnacedrive");
    }

    /** The {@code viewdrive} fixture plugin: stacks a plugin takes from inventories (ADR-049). */
    public static Path viewDrivePlugin() {
        return required("eris.test.fixture.viewdrive");
    }

    /** The {@code placedrive} fixture plugin: what a refused placement leaves behind. */
    public static Path placeDrivePlugin() {
        return required("eris.test.fixture.placedrive");
    }

    /** The {@code helddrive} fixture plugin: stacks an event hands out, and stacks above 99. */
    public static Path heldDrivePlugin() {
        return required("eris.test.fixture.helddrive");
    }

    /** The {@code hopperload} fixture plugin: 1000 running hoppers (ADR-039 section 9). */
    public static Path hopperLoadPlugin() {
        return required("eris.test.fixture.hopperload");
    }

    /** The {@code wgdrive} fixture plugin: drives WorldGuard regions and flags as the bot. */
    public static Path wgdrivePlugin() {
        return required("eris.test.fixture.wgdrive");
    }

    /** The {@code itemmeta} fixture plugin (ADR-048: meta subtypes and item PDC). */
    public static Path itemMetaPlugin() {
        return required("eris.test.fixture.itemmeta");
    }

    /** The {@code savedmeta} fixture plugin: item YAML moved between Paper and Eris. */
    public static Path savedMetaPlugin() {
        return required("eris.test.fixture.savedmeta");
    }

    /** The {@code entitydata} fixture plugin (ADR-019: entity persistent data). */
    public static Path entityDataPlugin() {
        return required("eris.test.fixture.entitydata");
    }

    /** The {@code blockdata} fixture plugin (ADR-019 Amendment A: block entity data). */
    public static Path blockDataPlugin() {
        return required("eris.test.fixture.blockdata");
    }

    /** The {@code blockstatedrive} fixture plugin (ADR-063: container and tile states). */
    public static Path blockStateDrivePlugin() {
        return required("eris.test.fixture.blockstatedrive");
    }

    /** The {@code items} fixture plugin (M3: materials, stacks, inventories). */
    public static Path itemsPlugin() {
        return required("eris.test.fixture.items");
    }

    /** The {@code blocks} fixture plugin (M3 blocks half: blocks, block data, world, Player). */
    public static Path blocksPlugin() {
        return required("eris.test.fixture.blocks");
    }

    /** The {@code essdrive} fixture plugin: runs EssentialsX commands as the test player. */
    public static Path essdrivePlugin() {
        return required("eris.test.fixture.essdrive");
    }

    /**
     * The {@code dropsdrive} fixture plugin: breaks torches as the bot and reports the drop events.
     */
    public static Path dropsdrivePlugin() {
        return required("eris.test.fixture.dropsdrive");
    }

    /** The {@code handlerdrive} fixture plugin: reads and edits {@code HandlerList} (ADR-042). */
    public static Path handlerdrivePlugin() {
        return required("eris.test.fixture.handlerdrive");
    }

    /** The {@code permdrive} fixture plugin: reports and changes permissions (ADR-014 F). */
    public static Path permdrivePlugin() {
        return required("eris.test.fixture.permdrive");
    }

    /** The {@code tabdrive} fixture plugin: commands that complete their arguments (ADR-041). */
    public static Path tabdrivePlugin() {
        return required("eris.test.fixture.tabdrive");
    }

    /** The {@code inputdrive} fixture plugin: the player input events (ADR-071 track A1). */
    public static Path inputdrivePlugin() {
        return required("eris.test.fixture.inputdrive");
    }

    /** The {@code clientdrive} fixture plugin: locale, completion events and selectors. */
    public static Path clientdrivePlugin() {
        return required("eris.test.fixture.clientdrive");
    }

    /** The {@code cmddrive} fixture plugin: cancels and rewrites typed commands (ADR-039 T5). */
    public static Path cmddrivePlugin() {
        return required("eris.test.fixture.cmddrive");
    }

    /** The {@code protdrive} fixture plugin: drives GriefPrevention and ChestShop as the bot. */
    public static Path protdrivePlugin() {
        return required("eris.test.fixture.protdrive");
    }

    /** The {@code libuser} fixture: {@code plugin.yml} with {@code libraries:} (ADR-026). */
    public static Path libUserPlugin() {
        return required("eris.test.fixture.libuser");
    }

    /**
     * The {@code loaderuser} fixture: a {@code paper-plugin.yml} loader adding a Maven and a jar
     * library.
     */
    public static Path loaderUserPlugin() {
        return required("eris.test.fixture.loaderuser");
    }

    /** The {@code driverlib} fixture: JDBC drivers as a plugin sees them, with a library driver. */
    public static Path driverLibPlugin() {
        return required("eris.test.fixture.driverlib");
    }

    /** The {@code loaderfail} fixture: a loader whose library fails its checksum. */
    public static Path loaderFailPlugin() {
        return required("eris.test.fixture.loaderfail");
    }

    /** The Maven-layout directory of the fixture libraries ({@code eris.test.fixture.repo}). */
    public static Path fixtureRepository() {
        return required("eris.test.fixture.repo");
    }

    /** The {@code services} fixture plugin (Vault economy provider and a PAPI expansion). */
    public static Path servicesFixturePlugin() {
        return required("eris.test.fixture.services");
    }

    /** The root of all test servers ({@code eris.test.work}). */
    public static Path workRoot() {
        Path root = required("eris.test.work").toAbsolutePath().normalize();
        boolean local = false;
        for (Path segment : root) {
            if (segment.toString().equals("local") || segment.toString().equals("build")) {
                local = true;
            }
        }
        if (!local) {
            throw new IllegalStateException(
                    "Test servers must live in a gitignored 'local' or 'build' directory: " + root);
        }
        return root;
    }

    /** Where reports (baseline numbers) are written ({@code eris.test.reports}). */
    public static Path reportsDir() {
        return required("eris.test.reports");
    }

    /** The Java executable of the running JVM. */
    public static Path java() {
        // -Deris.test.java=<java executable> runs the servers on another JDK.
        String override = System.getProperty("eris.test.java");
        if (override != null) {
            return Path.of(override);
        }
        String exe =
                System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win")
                        ? "java.exe"
                        : "java";
        return Path.of(System.getProperty("java.home"), "bin", exe);
    }

    /** JVM arguments applied to every boot so that all modes get the same heap. */
    public static List<String> baseJvmArgs() {
        String heap = System.getProperty("eris.test.heap", "3G");
        return new ArrayList<>(List.of("-Xms" + heap, "-Xmx" + heap));
    }

    /** {@code eris.test.port} if set, otherwise {@link #freePort()}. */
    private static int defaultPort() {
        String configured = System.getProperty("eris.test.port");
        if (configured != null && !configured.isBlank()) {
            return Integer.parseInt(configured.trim());
        }
        try {
            return freePort();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("No free port for the test servers", e);
        }
    }

    /**
     * A free TCP port on the loopback interface, chosen by the OS. Never 25565, so a test server
     * cannot collide with (or be joined by) a real one running on the machine.
     */
    public static int freePort() throws IOException {
        while (true) {
            try (java.net.ServerSocket socket =
                    new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
                int port = socket.getLocalPort();
                if (port != 25565) {
                    return port;
                }
            }
        }
    }

    private static Path required(String property) {
        String value = System.getProperty(property);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "System property "
                            + property
                            + " is not set; run through Gradle (systemTest).");
        }
        return Path.of(value);
    }

    /**
     * A server directory prepared by the distribution jar ({@code --eris-prepare-only}): the
     * installed NeoForge runtime, with no world and no mods. Prepared once per Gradle run and
     * reused; preparing again is idempotent and downloads nothing when the cache is intact.
     */
    public static synchronized Path preparedBase() throws IOException, InterruptedException {
        if (preparedBase != null) {
            return preparedBase;
        }
        Path base = workRoot().resolve("base");
        Files.createDirectories(base);
        Files.writeString(base.resolve("eula.txt"), "eula=true\n");
        List<String> command =
                List.of(java().toString(), "-jar", erisJar().toString(), "--eris-prepare-only");
        Process process =
                new ProcessBuilder(command)
                        .directory(base.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(base.resolve("prepare.log").toFile())
                        .start();
        if (!process.waitFor(15, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            throw new IllegalStateException("Preparing the runtime timed out; see prepare.log");
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException(
                    "Preparing the runtime failed with exit code "
                            + process.exitValue()
                            + "; see "
                            + base.resolve("prepare.log"));
        }
        preparedBase = base;
        return base;
    }

    /**
     * Creates a fresh server directory from the prepared base, with {@code server.properties}.
     *
     * @param name directory name under the work root
     * @param properties extra {@code server.properties} entries
     */
    public static Path newServer(String name, Map<String, String> properties)
            throws IOException, InterruptedException {
        return newServer(name, properties, false);
    }

    /**
     * As {@link #newServer(String, Map)}; {@code spark} chooses the profile. The strict profile
     * (default, {@code false}) writes {@code eris.toml} with {@code [spark] enabled = false}, so
     * Eris starts like official NeoForge and every comparison stays exact; {@code true} leaves the
     * product default, the bundled spark on (ADR-021).
     */
    public static Path newServer(String name, Map<String, String> properties, boolean spark)
            throws IOException, InterruptedException {
        Path base = preparedBase();
        Path directory = workRoot().resolve("servers").resolve(name);
        deleteRecursively(directory);
        copy(base, directory);
        writeServerProperties(directory, properties);
        Files.writeString(directory.resolve("eula.txt"), "eula=true\n");
        if (!spark) {
            Files.writeString(directory.resolve("eris.toml"), "[spark]\nenabled = false\n");
        }
        return directory;
    }

    /** Writes the shared test {@code server.properties}; {@code properties} override defaults. */
    static void writeServerProperties(Path directory, Map<String, String> properties)
            throws IOException {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("online-mode", "false");
        all.put("server-port", Integer.toString(PORT));
        all.put("level-seed", "eris-test");
        all.put("view-distance", "6");
        all.put("simulation-distance", "4");
        all.put("max-tick-time", "-1");
        all.put("spawn-protection", "0");
        all.putAll(properties);
        StringBuilder text = new StringBuilder("# Generated by the Eris testkit\n");
        all.forEach((key, value) -> text.append(key).append('=').append(value).append('\n'));
        Files.writeString(directory.resolve("server.properties"), text.toString());
    }

    /**
     * Boots once in {@code mode} so first-boot-only output (world creation, missing config) is out
     * of the way. The world then records the mods of that boot, so each mode gets its own
     * directory: booting a world saved with the Eris platform on official NeoForge makes NeoForge
     * warn that the {@code eris} mod is missing, which says nothing about Eris.
     */
    public static void warmUp(Path directory, LaunchMode mode, Duration timeout)
            throws IOException, InterruptedException {
        warmUp(directory, mode, timeout, List.of());
    }

    /** {@link #warmUp(Path, LaunchMode, Duration)} with JVM arguments added to the server's. */
    public static void warmUp(
            Path directory, LaunchMode mode, Duration timeout, List<String> extraJvmArgs)
            throws IOException, InterruptedException {
        List<String> jvmArgs = new java.util.ArrayList<>(baseJvmArgs());
        jvmArgs.addAll(extraJvmArgs);
        ServerLaunch launch =
                new ServerLaunch(directory, mode, java(), erisJar(), jvmArgs, List.of(), "warmup");
        try (ServerProcess server = ServerProcess.start(launch)) {
            server.awaitDone(timeout);
            int exit = server.stop(Duration.ofMinutes(2));
            if (exit != 0) {
                throw new IllegalStateException("Warm-up boot exited with " + exit);
            }
        }
    }

    static void copy(Path from, Path to) throws IOException {
        Files.walkFileTree(
                from,
                new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
                            throws IOException {
                        if (!dir.equals(from)
                                && NOT_COPIED.contains(dir.getFileName().toString())
                                && dir.getParent().equals(from)) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                        Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                            throws IOException {
                        Files.copy(
                                file,
                                to.resolve(from.relativize(file).toString()),
                                StandardCopyOption.COPY_ATTRIBUTES);
                        return FileVisitResult.CONTINUE;
                    }
                });
    }

    /** Deletes a directory tree; used for test directories only. */
    public static void deleteRecursively(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        Files.walkFileTree(
                directory,
                new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                            throws IOException {
                        Files.delete(file);
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult postVisitDirectory(Path dir, IOException exc)
                            throws IOException {
                        Files.delete(dir);
                        return FileVisitResult.CONTINUE;
                    }
                });
    }
}
