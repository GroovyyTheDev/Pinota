package dev.pinota;

import dev.pinota.party.PinataType;
import dev.pinota.party.Places;
import dev.pinota.reward.Reward;
import dev.pinota.votes.Voter;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.StringUtil;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** {@code /pinota}, for players and admins. */
final class PinotaCommand implements TabExecutor {

    static final List<String> VISIBILITY = List.of("hide", "show", "toggle", "status");

    private static final List<String> FOR_ALL = List.of("votes", "top", "visibility");
    private static final List<String> FOR_ADMINS = List.of("start", "stop", "place", "reward", "vote", "setvotes", "month", "waiting", "backup", "reload", "help");
    private static final List<String> REWARD_LISTS = List.of("hit", "last-hit", "everyone", "top.1", "top.2", "top.3");
    private static final List<String> CHANCES = List.of("100", "25", "5");
    private static final Set<String> FOR_PLAYERS = Set.of("go", "reward");

    private static final String[][] HELP = {
            {"/pinota", "what is going on, and how far the next party is"},
            {"/pinota votes [player], top", "who voted how often"},
            {"/pinota visibility [hide|show|toggle|status]", "hide other players during parties"},
            {"/pinota go", "teleport to the pinata"},
            {"/pinota start [pinata] [place]", "start a party"},
            {"/pinota stop", "end it, and those that are waiting"},
            {"/pinota place add <name> [radius]", "let pinatas appear where you stand"},
            {"/pinota place pos1, pos2, add <name> box|air", "or between two corners, on the ground or in the air too"},
            {"/pinota place list, remove <name>", "all places"},
            {"/pinota reward vote [chance]", "add the item in your hand to the rewards for votes"},
            {"/pinota reward <pinata> <list> [chance]", "or to those of a pinata"},
            {"/pinota vote <player> [count] [site]", "count a vote, for example as a test"},
            {"/pinota setvotes <count>", "set the votes for the next party"},
            {"/pinota month set|add <player> <count>", "change the votes of this month"},
            {"/pinota month reset <player|everyone>", "start the month again"},
            {"/pinota waiting <player> [clear]", "rewards that wait for someone who is away"},
            {"/pinota backup", "copy votes.db now"},
            {"/pinota reload", "read the files again"}};

    private final PinotaPlugin plugin;
    /** The corners an admin has set, for a place that is a box. */
    private final Map<UUID, Location[]> corners = new ConcurrentHashMap<>();

    PinotaCommand(PinotaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String @NotNull [] args) {
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (!sender.hasPermission(FOR_ADMINS.contains(what) ? "pinota.admin" : what.equals("go") ? "pinota.go" : "pinota.use")) {
            send(sender, "no-permission");
        } else if (FOR_PLAYERS.contains(what) && !(sender instanceof Player)) {
            send(sender, "players-only");
        } else {
            switch (what) {
                case "votes" -> votes(sender, args);
                case "top" -> top(sender);
                case "visibility" -> visibility(sender, args.length < 2 ? "toggle" : args[1]);
                case "go" -> go((Player) sender);
                case "start" -> start(sender, args);
                case "stop" -> global(() -> {
                    plugin.party().stop();
                    send(sender, "stopped");
                });
                case "place" -> place(sender, args);
                case "reward" -> reward((Player) sender, args);
                case "vote" -> vote(sender, args);
                case "setvotes" -> setVotes(sender, args);
                case "month" -> month(sender, args);
                case "waiting" -> waiting(sender, args);
                case "backup" -> plugin.votes().backUpNow(name -> send(sender, name == null ? "backup-failed" : "backup-made", "file", String.valueOf(name)));
                case "reload" -> {
                    if (plugin.reload()) send(sender, "reloaded", "count", plugin.settings().types().size());
                    else send(sender, "reload-failed");
                }
                case "help" -> help(sender);
                default -> info(sender);
            }
        }
        return true;
    }

    private void global(Runnable work) {
        Bukkit.getGlobalRegionScheduler().execute(plugin, work);
    }

