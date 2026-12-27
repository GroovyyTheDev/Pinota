package dev.pinota;

import dev.pinota.hooks.Placeholders;
import dev.pinota.menu.Menus;
import dev.pinota.party.Hidden;
import dev.pinota.party.Party;
import dev.pinota.party.PartyListener;
import dev.pinota.party.Pinata;
import dev.pinota.party.Places;
import dev.pinota.reward.Commands;
import dev.pinota.votes.Reminder;
import dev.pinota.votes.VotePlugin;
import dev.pinota.votes.Votes;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.Nullable;
import org.yaml.snakeyaml.error.MarkedYAMLException;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Pinota: pinata parties for votes, events and fun. This class starts the parts and hands them to each other. */
public class PinotaPlugin extends JavaPlugin {

    private static final Pattern TOP_LEVEL = Pattern.compile("^([\\w-]+)\\s*:");

    private NamespacedKey key;
    private volatile Settings settings;
    private volatile boolean held;
    private boolean hasVotePlugin;
    private List<String> problems = List.of();
    private Messages messages;
    private Places places;
    private Hidden hidden;
    private Commands commands;
    private Menus menus;
    private Votes votes;
    private Party party;

    @Override
    public void onEnable() {
        settings = null; // it can be enabled again after it was disabled
        held = false;
        party = null;
        key = new NamespacedKey(this, "pinata");
        messages = new Messages();
        places = new Places(this);
        hidden = new Hidden(this);
        commands = new Commands(this);
        menus = new Menus(this);
        if (!reload()) hold();
        try {
            Files.createDirectories(getDataPath());
            votes = new Votes(this);
        } catch (SQLException | IOException e) {
            getLogger().severe("Pinota is not starting. votes.db cannot be opened or written, and is left as it is: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        party = new Party(this, hidden);

        PinotaCommand command = new PinotaCommand(this);
        register("pinota", command);
        register("pinatavisibility", command.visibility());
        getServer().getPluginManager().registerEvents(new PartyListener(this), this);
        getServer().getPluginManager().registerEvents(menus, this);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) new Placeholders(this).register();
        hasVotePlugin = VotePlugin.listen(this, (name, site, stamp) -> {
            if (settings.listen) votes.vote(name, site, stamp);
        });
        if (!hasVotePlugin) {
            getLogger().info("There is no vote plugin such as NuVotifier, so parties start by schedule and with /pinota start.");
        }
        Pinata.removeOldTeams();
        hidden.readAll();
        party.begin();
        new Reminder(this).start();
        getServer().getAsyncScheduler().runAtFixedRate(this, task -> votes.backUpDaily(), 1, 60, TimeUnit.MINUTES);
        new Stats(this, () -> !held && settings.stats, this::uses).start();
    }

    /** For the statistics. */
    private List<String> uses() {
        List<String> uses = new ArrayList<>();
        Settings now = settings;
        if (hasVotePlugin) uses.add("votes");
        if (!now.schedule.entries().isEmpty()) uses.add("schedule");
        if (!places.names().isEmpty()) uses.add("places");
        if (!now.typeNames().equals(List.of("llama", "golden_pig"))) uses.add("own-pinatas");
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) uses.add("placeholderapi");
        return uses;
    }

    /** With a broken file nobody knows what to give, but votes come only once. They wait until the file can be read. */
    private void hold() {
        held = true;
        if (settings == null) settings = new Settings(bundled("config.yml"), bundled("pinatas.yml"), new ArrayList<>());
        getLogger().severe("There are no parties and no rewards until this is fixed. Votes are counted, and their rewards wait. "
                + "Fix the file and use /pinota reload.");
    }

