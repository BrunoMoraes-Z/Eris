// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.zip.DataFormatException;
import org.junit.jupiter.api.Test;

/**
 * EssentialsX 2.21.0 (black box) with two players: {@code /tpa}, {@code /nick}, {@code /balance},
 * {@code /pay}, {@code /invsee} and EssentialsX signs, driven by real clients. {@code EssAdmin} is
 * an operator, {@code EssPlain} has only the permissions of the configured player list. Every line
 * each client is sent, and the state the {@code essprobe} command reports, is compared with Paper.
 */
class EssentialsPlayersDifferentialTest {

    private static final String ADMIN = "EssAdmin";
    private static final String PLAIN = "EssPlain";
    private static final String FAILED = "scenario failed: ";
    private static final Duration WINDOW = Duration.ofMillis(1200);

    private static final int OPEN_SCREEN = 0x33;
    private static final int CONTAINER_CONTENT = 0x13;
    private static final int SET_SLOT = 0x15;
    private static final int SYSTEM_CHAT = 0x6C;

    private static final String CONFIG =
            """
            update-check: false
            starting-balance: 100
            use-bukkit-permissions: false
            sign-use-per-second: 20
            change-playerlist: true
            player-commands:
              - tpa
              - tpahere
              - tpaccept
              - tpdeny
              - msg
              - nick
              - nick.color
              - balance
              - balance.others
              - pay
              - invsee
              - signs.use.balance
              - signs.use.buy
              - signs.use.sell
              - signs.use.heal
              - signs.use.free
            enabledSigns:
              - balance
              - buy
              - sell
              - heal
              - free
              - disposal
            """;

    @Test
    void teleportRequestsNicknamesAndMoneyDoAsOnPaper() throws Exception {
        run(
                "essentials-players",
                EssentialsPlayersDifferentialTest::commands,
                "EssAdmin accepted your teleport request.",
                "EssAdmin denied your teleport request.",
                "probe state EssPlain at=10,101,10",
                "Your nickname is now ~Bobby.",
                "$30 has been sent to EssAdmin.",
                "You do not have sufficient funds.",
                "Balance: $130",
                "Balance: $70");
    }

    @Test
    void invseeShowsAndEditsAsOnPaper() throws Exception {
        run(
                "essentials-invsee",
                EssentialsPlayersDifferentialTest::invsee,
                "items=[0:DIAMONDx5]",
                "items=[0:DIAMONDx5, 1:GOLD_INGOTx3, 20:EMERALDx7]",
                "items=[0:IRON_INGOTx9]",
                "title='Player'",
                "0:STICKx1(Edge)");
    }

    @Test
    void essentialsSignsWorkAsOnPaper() throws Exception {
        run(
                "essentials-signs",
                EssentialsPlayersDifferentialTest::signs,
                "$5 has been taken from your account.",
                "$2 has been added to your account.",
                "You have been healed.",
                "title='DIRT'",
                "title='Disposal'",
                "probe block AIR");
    }

    /** {@code effects}: what the Paper run must have shown, so that a step cannot be vacuous. */
    private static void run(String name, FixtureScript.ClientAction action, String... effects)
            throws Exception {
        FixtureScript script =
                FixtureScript.named(name)
                        .plugin(TestEnvironment.essentialsPlugin())
                        .plugin(TestEnvironment.essdrivePlugin())
                        .file("plugins/Essentials/config.yml", CONFIG)
                        .file("ops.json", "[" + op(ADMIN) + "]")
                        .awaitConsole("essentials enabled", ".*Using .*permissions.*")
                        .awaitConsole("drive enabled", "drive: enabled")
                        .client("play", action)
                        .stop()
                        .build();
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        result.requireMatch();
        List<String> reference =
                result.reference().observations().stream()
                        .map(DifferentialRun.Observation::description)
                        .toList();
        assertThat(reference).noneMatch(line -> line.contains(FAILED));
        for (String effect : effects) {
            assertThat(reference).anyMatch(line -> line.contains(effect));
        }
        assertThat(QuietLog.ofErisRun(script.name(), KnownLogs.essentials(1)))
                .as("Eris log")
                .isEmpty();
    }

    private static String op(String player) {
        return "{\"uuid\":\""
                + UUID.nameUUIDFromBytes(
                        ("OfflinePlayer:" + player).getBytes(StandardCharsets.UTF_8))
                + "\",\"name\":\""
                + player
                + "\",\"level\":4,\"bypassesPlayerLimit\":false}";
    }

    // ---- the scenarios --------------------------------------------------------------------

    private static List<String> commands(int port) throws Exception {
        try (Stage stage = Stage.open(port)) {
            return stage.guard(() -> commandsSteps(stage));
        }
    }