    private void send(CommandSender to, String key, Object... values) {
        plugin.messages().send(to, key, values);
    }

    private void help(CommandSender sender) {
        line(sender, "Pinota", plugin.getPluginMeta().getVersion());
        for (String[] line : HELP) line(sender, line[0], line[1]);
    }

    private void line(CommandSender to, String name, String value) {
        to.sendMessage(Messages.parse("<gray><name>: <white><value>", "name", name, "value", value));
    }

    private void info(CommandSender sender) {
        Settings settings = plugin.settings();
        plugin.party().tell(sender);
        if (settings.goal > 0) send(sender, "info.progress", "votes", plugin.votes().counter(), "goal", settings.goal);
        ZonedDateTime next = plugin.party().next();
        if (next != null) send(sender, "info.next", "time", TimeText.until(next));
        if (sender instanceof Player) votes(sender, new String[0]);
        if (sender.hasPermission("pinota.admin")) line(sender, "/pinota help", "all commands");
    }

    private void votes(CommandSender sender, String[] args) {
        if (args.length < 2 && !(sender instanceof Player)) {
            send(sender, "players-only");
            return;
        }
        String name = args.length < 2 ? sender.getName() : args[1];
        Voter voter = plugin.votes().find(name);
        send(sender, "info.votes", "player", voter == null ? name : voter.name(), "month", voter == null ? 0 : voter.in(plugin.votes().month()),
                "total", voter == null ? 0 : voter.total());
    }

    private void top(CommandSender sender) {
        List<Voter> top = plugin.votes().top();
        send(sender, top.isEmpty() ? "info.top-empty" : "info.top");
        for (int i = 0; i < top.size(); i++) {
            plugin.messages().line(sender, "info.top-line", "rank", i + 1, "player", top.get(i).name(), "votes", top.get(i).in(plugin.votes().month()));
        }
    }

    /** Also {@code /pinatavisibility}. */
    boolean visibility(CommandSender sender, String what) {
        if (!sender.hasPermission("pinota.visibility")) {
            send(sender, "no-permission");
        } else if (!(sender instanceof Player player)) {
            send(sender, "players-only");
        } else if (!plugin.settings().mayHide) {
            send(sender, "visibility.disabled");
        } else {
            boolean hide = plugin.hidden().wants(player);
            switch (what.toLowerCase(Locale.ROOT)) {
                case "hide" -> hide = true;
                case "show" -> hide = false;
                case "status" -> {
                    send(sender, hide ? "visibility.is-hidden" : "visibility.is-shown");
                    return true;
                }
                default -> hide = !hide;
            }
            plugin.hidden().set(player, hide);
            send(sender, hide ? "visibility.hidden" : "visibility.shown");
        }
        return true;
    }

    private void go(Player player) {
        Location spot = plugin.party().spot();
        if (spot == null) send(player, "none-running");
        else player.teleportAsync(spot);
    }

    private void start(CommandSender sender, String[] args) {
        PinataType type = args.length < 2 || args[1].equalsIgnoreCase("random") ? null : plugin.settings().type(args[1]);
        if (type == null && args.length > 1 && !args[1].equalsIgnoreCase("random")) {
            send(sender, "no-pinata", "pinata", args[1]);
            return;
        }
        Places.Place place = args.length < 3 ? null : plugin.places().get(args[2]);
        if (place == null && args.length > 2) {
            send(sender, "no-place", "place", args[2]);
            return;
        }
        global(() -> {
            send(sender, plugin.party().isOn() ? "queued" : "started");
            plugin.party().startNow(type, place);
        });
    }

