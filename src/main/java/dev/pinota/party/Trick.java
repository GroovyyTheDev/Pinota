package dev.pinota.party;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** What a pinata may do after a hit. */
public enum Trick {
    TELEPORT(new How(0, 10, 1, 0, "entity.enderman.teleport 1 1.2")),
    KNOCKBACK(new How(0, 6, 1.1, 0, "entity.zombie.attack_wooden_door 0.6 1.4")),
    JUMP(new How(0, 0, 1.1, 0, "entity.arrow.shoot 1 0.7")),
    SHRINK(new How(0, 0, 1, 5, "entity.chicken.egg 1 1.2")),
    SPEED(new How(0, 12, 3, 4, "item.trident.riptide_1 0.7 1.3"));

    /**
     * The settings of a trick. Which of them mean something depends on the trick.
     *
     * @param chance in percent
     */
    public record How(double chance, double radius, double strength, double seconds, String sound) {
    }

    private final How standard;

    Trick(How standard) {
        this.standard = standard;
    }

    static @Nullable Trick byName(String name) {
        for (Trick trick : values()) {
            if (trick.key().equalsIgnoreCase(name)) return trick;
        }
        return null;
    }

    String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Either just the chance, or a section with more. */
    How read(ConfigurationSection tricks, String name) {
        ConfigurationSection file = tricks.getConfigurationSection(name);
        if (file == null) return new How(tricks.getDouble(name), standard.radius, standard.strength, standard.seconds, standard.sound);
        return new How(file.getDouble("chance", 10), Math.clamp(file.getDouble("radius", standard.radius), 0, 100),
                Math.clamp(file.getDouble("strength", standard.strength), 0, 10), Math.clamp(file.getDouble("seconds", standard.seconds), 0, 600),
                file.getString("sound", standard.sound));
    }
}
