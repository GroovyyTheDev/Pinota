package dev.pinota.votes;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** Keeps votes in votes.db. Everything is read once at the start, and written on a thread of its own. */
final class Store {

    private final Connection connection;
    private final Logger logger;
    private final ExecutorService thread = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("Pinota votes").factory());
    /** Not written yet. Several changes of a voter in a short time are written once. */
    private final Map<String, Voter> changed = new LinkedHashMap<>();
    private final Map<String, Integer> numbers = new LinkedHashMap<>();
    private boolean planned;

    Store(Path file, Logger logger) throws SQLException {
        this.logger = logger;
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            // a crash of the server cannot damage the file this way, and writing does not wait for the disk each time
            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("PRAGMA synchronous=NORMAL");
            statement.execute("CREATE TABLE IF NOT EXISTS voters (id TEXT PRIMARY KEY, name TEXT NOT NULL, total INTEGER NOT NULL, "
                    + "month TEXT NOT NULL, monthly INTEGER NOT NULL, waiting TEXT NOT NULL, last INTEGER NOT NULL)");
            statement.execute("CREATE TABLE IF NOT EXISTS numbers (name TEXT PRIMARY KEY, value INTEGER NOT NULL)");
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
    }

    static String id(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    Map<String, Voter> voters() throws SQLException {
        Map<String, Voter> voters = new HashMap<>();
        try (Statement statement = connection.createStatement(); ResultSet row = statement.executeQuery("SELECT * FROM voters")) {
            while (row.next()) {
                voters.put(row.getString("id"), new Voter(row.getString("name"), row.getInt("total"), YearMonth.parse(row.getString("month")),
                        row.getInt("monthly"), sites(row.getString("waiting")), row.getLong("last")));
            }
        }
        return voters;
    }

    /** One line for each vote, and the site can be empty. */
    private static List<String> sites(String text) {
        return text.isEmpty() ? List.of() : List.of(text.substring(0, text.length() - 1).split("\n", -1));
    }

    Map<String, Integer> numbers() throws SQLException {
        Map<String, Integer> numbers = new HashMap<>();
        try (Statement statement = connection.createStatement(); ResultSet row = statement.executeQuery("SELECT * FROM numbers")) {
            while (row.next()) numbers.put(row.getString("name"), row.getInt("value"));
        }
        return numbers;
    }

    void save(Voter voter) {
        synchronized (changed) {
            changed.put(id(voter.name()), voter);
            plan();
        }
    }

    void save(String name, int value) {
        synchronized (changed) {
            numbers.put(name, value);
            plan();
        }
    }

    private void plan() {
        if (planned) return;
        planned = true;
        thread.execute(this::write);
    }

    private void write() {
        Map<String, Voter> voters;
        Map<String, Integer> values;
        synchronized (changed) {
            planned = false;
            voters = new LinkedHashMap<>(changed);
            values = new LinkedHashMap<>(numbers);
            changed.clear();
            numbers.clear();
        }
        try {
            connection.setAutoCommit(false);
            try (PreparedStatement insert = connection.prepareStatement("REPLACE INTO voters VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                for (Map.Entry<String, Voter> entry : voters.entrySet()) {
                    Voter voter = entry.getValue();
                    insert.setString(1, entry.getKey());
                    insert.setString(2, voter.name());
                    insert.setInt(3, voter.total());
                    insert.setString(4, voter.month().toString());
                    insert.setInt(5, voter.monthly());
                    insert.setString(6, String.join("", voter.waiting().stream().map(site -> site + "\n").toList()));
                    insert.setLong(7, voter.last());
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            try (PreparedStatement insert = connection.prepareStatement("REPLACE INTO numbers VALUES (?, ?)")) {
                for (Map.Entry<String, Integer> entry : values.entrySet()) {
                    insert.setString(1, entry.getKey());
                    insert.setInt(2, entry.getValue());
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            connection.commit();
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "Votes could not be saved. The next vote tries it again", e);
            try {
                connection.rollback();
            } catch (SQLException ignored) {
                // there was nothing to take back
            }
            synchronized (changed) { // what changed in the meantime is newer
                voters.forEach(changed::putIfAbsent);
                values.forEach(numbers::putIfAbsent);
            }
        }
    }

    /**
     * Makes a copy of votes.db, looks whether it can be read, and only then removes the oldest ones.
     *
     * @param soon whether to do it even if there is one from today
     * @param done gets the name of the copy, or null if there is none
     */
    void backUp(Path folder, int keep, boolean soon, Consumer<@Nullable String> done) {
        thread.execute(() -> {
            String name = "votes-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern(soon ? "yyyy-MM-dd-HHmmss" : "yyyy-MM-dd")) + ".db";
            Path copy = folder.resolve(name);
            if (Files.exists(copy)) return;
            try {
                Files.createDirectories(folder);
                connection.setAutoCommit(true); // a copy cannot be part of a transaction
                try (PreparedStatement make = connection.prepareStatement("VACUUM INTO ?")) {
                    make.setString(1, copy.toAbsolutePath().toString());
                    make.execute();
                }
                try (Connection opened = DriverManager.getConnection("jdbc:sqlite:" + copy.toAbsolutePath());
                     Statement check = opened.createStatement(); ResultSet result = check.executeQuery("PRAGMA quick_check")) {
                    if (!result.next() || !"ok".equals(result.getString(1))) throw new SQLException("the copy is damaged");
                }
                List<Path> old;
                try (Stream<Path> files = Files.list(folder)) {
                    old = files.filter(file -> file.getFileName().toString().matches("votes-[\\d-]+\\.db")).sorted(Comparator.reverseOrder()).skip(Math.max(1, keep)).toList();
                }
                for (Path file : old) Files.delete(file);
                done.accept(name);
            } catch (SQLException | IOException e) {
                logger.log(Level.WARNING, "votes.db could not be copied into backups", e);
                copy.toFile().delete(); // half a copy is worse than none
                done.accept(null);
            }
        });
    }

    void close() {
        synchronized (changed) {
            if (!changed.isEmpty() || !numbers.isEmpty()) plan();
        }
        thread.shutdown();
        try {
            if (!thread.awaitTermination(10, TimeUnit.SECONDS)) logger.severe("The last votes could not be saved in time.");
            connection.close();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "votes.db could not be closed", e);
        }
    }
}
