package dev.pinota.party;

import dev.pinota.Read;
import dev.pinota.Settings;
import dev.pinota.reward.Rewards;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Mob;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A pinata of pinatas.yml. */
public record PinataType(String id, EntityType mob, String name, double size, double weight, Hits hits, int seconds, Movement movement,
                         Look look, @Nullable Hologram.Style hologram, Map<Trick, Trick.How> tricks, Prizes prizes) {

    /** How many hits it takes. A maximum of 0 is none. */
    public record Hits(int base, int perPlayer, int max) {
        int with(int players) {
            int all = base + perPlayer * players;
            return max > 0 ? Math.min(all, max) : all;
        }
    }

    /**
     * @param range how far it goes from where it appeared
     * @param shy   how close a player has to be to make it run away
     * @param every ticks between two moves
     */
    public record Movement(double speed, double range, double shy, int every) {
    }

    /**
     * @param glow       rainbow, random, off or a colour of Minecraft
     * @param particles  null for none
     * @param llamaColor null for a random one
     * @param carpet     rainbow, random, none or a colour
     * @param hitSound   null for the one of the mob
     */
    public record Look(String glow, @Nullable Particle particles, int particleCount, List<Material> candy, int fireworks,
                       @Nullable Llama.Color llamaColor, String carpet, boolean chest, @Nullable Sound hitSound) {
    }

    /** @param minHits how often someone has to hit it for {@code everyone}. 0 gives it to all who are online */
    public record Prizes(Rewards hit, Rewards lastHit, Rewards everyone, Map<Integer, Rewards> top, Rewards once, int minHits) {
    }

    /** @return null if it cannot be used at all */
    public static @Nullable PinataType read(String id, ConfigurationSection file, List<String> problems) {
        String mobName = file.getString("mob", "llama").toLowerCase(Locale.ROOT);
        NamespacedKey key = NamespacedKey.fromString(mobName);
        EntityType mob = key == null ? null : Registry.ENTITY_TYPE.get(key);
        if (mob == null || mob.getEntityClass() == null || !Mob.class.isAssignableFrom(mob.getEntityClass()) || !mob.isSpawnable()) {
            problems.add(id + ".mob: '" + mobName + "' is not a mob that can be a pinata");
            return null;
        }
        return new PinataType(id, mob, file.getString("name", "<b>" + id), Math.clamp(file.getDouble("size", 1), 0.1, 16),
                Math.max(0, file.getDouble("weight", 1)),
                new Hits(Math.max(1, file.getInt("hits", 20)), Math.max(0, file.getInt("hits-per-player")), Math.max(0, file.getInt("max-hits"))),
                Math.max(0, file.getInt("seconds", 300)),
                new Movement(Math.clamp(file.getDouble("speed", 1.4), 0, 5), Math.clamp(file.getDouble("range", 20), 1, 100),
                        Math.clamp(file.getDouble("shy", 8), 0, 64), Math.clamp(file.getInt("move-every", 15), 5, 1200)),
                readLook(id, file, problems), Hologram.read(id, file, problems), readTricks(id, file.getConfigurationSection("tricks"), problems), readPrizes(id, file, problems));
    }

    private static Look readLook(String id, ConfigurationSection file, List<String> problems) {
        String glowName = file.getString("glow", "rainbow").toLowerCase(Locale.ROOT);
        if (Read.isOff(glowName)) glowName = "off";
        if (!List.of("rainbow", "random", "off").contains(glowName) && NamedTextColor.NAMES.value(glowName) == null) {
            problems.add(id + ".glow: '" + glowName + "' is not rainbow, random, off or a colour of Minecraft");
            glowName = "rainbow";
        }

        List<Material> candy = new ArrayList<>();
        for (String name : file.getStringList("candy")) {
            Material item = Material.matchMaterial(name);
            if (item == null || !item.isItem() || item.isAir()) problems.add(id + ".candy: there is no item called '" + name + "'");
            else candy.add(item);
        }

        String[] particles = file.getString("particles", "firework 3").trim().split("\\s+");
        String color = file.getString("llama-color", "random").toUpperCase(Locale.ROOT);
        Llama.Color llama = null;
        for (Llama.Color one : Llama.Color.values()) {
            if (one.name().equals(color)) llama = one;
        }
        if (llama == null && !color.equals("RANDOM")) problems.add(id + ".llama-color can be random, creamy, white, brown or gray, not '" + color.toLowerCase(Locale.ROOT) + "'");

        String carpet = file.getString("carpet", "rainbow").toLowerCase(Locale.ROOT);
        if (Read.isOff(carpet)) carpet = "none";
        if (!List.of("rainbow", "random", "none").contains(carpet) && carpetOf(carpet) == null) {
            problems.add(id + ".carpet: '" + carpet + "' is not rainbow, random, none or a colour such as light_blue");
            carpet = "rainbow";
        }
        return new Look(glowName, Read.particle(particles[0], id + ".particles", problems), count(particles), List.copyOf(candy),
                Math.clamp(file.getInt("fireworks", 6), 0, 50), llama, carpet, file.getBoolean("chest"), Read.sound(file.getString("hit-sound", "")));
    }

    private static int count(String[] particles) {
        return particles.length > 1 && particles[1].matches("\\d{1,3}") ? Math.clamp(Integer.parseInt(particles[1]), 1, 100) : 3;
    }

    /** Null if there is no such colour. */
    static @Nullable Material carpetOf(String color) {
        for (DyeColor dye : DyeColor.values()) {
            if (dye.name().equalsIgnoreCase(color)) return Material.matchMaterial(color + "_carpet");
        }
        return null;
    }

    private static Map<Trick, Trick.How> readTricks(String id, @Nullable ConfigurationSection file, List<String> problems) {
        Map<Trick, Trick.How> tricks = new EnumMap<>(Trick.class);
        if (file == null) return tricks;
        for (String name : file.getKeys(false)) {
            Trick trick = Trick.byName(name);
            if (trick == null) problems.add(id + ".tricks: there is no trick called '" + name + "'");
            else tricks.put(trick, trick.read(file, name));
        }
        return tricks;
    }

    private static Prizes readPrizes(String id, ConfigurationSection file, List<String> problems) {
        String path = id + ".rewards.";
        return new Prizes(Rewards.read(file.getList("rewards.hit", List.of()), path + "hit", problems),
                Rewards.read(file.getList("rewards.last-hit", List.of()), path + "last-hit", problems),
                Rewards.read(file.getList("rewards.everyone", List.of()), path + "everyone", problems),
                Settings.readNumbered(file.getConfigurationSection("rewards.top"), path + "top", problems),
                Rewards.read(file.getList("rewards.once", List.of()), path + "once", problems),
                Math.max(0, file.getInt("min-hits", 1)));
    }
}
