package dev.pinota.reward;

import dev.pinota.PinotaPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandException;
import org.jetbrains.annotations.Nullable;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The commands of rewards, one after the other. A party of a full server has hundreds of them, and all in one tick would
 * be a jerk that everyone notices.
 */
public final class Commands {

    private static final long NANOS_IN_A_TICK = 3_000_000;

    private final PinotaPlugin plugin;
    private final Queue<String> waiting = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean planned = new AtomicBoolean();

    public Commands(PinotaPlugin plugin) {
        this.plugin = plugin;
    }

    /** From any thread. */
    void add(String command) {
        waiting.add(command);
        plan();
    }

    private void plan() {
        if (planned.compareAndSet(false, true)) Bukkit.getGlobalRegionScheduler().execute(plugin, this::runSome);
    }

    private void runSome() {
        long end = System.nanoTime() + NANOS_IN_A_TICK;
        try {
            do {
                run(waiting.poll());
            } while (!waiting.isEmpty() && System.nanoTime() < end);
        } finally {
            planned.set(false);
            if (!waiting.isEmpty()) plan();
        }
    }

    /** When the plugin stops, so nobody loses a reward. */
    public void runAll() {
        if (Bukkit.isGlobalTickThread()) {
            while (!waiting.isEmpty()) run(waiting.poll());
        } else if (!waiting.isEmpty()) { // Folia stops everything on a thread that cannot run commands
            plugin.getLogger().warning("The server stopped before these commands of rewards: " + String.join(", ", waiting));
        }
    }

    private void run(@Nullable String command) {
        if (command == null) return;
        try {
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) plugin.getLogger().warning("There is no command '" + command + "'.");
        } catch (CommandException e) {
            plugin.getLogger().warning("'" + command + "' does not work: " + e.getMessage());
        }
    }
}
