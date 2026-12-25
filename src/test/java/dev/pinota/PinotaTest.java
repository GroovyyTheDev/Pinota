package dev.pinota;

import dev.pinota.party.PinataType;
import dev.pinota.party.Places;
import dev.pinota.reward.Reward;
import dev.pinota.reward.Rewards;
import dev.pinota.votes.Voter;
import org.bukkit.Location;
import org.bukkit.Material;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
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
        assertEquals(List.of("pig"), settings.types());

        Files.writeString(plugin.getDataPath().resolve("config.yml"), "party: [");
        Settings before = plugin.settings();
        assertFalse(plugin.reload());
        assertEquals(before, plugin.settings());
    }

    @Test
    void rewardLines() {
        List<String> problems = new ArrayList<>();
        List<Reward> read = Rewards.read(List.of("diamond", "25% golden_apple 3", "0.5% /eco give <player> 500", "minecraft:stone 64",
                Map.of("chance", 12.5, "one-of", List.of("emerald 2", "golden_apple"), "permission", "vip", "site", "A.com", "stop", true)), "x", problems).list();
        assertEquals(List.of(), problems);
        assertEquals(100, read.get(0).chance());
        assertEquals(3, read.get(1).prizes().getFirst().item().getAmount());
        assertEquals(25, read.get(1).chance());
        assertEquals("eco give <player> 500", read.get(2).prizes().getFirst().command());
        assertEquals(0.5, read.get(2).chance());
        assertEquals(Material.STONE, read.get(3).prizes().getFirst().item().getType());
        assertEquals(new Reward(12.5, read.get(4).prizes(), true, "vip", List.of("A.com"), true, false, false), read.get(4));
        assertEquals(2, read.get(4).prizes().size());

        Rewards.read(List.of(Map.of("chance", 10), Map.of("give", "diamond", "chanse", 5), "", Map.of("give", "diamond", "chance", "often")), "x", problems);
        assertEquals(4, problems.size(), problems.toString());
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
        server.getScheduler().performTicks(70);
        assertEquals(3, count(alex, Material.IRON_INGOT));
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
        assertEquals(1, voter.in(plugin.votes().month()));
        assertEquals(0, voter.in(plugin.votes().month().plusMonths(1)));
        assertEquals(1, voter.total());
        assertEquals(0, voter.in(YearMonth.of(2020, 1)));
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
        server.getScheduler().performTicks(70);
        assertEquals(1, count(alex, Material.EMERALD)); // it still knows the site
        assertEquals(1, count(alex, Material.DIAMOND));
        assertEquals(0, count(alex, Material.GOLD_INGOT));
        assertEquals(1, count(alex, Material.IRON_INGOT));
    }

    @Test
    void votesOfTheMonthCanBeChanged() {
        PlayerMock admin = server.addPlayer("Admin");
        admin.setOp(true);
        vote("Alex");
        vote("Steve");
        admin.performCommand("pinota month set alex 12");
        admin.performCommand("pinota month add Alex 3");
        assertEquals(15, plugin.votes().find("Alex").in(plugin.votes().month()));
        assertEquals(1, plugin.votes().find("Alex").total());
        admin.performCommand("pinota month reset Alex");
        assertEquals(0, plugin.votes().find("Alex").in(plugin.votes().month()));
        assertEquals(1, plugin.votes().find("Steve").in(plugin.votes().month()));
        admin.performCommand("pinota month reset everyone");
        assertEquals(0, plugin.votes().find("Steve").in(plugin.votes().month()));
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
        for (int i = 1; i < 10; i++) {
            Files.createDirectories(plugin.getDataPath().resolve("backups"));
            Files.writeString(plugin.getDataPath().resolve("backups/votes-2026-01-0" + i + ".db"), "old");
        }
        CompletableFuture<String> made = new CompletableFuture<>();
        plugin.votes().backUpNow(made::complete);
        assertNotNull(made.get(10, TimeUnit.SECONDS));
        try (Stream<Path> files = Files.list(plugin.getDataPath().resolve("backups"))) {
            List<String> names = files.map(file -> file.getFileName().toString()).sorted().toList();
            assertEquals(7, names.size(), names.toString());
            assertEquals("votes-2026-01-04.db", names.getFirst());
        }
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
