package dev.pinota.menu;

import dev.pinota.Facts;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A file in the menus folder.
 *
 * @param voterSlots where those with the most votes this month go
 * @param voter      how one of them looks, or null if the menu does not show them
 * @param items      the other items. If several want the same slot, the first one that can be seen gets it
 */
record Layout(String title, int size, List<Integer> voterSlots, @Nullable MenuItem voter, List<Placed> items) {

    /** An item with its slots, on one page or on all of them if that is 0. */
    record Placed(String name, List<Integer> slots, int page, int priority, MenuItem look) {

        /** Whether every player sees it, at any time. */
        private boolean isAlwaysThere() {
            return look.view().requirements().isEmpty() && !look.does(Action.Type.PREVIOUS) && !look.does(Action.Type.NEXT);
        }
    }

    private static final Pattern RANGE = Pattern.compile("(\\d{1,4})(?:\\s*-\\s*(\\d{1,4}))?");
    private static final Set<String> KEYS = Set.of("menu_title", "size", "voters", "items");
    private static final Set<String> PLACED_KEYS = Set.of("slot", "slots", "page", "priority");
    /** Of DeluxeMenus. There is nothing to do for them: details are always hidden and menus always up to date. */
    private static final Set<String> IGNORED = Set.of("item_flags", "hide_attributes", "hide_enchantments", "hide_effects",
            "hide_unbreakable", "update");

    /** @param problems gets a line for everything that is wrong */
    static Layout read(ConfigurationSection file, List<String> problems) {
        for (String key : file.getKeys(false)) {
            if (!KEYS.contains(key)) problems.add("there is no setting called '" + key + "'");
        }
        int size = file.getInt("size", 27);
        if (size < 9 || size > 54 || size % 9 != 0) {
            problems.add("size has to be 9, 18, 27, 36, 45 or 54, not " + size);
            size = 54;
        }

        ConfigurationSection voters = file.getConfigurationSection("voters");
        List<Integer> voterSlots = List.of();
        MenuItem voter = null;
        if (voters != null) {
            Map<String, Object> written = voters.getValues(false);
            check(written, "voters", Set.of("slots"), problems);
            voterSlots = slots(written.get("slots"), size, "voters", problems);
            if (voterSlots.isEmpty()) problems.add("voters: there are no slots for them");
            voter = MenuItem.read(written, "voters", problems);
        }

        List<Placed> items = new ArrayList<>();
        ConfigurationSection list = file.getConfigurationSection("items");
        for (String name : list == null ? Set.<String>of() : list.getKeys(false)) {
            ConfigurationSection one = list.getConfigurationSection(name);
            if (one == null) problems.add("items." + name + ": there is nothing in it");
            else items.add(place(name, one, size, problems));
        }
        items.sort(Comparator.comparingInt(Placed::priority));
        findHidden(items, problems);
        findUnknownValues(file, problems);
        return new Layout(file.getString("menu_title", ""), size, voterSlots, voter, List.copyOf(items));
    }

    /** An item that fills the menu has to come after the others, which is easy to miss when one is added at the end. */
    private static void findHidden(List<Placed> items, List<String> problems) {
        for (int i = 0; i < items.size(); i++) {
            Placed item = items.get(i);
            Set<Integer> free = new HashSet<>(item.slots);
            for (Placed before : items.subList(0, i)) {
                if (free.isEmpty() || !before.isAlwaysThere() || before.page != 0 && before.page != item.page) continue;
                free.removeAll(Set.copyOf(before.slots));
                if (free.isEmpty()) {
                    problems.add("items." + item.name + " never shows, because items." + before.name
                            + " takes its place. Write it above " + before.name + " in the file, or give it a lower priority");
                }
            }
        }
    }

    private static void findUnknownValues(ConfigurationSection file, List<String> problems) {
        Set<String> unknown = new TreeSet<>();
        for (Object value : file.getValues(true).values()) {
            if (value instanceof ConfigurationSection) continue; // what is in it comes by itself
            Menu.VALUE.matcher(String.valueOf(value)).results().map(match -> match.group(1))
                    .filter(name -> !Menu.STILL.contains(name) && !Facts.has(name)).forEach(unknown::add);
        }
        unknown.forEach(name -> problems.add("there is no value {" + name + "}"));
    }

    /** The names of the menus that its clicks open. Names with a placeholder in them are not known before the click. */
    Set<String> opens() {
        return Stream.concat(Stream.ofNullable(voter), items.stream().map(Placed::look))
                .flatMap(look -> Stream.concat(look.clicks().values().stream().flatMap(List::stream), look.click().otherwise().stream()))
                .filter(action -> action.type() == Action.Type.MENU).map(Action::value)
                .filter(name -> name.indexOf('%') < 0 && name.indexOf('{') < 0).collect(Collectors.toCollection(TreeSet::new));
    }

    /** As many as the voters need, or more if an item is on a later one. */
    int pages(int voters) {
        int last = items.stream().mapToInt(Placed::page).max().orElse(0);
        return Math.max(Math.max(1, last), voterSlots.isEmpty() ? 1 : Math.ceilDiv(voters, voterSlots.size()));
    }

    private static Placed place(String name, ConfigurationSection one, int size, List<String> problems) {
        String where = "items." + name;
        Map<String, Object> written = one.getValues(false);
        check(written, where, PLACED_KEYS, problems);
        List<Integer> slots = slots(written.getOrDefault("slots", written.get("slot")), size, where, problems);
        if (slots.isEmpty()) problems.add(where + ": it has no slot");
        int page = one.getInt("page");
        if (page < 0 || one.isSet("page") && page == 0) {
            problems.add(where + ": pages start at 1");
            page = 0;
        }
        return new Placed(name, slots, page, one.getInt("priority", Integer.MAX_VALUE), MenuItem.read(written, where, problems));
    }

    private static void check(Map<String, Object> written, String where, Set<String> others, List<String> problems) {
        for (String key : written.keySet()) {
            if (!MenuItem.KEYS.contains(key) && !others.contains(key) && !IGNORED.contains(key)) {
                problems.add(where + ": there is no setting called '" + key + "'");
            }
        }
    }

    /** {@code 4}, {@code 0-8}, or a list of those. */
    private static List<Integer> slots(@Nullable Object written, int size, String where, List<String> problems) {
        List<Integer> slots = new ArrayList<>();
        for (Object one : written instanceof List<?> list ? list : written == null ? List.of() : List.of(written)) {
            Matcher range = RANGE.matcher(String.valueOf(one).trim());
            int from = range.matches() ? Integer.parseInt(range.group(1)) : -1;
            int to = from < 0 || range.group(2) == null ? from : Integer.parseInt(range.group(2));
            if (from < 0 || to < from || to >= size) {
                problems.add(where + ": '" + one + "' is not a slot, they go from 0 to " + (size - 1));
                continue;
            }
            for (int slot = from; slot <= to; slot++) slots.add(slot);
        }
        return slots;
    }
}
