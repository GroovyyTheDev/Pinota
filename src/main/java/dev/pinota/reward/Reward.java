package dev.pinota.reward;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.MetadataValue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One entry of a list of rewards. Most are a line such as {@code 25% diamond 3}, and those with conditions are a map.
 *
 * @param chance       in percent
 * @param oneOf        whether only one of the prizes is given, and not all
 * @param permission   what a player needs for it, or empty
 * @param sites        the vote sites it is for, or none for all
 * @param stop         whether the rewards after it are not rolled if this one is won
 * @param skipOffline  whether it is only for votes of players who are online
 * @param skipVanished whether it is not for vanished players
 */
public record Reward(double chance, List<Prize> prizes, boolean oneOf, String permission, List<String> sites, boolean stop,
                     boolean skipOffline, boolean skipVanished) {

    private static final Pattern LINE = Pattern.compile("(?:(\\d+(?:\\.\\d+)?)\\s*%\\s*)?(.+)", Pattern.DOTALL);
    private static final Set<String> KEYS = Set.of("chance", "give", "one-of", "permission", "site", "stop", "skip-offline", "skip-vanished");

    /** @throws IllegalArgumentException with what is wrong */
    static Reward read(Object entry) {
        if (entry instanceof Map<?, ?> map) return read(map);
        Matcher parts = LINE.matcher(String.valueOf(entry).trim());
        if (!parts.matches()) throw new IllegalArgumentException("a reward is empty");
        double chance = parts.group(1) == null ? 100 : Double.parseDouble(parts.group(1));
        return new Reward(chance, List.of(Prize.read(parts.group(2))), false, "", List.of(), false, false, false);
    }

    private static Reward read(Map<?, ?> map) {
        for (Object key : map.keySet()) {
            if (!KEYS.contains(String.valueOf(key))) throw new IllegalArgumentException("'" + key + "' is not a setting of a reward. There are " + KEYS.stream().sorted().toList());
        }
        boolean oneOf = map.containsKey("one-of");
        List<Prize> prizes = new ArrayList<>();
        for (String text : texts(map.get(oneOf ? "one-of" : "give"))) prizes.add(Prize.read(text));
        if (prizes.isEmpty()) throw new IllegalArgumentException("a reward needs 'give' or 'one-of' with items and commands");
        double chance = map.get("chance") == null ? 100 : Double.parseDouble(String.valueOf(map.get("chance")).replace("%", ""));
        Object permission = map.get("permission");
        return new Reward(chance, List.copyOf(prizes), oneOf, permission == null ? "" : permission.toString(), texts(map.get("site")),
                isTrue(map, "stop"), isTrue(map, "skip-offline"), isTrue(map, "skip-vanished"));
    }

    private static boolean isTrue(Map<?, ?> map, String key) {
        return Boolean.TRUE.equals(map.get(key));
    }

    /** One text or a list of them. */
    private static List<String> texts(Object value) {
        if (value == null) return List.of();
        return value instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of(value.toString());
    }

    /** The line for an item. */
    public static String write(ItemStack item, double chance) {
        return percent(chance) + Prize.write(item);
    }

    static String percent(double chance) {
        return chance >= 100 ? "" : BigDecimal.valueOf(chance).stripTrailingZeros().toPlainString() + "% ";
    }

    boolean isFor(Player player, String site, boolean wasOffline) {
        return (permission.isEmpty() || player.hasPermission(permission))
                && (sites.isEmpty() || sites.stream().anyMatch(site::equalsIgnoreCase))
                && !(skipOffline && wasOffline) && !(skipVanished && isVanished(player));
    }

    /** Every vanish plugin marks players this way. */
    private static boolean isVanished(Player player) {
        return player.getMetadata("vanished").stream().anyMatch(MetadataValue::asBoolean);
    }

    /** What is won, which can be nothing. */
    List<Prize> roll() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (chance < 100 && random.nextDouble(100) >= chance) return List.of();
        return oneOf ? List.of(prizes.get(random.nextInt(prizes.size()))) : prizes;
    }
}
