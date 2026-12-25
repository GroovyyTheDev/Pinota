package dev.pinota.party;

import dev.pinota.PinotaPlugin;
import dev.pinota.Read;
import dev.pinota.Text;
import dev.pinota.hooks.Values;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mob;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Text above a pinata, and an item if there is one. They ride on it, so the game moves them along without a packet, and
 * nothing is sent as long as the text stays the same.
 */
public final class Hologram {

    /**
     * @param height     from its head to the text, for a mob of size 1
     * @param background null for the one the game has behind names
     * @param facing     how it turns to those who look at it
     * @param distance   from how far away it can be seen
     * @param width      in pixels. Longer lines are broken into several
     * @param item       spins above the text. Null for none
     */
    public record Style(List<String> lines, double height, double scale, @Nullable Color background, boolean shadow, boolean seeThrough,
                        boolean bright, TextDisplay.TextAlignment align, Display.Billboard facing, double distance, int width,
                        @Nullable Material item) {

        /** Whether something in it changes by itself. */
        boolean ticks() {
            return lines.stream().anyMatch(line -> line.contains("<time>") || line.contains("%"));
        }
    }

    /** What the lines are about. A null is something that is not there, and lines with it are left out. */
    record State(Component name, int left, int max, @Nullable String time, int players, @Nullable String top, int topHits) {
    }

    private static final List<String> LINES = List.of("<name>", "<white><b><hits></b> <gray>hits left", "<gray><time>");
    private static final Color NOTHING = Color.fromARGB(0, 0, 0, 0);
    /** The game draws 40 pixels in a block, and a line is 10 pixels high. */
    private static final float LINE = 0.25f;
    private static final float ITEM = 0.6f;
    /** Between two quarters of a turn of the item. */
    private static final int TURN = 20;

    private final PinotaPlugin plugin;
    private final Mob mob;
    private final Style style;
    private @Nullable TextDisplay text;
    private @Nullable ItemDisplay item;
    private Component shown = Component.empty();
    private int lines;
    private float height;
    private int turns;

    Hologram(PinotaPlugin plugin, Mob mob, Style style) {
        this.plugin = plugin;
        this.mob = mob;
        this.style = style;
    }

    boolean ticks() {
        return style.ticks();
    }

    /**
     * Keeps it where it belongs. Something else can take it away, such as a plugin that removes entities.
     *
     * @param size of the mob right now
     * @return false if nothing can ride on this mob
     */
    boolean keep(int age, double size) {
        if (text == null || !mob.getPassengers().contains(text)) {
            remove();
            text = mob.getWorld().spawn(mob.getLocation(), TextDisplay.class, this::dress);
            if (!mob.addPassenger(text)) {
                remove();
                return false;
            }
            if (style.item() != null) {
                item = mob.getWorld().spawn(mob.getLocation(), ItemDisplay.class, this::dressItem);
                mob.addPassenger(item);
            }
            return true;
        }
        // it sits on the mob since the last step, so where it is tells how high the seat is
        float now = (float) (mob.getLocation().getY() + mob.getHeight() - text.getLocation().getY() + style.height() * size);
        boolean first = Float.isNaN(height);
        boolean moved = first || Math.abs(now - height) > 0.03;
        if (moved) {
            height = now;
            place(text, height, new Quaternionf(), (float) style.scale(), first ? 0 : 5);
            if (first) text.text(shown);
        }
        if (item != null && (moved || age % TURN == 0)) {
            if (age % TURN == 0) turns++;
            float scale = ITEM * (float) style.scale();
            place(item, height + lines * LINE * (float) style.scale() + scale * 0.7f, new Quaternionf().rotateY((float) Math.PI / 2 * turns), scale, TURN);
        }
        return true;
    }

    private static void place(Display display, float height, Quaternionf turned, float scale, int ticks) {
        display.setInterpolationDelay(0);
        display.setInterpolationDuration(ticks);
        display.setTransformation(new Transformation(new Vector3f(0, height, 0), turned, new Vector3f(scale), new Quaternionf()));
    }

    private void dress(TextDisplay display) {
        height = Float.NaN; // nothing is shown until it is in its place
        dressAny(display);
        display.setBillboard(style.facing());
        display.setAlignment(style.align());
        display.setShadowed(style.shadow());
        display.setSeeThrough(style.seeThrough());
        display.setLineWidth(style.width());
        if (style.background() == null) display.setDefaultBackground(true);
        else display.setBackgroundColor(style.background());
    }

