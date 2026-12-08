package com.saltgranule.smpcore.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseBackupTest {

    @TempDir Path dir;

    @Test
    void backupHoldsEarlierWritesAndKeepsTheNewest() throws Exception {
        Database db = new Database("jdbc:sqlite:" + dir.resolve("data.db"), Logger.getLogger("test"));
        db.runNow(c -> c.createStatement().execute("CREATE TABLE t (v INTEGER)"));
        db.write(c -> c.createStatement().execute("INSERT INTO t VALUES (42)"));
        File backups = dir.resolve("backups").toFile();
        for (int i = 0; i < 3; i++) {
            db.backup(backups, 2);
            db.write(c -> { try { Thread.sleep(5); } catch (InterruptedException ignored) { } }); // distinct millisecond names
        }
        db.close();

        File[] copies = backups.listFiles();
        assertEquals(2, copies.length);
        Database copy = new Database("jdbc:sqlite:" + copies[0], Logger.getLogger("test"));
        int[] value = {0};
        copy.runNow(c -> {
            var rs = c.createStatement().executeQuery("SELECT v FROM t");
            rs.next();
            value[0] = rs.getInt(1);
        });
        copy.close();
        assertEquals(42, value[0]);
    }
}
