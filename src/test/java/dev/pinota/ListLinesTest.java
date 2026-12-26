package dev.pinota;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ListLinesTest {

    @Test
    void everyListOfTheFilesThatComeWithIt() throws IOException {
        for (String path : List.of("llama.rewards.hit", "llama.rewards.last-hit", "llama.rewards.everyone", "llama.rewards.top.1", "llama.rewards.once",
                "golden_pig.rewards.hit", "golden_pig.rewards.top.1")) {
            onlyOneLineIsNew("pinatas.yml", path);
        }
        onlyOneLineIsNew("config.yml", "votes.rewards");
        onlyOneLineIsNew("config.yml", "votes.milestones.10");
    }

    private void onlyOneLineIsNew(String file, String path) throws IOException {
        String before = Files.readString(Path.of("src/main/resources", file), StandardCharsets.UTF_8);
        String after = ListLines.add(before, path, "25% diamond_pickaxe[custom_name=\"It's mine\"] 2");
        assertNotNull(after, path);
        List<String> old = before.lines().toList();
        assertEquals(1, after.lines().filter(line -> !old.contains(line)).count(), path);
    }

    @Test
    void waysToWriteAList() {
        assertEquals("a: [\"x\"] # why\nb: 1\n", ListLines.add("a: [] # why\nb: 1\n", "a", "x"));
        assertEquals("a: [\"]\", {give: y}, \"x\"]\n", ListLines.add("a: [\"]\", {give: y}]\n", "a", "x"));
        assertEquals("a:\n- y\n- \"x\"\nb: 1\n", ListLines.add("a:\n- y\nb: 1\n", "a", "x"));
        assertEquals("a:\n  - give: y\n    chance: 5\n  - \"x\"\n\n# b\nb: 1\n", ListLines.add("a:\n  - give: y\n    chance: 5\n\n# b\nb: 1\n", "a", "x"));
        assertEquals("a:\n  - \"x\"\nb: 1\n", ListLines.add("a:\nb: 1\n", "a", "x"));
        assertNull(ListLines.add("a: [y,\n  z]\n", "a", "x"));
        assertEquals("a: [\"x\"]\r\nb: 1\r\n", ListLines.add("a: []\r\nb: 1\r\n", "a", "x"));
        assertNull(ListLines.add("a: y\n", "a", "x"));
    }

    @Test
    void listsThatAreNotThereYet() {
        assertEquals("b: 1\na:\n  - \"x\"\n", ListLines.add("b: 1\n", "a", "x"));
        assertEquals("a:\n    b:\n        c: 1 # why\n        d:\n          - \"x\"\n\ne: 1\n", ListLines.add("a:\n    b:\n        c: 1 # why\n\ne: 1\n", "a.b.d", "x"));
        assertNull(ListLines.add("a: { b: 1 }\n", "a.c", "x"));
    }
}
