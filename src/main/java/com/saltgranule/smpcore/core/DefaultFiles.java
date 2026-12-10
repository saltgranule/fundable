package com.saltgranule.smpcore.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Keeps the server's copies of the feature config files (kits.yml, quests.yml...) current. A copy still exactly as some
 * version of the plugin shipped it was never edited, so it's replaced by this jar's version; an edited copy is left alone.
 * Each file's fingerprint is recorded when it's written, and shipped-history.txt holds the versions shipped before that.
 */
public final class DefaultFiles {

    private static final String RECORD = "shipped-defaults.txt";

    private DefaultFiles() { }

    /**
     * @param jar reads a resource from the jar (null if missing); {@code history} is shipped-history.txt's text
     */
    public static void update(Path folder, List<String> names, Function<String, InputStream> jar, String history, Logger log) throws IOException {
        Files.createDirectories(folder);
        Path recordFile = folder.resolve(RECORD);
        Properties record = new Properties();
        if (Files.exists(recordFile)) try (var in = Files.newBufferedReader(recordFile)) {
            record.load(in);
        }
        for (String name : names) {
            String shipped;
            try (InputStream in = jar.apply(name)) {
                if (in == null) continue;
                shipped = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            Path file = folder.resolve(name);
            if (Files.exists(file)) {
                String current;
                try {
                    current = Files.readString(file);
                } catch (java.nio.charset.MalformedInputException e) {
                    continue; // not UTF-8, so someone saved it by hand: theirs to keep
                }
                Set<String> known = known(history, name);
                if (record.getProperty(name) != null) known.add(record.getProperty(name));
                if (fingerprint(current).equals(fingerprint(shipped))) {
                    record.setProperty(name, fingerprint(shipped));
                    continue;
                }
                if (!known.contains(fingerprint(current))) continue; // someone edited it: theirs to keep
                log.info("Updated " + name + " to this version's defaults (the old copy was never edited)");
            }
            Files.writeString(file, shipped);
            record.setProperty(name, fingerprint(shipped));
        }
        try (var out = Files.newBufferedWriter(recordFile)) {
            record.store(out, "Fingerprints of the config files as SMPCore wrote them, so unedited copies can be updated. Don't edit.");
        }
    }

    /** Fingerprints of the versions of {@code name} shipped before the record existed ("name fingerprint" per line). */
    static Set<String> known(String history, String name) {
        Set<String> known = new HashSet<>();
        for (String line : history.split("\n")) {
            String[] parts = line.trim().split(" ");
            if (parts.length == 2 && parts[0].equals(name)) known.add(parts[1]);
        }
        return known;
    }

    /** SHA-256 of the text, ignoring line endings and trailing spaces, so a Windows and a Linux copy match. */
    static String fingerprint(String text) {
        StringBuilder normal = new StringBuilder();
        for (String line : text.replace("\r", "").split("\n")) normal.append(line.stripTrailing()).append('\n');
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(normal.toString().strip().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every JVM has SHA-256
        }
    }
}
