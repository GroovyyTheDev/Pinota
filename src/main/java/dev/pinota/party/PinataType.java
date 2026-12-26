package dev.pinota.party;

import dev.pinota.Read;
import dev.pinota.Reader;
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

    /**
     * @param known all settings that there are
     * @return null if it cannot be used at all
     */
    public static @Nullable PinataType read(String id, Reader file, @Nullable ConfigurationSection known) {
        file.onlyKnows(known);
        if (file.value("mob") == null) file.problem("mob", "it is missing, so this one is a llama");
        String mobName = file.text("mob", "llama").toLowerCase(Locale.ROOT);
        NamespacedKey key = NamespacedKey.fromString(mobName);
        EntityType mob = key == null ? null : Registry.ENTITY_TYPE.get(key);
        if (mob == null || mob.getEntityClass() == null || !Mob.class.isAssignableFrom(mob.getEntityClass()) || !mob.isSpawnable()) {
            file.problem("mob", "'" + mobName + "' is not a mob that can be a pinata");
            return null;
        }
        return new PinataType(id, mob, file.text("name", "<b>" + id), file.number("size", 1, 0.1, 16), file.number("weight", 1, 0, 1e9),
                new Hits(file.whole("hits", 20, 1), file.whole("hits-per-player", 0, 0), file.whole("max-hits", 0, 0)),
                file.whole("seconds", 300, 0),
                new Movement(file.number("speed", 1.4, 0, 5), file.number("range", 20, 1, 100), file.number("shy", 8, 0, 64), file.whole("move-every", 15, 5, 1200)),
                readLook(file), Hologram.read(file, known == null ? null : known.getConfigurationSection("hologram")), Trick.readAll(file), readPrizes(file));
    }

    private static Look readLook(Reader file) {
        String glow = file.text("glow", "rainbow").toLowerCase(Locale.ROOT);
        if (Read.isOff(glow)) glow = "off";
        else if (NamedTextColor.NAMES.value(glow) == null) glow = file.choice("glow", "rainbow", List.of("rainbow", "random", "off", "or a colour of Minecraft"));

        String carpet = file.text("carpet", "rainbow").toLowerCase(Locale.ROOT);
        if (Read.isOff(carpet)) carpet = "none";
        else if (carpetOf(carpet) == null) carpet = file.choice("carpet", "rainbow", List.of("rainbow", "random", "none", "or a colour such as light_blue"));

        String color = file.text("llama-color", "random");
        Llama.Color llama = color.equalsIgnoreCase("random") ? null : file.choice("llama-color", Llama.Color.CREAMY);

        String[] particles = file.text("particles", "firework 3").split("\\s+");
        int count = particles.length > 1 && particles[1].matches("\\d{1,3}") ? Math.clamp(Integer.parseInt(particles[1]), 1, 100) : 3;
        return new Look(glow, file.particle("particles", particles[0]), count, file.items("candy"), file.whole("fireworks", 6, 0, 50),
                llama, carpet, file.flag("chest", false), Read.sound(file.sound("hit-sound", "")));
    }

    /** Null if there is no such colour. */
    static @Nullable Material carpetOf(String color) {
        for (DyeColor dye : DyeColor.values()) {
            if (dye.name().equalsIgnoreCase(color)) return Material.matchMaterial(color + "_carpet");
        }
        return null;
    }

    private static Prizes readPrizes(Reader file) {
        Reader rewards = file.below("rewards");
        if (rewards != null) rewards.onlyKnows(List.of("hit", "last-hit", "everyone", "top", "once"));
        else if (file.value("rewards") != null) file.problem("rewards", "it needs hit, last-hit, everyone, top or once below it");
        return new Prizes(Rewards.read(file, "rewards.hit"), Rewards.read(file, "rewards.last-hit"), Rewards.read(file, "rewards.everyone"),
                Rewards.readNumbered(file, "rewards.top"), Rewards.read(file, "rewards.once"), file.whole("min-hits", 1, 0));
    }
}
