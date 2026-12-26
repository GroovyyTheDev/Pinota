package dev.pinota;

import dev.pinota.party.Places;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** {@code /pinota place}. */
final class PlaceCommand {

    static final List<String> ACTIONS = List.of("add", "remove", "list", "pos1", "pos2");
    private static final int USUAL_RADIUS = 5;

    private final PinotaPlugin plugin;
    /** The corners an admin has set, for a place that is a box. */
    private final Map<UUID, Location[]> corners = new ConcurrentHashMap<>();

    PlaceCommand(PinotaPlugin plugin) {
        this.plugin = plugin;
    }

    private void send(CommandSender to, String key, Object... values) {
        plugin.messages().send(to, key, values);
    }

    /** @return false if it is not written in a way this knows */
    boolean run(CommandSender sender, String[] args) {
        String what = args.length < 2 ? "list" : args[1].toLowerCase(Locale.ROOT);
        String name = args.length < 3 ? "" : args[2];
        switch (what) {
            case "list" -> list(sender);
            case "pos1", "pos2" -> {
                if (sender instanceof Player player) setCorner(player, what);
                else send(sender, "players-only");
            }
            case "remove", "delete" -> {
                if (name.isEmpty()) return false;
                boolean there = plugin.places().get(name) != null;
                send(sender, !there ? "no-place" : plugin.places().remove(name) ? "place-removed" : "write-failed", "place", name);
            }
            case "add" -> {
                if (sender instanceof Player player) return add(player, name, args.length < 4 ? "" : args[3].toLowerCase(Locale.ROOT));
                send(sender, "players-only");
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private void list(CommandSender sender) {
        List<String> all = plugin.places().describe();
        send(sender, all.isEmpty() ? "no-places" : "places", "count", all.size());
        for (String place : all) plugin.messages().line(sender, "places-line", "place", place);
    }

    private void setCorner(Player player, String which) {
        corners.computeIfAbsent(player.getUniqueId(), id -> new Location[2])[which.equals("pos1") ? 0 : 1] = player.getLocation();
        send(player, "corner-set", "corner", which);
    }

    /** @param form a radius, "box", "air" or nothing */
    private boolean add(Player player, String wanted, String form) {
        String name = wanted.replaceAll("[^\\p{L}\\p{N}_-]", "").toLowerCase(Locale.ROOT); // a dot would be a section in the file
        if (name.isEmpty()) return false;
        Places.Place place;
        if (form.equals("box") || form.equals("air")) {
            Location[] set = corners.get(player.getUniqueId());
            if (set == null || set[0] == null || set[1] == null || !set[0].getWorld().equals(set[1].getWorld())) {
                send(player, "corners-missing");
                return true;
            }
            Vector low = Vector.getMinimum(set[0].toVector(), set[1].toVector());
            Vector high = Vector.getMaximum(set[0].toVector(), set[1].toVector());
            place = new Places.Place(name, set[0].getWorld().getName(), low, 0, high, form.equals("air"));
        } else {
            Integer radius = form.isEmpty() ? Integer.valueOf(USUAL_RADIUS) : PinotaCommand.number(form);
            if (radius == null) return false;
            place = new Places.Place(name, player.getWorld().getName(), player.getLocation().toVector(), Math.min(Places.MOST_RADIUS, radius), null, false);
        }
        send(player, plugin.places().add(place) ? "place-added" : "write-failed", "place", place.describe());
        return true;
    }
}
