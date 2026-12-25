package dev.pinota;

import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/** Reads short texts of the files. */
public final class Read {

    private Read() {
    }

    public static boolean isOff(String text) {
        return text.isEmpty() || text.equalsIgnoreCase("none") || text.equalsIgnoreCase("off") || text.equals("false");
    }

    /** A sound such as {@code ui.button.click}, with a volume and a pitch behind it if they are not 1. Null for none. */
    public static @Nullable Sound sound(String text) {
        if (isOff(text)) return null;
        String[] parts = text.trim().split("\\s+");
        try {
            return Sound.sound(Key.key(parts[0].toLowerCase(Locale.ROOT)), Sound.Source.MASTER,
                    parts.length > 1 ? Float.parseFloat(parts[1]) : 1, parts.length > 2 ? Float.parseFloat(parts[2]) : 1);
        } catch (InvalidKeyException | NumberFormatException e) {
            return null; // a typo in a sound does not take anything else away
        }
    }

    /** Null for none. */
    public static @Nullable Particle particle(String text, String path, List<String> problems) {
        if (isOff(text)) return null;
        NamespacedKey key = NamespacedKey.fromString(text.toLowerCase(Locale.ROOT));
        Particle particle = key == null ? null : Registry.PARTICLE_TYPE.get(key);
        // some need a block or a colour as well
        if (particle != null && particle.getDataType() == Void.class) return particle;
        problems.add(path + ": '" + text + "' is not a particle that can be used here");
        return null;
    }
}
