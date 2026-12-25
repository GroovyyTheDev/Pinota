package dev.pinota.reward;

import dev.pinota.PinotaPlugin;
import dev.pinota.hooks.Values;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandException;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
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

    /** @throws IllegalArgumentException with what is wrong */
    static Prize read(String text) {
        String what = text.trim();
        if (what.startsWith("/")) return new Prize(what.substring(1), null);
        Matcher amount = AMOUNT.matcher(what);
        String name = amount.matches() ? amount.group(1) : what;
        int count = amount.matches() ? Integer.parseInt(amount.group(2)) : 1;
        ItemStack made = count < 1 ? null : item(name);
        if (made == null) throw new IllegalArgumentException("'" + text + "' is not an item. A command starts with a /");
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

    /** Call it on any thread. */
    void give(PinotaPlugin plugin, Player player, Object... values) {
        if (item == null) run(plugin, Values.fill(player, command, value -> value), values);
        else player.getScheduler().execute(plugin, () -> hand(player, item), null, 1);
    }

    private static void hand(Player player, ItemStack item) {
        ItemStack left = item.clone();
        // stacks that are bigger than the item allows are split
        while (left.getAmount() > 0) {
            ItemStack part = left.asQuantity(Math.min(left.getAmount(), left.getMaxStackSize()));
            left.setAmount(left.getAmount() - part.getAmount());
            for (ItemStack tooMuch : player.getInventory().addItem(part).values()) {
                Item dropped = player.getWorld().dropItem(player.getLocation(), tooMuch);
                dropped.setOwner(player.getUniqueId());
            }
        }
    }

    /** Runs a command of the console. */
    static void run(PinotaPlugin plugin, String command, Object... values) {
        String filled = command;
        for (int i = 0; i + 1 < values.length; i += 2) {
            String value = String.valueOf(values[i + 1]);
            filled = filled.replace("<" + values[i] + ">", value).replace("%" + values[i] + "%", value);
        }
        String ready = filled;
        Bukkit.getGlobalRegionScheduler().execute(plugin, () -> {
            try {
                if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), ready)) plugin.getLogger().warning("There is no command '" + ready + "'.");
            } catch (CommandException e) {
                plugin.getLogger().warning("'" + ready + "' does not work: " + e.getMessage());
            }
        });
    }
}
