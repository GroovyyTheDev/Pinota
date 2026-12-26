package dev.pinota.party;

import dev.pinota.Reader;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HologramTest {

    private final List<String> problems = new ArrayList<>();

    @BeforeEach
    void start() {
        MockBukkit.mock();
    }

    @AfterEach
    void stop() {
        MockBukkit.unmock();
    }

    private Hologram.Style read(String yaml) throws InvalidConfigurationException {
        YamlConfiguration file = new YamlConfiguration();
        file.loadFromString(yaml);
        return Hologram.read(new Reader(file, "pinatas.yml: frog.", problems), null);
    }

    private static Hologram.State state(int left, String time, String top) {
        return new Hologram.State(Component.text("FROG"), left, 40, time, 2, top, 7);
    }

    private static String plain(List<String> lines, Hologram.State state) {
        return PlainTextComponentSerializer.plainText().serialize(Hologram.compose(lines, state));
    }

    @Test
    void itCanBeOffShortOrLong() throws InvalidConfigurationException {
        assertNull(read("hologram: false"));
        assertNull(read("hologram: none"));
        assertNull(read("hologram: []"));
        Hologram.Style usual = read("mob: frog");
        assertEquals(3, usual.lines().size());
        assertEquals(usual, read("hologram: true"));
        assertEquals(usual, read("hologram: { scale: 1 }"));
        assertEquals(List.of("<name>", "<bar>"), read("hologram: ['<name>', '<bar>']").lines());
        assertEquals(List.of("<name>"), read("hologram: '<name>'").lines());

        Hologram.Style own = read("""
                hologram:
                  lines: ["hi"]
                  scale: 2.5
                  background: hotpink 50
                  align: left
                  facing: vertical
                  item: cake
                """);
        assertEquals(List.of("hi"), own.lines());
        assertEquals(2.5, own.scale());
        assertEquals(Color.fromARGB(127, 0xff, 0x69, 0xb4), own.background());
        assertEquals(TextDisplay.TextAlignment.LEFT, own.align());
        assertEquals(Display.Billboard.VERTICAL, own.facing());
        assertEquals(Material.CAKE, own.item());
        assertNull(read("hologram: { background: default }").background());
        assertEquals(List.of(), problems);
    }

    @Test
    void mistakesAreNamedAndTheRestWorks() throws InvalidConfigurationException {
        Hologram.Style style = read("hologram: { background: blak 40, align: middle, facing: me, item: ckae, scale: -4 }");
        assertNotNull(style);
        assertEquals(5, problems.size(), problems.toString());
        assertTrue(problems.get(1).startsWith("pinatas.yml: frog.hologram."), problems.toString());
        assertEquals(TextDisplay.TextAlignment.CENTER, style.align());
        assertNull(style.item());
    }

    @Test
    void linesAreFilledIn() {
        List<String> lines = List.of("<name>", "&a<hits>/<max>", "<time>", "<top>: <top-hits>", "<players>");
        assertEquals("FROG\n12/40\n4:12\nAnn: 7\n2", plain(lines, state(12, "4:12", "Ann")));
        assertEquals("FROG\n12/40\n2", plain(lines, state(12, null, null)));
        // the green of the second line ends with it
        String colors = LegacyComponentSerializer.legacyAmpersand().serialize(Hologram.compose(List.of("&aone", "two"), state(1, null, null)));
        assertEquals("&aone&r\ntwo", colors);
    }

    @Test
    void theBarShowsWhatIsLeft() {
        assertEquals("|".repeat(20), plain(List.of("<bar>"), state(40, null, null)));
        LegacyComponentSerializer codes = LegacyComponentSerializer.legacyAmpersand();
        assertEquals("&6##&7##", codes.serialize(Hologram.compose(List.of("<bar:4:#:gold:gray>"), state(20, null, null))));
        // one is there until the last hit
        assertEquals("&6#&7###", codes.serialize(Hologram.compose(List.of("<bar:4:#:gold:gray>"), state(1, null, null))));
    }
}
