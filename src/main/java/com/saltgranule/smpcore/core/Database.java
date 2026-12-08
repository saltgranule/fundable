package com.saltgranule.smpcore.core;

import org.sqlite.SQLiteDataSource;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * One SQLite connection. Writes run in order on a single background thread,
 * each inside its own transaction. Reads happen once at startup, before the server ticks.
 */
public final class Database implements AutoCloseable {

    @FunctionalInterface
    public interface SqlTask {
        void run(Connection conn) throws SQLException;
    }

    private final Connection conn;
    private final Logger log;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "SMPCore-DB"));

    public Database(String jdbcUrl, Logger log) throws SQLException {
        this.log = log;
        var ds = new SQLiteDataSource();
        ds.setUrl(jdbcUrl);
        conn = ds.getConnection();
        try (var st = conn.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("PRAGMA foreign_keys=ON");
        }
    }

    /** Runs immediately on the calling thread. Only for startup (schema + loading). */
    public void runNow(SqlTask task) throws SQLException {
        task.run(conn);
    }

    /** Queues a write on the DB thread; all statements in the task commit together or not at all. */
    public void write(SqlTask task) {
        writer.execute(() -> {
            try {
                conn.setAutoCommit(false);
                task.run(conn);
                conn.commit();
            } catch (SQLException e) {
                log.log(Level.SEVERE, "Database write failed, rolled back", e);
                try { conn.rollback(); } catch (SQLException ignored) { }
            } finally {
                try { conn.setAutoCommit(true); } catch (SQLException ignored) { }
            }
        });
    }

    /**
     * Copies the database to dir/data-<time>.db, keeping the newest `keep` copies. Runs on the DB thread,
     * so the copy includes every write queued before it.
     */
    public void backup(java.io.File dir, int keep) {
        writer.execute(() -> {
            dir.mkdirs();
            var out = new java.io.File(dir, "data-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS")) + ".db");
            try (var st = conn.createStatement()) {
                // sqlite-jdbc's online backup command; unlike VACUUM INTO it works while other statements are open.
                st.executeUpdate("backup to \"" + out.getAbsolutePath() + "\"");
            } catch (SQLException e) {
                log.log(Level.WARNING, "Database backup failed", e);
                return;
            }
            var copies = dir.listFiles((d, name) -> name.startsWith("data-") && name.endsWith(".db"));
            if (copies == null) return;
            java.util.Arrays.sort(copies, java.util.Comparator.comparing(java.io.File::getName).reversed()); // the name sorts by time
            for (int i = keep; i < copies.length; i++) {
                if (!copies[i].delete()) log.warning("Could not delete old backup " + copies[i].getName());
            }
        });
    }

    /** Finishes every queued write, then closes. */
    @Override
    public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(30, TimeUnit.SECONDS)) log.severe("Database writes did not finish within 30s");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try { conn.close(); } catch (SQLException e) { log.log(Level.WARNING, "Closing database failed", e); }
    }
}
