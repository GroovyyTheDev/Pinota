package dev.pinota;

import dev.pinota.party.PinataType;
import dev.pinota.party.Schedule;
import dev.pinota.reward.Rewards;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.Nullable;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** The settings of config.yml together with the pinatas of pinatas.yml. A reload makes a new one. */
public final class Settings {

    public enum Bar {EVERYONE, WORLD, OFF}

    public final int goal;
    public final Schedule schedule;
    public final ZoneId timeZone;
    public final int minPlayers;
    public final int countdown;
    public final int pinatas;
    /** The names of the places that random parties use, or none for all. */
    public final List<String> places;
    /** Whether only those in the world of a party hear about it. */
    public final boolean onlyWorld;
    public final Bar bar;
    /** Null for a rainbow. */
    public final @Nullable BossBar.Color barColor;
    public final BossBar.Overlay barStyle;
    /** Ticks between two steps of everything that changes its colours. 0 for never. */
    public final int animation;
    public final boolean mayHide;
    /** The only world where players can be hidden, or empty for all. */
    public final String hideOnlyIn;
    public final double hitCooldown;
    public final Set<Material> hitItems;
    public final double votedWithin;
    public final boolean listen;
    public final boolean keepOffline;
    public final int maxWaiting;
    public final int sayAfter;
    public final int backups;
    public final @Nullable Particle voteParticles;
    public final Rewards voteRewards;
    public final Map<Integer, Rewards> milestones;
    private final Map<String, PinataType> types = new LinkedHashMap<>();

    /** @param problems gets a line for everything that is wrong */
    Settings(YamlConfiguration file, YamlConfiguration pinataFile, List<String> problems) {
        goal = atLeast(0, file, "party.votes", 20, problems);
        minPlayers = atLeast(0, file, "party.min-players", 1, problems);
        countdown = atLeast(0, file, "party.countdown", 10, problems);
        pinatas = atLeast(1, file, "party.pinatas", 1, problems);
        timeZone = readZone(file.getString("party.time-zone", "auto"), problems);
        schedule = Schedule.read(file.getStringList("party.schedule"), problems);
        places = file.getStringList("party.places").stream().map(name -> name.toLowerCase(Locale.ROOT)).toList();
        String announce = file.getString("party.announce", "everyone").toLowerCase(Locale.ROOT);
        onlyWorld = announce.equals("world");
        if (!onlyWorld && !announce.equals("everyone")) problems.add("party.announce can be everyone or world, not '" + announce + "'");
        bar = readBar(file, problems);
        String color = file.getString("party.bar-color", "rainbow").toLowerCase(Locale.ROOT);
        barColor = BossBar.Color.NAMES.value(color);
        if (barColor == null && !color.equals("rainbow")) problems.add("party.bar-color can be rainbow, " + String.join(", ", BossBar.Color.NAMES.keys()) + ", not '" + color + "'");
        BossBar.Overlay style = BossBar.Overlay.NAMES.value(file.getString("party.bar-style", "notched_20").toLowerCase(Locale.ROOT));
        if (style == null) problems.add("party.bar-style can be " + String.join(", ", BossBar.Overlay.NAMES.keys()));
        barStyle = style == null ? BossBar.Overlay.NOTCHED_20 : style;
        animation = atLeast(0, file, "party.animation", 10, problems);
        mayHide = file.getBoolean("visibility.enabled", true);
        hideOnlyIn = file.getString("visibility.world", "");
        hitCooldown = Math.max(0, file.getDouble("hit.cooldown", 0.5));
        votedWithin = Math.max(0, file.getDouble("hit.voted-within"));
        hitItems = EnumSet.noneOf(Material.class);
        for (String name : file.getStringList("hit.items")) {
            Material item = Material.matchMaterial(name);
            if (item == null) problems.add("hit.items: there is no item called '" + name + "'");
            else hitItems.add(item);
        }
        listen = file.getBoolean("votes.listen", true);
        keepOffline = file.getBoolean("votes.offline", true);
        maxWaiting = atLeast(0, file, "votes.max-waiting", 0, problems);
        sayAfter = atLeast(0, file, "votes.say-after", 2, problems);
        backups = atLeast(0, file, "votes.backups", 7, problems);
        voteParticles = Read.particle(file.getString("votes.particles", "happy_villager"), "votes.particles", problems);
        voteRewards = Rewards.read(file.getList("votes.rewards", List.of()), "votes.rewards", problems);
        milestones = readNumbered(file.getConfigurationSection("votes.milestones"), "votes.milestones", problems);

        for (String id : pinataFile.getKeys(false)) {
            ConfigurationSection section = pinataFile.getConfigurationSection(id);
            PinataType type = section == null ? null : PinataType.read(id.toLowerCase(Locale.ROOT), section, problems);
            if (section == null) problems.add(id + ": there is nothing in it. It needs at least a mob");
            if (type != null) types.put(type.id(), type);
        }
        if (types.isEmpty()) problems.add("there is no pinata in pinatas.yml, so no party can start");
    }

    private static int atLeast(int least, YamlConfiguration file, String path, int standard, List<String> problems) {
        int value = file.getInt(path, standard);
        if (file.isSet(path) && !file.isInt(path) || value < least) {
            problems.add(path + " has to be a whole number from " + least + ", so it is " + standard + " for now");
            return standard;
        }
        return value;
    }

    private static ZoneId readZone(String name, List<String> problems) {
        try {
            return name.equalsIgnoreCase("auto") ? ZoneId.systemDefault() : ZoneId.of(name);
        } catch (DateTimeException e) {
            problems.add("party.time-zone: '" + name + "' is not a time zone. One is Europe/Berlin");
            return ZoneId.systemDefault();
        }
    }

    private static Bar readBar(YamlConfiguration file, List<String> problems) {
        String name = file.getString("party.bar", "everyone");
        if (name.equals("false")) return Bar.OFF; // a bare off in YAML
        try {
            return Bar.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add("party.bar can be everyone, world or off, not '" + name + "'");
            return Bar.EVERYONE;
        }
    }

    /** Rewards under numbers, such as those of milestones and places in a ranking. */
    public static Map<Integer, Rewards> readNumbered(@Nullable ConfigurationSection section, String path, List<String> problems) {
        Map<Integer, Rewards> read = new HashMap<>();
        if (section == null) return read;
        for (String key : section.getKeys(false)) {
            try {
                read.put(Integer.parseInt(key), Rewards.read(section.getList(key, List.of()), path + "." + key, problems));
            } catch (NumberFormatException e) {
                problems.add(path + ": '" + key + "' is not a number");
            }
        }
        return read;
    }

    public @Nullable PinataType type(String id) {
        return types.get(id.toLowerCase(Locale.ROOT));
    }

    public List<String> types() {
        return new ArrayList<>(types.keySet());
    }

    /** One of all pinatas, or null if there is none. */
    public @Nullable PinataType anyType() {
        double sum = types.values().stream().mapToDouble(PinataType::weight).sum();
        double at = sum <= 0 ? 0 : ThreadLocalRandom.current().nextDouble(sum);
        for (PinataType type : types.values()) {
            at -= type.weight();
            if (at < 0) return type;
        }
        return types.isEmpty() ? null : types.values().iterator().next();
    }
}
