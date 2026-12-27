package dev.pinota.menu;

import dev.pinota.PinotaPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MenuTest {

    private ServerMock server;
    private PinotaPlugin plugin;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        plugin = MockBukkit.load(PinotaPlugin.class);
        player = server.addPlayer("Steve");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private void write(String file, String text) throws IOException {
        Files.writeString(plugin.getDataPath().resolve(file), text);
        assertTrue(plugin.reload());
    }

    private Inventory open() {
        player.performCommand("pinota menu");
        return top();
    }

    private Inventory top() {
        assertTrue(Menu.isOpen(player));
        return player.getOpenInventory().getTopInventory();
    }

    private void click(int slot) {
        assertInstanceOf(Menu.class, top().getHolder()).click(slot, ClickType.LEFT);
        server.getScheduler().performTicks(2);
    }

    private void vote(String name) {
        plugin.votes().vote(name, "test", "");
    }

    private String chat() {
        List<String> lines = new ArrayList<>();
        for (Component line = player.nextComponentMessage(); line != null; line = player.nextComponentMessage()) lines.add(plain(line));
        return String.join("\n", lines);
    }

    private static String plain(Component text) {
        return PlainTextComponentSerializer.plainText().serialize(text);
    }

    private static String name(ItemStack item) {
        return plain(Objects.requireNonNull(Objects.requireNonNull(item).getItemMeta().displayName()));
    }

    private static String lore(ItemStack item) {
        return String.join("\n", Objects.requireNonNull(Objects.requireNonNull(item).getItemMeta().lore()).stream().map(MenuTest::plain).toList());
    }

    private static List<String> problems(String yaml) {
        List<String> problems = new ArrayList<>();
        Layout.read(YamlConfiguration.loadConfiguration(new StringReader(yaml)), problems);
        return problems;
    }

    @Test
    void theShippedMenusHaveNoMistakes() throws IOException {
        for (String name : List.of("pinota", "top")) {
            assertEquals(List.of(), problems(Files.readString(plugin.getDataPath().resolve("menus/" + name + ".yml"))));
        }
    }

    @Test
    void itShowsVotesAndFollowsThem() throws IOException {
        Inventory items = open();
        assertEquals("Votes: 0/20\nStill needed: 20", lore(items.getItem(10)));
        assertEquals("This month: 0\nIn all: 0", lore(items.getItem(12)));
        assertNull(items.getItem(4)); // no schedule
        assertNull(items.getItem(22)); // no links
        assertNull(items.getItem(26)); // not an admin
        vote("Steve");
        server.getScheduler().performTicks(21);
        assertEquals("Votes: 1/20\nStill needed: 19", lore(items.getItem(10)));
        assertEquals("This month: 1\nIn all: 1", lore(items.getItem(12)));

        write("config.yml", "party: { schedule: ['daily 20:30'], votes: 0 }\nvotes: { links: ['https://www.example.com/vote/'] }");
        player.setOp(true);
        server.getScheduler().performTicks(21);
        assertNull(items.getItem(10));
        assertTrue(lore(items.getItem(4)).startsWith("Starts in "));
        assertEquals("Start a party", name(items.getItem(26)));
        chat();
        click(22);
        assertFalse(Menu.isOpen(player));
        assertTrue(chat().endsWith("Vote here:\n - example.com/vote"));
    }

    @Test
    void votersFillMorePages() {
        for (int i = 1; i <= 30; i++) {
            for (int votes = 0; votes < 31 - i; votes++) vote("Voter" + i);
        }
        open();
        click(14);
        Inventory items = top();
        assertEquals(Material.PLAYER_HEAD, items.getItem(10).getType());
        assertEquals("1. Voter1", name(items.getItem(10)));
        assertEquals("Votes: 30", lore(items.getItem(10)));
        assertEquals("21. Voter21", name(items.getItem(34)));
        assertNull(items.getItem(36));
        click(44);
        assertEquals("22. Voter22", name(items.getItem(10)));
        assertEquals("30. Voter30", name(items.getItem(20)));
        assertNull(items.getItem(21));
        assertNull(items.getItem(44));
        click(36);
        assertEquals("1. Voter1", name(items.getItem(10)));
        click(40);
        assertEquals("Your votes", name(top().getItem(12)));
    }

    @Test
    void onlyAdminsCanStartAPartyWithIt() throws IOException {
        write("menus/pinota.yml", "items: { start: { material: tnt, slot: 0, click_commands: '[player] pinota start' } }");
        open();
        chat();
        click(0);
        assertTrue(chat().contains("You cannot do this"));
        assertFalse(plugin.party().isOn());
        player.setOp(true);
        click(0);
        assertTrue(plugin.party().isOn());
    }

    @Test
    void lockedAndUnlocked() throws IOException {
        write("menus/pinota.yml", """
                items:
                  open: { material: diamond, slot: 3, display_name: "&aVIP {player}", view_requirement: { requirements: { a: { type: has permission, permission: my.vip } } } }
                  locked: { material: gray_dye, slot: 3, display_name: "<hotpink>Locked", click_requirement: { requirements: { a: { type: has permission, permission: my.vip } }, deny_commands: "[message] #ff0000Buy {votes_month}" } }
                """);
        Inventory items = open();
        assertEquals("Locked", name(items.getItem(3)));
        chat();
        click(3);
        assertEquals("Buy 0", chat());
        player.addAttachment(plugin, "my.vip", true);
        server.getScheduler().performTicks(21);
        assertEquals("VIP Steve", name(items.getItem(3)));
    }

    @Test
    void mistakesAreNamed() throws IOException {
        assertEquals(List.of("there is no setting called 'title'", "items.a: '99' is not a slot, they go from 0 to 8", "items.a: it has no slot",
                "items.b: it has no material", "there is no value {vots}"), problems("""
                title: x
                size: 9
                items:
                  a: { material: stone, slot: 99 }
                  b: { slot: 1, lore: ["{vots} {votes}"] }
                """));
        Files.writeString(plugin.getDataPath().resolve("menus/top.yml"), "items: [");
        assertFalse(plugin.reload());
        assertNotNull(open().getItem(12)); // as before
    }

    @Test
    void aBrokenMenuDoesNotStopParties() throws IOException {
        Files.writeString(plugin.getDataPath().resolve("menus/pinota.yml"), "items: [");
        server.getPluginManager().disablePlugin(plugin);
        server.getPluginManager().enablePlugin(plugin);
        assertTrue(plugin.isEnabled());
        assertFalse(plugin.isHeld());
        chat();
        player.performCommand("pinota menu");
        assertTrue(chat().contains("This menu does not work"));
    }
}