    private static void commandsSteps(Stage stage) throws Exception {
        stage.base();
        stage.admin.type("essprobe at " + ADMIN + " -10 -10");
        stage.admin.type("essprobe at " + PLAIN + " 10 10");
        // Teleport requests, accepted and denied.
        stage.plain.type("tpa " + ADMIN);
        stage.admin.type("tpaccept");
        stage.state("after tpaccept");
        stage.admin.type("essprobe at " + PLAIN + " 10 10");
        stage.plain.type("tpa " + ADMIN);
        stage.admin.type("tpdeny");
        stage.state("after tpdeny");
        stage.admin.type("essprobe at " + PLAIN + " 10 10");
        stage.admin.type("tpahere " + PLAIN);
        stage.plain.type("tpaccept");
        stage.state("after tpahere accept");
        stage.admin.type("tpaccept");
        stage.plain.type("tpa Nobody");
        // Nicknames, plain, coloured and off.
        stage.plain.type("nick Bobby");
        stage.state("nick");
        stage.admin.type("nick " + PLAIN + " &cRed");
        stage.state("coloured nick");
        stage.plain.type("nick " + ADMIN);
        stage.plain.type("nick off");
        stage.state("nick off");
        stage.admin.type("nick Boss");
        stage.plain.type("msg Boss hello");
        stage.admin.type("nick off");
        // Money.
        stage.admin.type("balance");
        stage.plain.type("balance");
        stage.plain.type("balance " + ADMIN);
        stage.plain.type("pay " + ADMIN + " 30");
        stage.admin.type("balance");
        stage.plain.type("balance");
        stage.plain.type("pay " + ADMIN + " 100000");
        stage.plain.type("pay " + ADMIN + " 0");
        stage.plain.type("pay " + ADMIN + " -5");
        stage.plain.type("pay " + PLAIN + " 5");
        stage.plain.type("pay Nobody 5");
        stage.admin.type("balance");
        stage.plain.type("balance");
    }

    private static List<String> invsee(int port) throws Exception {
        try (Stage stage = Stage.open(port)) {
            return stage.guard(() -> invseeSteps(stage));
        }
    }

    private static void invseeSteps(Stage stage) throws Exception {
        stage.base();
        stage.admin.type("essprobe at " + ADMIN + " -2 0");
        stage.admin.type("essprobe at " + PLAIN + " 2 0");
        stage.admin.type("essprobe clear " + ADMIN);
        stage.admin.type("essprobe clear " + PLAIN);
        stage.admin.type("essprobe give " + PLAIN + " 0 DIAMOND 5");
        stage.admin.type("essprobe give " + PLAIN + " 20 EMERALD 7");
        stage.admin.type("invsee " + PLAIN);
        Bot admin = stage.admin;
        stage.screen("opened", admin);
        // A change made by the server shows in the open view.
        stage.plain.type("essprobe give " + PLAIN + " 1 GOLD_INGOT 3");
        admin.type("essprobe give " + PLAIN + " 1 GOLD_INGOT 3");
        stage.screen("target changed", admin);
        // Take the diamonds into the viewer's own inventory.
        int from = admin.slotWithCount(5);
        admin.click("take", from);
        admin.click("put", admin.ownHotbar());
        stage.state("after taking", ADMIN, PLAIN);
        // And put them back.
        admin.click("take back", admin.ownHotbar());
        admin.click("give back", from);
        stage.state("after giving back", ADMIN, PLAIN);
        admin.closeScreen();
        // A viewer without the modify permission.
        stage.admin.type("essprobe give " + ADMIN + " 0 IRON_INGOT 9");
        stage.plain.type("invsee " + ADMIN);
        Bot plain = stage.plain;
        stage.screen("read only", plain);
        int iron = plain.slotWithCount(9);
        plain.click("take refused", iron);
        plain.click("put refused", plain.ownHotbar());
        stage.state("after refused clicks", ADMIN, PLAIN);
        plain.closeScreen();
        stage.plain.type("invsee Nobody");
        stage.admin.type("invsee " + ADMIN);
        // Item components typed on /give go through UnsafeValues#modifyItemStack.
        stage.admin.type("essprobe clear " + PLAIN);
        stage.admin.type(
                "give " + PLAIN + " stick 1 [minecraft:custom_name='{\"text\":\"Edge\"}']");
        stage.state("given with components", PLAIN);
    }

    private static List<String> signs(int port) throws Exception {
        try (Stage stage = Stage.open(port)) {
            return stage.guard(() -> signsSteps(stage));
        }
    }

