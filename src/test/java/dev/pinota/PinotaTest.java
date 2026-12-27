package dev.pinota;

import dev.pinota.party.PinataType;
import dev.pinota.party.Places;
import dev.pinota.reward.Reward;
import dev.pinota.reward.Rewards;
import dev.pinota.votes.Voter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PinotaTest {

    private ServerMock server;
    private PinotaPlugin plugin;

    @BeforeEach
    void start() {
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        plugin = MockBukkit.load(PinotaPlugin.class);
    }

    @AfterEach
    void stop() {
        MockBukkit.unmock();
    }

    private void set(String name, String path, Object value) throws IOException {
        File file = plugin.getDataPath().resolve(name).toFile();
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        yaml.set(path, value);
        yaml.save(file);
        assertTrue(plugin.reload());
    }

    private void vote(String name) {
        plugin.votes().vote(name, "test", "");
    }

    /** Votes that waited are paid as soon as another thread has saved that. */
    private void untilTrue(BooleanSupplier condition) {
        for (int i = 0; i < 500 && !condition.getAsBoolean(); i++) {
            server.getScheduler().performOneTick();
            LockSupport.parkNanos(10_000_000);
        }
        assertTrue(condition.getAsBoolean(), "still not after 5 seconds");
        server.getScheduler().performTicks(5); // and nothing more comes
    }

    private void write(String name, String text) throws IOException {
        Files.writeString(plugin.getDataPath().resolve(name), text);
        assertTrue(plugin.reload());
    }

    private String file(String name) throws IOException {
        return Files.readString(plugin.getDataPath().resolve(name));
    }

    private static int count(PlayerMock player, Material item) {
        int count = 0;
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == item) count += stack.getAmount();
        }
        return count;
    }

    @Test
    void theFilesThatComeWithItHaveNoMistakes() {
        List<String> problems = new ArrayList<>();
        new Settings(plugin.read("config.yml"), plugin.read("pinatas.yml"), problems);
        assertEquals(List.of(), problems);
        PinataType llama = plugin.settings().type("LLAMA");
        assertNotNull(llama);
        assertEquals(3, llama.prizes().top().size());
        assertEquals(5, llama.tricks().size());
        assertEquals(3, plugin.settings().milestones.size());
    }

    @Test
    void mistakesAreNamedAndTheRestWorks() throws IOException {
        List<String> problems = new ArrayList<>();
        YamlConfiguration config = new YamlConfiguration();
        config.set("party.votes", -3);
        config.set("party.bar", "nobody");
        config.set("votes.rewards", List.of("diamnd 3", "diamond 2", "101 things"));
        YamlConfiguration pinatas = new YamlConfiguration();
        pinatas.set("table.mob", "armor_stand");
        pinatas.set("pig.mob", "pig");
        Settings settings = new Settings(config, pinatas, problems);
        assertEquals(5, problems.size(), problems.toString());
        assertEquals(20, settings.goal);
        assertEquals(1, settings.voteRewards.list().size());
        assertEquals(List.of("pig"), settings.typeNames());

        Files.writeString(plugin.getDataPath().resolve("config.yml"), "party: [");
        Settings before = plugin.settings();
        assertFalse(plugin.reload());
        assertEquals(before, plugin.settings());
    }

    @Test
    void rewardLines() {
        List<String> problems = new ArrayList<>();
        List<Reward> read = rewards(problems, List.of("diamond", "25% golden_apple 3", "0.5% /eco give <player> 500", "minecraft:stone 64",
                Map.of("chance", 12.5, "one-of", List.of("emerald 2", "golden_apple"), "permission", "vip", "site", "A.com", "stop", true)));
        assertEquals(List.of(), problems);
        assertEquals(100, read.get(0).chance());
        assertEquals(3, read.get(1).prizes().getFirst().item().getAmount());
        assertEquals(25, read.get(1).chance());
        assertEquals("eco give <player> 500", read.get(2).prizes().getFirst().command());
        assertEquals(0.5, read.get(2).chance());
        assertEquals(Material.STONE, read.get(3).prizes().getFirst().item().getType());
        assertEquals(new Reward(12.5, read.get(4).prizes(), true, "vip", List.of("A.com"), true, false, false), read.get(4));
        assertEquals(2, read.get(4).prizes().size());

        rewards(problems, List.of(Map.of("chance", 10), Map.of("give", "diamond", "chanse", 5), "", Map.of("give", "diamond", "chance", "often"), "25 diamond"));
        assertEquals(5, problems.size(), problems.toString());
        assertTrue(problems.getLast().contains("25% diamond"), problems.toString());

        problems.clear();
        assertEquals(1, rewards(problems, "diamond 3").size()); // without a list
        assertEquals(List.of(), problems);
    }

    private static List<Reward> rewards(List<String> problems, Object written) {
        MemoryConfiguration file = new MemoryConfiguration();
        file.set("x", written);
        return Rewards.read(new Reader(file, "", problems), "x").list();
    }

    @Test
    void votesCountAndPay() throws IOException {
        set("config.yml", "votes.rewards", List.of("iron_ingot 100"));
        set("config.yml", "votes.milestones.2", List.of("emerald"));
        PlayerMock steve = server.addPlayer("Steve");
        vote("steve");
        server.getScheduler().performTicks(5);
        assertEquals(100, count(steve, Material.IRON_INGOT)); // more than one stack
        assertEquals(0, count(steve, Material.EMERALD));
        vote("Steve");
        server.getScheduler().performTicks(5);
        assertEquals(1, count(steve, Material.EMERALD));
        Voter voter = plugin.votes().find("STEVE");
        assertNotNull(voter);
        assertEquals("Steve", voter.name());
        assertEquals(2, voter.total());
        assertEquals(0, voter.waiting().size());
        assertEquals(2, plugin.votes().counter());
        assertEquals(1, plugin.votes().top().size());
    }

    @Test
    void votesOfPlayersWhoAreAwayArePaidOnce() throws IOException {
        set("config.yml", "votes.rewards", List.of("iron_ingot 1"));
        for (int i = 0; i < 3; i++) vote("Alex");
        assertEquals(3, plugin.votes().find("alex").waiting().size());
        PlayerMock alex = server.addPlayer("Alex");
        untilTrue(() -> count(alex, Material.IRON_INGOT) == 3);
        plugin.votes().payWaiting(alex);
        server.getScheduler().performTicks(5);
        assertEquals(3, count(alex, Material.IRON_INGOT));
    }

    @Test
    void namesThatAreNone() {
        vote("a; op me");
        vote("");
        vote("@a");
        vote(".Bedrock_1");
        assertEquals(1, plugin.votes().counter());
    }

    @Test
    void everythingIsThereAfterARestart() {
        vote("Alex");
        vote("Alex");
        plugin.votes().setCounter(7);
        plugin.votes().close();
        MockBukkit.getMock().getPluginManager().disablePlugin(plugin);
        MockBukkit.getMock().getPluginManager().enablePlugin(plugin);
        assertEquals(2, plugin.votes().find("Alex").total());
        assertEquals(2, plugin.votes().find("Alex").waiting().size());
        assertEquals(7, plugin.votes().counter());
    }

    @Test
    void aNewMonthStartsAtZero() {
        vote("Alex");
        Voter voter = plugin.votes().find("Alex");
        assertEquals(1, voter.votesIn(plugin.votes().month()));
        assertEquals(0, voter.votesIn(plugin.votes().month().plusMonths(1)));
        assertEquals(1, voter.total());
        assertEquals(0, voter.votesIn(YearMonth.of(2020, 1)));
    }

    @Test
    void aPartyWaitsForPlayers() throws IOException {
        set("config.yml", "party.votes", 2);
        for (int i = 0; i < 5; i++) vote("Alex");
        assertFalse(plugin.party().isOn());
        assertEquals(1, plugin.votes().counter());
        assertEquals(2, plugin.votes().remembered("waiting parties"), "two are owed");
        server.addPlayer("Alex");
        server.getScheduler().performTicks(25);
        assertTrue(plugin.party().isOn());
        assertEquals(2, plugin.votes().remembered("waiting parties"), "one is on and one waits");
    }

    @Test
    void places() {
        PlayerMock admin = server.addPlayer("Admin");
        admin.setOp(true);
        admin.performCommand("pinata place add My.Arena 12");
        Places.Place arena = plugin.places().get("MyArena");
        assertEquals(12, arena.radius());
        admin.performCommand("pinota place add Hall box");
        assertNull(plugin.places().get("hall")); // there are no corners yet
        admin.teleport(new Location(admin.getWorld(), 10, 70, -20));
        admin.performCommand("pinota place pos1");
        admin.teleport(new Location(admin.getWorld(), -10, 60, 30));
        admin.performCommand("pinota place pos2");
        admin.performCommand("pinota place add Hall air");
        assertTrue(plugin.reload());
        assertEquals(arena, plugin.places().get("myarena"));
        Places.Place hall = plugin.places().get("hall");
        assertEquals(new Vector(-10, 60, -20), hall.at());
        assertEquals(new Vector(10, 70, 30), hall.to());
        assertTrue(hall.inAir());
        admin.performCommand("pinota place remove MyArena");
        assertNull(plugin.places().get("myarena"));
    }

    @Test
    void rewardsWithConditions() throws IOException {
        set("config.yml", "votes.rewards", List.of(Map.of("give", List.of("emerald"), "site", "A.com"), Map.of("give", "diamond", "permission", "vip"),
                Map.of("give", "gold_ingot", "skip-offline", true, "stop", true), "iron_ingot"));
        PlayerMock steve = server.addPlayer("Steve");
        plugin.votes().vote("Steve", "a.com", "1");
        plugin.votes().vote("Steve", "a.com", "1"); // the site sent it twice
        plugin.votes().vote("Steve", "B.com", "1");
        server.getScheduler().performTicks(5);
        assertEquals(1, count(steve, Material.EMERALD));
        assertEquals(0, count(steve, Material.DIAMOND));
        assertEquals(2, count(steve, Material.GOLD_INGOT));
        assertEquals(0, count(steve, Material.IRON_INGOT));

        plugin.votes().vote("Alex", "A.com", "2");
        PlayerMock alex = server.addPlayer("Alex");
        alex.addAttachment(plugin, "vip", true);
        untilTrue(() -> count(alex, Material.IRON_INGOT) == 1);
        assertEquals(1, count(alex, Material.EMERALD)); // it still knows the site
        assertEquals(1, count(alex, Material.DIAMOND));
        assertEquals(0, count(alex, Material.GOLD_INGOT));
    }

    @Test
    void votesOfTheMonthCanBeChanged() {
        PlayerMock admin = server.addPlayer("Admin");
        admin.setOp(true);
        vote("Alex");
        vote("Steve");
        admin.performCommand("pinota month set alex 12");
        admin.performCommand("pinota month add Alex 3");
        assertEquals(15, plugin.votes().find("Alex").votesIn(plugin.votes().month()));
        assertEquals(1, plugin.votes().find("Alex").total());
        admin.performCommand("pinota month reset Alex");
        assertEquals(0, plugin.votes().find("Alex").votesIn(plugin.votes().month()));
        assertEquals(1, plugin.votes().find("Steve").votesIn(plugin.votes().month()));
        admin.performCommand("pinota month reset everyone");
        assertEquals(0, plugin.votes().find("Steve").votesIn(plugin.votes().month()));
        admin.performCommand("pinota waiting Alex clear");
        assertEquals(0, plugin.votes().find("Alex").waiting().size());
    }

    @Test
    void waitingVotesHaveALimit() throws IOException {
        set("config.yml", "votes.max-waiting", 2);
        for (int i = 0; i < 5; i++) vote("Alex");
        assertEquals(2, plugin.votes().find("Alex").waiting().size());
        assertEquals(5, plugin.votes().find("Alex").total());
    }

    @Test
    void copiesOfTheVotes() throws Exception {
        vote("Alex");
        Path folder = Files.createDirectories(plugin.getDataPath().resolve("backups"));
        for (int i = 1; i < 10; i++) {
            Files.writeString(folder.resolve("votes-2026-01-0" + i + ".db"), "old");
            Files.writeString(folder.resolve("votes-2026-01-0" + i + "-120000.db"), "old");
        }
        CompletableFuture<String> made = new CompletableFuture<>();
        plugin.votes().backUpNow(made::complete);
        assertNotNull(made.get(10, TimeUnit.SECONDS));
        List<String> names = names(folder);
        // seven of those someone asked for, and all that were made by day
        assertEquals(7 + 9, names.size(), names.toString());
        assertTrue(names.contains("votes-2026-01-04-120000.db"), names.toString());
        assertFalse(names.contains("votes-2026-01-03-120000.db"), names.toString());
    }

    @Test
    void anOldCopyThatCannotBeRemovedDoesNoHarm() throws Exception {
        set("config.yml", "votes.backups", 1);
        vote("Alex");
        Path stuck = Files.createDirectories(plugin.getDataPath().resolve("backups/votes-2026-01-01-120000.db"));
        Files.writeString(stuck.resolve("file"), "a folder with something in it cannot be deleted");
        CompletableFuture<String> made = new CompletableFuture<>();
        plugin.votes().backUpNow(made::complete);
        String copy = made.get(10, TimeUnit.SECONDS);
        assertTrue(names(stuck.getParent()).contains(copy), copy);
    }

    private static List<String> names(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void aVoteThatWaitedKeepsItsNumber() throws IOException {
        write("config.yml", "votes: { rewards: [], milestones: { 2: [emerald], 3: [diamond] } }");
        vote("Alex");
        vote("Alex");
        PlayerMock alex = server.addPlayer("Alex");
        vote("Alex"); // before the other two are paid
        untilTrue(() -> count(alex, Material.EMERALD) == 1);
        assertEquals(1, count(alex, Material.DIAMOND));
    }

    @Test
    void theFirstVotesWaitIfThereIsALimit() throws IOException {
        write("config.yml", "votes: { max-waiting: 2, rewards: [], milestones: { 2: [emerald], 5: [diamond] } }");
        for (int i = 0; i < 5; i++) vote("Alex");
        PlayerMock alex = server.addPlayer("Alex");
        untilTrue(() -> count(alex, Material.EMERALD) == 1);
        assertEquals(0, count(alex, Material.DIAMOND));
    }

    @Test
    void votesOfTheFirstVersionStillWait() throws Exception {
        write("config.yml", "votes: { rewards: [], milestones: { 7: [emerald], 8: [diamond] } }");
        restart(() -> {
            try (Connection file = DriverManager.getConnection("jdbc:sqlite:" + plugin.getDataPath().resolve("votes.db")); Statement statement = file.createStatement()) {
                statement.execute("REPLACE INTO voters VALUES ('alex', 'Alex', 8, '2026-01', 2, 'a.com' || char(10) || char(10), 5)");
            }
        });
        PlayerMock alex = server.addPlayer("Alex");
        untilTrue(() -> count(alex, Material.EMERALD) == 1);
        assertEquals(1, count(alex, Material.DIAMOND));
    }

    @Test
    void nothingIsPaidThatCannotBeSaved() throws Exception {
        write("config.yml", "votes: { rewards: [diamond] }");
        for (int i = 0; i < 4; i++) vote("Alex");
        restart(() -> { });
        PlayerMock alex = server.addPlayer("Alex");
        try (Connection other = DriverManager.getConnection("jdbc:sqlite:" + plugin.getDataPath().resolve("votes.db")); Statement statement = other.createStatement()) {
            statement.execute("BEGIN IMMEDIATE"); // nobody else can write now
            server.getScheduler().performTicks(70);
            LockSupport.parkNanos(TimeUnit.SECONDS.toNanos(4)); // longer than SQLite waits for it
            server.getScheduler().performTicks(5);
            assertEquals(0, count(alex, Material.DIAMOND));
        }
        vote("Steve"); // the next change tries it again
        untilTrue(() -> count(alex, Material.DIAMOND) == 4);
        restart(() -> { });
        assertEquals(0, plugin.votes().find("Alex").waiting().size());
    }

    private interface Work {
        void run() throws Exception;
    }

    private void restart(Work between) throws Exception {
        server.getPluginManager().disablePlugin(plugin);
        between.run();
        server.getPluginManager().enablePlugin(plugin);
        assertTrue(plugin.isEnabled());
    }

    @Test
    void votesWaitWhileAFileIsBroken() throws Exception {
        write("config.yml", "party: { votes: 2 }\nvotes: { rewards: [diamond] }");
        String good = file("config.yml");
        restart(() -> Files.writeString(plugin.getDataPath().resolve("config.yml"), "party: [\"a"));
        assertTrue(plugin.isHeld());
        PlayerMock alex = server.addPlayer("Alex");
        alex.setOp(true);
        vote("Alex");
        vote("Steve");
        alex.performCommand("pinota start");
        server.getScheduler().performTicks(80);
        assertEquals(0, count(alex, Material.DIAMOND));
        assertFalse(plugin.party().isOn());

        write("config.yml", good);
        assertFalse(plugin.isHeld());
        untilTrue(() -> count(alex, Material.DIAMOND) == 1);
        assertTrue(plugin.party().isOn());
        assertEquals(1, plugin.votes().find("Steve").waiting().size());
    }

    @Test
    void aFileThatIsNotUtf8StopsNothing() throws Exception {
        byte[] old = "party: { votes: 7 } # Pi\u00f1ata\n".getBytes(StandardCharsets.ISO_8859_1);
        restart(() -> Files.write(plugin.getDataPath().resolve("config.yml"), old));
        assertFalse(plugin.isHeld());
        assertEquals(7, plugin.settings().goal);
    }

    @Test
    void brokenTextsStopNothing() throws Exception {
        restart(() -> Files.writeString(plugin.getDataPath().resolve("messages.yml"), "prefix: \"a"));
        assertFalse(plugin.isHeld());
    }

    @Test
    void typosAndSingleValues() {
        assertEquals(0, problems("party: { schedule: 'sat 18:00' }\nvotes: { rewards: diamond, milestones: { 10: 'diamond 5' } }\nhit: { items: stick }",
                "pig: { mob: pig, hits: '40', tricks: { teleport: 8% }, rewards: { hit: diamond } }"));
        for (String config : List.of("party: { vots: 5 }", "partie: {}", "party: 20", "party: { schedule: 'sat 25:00' }", "votes: { milestones: { ten: diamond } }",
                "visibility: { enabled: maybe }", "votes: { rewards: { giv: diamond } }")) {
            assertEquals(1, problems(config, "pig: { mob: pig }"), config);
        }
        for (String pinata : List.of("hitz: 5", "hits: many", "size: 99", "hologram: { scal: 2 }", "tricks: { fly: 3 }", "tricks: { jump: { distance: 3 } }",
                "rewards: { lasthit: diamond }", "rewards: { top: diamond }", "hit-sound: block.sand.brek", "candy: [cokie]", "glow: rainbw", "carpet: bleu")) {
            assertEquals(1, problems("", "pig: { mob: pig, " + pinata + " }"), pinata);
        }
        assertEquals(1, problems("", "pig: { size: 2 }"));
        assertEquals(1, problems("", "Pig: { mob: pig }\npig: { mob: cow }"));
    }

    private static int problems(String config, String pinatas) {
        List<String> problems = new ArrayList<>();
        new Settings(YamlConfiguration.loadConfiguration(new StringReader(config)), YamlConfiguration.loadConfiguration(new StringReader(pinatas)), problems);
        return problems.size();
    }

    @Test
    void textsThatAreNotThere() throws IOException {
        assertEquals(List.of(), plugin.problems());
        write("messages.yml", "onne: hi\nvote: { one: { chat: hi, sound: entity.player.levlup }, two: { a: b }, thanks: { action-bar: hi } }\nstarted: { title: hi }");
        assertEquals(4, plugin.problems().size(), plugin.problems().toString());
        write("places.yml", "arena: { world: wrold, at: 1 2 3 }\nhall: { world: world, at: 1 2 }");
        assertEquals(6, plugin.problems().size(), plugin.problems().toString());
        assertEquals(1, plugin.places().missing().size());
    }

    private static String chat(PlayerMock player) {
        StringBuilder all = new StringBuilder();
        for (Component line = player.nextComponentMessage(); line != null; line = player.nextComponentMessage()) {
            all.append(PlainTextComponentSerializer.plainText().serialize(line)).append('\n');
        }
        return all.toString();
    }

    @Test
    void remindsThoseWhoHaveNotVoted() throws IOException {
        PlayerMock steve = server.addPlayer("Steve");
        PlayerMock alex = server.addPlayer("Alex");
        PlayerMock staff = server.addPlayer("Staff");
        staff.addAttachment(plugin, "pinota.remind", false);
        vote("Alex");
        server.getScheduler().performTicks(2400);
        for (PlayerMock player : List.of(steve, alex, staff)) {
            while (player.nextComponentMessage() != null) { }
        }
        server.getScheduler().performTicks(3 * 1200);
        assertNull(steve.nextComponentMessage()); // it is off

        set("config.yml", "votes.remind-every", 2);
        set("config.yml", "votes.links", List.of("https://example.com/vote", "example.com", "ftp://example.com"));
        assertEquals(2, plugin.problems().size());
        server.getScheduler().performTicks(2 * 1200);
        assertTrue(PlainTextComponentSerializer.plainText().serialize(steve.nextComponentMessage()).contains("You have not voted for a while"));
        Component link = steve.nextComponentMessage();
        assertEquals(" - example.com/vote", PlainTextComponentSerializer.plainText().serialize(link));
        assertTrue(link.toString().contains("https://example.com/vote"));
        assertNull(steve.nextComponentMessage());
        assertNull(alex.nextComponentMessage());
        assertNull(staff.nextComponentMessage());
    }

    @Test
    void reloadShowsTheMistakesInTheChat() throws IOException {
        PlayerMock admin = server.addPlayer("Admin");
        admin.setOp(true);
        chat(admin);
        admin.performCommand("pinota reload");
        assertEquals(1, chat(admin).lines().count());

        Files.writeString(plugin.getDataPath().resolve("config.yml"), "party: { vots: 5, places: [hall] }");
        admin.performCommand("pinota reload");
        String said = chat(admin);
        assertTrue(said.contains("Mistakes in the files: 2"), said);
        assertTrue(said.contains("\n - config.yml: party.vots") && said.contains("there is no place 'hall'"), said);

        Files.writeString(plugin.getDataPath().resolve("config.yml"), "party:\n  votes: 5\n  bar: \"off\n");
        admin.performCommand("pinota reload");
        said = chat(admin);
        assertTrue(said.contains("nothing changed") && said.contains("- config.yml cannot be read: "), said);
        assertTrue(said.contains("The mistake is in line "), said);
        assertEquals(2, said.lines().count(), said);

        Files.writeString(plugin.getDataPath().resolve("config.yml"), "a: 1\nb: 1\nc: 1\nd: 1\ne: 1\nf: 1\ng: 1\nh: 1\ni: 1\nj: 1");
        admin.performCommand("pinota reload");
        assertTrue(chat(admin).endsWith("and 2 more, which are in the console.\n"));
    }

    @Test
    void addingAPlaceLeavesTheOthersAlone() throws IOException {
        Files.writeString(plugin.getDataPath().resolve("places.yml"), """
                # in the middle of the town
                arena:
                  world: world
                  at: 1 2 3
                hall: # not finished
                  world: world
                  at: 1 2
                """);
        PlayerMock admin = server.addPlayer("Admin");
        admin.setOp(true);
        admin.performCommand("pinota place add new 5");
        String now = file("places.yml");
        for (String part : List.of("# in the middle of the town", "arena:", "hall:", "# not finished", "new:")) assertTrue(now.contains(part), now);
        assertEquals(List.of("arena", "new"), plugin.places().names());
    }

    @Test
    void whatIsNotUnderstoodChangesNothing() {
        PlayerMock admin = server.addPlayer("Admin");
        admin.setOp(true);
        admin.performCommand("pinota place add arena 12");
        Places.Place before = plugin.places().get("arena");
        admin.teleport(new Location(admin.getWorld(), 500, 70, 500));
        for (String command : List.of("place tp arena", "place add arena 1o", "place arena")) admin.performCommand("pinota " + command);
        assertEquals(before, plugin.places().get("arena"));
        admin.performCommand("pinota place delete arena");
        assertNull(plugin.places().get("arena"));

        vote("Alex");
        for (String command : List.of("month set Alex 1o", "month set Alex", "vote Alex 1o", "setvotes 1o", "month rset Alex")) admin.performCommand("pinota " + command);
        server.getScheduler().performTicks(5);
        assertEquals(1, plugin.votes().find("Alex").votesIn(plugin.votes().month()));
        assertEquals(1, plugin.votes().counter());
        admin.performCommand("pinatavisibility hied");
        assertFalse(plugin.hidden().wants(admin));
    }

    @Test
    void aRewardForAPinataWithCapitals() throws IOException {
        write("pinatas.yml", "# mine\nFrog:\n  mob: frog   # jumps\n  hits: 40\n");
        assertTrue(new RewardCommand(plugin).addLine("pinatas.yml", "Frog.rewards.top.1", "50% diamond"));
        assertEquals("# mine\nFrog:\n  mob: frog   # jumps\n  hits: 40\n  rewards:\n    top:\n      1:\n        - \"50% diamond\"\n", file("pinatas.yml"));
        assertTrue(plugin.reload());
        PinataType frog = plugin.settings().type("frog");
        assertEquals(40, frog.hits().base());
        assertEquals(1, frog.prizes().top().size());
    }

    @Test
    void choosingToHideOthers() {
        PlayerMock player = server.addPlayer("Player");
        player.performCommand("pinatavisibility status");
        assertFalse(plugin.hidden().wants(player));
        player.performCommand("pinatavisibility hide");
        assertTrue(plugin.hidden().wants(player));
        player.performCommand("pinatavisibility hide");
        assertTrue(plugin.hidden().wants(player));
        player.performCommand("pinota visibility");
        assertFalse(plugin.hidden().wants(player));
        player.performCommand("pinatavisibility toggle");
        assertTrue(plugin.hidden().wants(player));
        player.performCommand("pinata visibility show");
        assertFalse(plugin.hidden().wants(player));
    }

    @Test
    void playersCannotDoWhatAdminsDo() {
        PlayerMock player = server.addPlayer("Player");
        for (String command : List.of("start", "vote Player 50", "month reset everyone", "backup", "setvotes 19", "reload", "go", "reward vote")) player.performCommand("pinota " + command);
        server.getScheduler().performTicks(5);
        assertFalse(plugin.party().isOn());
        assertEquals(0, plugin.votes().counter());
    }
}
