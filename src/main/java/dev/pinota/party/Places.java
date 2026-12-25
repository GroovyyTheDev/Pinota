package dev.pinota.party;

import dev.pinota.PinotaPlugin;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;

/** Where pinatas appear, in places.yml. */
public final class Places {

    /**
     * Somewhere for pinatas: a spot with a radius around it, or a box between two corners.
     *
     * @param at    the spot, or one corner
     * @param to    the other corner, or null if it is a spot
     * @param inAir whether they can appear at every height of a box, and not only on the ground
     */
    public record Place(String name, String world, Vector at, int radius, @Nullable Vector to, boolean inAir) {

        @Nullable Location middle() {
            World found = Bukkit.getWorld(world);
            return found == null ? null : (to == null ? at : at.getMidpoint(to)).toLocation(found);
        }

        /** Null if its world is not there. */
        @Nullable Location random() {
            Location middle = middle();
            ThreadLocalRandom random = ThreadLocalRandom.current();
            if (middle == null) return null;
            if (to != null) {
                return middle.add((random.nextDouble() - 0.5) * Math.abs(to.getX() - at.getX()),
                        inAir ? (random.nextDouble() - 0.5) * Math.abs(to.getY() - at.getY()) : 0, (random.nextDouble() - 0.5) * Math.abs(to.getZ() - at.getZ()));
            }
            double angle = random.nextDouble(Math.PI * 2);
            double distance = Math.sqrt(random.nextDouble()) * radius;
            return middle.add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
        }

        /** For lists, such as "arena (5 blocks around 10 64 -20 in world)". */
        public String describe() {
            String spot = at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ();
            return name + " (" + (to != null ? spot + " to " + to.getBlockX() + " " + to.getBlockY() + " " + to.getBlockZ() + (inAir ? ", in the air too" : "")
                    : radius == 0 ? spot : radius + " blocks around " + spot) + " in " + world + ")";
        }
    }

    private static final int SPAWN_RADIUS = 10;
    /** How far up and down to look for ground before it is the highest block. */
    private static final int HEIGHT = 12;

    private final PinotaPlugin plugin;
    private volatile Map<String, Place> places = Map.of();

    public Places(PinotaPlugin plugin) {
        this.plugin = plugin;
    }

    public void use(YamlConfiguration file, List<String> problems) {
        Map<String, Place> read = new TreeMap<>();
        for (String name : file.getKeys(false)) {
            ConfigurationSection place = file.getConfigurationSection(name);
            Vector at = place == null ? null : vector(place, "at");
            if (place == null || at == null || place.getString("world") == null) {
                problems.add("places.yml: " + name + " needs a world, and at with x, y and z such as \"10 64 -20\"");
                continue;
            }
            String id = name.toLowerCase(Locale.ROOT);
            read.put(id, new Place(id, place.getString("world", ""), at, Math.clamp(place.getInt("radius"), 0, 200), vector(place, "to"), place.getBoolean("in-air")));
        }
        places = read;
    }

    private static @Nullable Vector vector(ConfigurationSection place, String key) {
        String[] parts = place.getString(key, "").trim().split("[\\s,]+");
        try {
            return parts.length != 3 ? null : new Vector(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]), Double.parseDouble(parts[2]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String text(Vector spot) {
        return Math.round(spot.getX() * 10) / 10.0 + " " + Math.round(spot.getY() * 10) / 10.0 + " " + Math.round(spot.getZ() * 10) / 10.0;
    }

    public @Nullable Place get(String name) {
        return places.get(name.toLowerCase(Locale.ROOT));
    }

    public List<String> names() {
        return List.copyOf(places.keySet());
    }

    public List<String> describe() {
        return places.values().stream().map(Place::describe).toList();
    }

    /** @return false if places.yml could not be written */
    public synchronized boolean add(Place place) {
        Map<String, Place> changed = new TreeMap<>(places);
        changed.put(place.name, place);
        return save(changed);
    }

    /** @return false if places.yml could not be written */
    public synchronized boolean remove(String name) {
        Map<String, Place> changed = new TreeMap<>(places);
        changed.remove(name.toLowerCase(Locale.ROOT));
        return save(changed);
    }

    private boolean save(Map<String, Place> changed) {
        YamlConfiguration file = new YamlConfiguration();
        file.options().setHeader(List.of("Where pinatas appear. /pinota place add <name> writes this, and it can be changed by hand too."));
        changed.forEach((id, place) -> {
            file.set(id + ".world", place.world);
            file.set(id + ".at", text(place.at));
            if (place.to == null) {
                file.set(id + ".radius", place.radius);
            } else {
                file.set(id + ".to", text(place.to));
                file.set(id + ".in-air", place.inAir);
            }
        });
        try {
            file.save(plugin.getDataPath().resolve("places.yml").toFile());
        } catch (IOException e) {
            plugin.getLogger().severe("places.yml could not be written: " + e.getMessage());
            return false;
        }
        places = changed;
        return true;
    }

    /** A random one of those the settings name, in a world that is there. Without any it is where the first world spawns. */
    Place any() {
        List<String> wanted = plugin.settings().places;
        List<Place> usable = new ArrayList<>(places.values());
        usable.removeIf(place -> place.middle() == null || !wanted.isEmpty() && !wanted.contains(place.name));
        if (!usable.isEmpty()) return usable.get(ThreadLocalRandom.current().nextInt(usable.size()));
        if (!places.isEmpty()) plugin.getLogger().warning("None of the places can be used, so the pinata appears where the world spawns.");
        Location spawn = Bukkit.getWorlds().getFirst().getSpawnLocation();
        return new Place("spawn", spawn.getWorld().getName(), spawn.toVector(), SPAWN_RADIUS, null, false);
    }

    /**
     * A spot to stand on, as close as possible to the height of a location, so places in caves and halls work too.
     * Only for the thread that owns the location. Null if there is none.
     */
    static @Nullable Location ground(Location near) {
        World world = near.getWorld();
        int x = near.getBlockX();
        int z = near.getBlockZ();
        for (int away = 0; away <= HEIGHT; away++) {
            if (isSafe(world, x, near.getBlockY() - away, z)) return new Location(world, x + 0.5, near.getBlockY() - away, z + 0.5);
            if (isSafe(world, x, near.getBlockY() + away, z)) return new Location(world, x + 0.5, near.getBlockY() + away, z + 0.5);
        }
        int top = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
        return isSafe(world, x, top, z) ? new Location(world, x + 0.5, top, z + 0.5) : null;
    }

    private static boolean isSafe(World world, int x, int y, int z) {
        if (y <= world.getMinHeight() || y + 1 >= world.getMaxHeight()) return false;
        Block floor = world.getBlockAt(x, y - 1, z);
        return floor.isSolid() && floor.getType() != Material.MAGMA_BLOCK && floor.getType() != Material.CACTUS
                && isFree(floor.getRelative(0, 1, 0)) && isFree(floor.getRelative(0, 2, 0));
    }

    static boolean isFree(Block block) {
        return block.isPassable() && !block.isLiquid() && block.getType() != Material.FIRE;
    }
}
