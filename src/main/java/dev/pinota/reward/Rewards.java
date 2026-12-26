package dev.pinota.reward;

import dev.pinota.PinotaPlugin;
import dev.pinota.Reader;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A list of rewards. They are rolled from the first to the last, each by itself. */
public record Rewards(List<Reward> list) {

    public static final Rewards NONE = new Rewards(List.of());

    /** Each entry that is wrong is named, and the rest is used. */
    public static Rewards read(Reader file, String key) {
        List<Reward> rewards = new ArrayList<>();
        for (Object entry : file.list(key)) {
            try {
                rewards.add(Reward.read(entry));
            } catch (NumberFormatException e) {
                file.problem(key, "the chance of " + entry + " is not a number");
            } catch (IllegalArgumentException e) {
                file.problem(key, e.getMessage());
            }
        }
        return rewards.isEmpty() ? NONE : new Rewards(List.copyOf(rewards));
    }

    /** Rewards below numbers, such as those of milestones and of ranks. */
    public static Map<Integer, Rewards> readNumbered(Reader file, String key) {
        Map<Integer, Rewards> read = new HashMap<>();
        Reader below = file.below(key);
        if (below == null) {
            if (file.value(key) != null) file.problem(key, "it needs numbers with rewards below it, such as 1: [\"diamond 3\"]");
            return read;
        }
        for (String number : below.keys()) {
            if (number.matches("[1-9]\\d{0,8}")) read.put(Integer.parseInt(number), read(below, number));
            else below.problem(number, "it is not a number from 1");
        }
        return read;
    }

    /** @param values names and values for commands, such as "player", "Steve" */
    public void give(PinotaPlugin plugin, Player player, Object... values) {
        give(plugin, player, "", false, values);
    }

    /** @param wasOffline whether the player was away when they voted for this */
    public void give(PinotaPlugin plugin, Player player, String site, boolean wasOffline, Object... values) {
        for (Reward reward : list) {
            if (!reward.isFor(player, site, wasOffline)) continue;
            List<Prize> won = reward.roll();
            for (Prize prize : won) prize.give(plugin, player, values);
            if (reward.stop() && !won.isEmpty()) return;
        }
    }

    /** Only the commands. A player who has left by now cannot get items. */
    public void run(PinotaPlugin plugin, Player player, Object... values) {
        for (Reward reward : list) {
            List<Prize> won = reward.roll();
            for (Prize prize : won) prize.run(plugin, player, values);
            if (reward.stop() && !won.isEmpty()) return;
        }
    }
}