    private void place(CommandSender sender, String[] args) {
        String what = args.length < 2 ? "list" : args[1].toLowerCase(Locale.ROOT);
        if (what.equals("pos1") || what.equals("pos2")) {
            if (!(sender instanceof Player player)) {
                send(sender, "players-only");
                return;
            }
            corners.computeIfAbsent(player.getUniqueId(), id -> new Location[2])[what.equals("pos1") ? 0 : 1] = player.getLocation();
            send(sender, "corner-set", "corner", what);
        } else if (what.equals("list") || args.length < 3) {
            List<String> all = plugin.places().describe();
            send(sender, all.isEmpty() ? "no-places" : "places", "count", all.size());
            for (String place : all) plugin.messages().line(sender, "places-line", "place", place);
        } else if (what.equals("remove")) {
            boolean there = plugin.places().get(args[2]) != null;
            send(sender, !there ? "no-place" : plugin.places().remove(args[2]) ? "place-removed" : "write-failed", "place", args[2]);
        } else if (!(sender instanceof Player player)) {
            send(sender, "players-only");
        } else {
            add(player, args[2], args.length < 4 ? "5" : args[3].toLowerCase(Locale.ROOT));
        }
    }

    /** @param form a radius, "box" or "air" */
    private void add(Player player, String wanted, String form) {
        String name = wanted.replaceAll("[^\\p{L}\\p{N}_-]", "").toLowerCase(Locale.ROOT); // a dot would be a section in the file
        if (name.isEmpty()) {
            help(player);
            return;
        }
        Places.Place place;
        if (form.equals("box") || form.equals("air")) {
            Location[] set = corners.get(player.getUniqueId());
            if (set == null || set[0] == null || set[1] == null || !set[0].getWorld().equals(set[1].getWorld())) {
                send(player, "corners-missing");
                return;
            }
            Vector low = Vector.getMinimum(set[0].toVector(), set[1].toVector());
            Vector high = Vector.getMaximum(set[0].toVector(), set[1].toVector());
            place = new Places.Place(name, set[0].getWorld().getName(), low, 0, high, form.equals("air"));
        } else {
            place = new Places.Place(name, player.getWorld().getName(), player.getLocation().toVector(), Math.min(200, number(form, 5)), null, false);
        }
        send(player, plugin.places().add(place) ? "place-added" : "write-failed", "place", place.describe());
    }

