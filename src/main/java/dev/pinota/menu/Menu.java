package dev.pinota.menu;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.pinota.Facts;
import dev.pinota.PinotaPlugin;
import dev.pinota.Text;
import dev.pinota.hooks.Values;
import dev.pinota.votes.Voter;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandException;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A menu a player has open. The file it is made from says what is in it. */
final class Menu implements InventoryHolder {

    /**
     * What is in a slot.
     *
     * @param name  the voter that the item is about, or empty
     * @param votes how many they have this month
     */
    private record Shown(MenuItem look, int rank, String name, int votes) {
    }

    /** Such as {@code {party_votes}}. In a text it becomes a tag, so nothing in a value is read again. */
    static final Pattern VALUE = Pattern.compile("\\{([a-z][a-z0-9_]*)}");
    /** Values that stay the same as long as an item is about the same thing. */
    static final Set<String> STILL = Set.of("player", "page", "pages", "rank", "voter", "voter_votes");

    private final PinotaPlugin plugin;
    private final Player player;
    private final Layout layout;
    private final Inventory inventory;
    private final Shown[] shown;
    private int page;
    /** The page the items in the menu were made for, because {page} can be in their texts. */
    private int drawnPage;
    private int pages = 1;

    private Menu(PinotaPlugin plugin, Player player, Layout layout) {
        this.plugin = plugin;
        this.player = player;
        this.layout = layout;
        shown = new Shown[layout.size()];
        inventory = Bukkit.createInventory(this, layout.size(), text(layout.title(), null));
    }

    static void open(PinotaPlugin plugin, Player player, Layout layout) {
        Menu menu = new Menu(plugin, player, layout);
        menu.draw();
        player.openInventory(menu.inventory);
        // votes come in, ranks are bought, and values of other plugins change
        player.getScheduler().runAtFixedRate(plugin, task -> {
            if (menu.isOpen()) menu.draw();
            else task.cancel();
        }, null, 20, 20);
    }

    private boolean isOpen() {
        return isOpen(player) && player.getOpenInventory().getTopInventory().getHolder() == this;
    }

    /** Whether a player looks at any menu of Pinota. */
    static boolean isOpen(Player player) {
        Inventory top = player.getOpenInventory().getTopInventory();
        return top != null && top.getHolder() instanceof Menu;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }

    private void draw() {
        int pagesBefore = pages;
        Shown[] now = new Shown[shown.length];
        MenuItem voterLook = layout.voter();
        List<Voter> voters = voterLook == null ? List.of() : plugin.votes().top();
        int perPage = layout.voterSlots().size();
        pages = layout.pages(voters.size());
        page = Math.min(page, pages - 1);
        for (int i = 0; i < perPage && page * perPage + i < voters.size(); i++) {
            Voter voter = voters.get(page * perPage + i);
            Shown item = new Shown(voterLook, page * perPage + i + 1, voter.name(), voter.votesIn(plugin.votes().month()));
            if (visible(item)) now[layout.voterSlots().get(i)] = item;
        }
        for (Layout.Placed place : layout.items()) {
            if (place.page() != 0 && place.page() != page + 1) continue;
            Shown item = new Shown(place.look(), 0, "", 0);
            if (!visible(item)) continue;
            for (int slot : place.slots()) {
                if (now[slot] == null) now[slot] = item;
            }
        }
        boolean turned = page != drawnPage || pages != pagesBefore;
        for (int slot = 0; slot < now.length; slot++) {
            Shown item = now[slot];
            if (item == null) inventory.setItem(slot, null);
            else if (turned || !item.equals(shown[slot]) || item.look.isLive()) inventory.setItem(slot, item(item));
            shown[slot] = item;
        }
        drawnPage = page;
    }

    private boolean visible(Shown item) {
        if (item.look.does(Action.Type.PREVIOUS) && page == 0) return false;
        if (item.look.does(Action.Type.NEXT) && page + 1 >= pages) return false;
        return item.look.view().met(player, text -> plain(text, item));
    }

    private ItemStack item(Shown item) {
        MenuItem look = item.look;
        ItemStack stack = stack(plain(look.material(), item));
        stack.setAmount(look.amount());
        stack.editMeta(meta -> {
            if (look.name() != null) meta.displayName(upright(text(look.name(), item)));
            meta.lore(look.lore().stream().map(line -> upright(text(line, item))).toList());
            if (look.glow()) meta.setEnchantmentGlintOverride(true);
            if (look.modelData() != null) meta.setCustomModelData(look.modelData());
            if (look.model() != null) meta.setItemModel(look.model());
            meta.addItemFlags(ItemFlag.HIDE_ADDITIONAL_TOOLTIP, ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_DYE);
        });
        return stack;
    }

