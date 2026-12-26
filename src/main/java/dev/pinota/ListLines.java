package dev.pinota;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Adds an entry to a list in a YAML file and leaves everything else in it as someone wrote it. */
final class ListLines {

    private ListLines() {
    }

    /** @return the text with the entry in it, or null if the list is not written in a way this can change */
    static @Nullable String add(String text, String path, String entry) {
        List<String> lines = new ArrayList<>(text.lines().toList());
        String quoted = entry.contains("\"") || entry.contains("\\") ? "'" + entry.replace("'", "''") + "'" : '"' + entry + '"';
        String[] keys = path.split("\\.");
        int at = -1;
        for (int i = 0; i < keys.length; i++) {
            int next = find(lines, at, keys[i]);
            if (next < 0) {
                if (at >= 0 && !hasLinesBelow(value(lines.get(at)))) return null;
                insert(lines, at, List.of(keys).subList(i, keys.length), quoted);
                return finish(text, lines, path, entry);
            }
            at = next;
        }
        String line = lines.get(at);
        int colon = line.indexOf(':', indent(line));
        String value = value(line);
        if (value.startsWith("[")) {
            int open = line.indexOf('[', colon);
            int close = end(line, open);
            if (close < 0) return null;
            boolean empty = line.substring(open + 1, close).isBlank();
            lines.set(at, line.substring(0, close).stripTrailing() + (empty ? "" : ", ") + quoted + line.substring(close));
        } else if (hasLinesBelow(value)) {
            int last = at;
            String before = " ".repeat(indent(line) + 2);
            for (int i = at + 1; i < lines.size(); i++) {
                String next = lines.get(i);
                if (isEmpty(next)) continue;
                boolean item = next.trim().startsWith("-");
                if (indent(next) < indent(line) || indent(next) == indent(line) && !item) break;
                if (last == at) before = " ".repeat(indent(next));
                last = i;
            }
            lines.add(last + 1, before + "- " + quoted);
        } else {
            return null;
        }
        return finish(text, lines, path, entry);
    }

    private static @Nullable String finish(String before, List<String> lines, String path, String entry) {
        String end = before.contains("\r\n") ? "\r\n" : "\n";
        String changed = String.join(end, lines) + end;
        return isRight(before, changed, path, entry) ? changed : null;
    }

    private static String value(String line) {
        return line.substring(line.indexOf(':', indent(line)) + 1).trim();
    }

    private static boolean hasLinesBelow(String value) {
        return value.isEmpty() || value.startsWith("#");
    }

    /** Writes sections that are not there yet, one below the other, behind the last line of the one they belong to. */
    private static void insert(List<String> lines, int parent, List<String> keys, String quoted) {
        int above = parent < 0 ? -1 : indent(lines.get(parent));
        int level = -1;
        int last = parent;
        for (int i = parent + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (isEmpty(line)) continue;
            if (indent(line) <= above) break;
            if (level < 0) level = indent(line);
            last = i;
        }
        if (level < 0) level = parent < 0 ? 0 : above + 2;
        List<String> added = new ArrayList<>();
        for (String key : keys) {
            added.add(" ".repeat(level) + key + ":");
            level += 2;
        }
        added.add(" ".repeat(level) + "- " + quoted);
        lines.addAll(last + 1, added);
    }

    /** Whether only this entry is new. */
    private static boolean isRight(String before, String after, String path, String entry) {
        YamlConfiguration old = new YamlConfiguration();
        YamlConfiguration changed = new YamlConfiguration();
        try {
            old.loadFromString(before);
            changed.loadFromString(after);
        } catch (InvalidConfigurationException e) {
            return false;
        }
        List<Object> expected = new ArrayList<>(old.getList(path, List.of()));
        expected.add(entry);
        old.set(path, expected);
        return values(old).equals(values(changed));
    }

    private static Map<String, Object> values(YamlConfiguration file) {
        Map<String, Object> values = file.getValues(true);
        values.values().removeIf(value -> value instanceof ConfigurationSection);
        return values;
    }

    /** The line of a key that belongs to the one in another line, or -1. */
    private static int find(List<String> lines, int parent, String key) {
        int above = parent < 0 ? -1 : indent(lines.get(parent));
        int level = -1;
        for (int i = parent + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (isEmpty(line)) continue;
            int indent = indent(line);
            if (indent <= above) return -1;
            if (level < 0) level = indent;
            if (indent == level && line.trim().matches("(['\"]?)\\Q" + key + "\\E\\1\\s*:(\\s.*)?")) return i;
        }
        return -1;
    }

    private static boolean isEmpty(String line) {
        return line.isBlank() || line.trim().startsWith("#");
    }

    private static int indent(String line) {
        return line.length() - line.stripLeading().length();
    }

    /** Where a list in brackets ends, or -1 if that is in another line. */
    private static int end(String line, int open) {
        int depth = 0;
        char quote = 0;
        for (int i = open; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"') i++;
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '[' || c == '{') {
                depth++;
            } else if ((c == ']' || c == '}') && --depth == 0) {
                return i;
            }
        }
        return -1;
    }
}
