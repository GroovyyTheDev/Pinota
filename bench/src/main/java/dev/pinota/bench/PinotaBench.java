package dev.pinota.bench;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.sun.management.ThreadMXBean;
import dev.pinota.PinotaPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

/**
 * Prints what votes, hits and whole ticks cost. {@code hits} hits the closest mob, so it works with every pinata plugin,
 * and {@code ticks} can run with and without a party to see the difference.
 */
public final class PinotaBench extends JavaPlugin implements Listener {

    private static final int WARM_UP = 3000;
    private static final int COUNT = 2000;
    /** In one tick, so the server can send everything and keeps its connections. */
    private static final int AT_ONCE = 50;

    private double[] ticks = new double[0];
    private int tick;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String @NotNull [] args) {
        if (args.length < 2) return false;
        if (args[0].equals("ticks")) {
            tick = 0;
            ticks = new double[Integer.parseInt(args[1]) * 20];
            return true;
        }
        Player player = Bukkit.getPlayerExact(args[1]);
        if (args[0].equals("votes") && getServer().getPluginManager().getPlugin("Pinota") instanceof PinotaPlugin pinota) {
            measure("vote of a player", () -> pinota.votes().vote(args[1], "bench", ""));
            return true;
        }
        if (player == null) return false;
        LivingEntity mob = player.getWorld().getNearbyLivingEntities(player.getLocation(), 60, entity -> !(entity instanceof Player)).stream().findFirst().orElse(null);
        if (mob == null) return false;
        measure("hit on a " + mob.getType().getKey().getKey(), () -> {
            mob.setNoDamageTicks(0);
            mob.damage(0.001, player);
        });
        return true;
    }

    private void measure(String name, Runnable run) {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long[] nanos = new long[COUNT];
        long[] allocated = {0};
        int[] done = {0};
        getServer().getScheduler().runTaskTimer(this, task -> {
            for (int i = 0; i < AT_ONCE; i++, done[0]++) {
                long bytes = threads.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                run.run();
                long time = System.nanoTime() - start;
                if (done[0] < WARM_UP) continue;
                nanos[done[0] - WARM_UP] = time;
                allocated[0] += threads.getCurrentThreadAllocatedBytes() - bytes;
            }
            if (done[0] < WARM_UP + COUNT) return;
            task.cancel();
            Arrays.sort(nanos);
            getLogger().info(String.format(Locale.ROOT, "%s: median %.1f us, 99%% below %.1f us, %.1f KB of memory, %d players online",
                    name, nanos[COUNT / 2] / 1e3, nanos[COUNT * 99 / 100] / 1e3, allocated[0] / 1024.0 / COUNT, Bukkit.getOnlinePlayers().size()));
        }, 1, 1);
    }

    @EventHandler
    public void onTick(ServerTickEndEvent event) {
        if (tick >= ticks.length) return;
        ticks[tick++] = event.getTickDuration();
        if (tick < ticks.length) return;
        Arrays.sort(ticks);
        getLogger().info(String.format(Locale.ROOT, "ticks: mean %.3f ms, median %.3f ms, 99%% below %.3f ms, %d players online",
                Arrays.stream(ticks).average().orElse(0), ticks[ticks.length / 2], ticks[ticks.length * 99 / 100], Bukkit.getOnlinePlayers().size()));
    }
}
