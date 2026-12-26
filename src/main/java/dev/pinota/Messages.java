package dev.pinota;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The texts in messages.yml. One is a line for the chat, or a section with any of chat, title, subtitle, actionbar and
 * sound. Placeholders are written as {@code <player>}.
 */
public final class Messages {

    private static final Title.Times TIMES = Title.Times.times(Duration.ZERO, Duration.ofMillis(2500), Duration.ofMillis(500));

    private static final List<String> PARTS = List.of("chat", "title", "subtitle", "actionbar", "sound");

    private final YamlConfiguration bundled;
    private volatile YamlConfiguration file;

    Messages() {
        bundled = PinotaPlugin.bundled("messages.yml");
        file = bundled;
    }

    /** Texts that are not in the file, because it is from an older version, come from the bundled one. */
    void use(YamlConfiguration messages, List<String> problems) {
        for (String key : messages.getKeys(true)) {
            int dot = key.lastIndexOf('.');
            String parent = key.substring(0, Math.max(0, dot));
            String name = key.substring(dot + 1);
            boolean known = bundled.isSet(key) || bundled.isSet(parent) && PARTS.contains(name);
            // below something unknown everything is unknown, and one line is enough
            if (!known && (parent.isEmpty() || bundled.isSet(parent))) problems.add("messages.yml: " + key + ": there is no such text");
            String wrong = known && name.equals("sound") ? Read.wrongSound(messages.getString(key, "")) : null;
            if (wrong != null) problems.add("messages.yml: " + key + ": " + wrong);
        }
        messages.setDefaults(bundled);
        file = messages;
    }

    /** The one-argument getString falls back to the bundled file, the two-argument one does not. */
    private String text(String key) {
        String value = file.isConfigurationSection(key) ? null : file.getString(key);
        return value == null ? "" : value;
    }

    /** Part of a section. If the file has another form of the message, parts it does not have are off. */
    private String part(String key, String part) {
        return file.isSet(key) && !file.isSet(key + "." + part) ? "" : text(key + "." + part);
    }

    public Component component(String key, Object... values) {
        return parse(text(key), values);
    }

    /** {@code values} are placeholder names and values, which are text or components: "player", "Steve", "pinata", name. */
    public static Component parse(String text, Object... values) {
        List<TagResolver> resolvers = new ArrayList<>();
        for (int i = 0; i + 1 < values.length; i += 2) {
            String name = (String) values[i];
            resolvers.add(values[i + 1] instanceof Component component ? Placeholder.component(name, component)
                    : Placeholder.unparsed(name, String.valueOf(values[i + 1])));
        }
        return Text.parse(text, resolvers.toArray(new TagResolver[0]));
    }

    /** Everyone who is online, and the console. */
    public static Audience everyone() {
        List<Audience> all = new ArrayList<>(Bukkit.getOnlinePlayers());
        all.add(Bukkit.getConsoleSender());
        return Audience.audience(all);
    }

    /** Sends every part that is not empty. Only the chat has the prefix. */
    public void send(Audience to, String key, Object... values) {
        if (!file.isConfigurationSection(key)) {
            chat(to, text(key), values);
            return;
        }
        chat(to, part(key, "chat"), values);
        String title = part(key, "title");
        String subtitle = part(key, "subtitle");
        if (!title.isEmpty() || !subtitle.isEmpty()) {
            to.showTitle(Title.title(parse(title, values), parse(subtitle, values), TIMES));
        }
        String bar = part(key, "actionbar");
        if (!bar.isEmpty()) to.sendActionBar(parse(bar, values));
        Sound sound = Read.sound(part(key, "sound"));
        if (sound != null) to.playSound(sound, Sound.Emitter.self());
    }

    /** A line of a list, which has no prefix. */
    public void line(Audience to, String key, Object... values) {
        String text = text(key);
        if (!text.isEmpty()) to.sendMessage(parse(text, values));
    }

    private void chat(Audience to, String text, Object... values) {
        if (!text.isEmpty()) to.sendMessage(parse(text("prefix") + text, values));
    }
}
