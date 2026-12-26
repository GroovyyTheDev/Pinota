package dev.pinota.party;

import dev.pinota.PinotaPlugin;
import dev.pinota.reward.Rewards;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Who hit a pinata how often. */
final class Ranking {

    static final class Hitter {
        /** Someone who leaves and comes back is another player for the server. */
        private Player player;
        private int hits;
        private long last;

        private Hitter(Player player) {
            this.player = player;
        }

        String name() {
            return player.getName();
        }

        int hits() {
            return hits;
        }
    }

    private final Map<UUID, Hitter> hitters = new LinkedHashMap<>();
    private int hits;
    private @Nullable Hitter best;

    boolean isTooSoon(Player player, double cooldown) {
        Hitter hitter = hitters.get(player.getUniqueId());
        return hitter != null && System.nanoTime() - hitter.last < cooldown * 1e9;
    }

    /** @return how often this player hit it by now */
    int count(Player player) {
        Hitter hitter = hitters.computeIfAbsent(player.getUniqueId(), id -> new Hitter(player));
        hitter.player = player;
        hitter.last = System.nanoTime();
        hitter.hits++;
        hits++;
        if (best == null || hitter.hits > best.hits) best = hitter;
        return hitter.hits;
    }

    int hits() {
        return hits;
    }

    int players() {
        return hitters.size();
    }

    @Nullable Hitter best() {
        return best;
    }

    /** From the most hits to the fewest. If two have as many, the one who started first is in front. */
    List<Hitter> sorted() {
        List<Hitter> sorted = new ArrayList<>(hitters.values());
        sorted.sort(Comparator.comparingInt(hitter -> -hitter.hits));
        return sorted;
    }

    /** @param last who broke it */
    void reward(PinotaPlugin plugin, PinataType type, Player last) {
        PinataType.Prizes prizes = type.prizes();
        List<Hitter> sorted = sorted();
        for (int i = 0; i < sorted.size(); i++) {
            Hitter hitter = sorted.get(i);
            Player player = Bukkit.getPlayer(hitter.player.getUniqueId());
            if (player == null) continue;
            Object[] values = {"player", player.getName(), "hits", hitter.hits, "rank", i + 1, "pinata", type.id()};
            if (player.equals(last)) prizes.lastHit().give(plugin, last, values);
            if (hitter.hits >= prizes.minHits()) prizes.everyone().give(plugin, player, values);
            prizes.top().getOrDefault(i + 1, Rewards.NONE).give(plugin, player, values);
        }
        if (prizes.minHits() == 0) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (!hitters.containsKey(player.getUniqueId())) {
                    prizes.everyone().give(plugin, player, "player", player.getName(), "hits", 0, "rank", 0, "pinata", type.id());
                }
            }
        }
        prizes.once().run(plugin, last, "player", last.getName(), "pinata", type.id());
    }
}
