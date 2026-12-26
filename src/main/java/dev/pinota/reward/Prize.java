package dev.pinota.reward;

import dev.pinota.PinotaPlugin;
import dev.pinota.hooks.Values;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An item such as {@code diamond 3} or a command such as {@code /eco give <player> 500}.
 *
 * @param command without the slash, or empty
 * @param item    null for a command
 */
public record Prize(String command, @Nullable ItemStack item) {

    private static final Pattern AMOUNT = Pattern.compile("(.+?)\\s+(\\d{1,5})", Pattern.DOTALL);
    private static final Pattern NUMBER_FIRST = Pattern.compile("(\\d+)\\s+([a-z:_]+)");

    /** @throws IllegalArgumentException with what is wrong */
    static Prize read(String text) {
        String what = text.trim();
        if (what.startsWith("/")) return new Prize(what.substring(1), null);
        Matcher amount = AMOUNT.matcher(what);
        String name = amount.matches() ? amount.group(1) : what;
        int count = amount.matches() ? Integer.parseInt(amount.group(2)) : 1;
        ItemStack made = count < 1 ? null : item(name);
        if (made == null) {
            Matcher wrong = NUMBER_FIRST.matcher(what);
            throw new IllegalArgumentException("'" + text + "' is not an item. " + (wrong.matches()
                    ? "Is it \"" + wrong.group(1) + "% " + wrong.group(2) + "\" for a chance, or \"" + wrong.group(2) + " " + wrong.group(1) + "\" for an amount?"
                    : "A command starts with a /"));
        }
        made.setAmount(count);
        return new Prize("", made);
    }

    /** An item such as {@code diamond} or {@code diamond_sword[enchantments={sharpness:5}]}, or null. */
    private static @Nullable ItemStack item(String text) {
        if (text.indexOf('[') < 0) {
            Material type = Material.matchMaterial(text);
            return type == null || !type.isItem() || type.isAir() ? null : ItemStack.of(type);
        }
        try {
            ItemStack made = Bukkit.getItemFactory().createItemStack(text);
            return made.isEmpty() ? null : made;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The text for an item, with its enchantments and everything else. */
    static String write(ItemStack item) {
        String components = item.hasItemMeta() ? item.getItemMeta().getAsComponentString() : "";
        return item.getType().name().toLowerCase(Locale.ROOT) + (components.equals("[]") ? "" : components)
                + (item.getAmount() == 1 ? "" : " " + item.getAmount());
    }

    /** From any thread. */
    void give(PinotaPlugin plugin, Player player, Object... values) {
        if (item == null) run(plugin, player, values);
        else if (Bukkit.isOwnedByCurrentRegion(player)) hand(plugin, player); // now, because in the next tick they may have left
        else player.getScheduler().execute(plugin, () -> hand(plugin, player), null, 1);
    }

    private void hand(PinotaPlugin plugin, Player player) {
        ItemStack left = item.clone();
        // stacks that are bigger than the item allows are split
        while (left.getAmount() > 0) {
            ItemStack part = left.asQuantity(Math.min(left.getAmount(), left.getMaxStackSize()));
            left.setAmount(left.getAmount() - part.getAmount());
            for (ItemStack tooMuch : player.getInventory().addItem(part).values()) {
                Item dropped = player.getWorld().dropItem(player.getLocation(), tooMuch);
                dropped.setOwner(player.getUniqueId());
                dropped.setCanMobPickup(false);
                dropped.getPersistentDataContainer().set(plugin.key(), PersistentDataType.STRING, "reward"); // no hopper takes it
            }
        }
    }

    /** Does nothing if it is an item. */
    void run(PinotaPlugin plugin, Player player, Object... values) {
        if (item != null) return;
        String filled = Values.fill(player, command, value -> value);
        for (int i = 0; i + 1 < values.length; i += 2) {
            String value = String.valueOf(values[i + 1]);
            filled = filled.replace("<" + values[i] + ">", value).replace("%" + values[i] + "%", value);
        }
        plugin.commands().add(filled);
    }
}
