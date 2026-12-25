package dev.pinota;

import dev.pinota.hooks.Placeholders;
import dev.pinota.party.Hidden;
import dev.pinota.party.Party;
import dev.pinota.party.PartyListener;
import dev.pinota.party.Pinata;
import dev.pinota.party.Places;
import dev.pinota.votes.VotePlugin;
import dev.pinota.votes.Votes;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Pinota: pinata parties for votes, events and fun. This class starts the parts and hands them to each other. */
public class PinotaPlugin extends JavaPlugin {

    private NamespacedKey key;
    private volatile Settings settings;
    private Messages messages;
    private Places places;
    private Hidden hidden;
    private Votes votes;
    private Party party;

    @Override
    public void onEnable() {
        key = new NamespacedKey(this, "pinata");
        messages = new Messages(this);
        places = new Places(this);
        hidden = new Hidden(this);
        if (!reload()) {
            stop("Fix the file and restart the server.");
            return;
        }
        try {
            Files.createDirectories(getDataPath());
            votes = new Votes(this);
        } catch (SQLException | IOException e) {
            stop("votes.db cannot be opened, and is left as it is: " + e.getMessage());
            return;
        }
        party = new Party(this, hidden);

        PluginCommand command = getCommand("pinota");
        if (command == null) throw new IllegalStateException("plugin.yml has no command pinota");
        PinotaCommand executor = new PinotaCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        PluginCommand visibility = getCommand("pinatavisibility");
        if (visibility != null) {
            visibility.setExecutor((sender, same, label, args) -> executor.visibility(sender, args.length == 0 ? "toggle" : args[0]));
            visibility.setTabCompleter((sender, same, label, args) -> args.length == 1 ? PinotaCommand.matching(args[0], PinotaCommand.VISIBILITY) : List.of());
        }
        getServer().getPluginManager().registerEvents(new PartyListener(this), this);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) new Placeholders(this).register();
        if (!VotePlugin.listen(this, (name, site, stamp) -> {
            if (settings.listen) votes.vote(name, site, stamp);
        })) {
            getLogger().info("There is no vote plugin such as NuVotifier, so parties start by schedule and with /pinota start.");
        }
        Pinata.removeOldTeams();
        hidden.updateAll();
        party.begin();
        getServer().getAsyncScheduler().runAtFixedRate(this, task -> votes.backUpDaily(), 1, 60, TimeUnit.MINUTES);
    }

    private void stop(String why) {
        getLogger().severe("Pinota is not starting. " + why);
        getServer().getPluginManager().disablePlugin(this);
    }

    @Override
    public void onDisable() {
        try {
            if (party != null) party.end();
        } finally {
            if (votes != null) votes.close();
        }
    }

    /**
     * Reads the files. A party that is on already goes on as it was.
     *
     * @return false if one of them is not valid YAML. Nothing changes then, and the console says where the mistake is.
     */
    public boolean reload() {
        YamlConfiguration config = read("config.yml");
        YamlConfiguration pinatas = read("pinatas.yml");
        YamlConfiguration texts = read("messages.yml");
        YamlConfiguration spots = read("places.yml");
        if (config == null || pinatas == null || texts == null || spots == null) return false;

        List<String> problems = new ArrayList<>();
        settings = new Settings(config, pinatas, problems);
        places.use(spots, problems);
        problems.forEach(getLogger()::warning);
        messages.use(texts);
        if (party != null) {
            party.planNext();
            hidden.updateAll();
        }
        return true;
    }

    /** Null if it has a mistake. */
    @Nullable YamlConfiguration read(String name) {
        File file = new File(getDataFolder(), name);
        YamlConfiguration yaml = new YamlConfiguration();
        if (!file.exists()) {
            if (getResource(name) == null) return yaml; // it is made when it is needed
            saveResource(name, false);
        }
        try {
            yaml.load(file);
            return yaml;
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe(name + " cannot be read: " + e.getMessage());
            return null;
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

    public Votes votes() {
        return votes;
    }

    public Party party() {
        return party;
    }
}
