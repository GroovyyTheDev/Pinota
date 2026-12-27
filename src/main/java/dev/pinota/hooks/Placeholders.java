package dev.pinota.hooks;

import dev.pinota.Facts;
import dev.pinota.PinotaPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** PlaceholderAPI values. The documentation has a table of them. */
public final class Placeholders extends PlaceholderExpansion {

    private final PinotaPlugin plugin;

    public Placeholders(PinotaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "pinota";
    }

    @Override
    public @NotNull String getAuthor() {
        return "Groovified";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    /** So it goes away together with this plugin. */
    @Override
    public @NotNull String getRequiredPlugin() {
        return plugin.getName();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(@Nullable OfflinePlayer player, @NotNull String request) {
        return Facts.of(plugin, player, request);
    }
}
