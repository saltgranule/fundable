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
