package com.saltgranule.smpcore.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class DefaultFilesTest {

    @TempDir Path dir;
    final Logger log = Logger.getLogger("test");

    void run(Map<String, String> jar, String history) throws Exception {
        DefaultFiles.update(dir, List.of("kits.yml", "quests.yml"),
                n -> jar.containsKey(n) ? new ByteArrayInputStream(jar.get(n).getBytes(StandardCharsets.UTF_8)) : null, history, log);
    }

    @Test
    void uneditedCopiesFollowTheJarAndEditedOnesStay() throws Exception {
        run(Map.of("kits.yml", "a: 1\n", "quests.yml", "q: 1\n"), "");
        assertEquals("a: 1\n", Files.readString(dir.resolve("kits.yml")), "missing files are written");

        Files.writeString(dir.resolve("quests.yml"), "q: 99\n"); // an admin's edit
        run(Map.of("kits.yml", "a: 2\n", "quests.yml", "q: 2\n"), "");
        assertEquals("a: 2\n", Files.readString(dir.resolve("kits.yml")), "unedited: updated");
        assertEquals("q: 99\n", Files.readString(dir.resolve("quests.yml")), "edited: kept");

        run(Map.of("kits.yml", "a: 3\n", "quests.yml", "q: 3\n"), "");
        assertEquals("a: 3\n", Files.readString(dir.resolve("kits.yml")), "and again on the next version");
    }

    @Test
    void copiesFromBeforeTheRecordAreRecognisedByHistory() throws Exception {
        Files.writeString(dir.resolve("kits.yml"), "old: 1\r\n"); // written by an older plugin on Windows
        Files.writeString(dir.resolve("quests.yml"), "custom: 1\n");
        String history = "kits.yml " + DefaultFiles.fingerprint("old: 1\n") + "\nquests.yml " + DefaultFiles.fingerprint("old: 1\n") + "\n";
        run(Map.of("kits.yml", "new: 1\n", "quests.yml", "new: 1\n"), history);
        assertEquals("new: 1\n", Files.readString(dir.resolve("kits.yml")));
        assertEquals("custom: 1\n", Files.readString(dir.resolve("quests.yml")));
    }
}