    private static void signsSteps(Stage stage) throws Exception {
        stage.base();
        stage.admin.type("essprobe at " + ADMIN + " 3 0");
        stage.admin.type("essprobe at " + PLAIN + " 3 -1");
        stage.admin.type("essprobe clear " + ADMIN);
        stage.admin.type("essprobe clear " + PLAIN);
        String[][] signs = {
            {"[Balance]", "", "", ""},
            {"[Buy]", "3", "dirt", "$5"},
            {"[Sell]", "3", "dirt", "$2"},
            {"[Heal]", "", "", ""},
            {"[Free]", "dirt", "5", ""},
            {"[Disposal]", "", "", ""},
        };
        stage.admin.type("essprobe give " + ADMIN + " 0 OAK_SIGN 8");
        for (int i = 0; i < signs.length; i++) {
            stage.admin.act("place " + signs[i][0], MinimalClient.Walk.use(1 + i, 100, 2, 1));
            stage.admin.act(
                    "write " + signs[i][0], MinimalClient.Walk.sign(1 + i, 101, 2, signs[i]));
            stage.admin.type("essprobe block " + (1 + i) + " 101 2");
        }
        // A player without the create permission.
        stage.admin.type("essprobe give " + PLAIN + " 0 OAK_SIGN 1");
        stage.plain.act("plain places", MinimalClient.Walk.use(1, 100, 1, 1));
        stage.plain.act(
                "plain writes",
                MinimalClient.Walk.sign(1, 101, 1, new String[] {"[Heal]", "", "", ""}));
        stage.admin.type("essprobe block 1 101 1");
        stage.admin.type("essprobe clear " + PLAIN);
        // Use.
        stage.plain.act("use balance", MinimalClient.Walk.use(1, 101, 2, 2));
        stage.plain.act("use buy", MinimalClient.Walk.use(2, 101, 2, 2));
        stage.state("after buy", PLAIN);
        stage.plain.type("balance");
        stage.plain.act("use sell", MinimalClient.Walk.use(3, 101, 2, 2));
        stage.state("after sell", PLAIN);
        stage.plain.type("balance");
        stage.plain.act("use sell again", MinimalClient.Walk.use(3, 101, 2, 2));
        stage.admin.type("essprobe hp " + PLAIN + " 4");
        stage.plain.act("use heal", MinimalClient.Walk.use(4, 101, 2, 2));
        stage.state("after heal", PLAIN);
        stage.plain.act("use free", MinimalClient.Walk.use(5, 101, 2, 2));
        stage.screen("free screen", stage.plain);
        stage.state("after free", PLAIN);
        stage.plain.closeScreen();
        stage.plain.act("use disposal refused", MinimalClient.Walk.use(6, 101, 2, 2));
        stage.screen("disposal for plain", stage.plain);
        stage.admin.act("use disposal", MinimalClient.Walk.use(6, 101, 2, 2));
        stage.screen("disposal for admin", stage.admin);
        stage.admin.closeScreen();
        // Break.
        stage.admin.type("gamemode creative " + PLAIN);
        stage.plain.act("plain breaks", MinimalClient.Walk.dig(1, 101, 2));
        stage.admin.type("essprobe block 1 101 2");
        stage.admin.type("gamemode creative");
        stage.admin.act("admin breaks", MinimalClient.Walk.dig(1, 101, 2));
        stage.admin.type("essprobe block 1 101 2");
    }

    // ---- clients --------------------------------------------------------------------------

    /** Both players; whatever either one is sent after an action becomes a line of {@code out}. */
    private static final class Stage implements AutoCloseable {
        private final List<String> out = new ArrayList<>();
        private Bot admin;
        private Bot plain;

        static Stage open(int port) throws Exception {
            Stage stage = new Stage();
            stage.admin = Bot.join(stage, port, ADMIN);
            stage.plain = Bot.join(stage, port, PLAIN);
            stage.admin.read(Duration.ofSeconds(3));
            stage.plain.read(Duration.ofSeconds(3));
            return stage;
        }

        interface Steps {
            void run() throws Exception;
        }

        /** Keeps what was heard when a step fails, and says so as the last line. */
        List<String> guard(Steps steps) {
            try {
                steps.run();
            } catch (Exception e) {
                out.add(FAILED + e);
            }
            return out;
        }

        void base() throws Exception {
            admin.type("essprobe base");
        }

        void state(String label) throws Exception {
            state(label, ADMIN, PLAIN);
        }

        void state(String label, String... players) throws Exception {
            for (String player : players) {
                out.add("-- " + label);
                admin.type("essprobe state " + player);
            }
        }

        /** The screen {@code bot} has open, as the server last filled it. */
        void screen(String label, Bot bot) {
            out.add(label + " " + bot.name + ": " + bot.describeScreen());
        }

        private void heard(String action) throws Exception {
            for (Bot bot : List.of(admin, plain)) {
                for (String line : bot.read(WINDOW)) {
                    out.add(action + " -> " + bot.name + ": " + line);
                }
            }
        }