    private static ItemStack stack(String material) {
        if (MenuItem.isHead(material)) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            head.editMeta(SkullMeta.class, meta -> meta.setPlayerProfile(profile(material.substring(material.indexOf('-') + 1), material.startsWith("base"))));
            return head;
        }
        Material found = Material.matchMaterial(material);
        return new ItemStack(found == null || !found.isItem() || found.isAir() ? Material.STONE : found);
    }

    private static @Nullable PlayerProfile profile(String value, boolean texture) {
        if (texture) {
            PlayerProfile profile = Bukkit.createProfile(UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)));
            profile.setProperty(new ProfileProperty("textures", value));
            return profile;
        }
        Player online = Bukkit.getPlayerExact(value);
        if (online != null) return online.getPlayerProfile();
        return value.matches("\\w{1,16}") ? Bukkit.createProfile(value) : null;
    }

    /** The game writes the texts of items in italics unless they say otherwise. */
    private static Component upright(Component text) {
        return text.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private Component text(String written, @Nullable Shown item) {
        TagResolver.Builder tags = TagResolver.builder();
        String marked = VALUE.matcher(written).replaceAll(match -> {
            String value = value(match.group(1), item);
            if (value == null) return Matcher.quoteReplacement(match.group());
            tags.resolver(Placeholder.unparsed("pinota_" + match.group(1), value));
            return "<pinota_" + match.group(1) + ">";
        });
        return Text.parse(Values.fill(player, marked, Text::looksOnly), tags.build());
    }

    /** For commands and permissions. */
    private String plain(String written, @Nullable Shown item) {
        String text = VALUE.matcher(written).replaceAll(match -> {
            String value = value(match.group(1), item);
            return Matcher.quoteReplacement(value == null ? match.group() : value);
        });
        return Values.fill(player, text, value -> value.replaceAll("§.|[\\r\\n]", ""));
    }

    private @Nullable String value(String name, @Nullable Shown item) {
        return switch (name) {
            case "player" -> player.getName();
            case "page" -> String.valueOf(page + 1);
            case "pages" -> String.valueOf(pages);
            case "rank" -> item == null ? "" : String.valueOf(item.rank);
            case "voter" -> item == null ? "" : item.name;
            case "voter_votes" -> item == null ? "" : String.valueOf(item.votes);
            default -> Facts.of(plugin, player, name);
        };
    }

    void click(int slot, ClickType type) {
        Shown clicked = slot < 0 || slot >= shown.length ? null : shown[slot];
        List<Action> actions = clicked == null ? null : clicked.look.clicks().get(type);
        // one at a time, in all menus, or something for one use could be taken several times before its commands have run
        if (actions == null || actions.isEmpty() && clicked.look.click().otherwise().isEmpty() || !plugin.menus().clicking.add(player.getUniqueId())) return;
        Runnable done = () -> plugin.menus().clicking.remove(player.getUniqueId());
        // not while the server still works on the click
        boolean comes = player.getScheduler().execute(plugin, () -> {
            try {
                if (isOpen() && visible(clicked)) {
                    boolean allowed = clicked.look.click().met(player, text -> plain(text, clicked));
                    for (Action action : allowed ? actions : clicked.look.click().otherwise()) run(action, clicked);
                }
                if (isOpen()) draw();
            } finally {
                // after the commands of the console, which wait there as well
                Bukkit.getGlobalRegionScheduler().execute(plugin, done);
            }
        }, done, 1);
        if (!comes) done.run();
    }

    private void run(Action action, Shown item) {
        switch (action.type()) {
            case PLAYER -> player.performCommand(plain(action.value(), item));
            case CONSOLE -> {
                String command = plain(action.value(), item);
                Bukkit.getGlobalRegionScheduler().execute(plugin, () -> console(command));
            }
            case MESSAGE -> player.sendMessage(text(action.value(), item));
            case BROADCAST -> Bukkit.broadcast(text(action.value(), item));
            case SOUND -> play(Action.sound(action.value()));
            case MENU -> plugin.menus().open(player, plain(action.value(), item));
            case CLOSE -> player.closeInventory();
            case NEXT -> page = Math.min(page + 1, pages - 1);
            case PREVIOUS -> page = Math.max(page - 1, 0);
        }
    }

    private void console(String command) {
        try {
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) plugin.getLogger().warning("There is no command '" + command + "'.");
        } catch (CommandException e) {
            plugin.getLogger().warning("'" + command + "' does not work: " + e.getMessage());
        }
    }

    private void play(@Nullable Sound sound) {
        if (sound != null) player.playSound(sound);
    }
}
