package dev.pinota;

import dev.pinota.menu.Menus;
import dev.pinota.party.PinataType;
import dev.pinota.party.Places;
import dev.pinota.votes.Voter;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** {@code /pinota}, for players and admins. */
final class PinotaCommand implements TabExecutor {

    private static final List<String> VISIBILITY = List.of("hide", "show", "toggle", "status");

    private static final List<String> FOR_ALL = List.of("menu", "votes", "top", "links", "visibility");
    private static final List<String> FOR_ADMINS = List.of("start", "stop", "place", "reward", "vote", "setvotes", "month", "waiting", "backup", "reload", "help");
    /** Of the files, after a reload. More would fill the whole chat. */
    private static final int MOST_PROBLEMS = 8;
    /** Of /pinota top. The menu has more. */
    private static final int MOST_TOP = 10;
    /** Of one /pinota vote. */
    private static final int MOST_VOTES = 1000;
    private static final Set<String> FOR_PLAYERS = Set.of("menu", "go", "reward");

    private static final String[][] HELP = {
            {"/pinota", "what is going on, and how far the next party is"},
            {"/pinota menu", "votes and parties in a menu"},
            {"/pinota votes [player], top", "who voted how often"},
            {"/pinota links", "where to vote"},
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
    private final PlaceCommand places;
    private final RewardCommand rewards;

    PinotaCommand(PinotaPlugin plugin) {
        this.plugin = plugin;
        places = new PlaceCommand(plugin);
        rewards = new RewardCommand(plugin);
    }

    /** {@code /pinatavisibility}, which is the same as {@code /pinota visibility}. */
    TabExecutor visibility() {
        return new TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String @NotNull [] args) {
                return changeVisibility(sender, args.length == 0 ? "toggle" : args[0]);
            }

            @Override
            public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String @NotNull [] args) {
                return args.length == 1 ? matching(args[0], VISIBILITY) : List.of();
            }
        };
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String @NotNull [] args) {
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (!sender.hasPermission(FOR_ADMINS.contains(what) ? "pinota.admin" : what.equals("go") ? "pinota.go" : "pinota.use")) {
            send(sender, "no-permission");
        } else if (FOR_PLAYERS.contains(what) && !(sender instanceof Player)) {
            send(sender, "players-only");
        } else {
            boolean understood = run(sender, what, args);
            if (understood) return true;
            if (sender.hasPermission("pinota.admin")) help(sender);
            else info(sender);
        }
        return true;
    }

    /** @return false if it is not written in a way this knows */
    private boolean run(CommandSender sender, String what, String[] args) {
        switch (what) {
            case "votes" -> votes(sender, args);
            case "top" -> top(sender);
            case "menu" -> {
                if (!plugin.menus().open((Player) sender, Menus.MAIN)) send(sender, "no-menu");
            }
            case "links" -> {
                send(sender, plugin.settings().links.isEmpty() ? "no-links" : "vote.links");
                plugin.votes().sendLinks(sender);
            }
            case "visibility" -> {
                return changeVisibility(sender, args.length < 2 ? "toggle" : args[1]);
            }
            case "go" -> go((Player) sender);
            case "start" -> start(sender, args);
            case "stop" -> global(() -> send(sender, plugin.party().stop() ? "stopped" : "none-running"));
            case "place" -> {
                return places.run(sender, args);
            }
            case "reward" -> {
                return rewards.run((Player) sender, args);
            }
            case "vote" -> {
                return vote(sender, args);
            }
            case "setvotes" -> {
                return setVotes(sender, args);
            }
            case "month" -> {
                return month(sender, args);
            }
            case "waiting" -> {
                return waiting(sender, args);
            }
            case "backup" -> plugin.votes().backUpNow(name -> send(sender, name == null ? "backup-failed" : "backup-made", "file", String.valueOf(name)));
            case "reload" -> reload(sender);
            case "" -> info(sender);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void reload(CommandSender sender) {
        boolean worked = plugin.reload();
        List<String> problems = plugin.problems();
        if (worked) send(sender, "reloaded", "count", plugin.settings().typeNames().size());
        else send(sender, "reload-failed");
        if (worked && !problems.isEmpty()) send(sender, "reload-problems", "count", problems.size(), "problem", problems.getFirst());
        problems.stream().limit(MOST_PROBLEMS).forEach(problem -> plugin.messages().line(sender, "reload-problem", "problem", problem));
        if (problems.size() > MOST_PROBLEMS) plugin.messages().line(sender, "reload-more", "count", problems.size() - MOST_PROBLEMS);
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
        if (voter == null && args.length > 1) {
            send(sender, "no-voter", "player", name);
            return;
        }
        send(sender, "info.votes", "player", voter == null ? name : voter.name(), "month", voter == null ? 0 : voter.votesIn(plugin.votes().month()),
                "total", voter == null ? 0 : voter.total());
    }

    private void top(CommandSender sender) {
        List<Voter> top = plugin.votes().top();
        send(sender, top.isEmpty() ? "info.top-empty" : "info.top");
        for (int i = 0; i < Math.min(top.size(), MOST_TOP); i++) {
            plugin.messages().line(sender, "info.top-line", "rank", i + 1, "player", top.get(i).name(), "votes", top.get(i).votesIn(plugin.votes().month()));
        }
    }

    private boolean changeVisibility(CommandSender sender, String written) {
        String what = written.toLowerCase(Locale.ROOT);
        if (!sender.hasPermission("pinota.visibility")) {
            send(sender, "no-permission");
        } else if (!(sender instanceof Player player)) {
            send(sender, "players-only");
        } else if (!plugin.settings().mayHide) {
            send(sender, "visibility.disabled");
        } else if (!VISIBILITY.contains(what)) {
            return false;
        } else {
            boolean hidden = plugin.hidden().wants(player);
            if (what.equals("status")) {
                send(sender, hidden ? "visibility.is-hidden" : "visibility.is-shown");
                return true;
            }
            boolean hide = what.equals("hide") || what.equals("toggle") && !hidden;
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
        if (plugin.isHeld()) {
            send(sender, "reload-failed");
            return;
        }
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

    /** Null if it is not a whole number from 0. */
    static @Nullable Integer number(String text) {
        return text.matches("\\d{1,9}") ? Integer.valueOf(text) : null;
    }

    private boolean vote(CommandSender sender, String[] args) {
        Integer count = args.length < 3 ? Integer.valueOf(1) : number(args[2]);
        if (args.length < 2 || count == null) return false;
        global(() -> {
            for (int i = 0; i < Math.min(count, MOST_VOTES); i++) plugin.votes().vote(args[1], args.length < 4 ? "test" : args[3], "");
        });
        return true;
    }

    private boolean setVotes(CommandSender sender, String[] args) {
        int goal = plugin.settings().goal;
        Integer count = args.length < 2 ? null : number(args[1]);
        if (count == null) return false;
        global(() -> {
            plugin.votes().setCounter(Math.clamp(count, 0, Math.max(0, goal - 1)));
            send(sender, "votes-set", "votes", plugin.votes().counter(), "goal", goal);
        });
        return true;
    }

    /** {@code month reset <player|everyone>} or {@code month set|add <player> <count>} */
    private boolean month(CommandSender sender, String[] args) {
        if (args.length < 3) return false;
        String what = args[1].toLowerCase(Locale.ROOT);
        Integer count = what.equals("reset") ? Integer.valueOf(0) : args.length < 4 ? null : number(args[3]);
        if (count == null || !List.of("set", "add", "reset").contains(what)) return false;
        if (what.equals("reset") && args[2].equalsIgnoreCase("everyone")) {
            plugin.votes().resetMonth();
            send(sender, "month-reset");
            return true;
        }
        Voter known = plugin.votes().find(args[2]);
        if (known == null) {
            send(sender, "no-voter", "player", args[2]);
            return true;
        }
        Voter voter = plugin.votes().setMonthly(known.name(), votes -> what.equals("add") ? votes + count : count);
        send(sender, "month-set", "player", voter.name(), "votes", voter.votesIn(plugin.votes().month()));
        return true;
    }

    private boolean waiting(CommandSender sender, String[] args) {
        if (args.length < 2) return false;
        Voter voter = plugin.votes().find(args[1]);
        if (voter == null) {
            send(sender, "no-voter", "player", args[1]);
        } else if (args.length > 2 && args[2].equalsIgnoreCase("clear")) {
            send(sender, "waiting-cleared", "player", voter.name(), "count", plugin.votes().clearWaiting(voter.name()));
        } else {
            send(sender, "waiting-votes", "player", voter.name(), "count", voter.waiting().size());
        }
        return true;
    }

    private static List<String> matching(String typed, List<String> options) {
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
                options.addAll(plugin.settings().typeNames());
                options.add("random");
            }
            case "start3" -> options.addAll(plugin.places().names());
            case "place2" -> options.addAll(PlaceCommand.ACTIONS);
            case "place3" -> {
                if (second.equals("remove")) options.addAll(plugin.places().names());
            }
            case "place4" -> {
                if (second.equals("add")) options.addAll(List.of("0", "5", "20", "box", "air"));
            }
            case "reward2" -> {
                options.add("vote");
                options.addAll(plugin.settings().typeNames());
            }
            case "reward3" -> options.addAll(second.equals("vote") ? RewardCommand.CHANCES : RewardCommand.LISTS);
            case "reward4" -> {
                if (!second.equals("vote")) options.addAll(RewardCommand.CHANCES);
            }
            case "month2" -> options.addAll(List.of("set", "add", "reset"));
            case "waiting3" -> options.add("clear");
            default -> {
            }
        }
        return matching(args[args.length - 1], options);
    }
}
