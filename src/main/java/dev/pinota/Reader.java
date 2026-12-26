package dev.pinota;

import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Reads the settings of one section. Each that makes no sense gets a line for the console and its standard value. */
public final class Reader {

    private final ConfigurationSection section;
    private final String where;
    private final List<String> problems;

    /** @param where what comes before the name of a setting in the console, such as "pinatas.yml: frog." */
    public Reader(ConfigurationSection section, String where, List<String> problems) {
        this.section = section;
        this.where = where;
        this.problems = problems;
    }

    public void problem(String key, String what) {
        problems.add(where + key + ": " + what);
    }

    /** The settings below a key, or null if there are none. */
    public @Nullable Reader below(String key) {
        ConfigurationSection below = section.getConfigurationSection(key);
        return below == null ? null : new Reader(below, where + key + ".", problems);
    }

    public Collection<String> keys() {
        return section.getKeys(false);
    }

    public @Nullable Object value(String key) {
        return section.get(key);
    }

    /** Names every setting that is not there in the file that comes with the plugin, which is what a typo looks like. */
    public void onlyKnows(@Nullable ConfigurationSection known) {
        if (known != null) onlyKnows(known.getKeys(false));
    }

    public void onlyKnows(Collection<String> known) {
        for (String key : keys()) {
            if (!known.contains(key)) problem(key, "there is no such setting. There are " + String.join(", ", known));
        }
    }

    public double number(String key, double standard, double least, double most) {
        Object value = section.get(key);
        if (value == null) return standard;
        double number;
        try {
            number = value instanceof Number n ? n.doubleValue() : Double.parseDouble(value.toString().replace("%", "").trim());
        } catch (NumberFormatException e) {
            problem(key, "'" + value + "' is not a number, so it is " + plain(standard));
            return standard;
        }
        if (number >= least && number <= most) return number;
        double used = number > most ? most : least;
        problem(key, plain(number) + (number > most ? " is more than " + plain(most) : " is less than " + plain(least)) + ", so it is " + plain(used));
        return used;
    }

    public int whole(String key, int standard, int least, int most) {
        return (int) number(key, standard, least, most);
    }

    public int whole(String key, int standard, int least) {
        return whole(key, standard, least, Integer.MAX_VALUE);
    }

    /** For numbers where the least one turns something off, which nobody means with a wrong one. */
    public int wholeOrStandard(String key, int standard, int least) {
        if (!(section.get(key) instanceof Number written) || written.intValue() >= least) return whole(key, standard, least);
        problem(key, written + " is less than " + least + ", so it is " + standard);
        return standard;
    }

    /** 50 and not 50.0. */
    private static String plain(double number) {
        return number == Math.rint(number) ? String.valueOf((long) number) : String.valueOf(number);
    }

    public boolean flag(String key, boolean standard) {
        Object value = section.get(key);
        if (value == null || value instanceof Boolean) return section.getBoolean(key, standard);
        problem(key, "'" + value + "' is not true or false, so it is " + standard);
        return standard;
    }

    public String text(String key, String standard) {
        Object value = section.get(key);
        return value == null ? standard : value.toString().trim();
    }

    /** One value without a list around it is a list of one. */
    public List<?> list(String key) {
        Object value = section.get(key);
        if (value == null) return List.of();
        if (value instanceof ConfigurationSection map) return List.of(map.getValues(false));
        return value instanceof List<?> list ? list : List.of(value);
    }

    public List<String> texts(String key) {
        return list(key).stream().map(String::valueOf).toList();
    }

    public <T extends Enum<T>> T choice(String key, T standard) {
        String name = text(key, name(standard));
        T[] all = standard.getDeclaringClass().getEnumConstants();
        for (T one : all) {
            if (one.name().equalsIgnoreCase(name)) return one;
        }
        wrong(key, name, Stream.of(all).map(Reader::name).toList(), name(standard));
        return standard;
    }

    /** One of several names, in lower case. */
    public String choice(String key, String standard, Collection<String> names) {
        String name = text(key, standard).toLowerCase(Locale.ROOT);
        if (names.contains(name)) return name;
        wrong(key, name, names, standard);
        return standard;
    }

    private void wrong(String key, String written, Collection<String> names, String used) {
        problem(key, "it can be " + String.join(", ", names) + ", and not '" + written + "', so it is " + used);
    }

    private static String name(Enum<?> one) {
        return one.name().toLowerCase(Locale.ROOT);
    }

    public List<Material> items(String key) {
        List<Material> items = new ArrayList<>();
        for (String name : texts(key)) {
            Material item = item(key, name);
            if (item != null) items.add(item);
        }
        return items;
    }

    /** Null if there is no such item. */
    public @Nullable Material item(String key, String name) {
        Material item = Material.matchMaterial(name);
        if (item != null && item.isItem() && !item.isAir()) return item;
        problem(key, "there is no item called '" + name + "'");
        return null;
    }

    /** Null for none. */
    public @Nullable Particle particle(String key, String name) {
        if (Read.isOff(name)) return null;
        Particle particle = Read.particle(name);
        if (particle == null) problem(key, "'" + name + "' is not a particle that can be used here");
        return particle;
    }

    public String sound(String key, String standard) {
        String text = text(key, standard);
        String wrong = Read.wrongSound(text);
        if (wrong != null) problem(key, wrong);
        return text;
    }
}