    private static int number(String text, int otherwise) {
        try {
            return Math.max(0, Integer.parseInt(text));
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    /** Writes the item in the hand of a player into the file, just as they could do it themselves. */
    private void reward(Player player, String[] args) {
        boolean vote = args.length > 1 && args[1].equalsIgnoreCase("vote");
        PinataType type = args.length > 2 && !vote ? plugin.settings().type(args[1]) : null;
        String list = args.length > 2 && !vote ? args[2].toLowerCase(Locale.ROOT) : "";
        if (!vote && (type == null || !REWARD_LISTS.contains(list) && !list.matches("top\\.[1-9]\\d?"))) {
            if (args.length > 2 && type == null) send(player, "no-pinata", "pinata", args[1]);
            else help(player);
            return;
        }
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.isEmpty()) {
            send(player, "reward-hold");
            return;
        }
        double chance = chance(args.length > (vote ? 2 : 3) ? args[vote ? 2 : 3] : "100");
        String line = Reward.write(item, chance);
        String path = vote ? "votes.rewards" : type.id() + ".rewards." + list;
        if (!add(vote ? "config.yml" : "pinatas.yml", path, line)) {
            send(player, "write-failed");
            return;
        }
        plugin.reload();
        send(player, "reward-added", "reward", line, "list", path);
    }

    private static double chance(String text) {
        try {
            return Math.clamp(Double.parseDouble(text.replace("%", "")), 0.0001, 100);
        } catch (NumberFormatException e) {
            return 100;
        }
    }

    private boolean add(String name, String list, String line) {
        YamlConfiguration file = plugin.read(name);
        if (file == null) return false;
        Path path = plugin.getDataPath().resolve(name);
        try {
            String text = ListLines.add(Files.readString(path), list, line);
            if (text == null) { // the list is not there yet, or written in an unusual way
                List<Object> lines = new ArrayList<>(file.getList(list, List.of()));
                lines.add(line);
                file.set(list, lines);
                file.options().width(1000); // or long lines are broken into several
                text = file.saveToString();
            }
            Files.writeString(path, text);
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe(name + " could not be written: " + e.getMessage());
            return false;
        }
    }

    private void vote(CommandSender sender, String[] args) {
        if (args.length < 2) {
            help(sender);
            return;
        }
        int count = args.length < 3 ? 1 : Math.clamp(number(args[2], 1), 1, 1000);
        global(() -> {
            for (int i = 0; i < count; i++) plugin.votes().vote(args[1], args.length < 4 ? "test" : args[3], "");
        });
    }

    private void setVotes(CommandSender sender, String[] args) {
        int goal = plugin.settings().goal;
        if (args.length < 2) {
            help(sender);
            return;
        }
        global(() -> {
            plugin.votes().setCounter(Math.clamp(number(args[1], 0), 0, Math.max(0, goal - 1)));
            send(sender, "votes-set", "votes", plugin.votes().counter(), "goal", goal);
        });
    }

    private void month(CommandSender sender, String[] args) {
        String what = args.length < 3 ? "" : args[1].toLowerCase(Locale.ROOT);
        if (what.equals("reset") && args[2].equalsIgnoreCase("everyone")) {
            plugin.votes().resetMonth();
            send(sender, "month-reset");
            return;
        }
        Voter known = args.length < 3 ? null : plugin.votes().find(args[2]);
        if (args.length > 2 && known == null) {
            send(sender, "no-voter", "player", args[2]);
        } else if (known != null && (what.equals("reset") || args.length > 3 && (what.equals("set") || what.equals("add")))) {
            int count = args.length > 3 ? number(args[3], 0) : 0;
            Voter voter = plugin.votes().setMonthly(known.name(), votes -> what.equals("add") ? votes + count : what.equals("set") ? count : 0);
            send(sender, "month-set", "player", voter.name(), "votes", voter.in(plugin.votes().month()));
        } else {
            help(sender);
        }
    }

    private void waiting(CommandSender sender, String[] args) {
        Voter voter = args.length < 2 ? null : plugin.votes().find(args[1]);
        if (args.length < 2) {
            help(sender);
        } else if (voter == null) {
            send(sender, "no-voter", "player", args[1]);
        } else if (args.length > 2 && args[2].equalsIgnoreCase("clear")) {
            send(sender, "waiting-cleared", "player", voter.name(), "count", plugin.votes().clearWaiting(voter.name()).size());
        } else {
            send(sender, "waiting-votes", "player", voter.name(), "count", voter.waiting().size());
        }
    }

    static List<String> matching(String typed, List<String> options) {
        return StringUtil.copyPartialMatches(typed, options, new ArrayList<>());
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String @NotNull [] args) {
        boolean admin = sender.hasPermission("pinota.admin");
        String first = args[0].toLowerCase(Locale.ROOT);
        String second = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(FOR_ALL);
            if (sender.hasPermission("pinota.go")) options.add("go");
            if (admin) options.addAll(FOR_ADMINS);
            return matching(first, options);
        }
        if (first.equals("visibility") && args.length == 2) return matching(second, VISIBILITY);
        if (first.equals("votes") && args.length == 2) return null; // the names of all players
        if (!admin) return List.of();
        switch (first + args.length) {
            case "vote2", "waiting2", "month3" -> {
                return null;
            }
            case "start2" -> {
                options.addAll(plugin.settings().types());
                options.add("random");
            }
            case "start3" -> options.addAll(plugin.places().names());
            case "place2" -> options.addAll(List.of("add", "remove", "list", "pos1", "pos2"));
            case "place3" -> {
                if (second.equals("remove")) options.addAll(plugin.places().names());
            }
            case "place4" -> {
                if (second.equals("add")) options.addAll(List.of("0", "5", "20", "box", "air"));
            }
            case "reward2" -> {
                options.add("vote");
                options.addAll(plugin.settings().types());
            }
            case "reward3" -> options.addAll(second.equals("vote") ? CHANCES : REWARD_LISTS);
            case "reward4" -> {
                if (!second.equals("vote")) options.addAll(CHANCES);
            }
            case "month2" -> options.addAll(List.of("set", "add", "reset"));
            case "waiting3" -> options.add("clear");
            default -> {
            }
        }
        return matching(args[args.length - 1], options);
    }
}
