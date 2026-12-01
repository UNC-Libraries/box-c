package edu.unc.lib.boxc.tools.longleaf;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Streams Longleaf's storage export into normalized logical keys.
 *
 * @author bbpennel
 */
public class LongleafExportReader {
    /**
     * Streams an export ordered by file path, normalizes valid storage paths, and atomically publishes keys.
     *
     * @param export UTF-8 Longleaf storage export.
     * @param storageRoot required prefix for valid export paths.
     * @param output destination for normalized keys.
     * @param exceptions destination for malformed-path records.
     * @throws IOException if an input or output file cannot be read or written.
     */
    public void readInventory(Path export, String storageRoot, Path output, Path exceptions) throws IOException {
        String root = trimTrailingSlash(storageRoot);
        Path temporary = Files.createTempFile(output.getParent(), "longleaf-", ".tmp");
        String previousKey = null;
        try (BufferedReader reader = Files.newBufferedReader(export, StandardCharsets.UTF_8);
                BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8);
                BufferedWriter errorWriter = Files.newBufferedWriter(exceptions, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                try {
                    String key = normalize(line, root).toKey();
                    if (previousKey != null && key.compareTo(previousKey) <= 0) {
                        throw new IOException("Longleaf export must contain unique file paths ordered" +
                                " by file_path ASC, found duplicate key: " + key + " previous key: " + previousKey);
                    }
                    writer.write(key);
                    writer.newLine();
                    previousKey = key;
                } catch (IllegalArgumentException e) {
                    errorWriter.write("longleaf\t\t\t" + clean(e.getMessage()));
                    errorWriter.newLine();
                }
            }
        }
        ManifestFiles.moveIntoPlace(temporary, output);
    }

    LogicalBinaryIdentifier normalize(String path, String root) {
        if (!path.startsWith(root + "/")) {
            throw new IllegalArgumentException("outside configured storage root: " + path);
        }
        String[] parts = path.substring(root.length() + 1).split("/", -1);
        if (parts.length != 7) {
            throw new IllegalArgumentException("expected four hash segments, UUID, container, and datastream: " + path);
        }
        String uuid;
        try {
            uuid = UUID.fromString(parts[4]).toString();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("invalid UUID: " + path);
        }
        String uuidHash = uuid.replace("-", "");
        for (int index = 0; index < 4; index++) {
            if (!parts[index].equals(uuidHash.substring(index * 2, index * 2 + 2))) {
                throw new IllegalArgumentException("UUID hash segments do not match UUID: " + path);
            }
        }
        return new LogicalBinaryIdentifier(parts[4], parts[5], parts[6]);
    }

    private static String trimTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    static String clean(String value) {
        return value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }
}
