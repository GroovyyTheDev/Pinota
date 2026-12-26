package dev.pinota;

import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** Turns short texts of the files into what they mean. */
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
            return null; // it was named when the file was read
        }
    }

    /** What is wrong with a sound, or null. Those of a resource pack are not known here. */
    static @Nullable String wrongSound(String text) {
        if (isOff(text)) return null;
        Sound sound = sound(text);
        if (sound == null) return "'" + text + "' is not a sound with a volume and a pitch, such as ui.button.click 1 1.2";
        NamespacedKey key = new NamespacedKey(sound.name().namespace(), sound.name().value());
        return key.getNamespace().equals(NamespacedKey.MINECRAFT) && Registry.SOUNDS.get(key) == null ? "Minecraft has no sound '" + key.getKey() + "'" : null;
    }

    /** Null if there is none that can be used without a block or a colour. */
    static @Nullable Particle particle(String text) {
        NamespacedKey key = NamespacedKey.fromString(text.toLowerCase(Locale.ROOT));
        Particle particle = key == null ? null : Registry.PARTICLE_TYPE.get(key);
        return particle != null && particle.getDataType() == Void.class ? particle : null;
    }
}
