package com.saltgranule.smpcore.skills;

import com.saltgranule.smpcore.core.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class SkillsTest {

    @TempDir Path dir;

    @Test
    void bonusesBuildUpInsteadOfRolling() {
        var meter = new java.util.HashMap<String, Double>();
        int paid = 0;
        for (int i = 1; i <= 100; i++) {
            int now = SkillCurve.payout(meter, "mining", 0.12);
            if (i < 9) assertEquals(0, now, "level 10 (0.12 per ore) pays nothing for the first 8 ores");
            paid += now;
        }
        assertEquals(12, paid, "and exactly 12 extra drops per 100 ores, with no luck involved");
        assertEquals(2, SkillCurve.payout(meter, "mining", 2.0), "a bonus over 1 pays more than one at once");
        assertEquals(0, SkillCurve.payout(meter, "none", 0), "no bonus, no meter");
        assertFalse(meter.containsKey("none"));
    }

    @Test
    void oldSkillsMoveToTheirMcmmoNames() throws Exception {
        UUID p = UUID.randomUUID();
        Database db = new Database("jdbc:sqlite:" + dir.resolve("m.db"), Logger.getLogger("test"));
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE skills (player TEXT NOT NULL, skill TEXT NOT NULL, xp INTEGER NOT NULL, PRIMARY KEY (player, skill))");
                st.execute("INSERT INTO skills VALUES ('" + p + "', 'brawler', 10), ('" + p + "', 'farming', 20), ('" + p + "', 'combat', 30), ('" + p + "', 'mining', 40)");
            }
        });
        var store = new SkillStore(db, 100);
        assertEquals(10, store.xp(p, "unarmed"));
        assertEquals(20, store.xp(p, "herbalism"));
        assertEquals(30, store.xp(p, "swords"), "combat XP goes to swords...");
        assertEquals(30, store.xp(p, "axes"), "...and to axes");
        assertEquals(40, store.xp(p, "mining"));
        assertEquals(0, store.xp(p, "combat"));
        db.close();

        Database again = new Database("jdbc:sqlite:" + dir.resolve("m.db"), Logger.getLogger("test"));
        assertEquals(30, new SkillStore(again, 100).xp(p, "axes"), "a second startup changes nothing");
        again.close();
    }

    @Test
    void curveLevels() {
        var curve = new SkillCurve(20, 1.5, 100);
        assertEquals(0, curve.level(0));
        assertEquals(0, curve.level(19));
        assertEquals(1, curve.level(20));                  // ceil(20 × 1^1.5)
        assertEquals(2, curve.level(20 + 57));             // + ceil(20 × 2^1.5) = 57
        assertTrue(curve.level(Long.MAX_VALUE) > 100);       // levels never stop
        assertEquals(1.0, curve.progress(500));              // but bonuses do
        assertEquals(curve.start(101), curve.next(100));
        assertTrue(curve.start(100) > 700_000 && curve.start(100) < 900_000, "max level takes a long grind: " + curve.start(100));
        assertEquals(0.5, curve.progress(50));
    }

    @Test
    void xpIsCappedPerMinuteAndSurvivesRestart() throws Exception {
        UUID p = UUID.randomUUID();
        Database db = new Database("jdbc:sqlite:" + dir.resolve("s.db"), Logger.getLogger("test"));
        var store = new SkillStore(db, 100);

        assertEquals(60, store.add(p, "mining", 60, 0));
        assertEquals(40, store.add(p, "mining", 60, 30_000));   // only 40 left this minute
        assertEquals(0, store.add(p, "mining", 5, 59_999));
        assertEquals(10, store.add(p, "woodcutting", 10, 59_999)); // separate cap per skill
        assertEquals(5, store.add(p, "mining", 5, 60_000));     // new minute
        assertEquals(195, store.add(p, "mining", 500, 60_000, 2)); // a 2x XP event doubles the cap to 200
        assertEquals(300, store.xp(p, "mining"));
        store.flush();
        db.close();

        Database reopened = new Database("jdbc:sqlite:" + dir.resolve("s.db"), Logger.getLogger("test"));
        var reloaded = new SkillStore(reopened, 100);
        assertEquals(300, reloaded.xp(p, "mining"));
        assertEquals(10, reloaded.xp(p, "woodcutting"));
        reopened.close();
    }
}
