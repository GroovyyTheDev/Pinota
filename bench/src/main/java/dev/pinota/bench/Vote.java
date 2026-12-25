package dev.pinota.bench;

import dev.pinota.PinotaPlugin;
import org.bukkit.plugin.java.JavaPlugin;

/** In a class of its own, so the rest works on a server without Pinota. */
final class Vote {

    private Vote() {
    }

    static Runnable of(String player) {
        PinotaPlugin pinota = JavaPlugin.getPlugin(PinotaPlugin.class);
        return () -> pinota.votes().vote(player, "bench", "");
    }
}
