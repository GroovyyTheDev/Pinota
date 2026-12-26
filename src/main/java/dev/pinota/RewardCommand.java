package dev.pinota;

import dev.pinota.reward.Reward;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** {@code /pinota reward}. It writes the item in the hand of a player into the file, as they could do it themselves. */
final class RewardCommand {

    static final List<String> LISTS = List.of("hit", "last-hit", "everyone", "top.1", "top.2", "top.3");
    static final List<String> CHANCES = List.of("100", "25", "5");
    private static final double LEAST_CHANCE = 0.0001;

    private final PinotaPlugin plugin;

    RewardCommand(PinotaPlugin plugin) {
        this.plugin = plugin;
    }

    private void send(Player to, String key, Object... values) {
        plugin.messages().send(to, key, values);
    }

    /**
     * {@code reward vote [chance]} or {@code reward <pinata> <list> [chance]}
     *
     * @return false if it is not written like this
     */
    boolean run(Player player, String[] args) {
        if (args.length < 2) return false;
        if (args[1].equalsIgnoreCase("vote")) return add(player, "config.yml", "votes.rewards", args.length > 2 ? args[2] : "100");

        if (plugin.settings().type(args[1]) == null) {
            send(player, "no-pinata", "pinata", args[1]);
            return true;
        }
        String list = args.length < 3 ? "" : args[2].toLowerCase(Locale.ROOT);
        if (!LISTS.contains(list) && !list.matches("top\\.[1-9]\\d?")) return false;
        return add(player, "pinatas.yml", nameInFile(args[1]) + ".rewards." + list, args.length > 3 ? args[3] : "100");
    }

    /** Someone may have written it with capitals. */
    private String nameInFile(String pinata) {
        YamlConfiguration file = plugin.read("pinatas.yml");
        return file == null ? pinata : file.getKeys(false).stream().filter(pinata::equalsIgnoreCase).findFirst().orElse(pinata);
    }

    private boolean add(Player player, String file, String list, String written) {
        Double chance = chance(written);
        if (chance == null) return false;
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.isEmpty()) {
            send(player, "reward-hold");
            return true;
        }
        String line = Reward.write(item, chance);
        if (!addLine(file, list, line)) send(player, "write-failed");
        else if (!plugin.reload()) send(player, "reload-failed"); // it is in the file, and another file is broken
        else send(player, "reward-added", "reward", line, "list", list);
        return true;
    }

    private static @Nullable Double chance(String text) {
        try {
            double chance = Double.parseDouble(text.replace("%", ""));
            return chance >= LEAST_CHANCE && chance <= 100 ? chance : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** @return false if the file could not be read or written */
    boolean addLine(String name, String list, String line) {
        YamlConfiguration file = plugin.read(name);
        if (file == null) return false;
        String text;
        try {
            text = ListLines.add(Files.readString(plugin.getDataPath().resolve(name)), list, line);
        } catch (IOException e) {
            plugin.getLogger().severe(name + " cannot be read: " + e);
            return false;
        }
        if (text == null) { // the list is written in an unusual way
            List<Object> lines = new ArrayList<>(new Reader(file, "", new ArrayList<>()).list(list));
            lines.add(line);
            file.set(list, lines);
            file.options().width(1000); // or long lines are broken into several
            text = file.saveToString();
        }
        return plugin.write(name, text);
    }
}
