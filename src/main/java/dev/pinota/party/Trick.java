package dev.pinota.party;

import dev.pinota.Reader;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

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

    private static @Nullable Trick byName(String name) {
        for (Trick trick : values()) {
            if (trick.key().equalsIgnoreCase(name)) return trick;
        }
        return null;
    }

    String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    static Map<Trick, How> readAll(Reader pinata) {
        Map<Trick, How> tricks = new EnumMap<>(Trick.class);
        Reader file = pinata.below("tricks");
        if (file == null) return tricks;
        for (String name : file.keys()) {
            Trick trick = byName(name);
            if (trick == null) file.problem(name, "there is no such trick. There are " + String.join(", ", Stream.of(values()).map(Trick::key).toList()));
            else tricks.put(trick, trick.read(file, name));
        }
        return tricks;
    }

    /** Either just the chance, or a section with more. */
    private How read(Reader tricks, String name) {
        Reader file = tricks.below(name);
        if (file == null) return new How(tricks.number(name, 0, 0, 100), standard.radius, standard.strength, standard.seconds, standard.sound);
        file.onlyKnows(List.of("chance", "radius", "strength", "seconds", "sound"));
        return new How(file.number("chance", 10, 0, 100), file.number("radius", standard.radius, 0, 100),
                file.number("strength", standard.strength, 0, 10), file.number("seconds", standard.seconds, 0, 600),
                file.sound("sound", standard.sound));
    }
}