    private void register(String name, TabExecutor executor) {
        PluginCommand command = Objects.requireNonNull(getCommand(name), "plugin.yml has no command " + name);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    @Override
    public void onDisable() {
        try {
            if (menus != null) menus.closeAll();
            if (party != null) party.end();
            if (commands != null) commands.runAll();
        } finally {
            if (votes != null) votes.close();
        }
    }

    /**
     * Reads the files. A party that is on already goes on as it was.
     *
     * @return false if one of them is not valid YAML. Nothing changes then, and {@link #problems} says where the mistake is.
     */
    public boolean reload() {
        boolean first = settings == null;
        List<String> broken = new ArrayList<>();
        YamlConfiguration config = read("config.yml", broken);
        YamlConfiguration pinatas = read("pinatas.yml", broken);
        YamlConfiguration texts = read("messages.yml", broken);
        YamlConfiguration spots = read("places.yml", broken);
        Map<String, YamlConfiguration> newMenus = readMenus(broken);
        broken.forEach(getLogger()::severe);
        // at the start, parties and rewards do not have to wait for texts and menus
        if (config == null || pinatas == null || spots == null || !first && !broken.isEmpty()) {
            problems = broken;
            return false;
        }

        List<String> found = new ArrayList<>(repeated("config.yml"));
        found.addAll(repeated("pinatas.yml"));
        settings = new Settings(config, pinatas, found);
        places.use(spots, found);
        if (texts != null) messages.use(texts, found);
        else getLogger().severe("Until messages.yml is fixed, all texts are those that come with Pinota.");
        menus.use(newMenus, found);
        // other plugins can still be about to load their worlds
        if (first) Bukkit.getGlobalRegionScheduler().runDelayed(this, task -> places.missing().forEach(getLogger()::warning), 100);
        else found.addAll(places.missing());
        problems = found;
        found.forEach(getLogger()::warning);
        if (!config.isSet("stats")) {
            getLogger().info("Pinota counts servers and players for its website. What it sends is in the README. To turn it off, add this to config.yml: stats: false");
        }

        if (party == null) return true;
        hidden.updateAll();
        boolean wasHeld = held;
        held = false;
        Bukkit.getGlobalRegionScheduler().execute(this, () -> {
            party.planNext();
            if (wasHeld) votes.startParties();
        });
        if (wasHeld) Bukkit.getOnlinePlayers().forEach(votes::payWaiting);
        return true;
    }

    /** Whether a file was broken from the start, so there are no settings to go by. */
    public boolean isHeld() {
        return held;
    }

    /** What the last reload found, one line for each mistake. */
    List<String> problems() {
        return problems;
    }

    private Map<String, YamlConfiguration> readMenus(List<String> broken) {
        Path folder = getDataPath().resolve("menus");
        // the one of the command is always there, and the other one is only an example
        if (!Files.exists(folder)) saveResource("menus/top.yml", false);
        Map<String, YamlConfiguration> menus = new TreeMap<>();
        Set<String> files = new TreeSet<>(Set.of(Menus.MAIN + ".yml"));
        String[] names = folder.toFile().list((where, name) -> name.endsWith(".yml"));
        if (names != null) files.addAll(List.of(names));
        for (String file : files) {
            YamlConfiguration menu = read("menus/" + file, broken);
            if (menu != null) menus.put(file.substring(0, file.length() - ".yml".length()).toLowerCase(Locale.ROOT), menu);
        }
        return menus;
    }

    static YamlConfiguration bundled(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(PinotaPlugin.class.getResourceAsStream("/" + name), name), StandardCharsets.UTF_8));
    }

    /** Null if it has a mistake, which the console names. */
    public @Nullable YamlConfiguration read(String name) {
        List<String> broken = new ArrayList<>();
        YamlConfiguration yaml = read(name, broken);
        broken.forEach(getLogger()::severe);
        return yaml;
    }

    /** @param broken gets a line that says what is wrong if the file is not valid YAML */
    private @Nullable YamlConfiguration read(String name, List<String> broken) {
        Path file = getDataPath().resolve(name);
        YamlConfiguration yaml = new YamlConfiguration();
        if (!Files.exists(file)) {
            if (getResource(name) == null) return yaml; // it is made when it is needed
            saveResource(name, false);
        }
        try {
            yaml.load(file.toFile());
            return yaml;
        } catch (IOException | InvalidConfigurationException e) {
            broken.add(name + " cannot be read: " + reason(e));
            return null;
        }
    }

    /** The parser says it in up to ten lines, with a part of the file. */
    private static String reason(Exception error) {
        if (error.getCause() instanceof MarkedYAMLException yaml && yaml.getProblemMark() != null) {
            return yaml.getProblem() + ". The mistake is in line " + (yaml.getProblemMark().getLine() + 1)
                    + " or just above, often a missing quote or wrong spaces";
        }
        return String.valueOf(error.getMessage());
    }

    /** All or nothing, so a full disk does not leave half a file. */
    public boolean write(String name, String text) {
        try {
            Path file = getDataPath().resolve(name);
            if (Files.exists(file)) file = file.toRealPath(); // it can be a link
            Path half = file.resolveSibling(name + ".tmp");
            Files.writeString(half, text);
            Files.move(half, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            getLogger().severe(name + " could not be written, and is as it was: " + e);
            return false;
        }
    }

    /** YAML says nothing about a section that is there twice. It takes the last one. */
    private List<String> repeated(String name) {
        try {
            // not Files.lines(), which stops at a letter that was not saved as UTF-8
            Stream<String> lines = new String(Files.readAllBytes(getDataPath().resolve(name)), StandardCharsets.UTF_8).lines();
            Set<String> seen = new HashSet<>();
            return lines.map(TOP_LEVEL::matcher).filter(Matcher::find).map(line -> line.group(1)).filter(section -> !seen.add(section)).distinct()
                    .map(section -> name + ": " + section + ": it is in the file more than once, and only the last one counts").toList();
        } catch (IOException e) {
            return List.of(); // it could be read a moment ago
        }
    }

    /** Marks everything in the world that belongs to a party. */
    public NamespacedKey key() {
        return key;
    }

    /** The settings in use. A reload replaces them, so take them once and use that for everything that belongs together. */
    public Settings settings() {
        return settings;
    }

    public Messages messages() {
        return messages;
    }

    public Places places() {
        return places;
    }

    public Hidden hidden() {
        return hidden;
    }

    public Commands commands() {
        return commands;
    }

    public Menus menus() {
        return menus;
    }

    public Votes votes() {
        return votes;
    }

    public Party party() {
        return party;
    }
}
