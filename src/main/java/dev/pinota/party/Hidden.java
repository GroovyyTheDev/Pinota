package dev.pinota.party;

import dev.pinota.PinotaPlugin;
import dev.pinota.Settings;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hides other players from those who want that, in worlds with a party. A crowd is a lot of work for a slow computer.
 * Whom this has hidden is remembered, so nobody is shown whom another plugin hides.
 */
public final class Hidden {

    /** Hiding a full server from someone takes a moment, so not everyone gets it in the same tick. */
    private static final int SPREAD_TICKS = 20;

    private final PinotaPlugin plugin;
    private final NamespacedKey key;
    /** Players online who want it. */
    private final Set<UUID> wanting = ConcurrentHashMap.newKeySet();
    /** Whom a player does not see because of this. */
    private final Map<UUID, Set<UUID>> hidden = new ConcurrentHashMap<>();
    private volatile Set<String> worlds = Set.of();

    public Hidden(PinotaPlugin plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "hide_players");
    }

    /** Any thread can ask. */
    public boolean wants(Player player) {
        return wanting.contains(player.getUniqueId());
    }

    /** Saves the choice of a player. Only for their thread. */
    public void set(Player player, boolean hide) {
        if (hide) player.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        else player.getPersistentDataContainer().remove(key);
        read(player);
        update(player);
    }

    private void read(Player player) {
        if (player.getPersistentDataContainer().has(key)) wanting.add(player.getUniqueId());
        else wanting.remove(player.getUniqueId());
    }

    /** For those who are online already when the plugin starts. */
    public void readAll() {
        for (Player player : Bukkit.getOnlinePlayers()) player.getScheduler().execute(plugin, () -> read(player), null, 1);
    }

    /** The worlds that have a party now. */
    void worlds(Set<String> now) {
        if (worlds.equals(now)) return;
        worlds = Set.copyOf(now);
        updateAll();
    }

    /** After a reload the settings can be others. */
    public void updateAll() {
        updateSoon(List.copyOf(wanting));
    }

    /** Every second. The server shows players again when they die or come back, and players come from other worlds. */
    void keep() {
        if (!worlds.isEmpty()) updateSoon(List.copyOf(wanting));
    }

    private void updateSoon(Collection<UUID> players) {
        int number = 0;
        for (UUID id : players) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) player.getScheduler().execute(plugin, () -> update(player), null, 1 + number++ % SPREAD_TICKS);
        }
    }

    void join(Player player) {
        read(player);
    }

    void quit(Player player) {
        wanting.remove(player.getUniqueId());
        hidden.remove(player.getUniqueId());
        hidden.values().forEach(others -> others.remove(player.getUniqueId()));
    }

    /** Only for the thread of the player. */
    void update(Player player) {
        Settings settings = plugin.settings();
        String world = player.getWorld().getName();
        boolean hide = settings.mayHide && wants(player) && worlds.contains(world) && (settings.hideOnlyIn.isEmpty() || settings.hideOnlyIn.equals(world));
        if (!hide && !hidden.containsKey(player.getUniqueId())) return;
        Set<UUID> others = hidden.computeIfAbsent(player.getUniqueId(), id -> ConcurrentHashMap.newKeySet());
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(player)) continue;
            // from another world they are not to be seen anyway
            boolean here = hide && other.getWorld().equals(player.getWorld());
            if (here && player.canSee(other)) {
                others.add(other.getUniqueId());
                player.hidePlayer(plugin, other);
            } else if (!here && others.remove(other.getUniqueId())) {
                player.showPlayer(plugin, other);
            }
        }
        if (!hide) hidden.remove(player.getUniqueId());
    }
}