        @Override
        public void close() throws IOException {
            try {
                admin.client.close();
            } finally {
                plain.client.close();
            }
        }
    }

    private static final class Bot {
        private final Stage stage;
        private final MinimalClient client;
        private final String name;

        private int window;
        private int state;
        private String open = "no screen";
        private String[] slots = new String[0];

        private Bot(Stage stage, MinimalClient client, String name) {
            this.stage = stage;
            this.client = client;
            this.name = name;
        }

        static Bot join(Stage stage, int port, String name) throws Exception {
            Exception last = null;
            for (int attempt = 0; attempt < 20; attempt++) {
                MinimalClient client = null;
                try {
                    client = MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20));
                    MinimalClient.JoinResult result = client.join("127.0.0.1", port, name);
                    if (!result.joined()) {
                        throw new IllegalStateException("refused " + result.disconnectReason());
                    }
                    return new Bot(stage, client, name);
                } catch (Exception e) {
                    if (client != null) {
                        client.close();
                    }
                    last = e;
                    Thread.sleep(250);
                }
            }
            throw last;
        }

        void type(String line) throws Exception {
            client.sendChatCommand(line);
            stage.heard(name + " /" + line);
        }

        void act(String label, MinimalClient.Walk walk) throws Exception {
            client.send(walk);
            stage.heard(label);
        }

        void click(String label, int slot) throws Exception {
            stage.out.add(label + ": click slot " + slot);
            client.clickContainer(window, state, slot);
            stage.heard(label);
            stage.screen(label, this);
        }

        void closeScreen() throws Exception {
            if (window > 0) {
                client.closeContainer(window);
            }
            window = 0;
            open = "no screen";
            slots = new String[0];
            stage.heard("close");
        }

        /** Index of the first hotbar slot of the viewer's own inventory in the open screen. */
        int ownHotbar() {
            return slots.length - 9;
        }

        int slotWithCount(int count) {
            for (int i = 0; i < slots.length; i++) {
                if (slots[i].startsWith(count + "x")) {
                    return i;
                }
            }
            throw new IllegalStateException("no slot with " + count + ": " + describeScreen());
        }

        String describeScreen() {
            StringBuilder filled = new StringBuilder();
            for (int i = 0; i < slots.length; i++) {
                if (!slots[i].isEmpty()) {
                    filled.append(' ').append(i).append('=').append(slots[i]);
                }
            }
            return open + " size=" + slots.length + filled;
        }

        /** Reads for {@code window}, keeps the open screen current and returns the chat. */
        List<String> read(Duration time) throws IOException, DataFormatException {
            List<String> chat = new ArrayList<>();
            for (MinimalClient.PlayPacket packet : client.settle(time)) {
                DataInputStream in = new DataInputStream(new ByteArrayInputStream(packet.data()));
                if (packet.id() == OPEN_SCREEN) {
                    window = varInt(in);
                    int type = varInt(in);
                    open = "screen type=" + type + " title='" + NbtText.readWhole(in) + "'";
                    slots = new String[0];
                } else if (packet.id() == CONTAINER_CONTENT) {
                    int id = in.readUnsignedByte();
                    if (id == window && window > 0) {
                        state = varInt(in);
                        slots = new String[varInt(in)];
                        java.util.Arrays.fill(slots, "");
                        for (int i = 0; i < slots.length; i++) {
                            slots[i] = stack(in);
                            if (slots[i].contains("components")) {
                                break;
                            }
                        }
                    }
                } else if (packet.id() == SET_SLOT) {
                    int id = in.readByte();
                    if (id == window && window > 0) {
                        state = varInt(in);
                        int slot = in.readShort();
                        if (slot >= 0 && slot < slots.length) {
                            slots[slot] = stack(in);
                        }
                    }
                } else if (packet.id() == SYSTEM_CHAT) {
                    chat.add(NbtText.readWhole(in));
                }
            }
            return chat;
        }

        /** An item stack of protocol 767: {@code count x id}, or its bytes with components. */
        private static String stack(DataInputStream in) throws IOException {
            int count = varInt(in);
            if (count <= 0) {
                return "";
            }
            int item = varInt(in);
            int added = varInt(in);
            int removed = varInt(in);
            if (added == 0 && removed == 0) {
                return count + "x" + item;
            }
            return count
                    + "x"
                    + item
                    + " components +"
                    + added
                    + " -"
                    + removed
                    + " "
                    + HexFormat.of().formatHex(in.readAllBytes());
        }

        private static int varInt(DataInputStream in) throws IOException {
            int value = 0;
            for (int shift = 0; shift < 35; shift += 7) {
                int b = in.readUnsignedByte();
                value |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) {
                    return value;
                }
            }
            throw new IOException("VarInt too long");
        }
    }
}
