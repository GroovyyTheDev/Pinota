package dev.pinota.party;

import dev.pinota.PinotaPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.concurrent.ThreadLocalRandom;

/** How a pinata moves: away from players, around where it appeared, and back there if it got lost. */
final class Walk {

    /** Below where it appeared. Further down it has fallen off something. */
    private static final int TOO_LOW = 30;
    /** Outside its range before it is brought back. A trick can throw it a bit further. */
    private static final int TOO_FAR = 8;
    private static final int TRIES = 4;

    private final PinotaPlugin plugin;
    private final Mob mob;
    private final Location home;
    private final PinataType.Movement how;
    private @Nullable Chunk loaded;
    private boolean landed;

    Walk(PinotaPlugin plugin, Mob mob, Location home, PinataType.Movement how) {
        this.plugin = plugin;
        this.mob = mob;
        this.home = home;
        this.how = how;
    }

    static boolean isScary(Player player) {
        return !player.isDead() && player.getGameMode() != GameMode.SPECTATOR;
    }

    /** Its chunk stays loaded, or it would be gone as soon as nobody is near. */
    void keepLoaded() {
        Chunk here = mob.getChunk();
        if (loaded != null && loaded.getX() == here.getX() && loaded.getZ() == here.getZ()) return;
        here.addPluginChunkTicket(plugin);
        stop();
        loaded = here;
    }

    void stop() {
        if (loaded != null) loaded.removePluginChunkTicket(plugin);
        loaded = null;
    }

    /** @return where it has to be taken if it got lost, or null */
    @Nullable Location move() {
        Location here = mob.getLocation();
        if (!landed && mob.isOnGround()) { // it can appear in the air
            landed = true;
            home.setY(here.getY());
        }
        boolean fell = here.getY() < (landed ? home.getY() - TOO_LOW : here.getWorld().getMinHeight());
        double away = Math.hypot(here.getX() - home.getX(), here.getZ() - home.getZ());
        if (mob.isInWater() || mob.isInLava() || fell || away > how.range() + TOO_FAR) return home;
        if (how.speed() > 0) walk(here);
        return null;
    }

    private void walk(Location here) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Player nearest = how.shy() == 0 ? null : here.getNearbyPlayers(how.shy(), Walk::isScary).stream()
                .min(Comparator.comparingDouble(player -> player.getLocation().distanceSquared(here))).orElse(null);
        // nobody is close, so it only strolls around now and then
        if (nearest == null && random.nextInt(4) != 0) return;
        double angle = random.nextDouble(Math.PI * 2);
        if (nearest != null) {
            Vector away = here.toVector().subtract(nearest.getLocation().toVector());
            angle = Math.atan2(away.getZ(), away.getX());
        }
        for (int i = 0; i < TRIES; i++) {
            Location target = spot(angle + (random.nextDouble() - 0.5) * (1 + i), 6 + random.nextInt(5));
            if (target != null && mob.getPathfinder().moveTo(target, nearest == null ? how.speed() * 0.6 : how.speed())) return;
        }
    }

    /** Ground in a direction that is in its range, or null. */
    @Nullable Location spot(double angle, double distance) {
        Location from = mob.getLocation();
        Location target = from.clone().add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
        Vector fromHome = target.toVector().subtract(home.toVector()).setY(0);
        if (fromHome.length() > how.range()) {
            Vector closer = fromHome.normalize().multiply(how.range());
            target = home.clone().add(closer.getX(), from.getY() - home.getY(), closer.getZ());
        }
        if (!target.isChunkLoaded() || !Bukkit.isOwnedByCurrentRegion(target)) return null;
        return Places.ground(target);
    }
}