    private void dressItem(ItemDisplay display) {
        dressAny(display);
        display.setItemStack(ItemStack.of(style.item()));
        display.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(), new Quaternionf()));
    }

    private void dressAny(Display display) {
        display.setPersistent(false);
        display.getPersistentDataContainer().set(plugin.key(), PersistentDataType.STRING, "hologram");
        display.setViewRange((float) style.distance() / 64);
        if (style.bright()) display.setBrightness(new Display.Brightness(15, 15));
    }

    void write(State state) {
        Component now = compose(style.lines(), state);
        if (now.equals(shown)) return;
        shown = now;
        lines = (int) style.lines().stream().filter(line -> !isMissing(line, state)).count();
        if (text != null && !Float.isNaN(height)) text.text(now);
    }

    /** It is put back with the next {@link #keep}. */
    void remove() {
        take(text);
        take(item);
        text = null;
        item = null;
    }

    private void take(@Nullable Display display) {
        if (display == null) return;
        if (Bukkit.isOwnedByCurrentRegion(display)) display.remove();
        else display.getScheduler().execute(plugin, display::remove, null, 1);
    }

    private static boolean isMissing(String line, State state) {
        return state.time == null && line.contains("<time>") || state.top == null && line.contains("<top");
    }

    /** Every line by itself, so the colours of one do not run into the next. */
    static Component compose(List<String> lines, State state) {
        TagResolver values = TagResolver.resolver(
                Placeholder.component("name", state.name),
                Placeholder.unparsed("hits", String.valueOf(state.left)),
                Placeholder.unparsed("max", String.valueOf(state.max)),
                Placeholder.unparsed("time", String.valueOf(state.time)),
                Placeholder.unparsed("players", String.valueOf(state.players)),
                Placeholder.unparsed("top", String.valueOf(state.top)),
                Placeholder.unparsed("top-hits", String.valueOf(state.topHits)),
                TagResolver.resolver("bar", (arguments, context) -> Tag.selfClosingInserting(bar(arguments, (double) state.left / state.max))));
        List<Component> done = new ArrayList<>();
        for (String line : lines) {
            if (!isMissing(line, state)) done.add(Text.parse(Values.fill(null, line, Text::looksOnly), values));
        }
        return Component.join(JoinConfiguration.newlines(), done);
    }

    /** {@code <bar:length:symbol:colour:colour of what is gone>}. Without a colour it goes from green to red. */
    private static Component bar(ArgumentQueue arguments, double part) {
        int length = arguments.hasNext() ? Math.clamp(arguments.pop().asInt().orElse(20), 1, 100) : 20;
        String symbol = arguments.hasNext() ? arguments.pop().value() : "|";
        TextColor full = arguments.hasNext() ? Text.color(arguments.pop().value()) : null;
        TextColor gone = arguments.hasNext() ? Text.color(arguments.pop().value()) : null;
        if (full == null) {
            TextColor middle = TextColor.color(0xffd068);
            full = part > 0.5 ? TextColor.lerp((float) part * 2 - 1, middle, TextColor.color(0x66ff83))
                    : TextColor.lerp((float) part * 2, TextColor.color(0xff5454), middle);
        }
        int there = (int) Math.ceil(length * Math.clamp(part, 0, 1));
        return Component.text(symbol.repeat(there), full).append(Component.text(symbol.repeat(length - there), gone == null ? NamedTextColor.DARK_GRAY : gone));
    }

    /** {@code hologram} of a pinata: false, its lines, or a section with all of it. */
    static @Nullable Style read(String id, ConfigurationSection pinata, List<String> problems) {
        Object written = pinata.get("hologram");
        if (written != null && Read.isOff(written.toString())) return null;
        String path = id + ".hologram.";
        ConfigurationSection file = pinata.getConfigurationSection("hologram");
        if (file == null) {
            file = new MemoryConfiguration();
            file.set("lines", written);
        }
        List<String> lines = file.isString("lines") ? List.of(file.getString("lines", "")) : file.isList("lines") ? file.getStringList("lines") : LINES;

        String itemName = file.getString("item", "none");
        Material item = Read.isOff(itemName) ? null : Material.matchMaterial(itemName);
        if (item != null && (!item.isItem() || item.isAir())) item = null;
        if (item == null && !Read.isOff(itemName)) problems.add(path + "item: there is no item called '" + itemName + "'");
        if (lines.isEmpty() && item == null) return null;

        return new Style(lines, Math.clamp(file.getDouble("height", 0.5), -20, 20), Math.clamp(file.getDouble("scale", 1), 0.05, 20),
                background(file.getString("background", "none"), path, problems), file.getBoolean("shadow", true), file.getBoolean("see-through"),
                file.getBoolean("bright", true), choose(TextDisplay.TextAlignment.class, file.getString("align", "center"), path + "align", problems),
                choose(Display.Billboard.class, file.getString("facing", "center"), path + "facing", problems),
                Math.clamp(file.getDouble("distance", 48), 1, 512), Math.max(1, file.getInt("width", 1000)), item);
    }

    /** A colour with how much of it there is in percent, such as {@code black 40}. */
    private static @Nullable Color background(String written, String path, List<String> problems) {
        if (Read.isOff(written)) return NOTHING;
        if (written.equalsIgnoreCase("default")) return null;
        String[] parts = written.trim().split("\\s+");
        TextColor color = Text.color(parts[0]);
        if (color == null || parts.length > 1 && !parts[1].matches("\\d{1,3}%?")) {
            problems.add(path + "background can be none, default or a colour such as \"black 40\", not '" + written + "'");
            return NOTHING;
        }
        int percent = parts.length > 1 ? Math.min(100, Integer.parseInt(parts[1].replace("%", ""))) : 100;
        return Color.fromARGB(percent * 255 / 100, color.red(), color.green(), color.blue());
    }

    /** One of the names, or center. */
    private static <T extends Enum<T>> T choose(Class<T> type, String written, String path, List<String> problems) {
        try {
            return Enum.valueOf(type, written.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            List<String> names = new ArrayList<>();
            for (T one : type.getEnumConstants()) names.add(one.name().toLowerCase(Locale.ROOT));
            problems.add(path + " can be " + String.join(", ", names) + ", not '" + written + "'");
            return Enum.valueOf(type, "CENTER");
        }
    }
}
