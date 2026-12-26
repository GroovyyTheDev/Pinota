package dev.pinota.votes;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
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
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Keeps votes in votes.db. Everything is read once at the start, and written on a thread of its own. */
final class Store {

    private static final Pattern DAILY_COPY = Pattern.compile("votes-\\d{4}-\\d{2}-\\d{2}\\.db");
    private static final Pattern ASKED_COPY = Pattern.compile("votes-\\d{4}-\\d{2}-\\d{2}-\\d{6}\\.db");

    private final Connection connection;
    private final Logger logger;
    private final ExecutorService thread = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("Pinota votes").factory());
    /** Not written yet. Several changes of a voter in a short time are written once. */
    private final Map<String, Voter> changed = new LinkedHashMap<>();
    private final Map<String, Integer> numbers = new LinkedHashMap<>();
    /** To do once everything so far is written. */
    private final List<Runnable> afterwards = new ArrayList<>();
    private boolean planned;
    private boolean broken;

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
            // a file that can only be read says so with the first change, and then it is too late
            statement.execute("BEGIN IMMEDIATE");
            statement.execute("PRAGMA user_version=1");
            statement.execute("COMMIT");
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
                        row.getInt("monthly"), waiting(row.getString("waiting")), row.getLong("last")));
            }
        }
        return voters;
    }

    /** One line for each vote, and the site can be empty. */
    private static List<Voter.Waiting> waiting(String text) {
        return text.isEmpty() ? List.of() : Stream.of(text.substring(0, text.length() - 1).split("\n", -1)).map(Voter.Waiting::read).toList();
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

    /** @param written runs on the thread of this store once it is in the file for sure */
    void save(Voter voter, Runnable written) {
        synchronized (changed) {
            afterwards.add(written);
            save(voter);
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
        List<Runnable> written;
        synchronized (changed) {
            planned = false;
            voters = new LinkedHashMap<>(changed);
            values = new LinkedHashMap<>(numbers);
            written = List.copyOf(afterwards);
            changed.clear();
            numbers.clear();
            afterwards.clear();
        }
        try {
            connection.setAutoCommit(false);
            try (PreparedStatement insert = connection.prepareStatement("REPLACE INTO voters (id, name, total, month, monthly, waiting, last) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                for (Map.Entry<String, Voter> entry : voters.entrySet()) {
                    Voter voter = entry.getValue();
                    insert.setString(1, entry.getKey());
                    insert.setString(2, voter.name());
                    insert.setInt(3, voter.total());
                    insert.setString(4, voter.month().toString());
                    insert.setInt(5, voter.monthly());
                    insert.setString(6, String.join("", voter.waiting().stream().map(vote -> vote.write() + "\n").toList()));
                    insert.setLong(7, voter.last());
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            try (PreparedStatement insert = connection.prepareStatement("REPLACE INTO numbers (name, value) VALUES (?, ?)")) {
                for (Map.Entry<String, Integer> entry : values.entrySet()) {
                    insert.setString(1, entry.getKey());
                    insert.setInt(2, entry.getValue());
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            connection.commit();
            if (broken) logger.info("Votes can be saved again.");
            broken = false;
        } catch (SQLException e) {
            if (!broken) logger.log(Level.SEVERE, "Votes could not be saved. The next vote tries it again, and rewards of votes that waited come after that", e);
            broken = true;
            takeBack();
            synchronized (changed) { // what changed in the meantime is newer
                voters.forEach(changed::putIfAbsent);
                values.forEach(numbers::putIfAbsent);
                afterwards.addAll(0, written);
            }
            return;
        }
        written.forEach(Runnable::run);
    }

    /** SQLite ends a transaction by itself when the disk is full, and the driver only notices when it is told to. */
    private void takeBack() {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // there was nothing to take back
        }
        try {
            connection.setAutoCommit(true);
        } catch (SQLException ignored) {
            // it is tried again with the next change
        }
    }

    /**
     * Makes a copy of votes.db, looks whether it can be read, and only then removes the oldest ones. Those of each day and
     * those someone asked for are counted by themselves.
     *
     * @param asked whether someone wants it now, even if there is one from today
     * @param done  gets the name of the copy, or null if there is none
     */
    void backUp(Path folder, int keep, boolean asked, Consumer<@Nullable String> done) {
        thread.execute(() -> {
            String name = "votes-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern(asked ? "yyyy-MM-dd-HHmmss" : "yyyy-MM-dd")) + ".db";
            Path copy = folder.resolve(name);
            if (!Files.exists(copy)) {
                try {
                    copyTo(copy);
                } catch (SQLException | IOException e) {
                    logger.log(Level.WARNING, "votes.db could not be copied into backups", e);
                    done.accept(null);
                    return;
                }
            }
            removeOld(folder, asked ? ASKED_COPY : DAILY_COPY, keep);
            done.accept(name);
        });
    }

    /** It only gets its name when it is complete, so a crash leaves nothing that looks like a copy. */
    private void copyTo(Path copy) throws SQLException, IOException {
        Path half = copy.resolveSibling(copy.getFileName() + ".tmp");
        Files.createDirectories(copy.getParent());
        Files.deleteIfExists(half);
        connection.setAutoCommit(true); // a copy cannot be part of a transaction
        try (PreparedStatement make = connection.prepareStatement("VACUUM INTO ?")) {
            make.setString(1, half.toAbsolutePath().toString());
            make.execute();
        }
        try (Connection opened = DriverManager.getConnection("jdbc:sqlite:" + half.toAbsolutePath());
             Statement check = opened.createStatement(); ResultSet result = check.executeQuery("PRAGMA quick_check")) {
            if (!result.next() || !"ok".equals(result.getString(1))) throw new SQLException("the copy is damaged");
            check.executeQuery("SELECT 1 FROM voters LIMIT 1").close(); // an empty file is not damaged either
        }
        Files.move(half, copy, StandardCopyOption.REPLACE_EXISTING);
    }

    private void removeOld(Path folder, Pattern kind, int keep) {
        try (Stream<Path> files = Files.list(folder)) {
            List<Path> all = files.toList();
            List<Path> old = new ArrayList<>(all.stream().filter(file -> kind.matcher(file.getFileName().toString()).matches())
                    .sorted(Comparator.reverseOrder()).skip(Math.max(1, keep)).toList());
            // from a server that stopped in the middle of a copy
            all.stream().filter(file -> file.getFileName().toString().matches("votes-.*\\.db\\.tmp")).forEach(old::add);
            for (Path file : old) {
                try {
                    Files.delete(file);
                } catch (IOException e) {
                    logger.warning("An old copy of votes.db could not be removed from backups: " + e);
                }
            }
        } catch (IOException e) {
            logger.warning("The old copies of votes.db could not be listed: " + e);
        }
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
