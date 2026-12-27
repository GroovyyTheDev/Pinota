package dev.pinota.votes;

import dev.pinota.PinotaPlugin;
import dev.pinota.Settings;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Reminds players who have not voted for a while, all of them at the same time. */
public final class Reminder {

    private final PinotaPlugin plugin;
    /** Since the last time. */
    private int minutes;

    public Reminder(PinotaPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> everyMinute(), 1200, 1200);
    }

    private void everyMinute() {
        Settings settings = plugin.settings();
        if (settings.remindEvery == 0 || ++minutes < settings.remindEvery) return;
        minutes = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.hasPermission("pinota.remind") || plugin.votes().votedWithin(player, settings.remindAfter)) continue;
            plugin.messages().send(player, "vote.reminder");
            plugin.votes().sendLinks(player);
        }
    }
}
