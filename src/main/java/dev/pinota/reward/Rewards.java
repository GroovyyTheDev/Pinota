package dev.pinota.reward;

import dev.pinota.PinotaPlugin;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** A list of rewards. They are rolled from the first to the last, each by itself. */
public record Rewards(List<Reward> list) {

    public static final Rewards NONE = new Rewards(List.of());

    /** @param problems gets a line for everything that is wrong, and the rest is used */
    public static Rewards read(List<?> entries, String path, List<String> problems) {
        List<Reward> rewards = new ArrayList<>();
        for (Object entry : entries) {
            try {
                rewards.add(Reward.read(entry));
            } catch (NumberFormatException e) {
                problems.add(path + ": the chance of " + entry + " is not a number");
            } catch (IllegalArgumentException e) {
                problems.add(path + ": " + e.getMessage());
            }
        }
        return rewards.isEmpty() ? NONE : new Rewards(List.copyOf(rewards));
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

    /** Commands that are not for one player. Items are nothing here. */
    public void run(PinotaPlugin plugin, Object... values) {
        for (Reward reward : list) {
            List<Prize> won = reward.roll();
            for (Prize prize : won) {
                if (prize.item() == null) Prize.run(plugin, prize.command(), values);
            }
            if (reward.stop() && !won.isEmpty()) return;
        }
    }
}
