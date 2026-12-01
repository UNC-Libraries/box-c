package edu.unc.lib.boxc.tools.longleaf;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Produces the merge result and stable handoff files.
 *
 * @author bbpennel
 */
public class ReconciliationManifestWriter {
    private final ObjectMapper mapper = new ObjectMapper();

    /**
     * Writes candidates that are absent from the normalized Longleaf inventory.
     *
     * @param registered sorted normalized Longleaf keys.
     * @param candidates sorted Solr candidate records.
     * @param fedoraBaseUri Fedora base URI used to construct candidate URIs.
     * @param output destination for unregistered candidate records.
     * @throws IOException if an inventory or manifest cannot be read or written.
     */
    public void writeUnregisteredCandidates(Path registered, Path candidates, String fedoraBaseUri, Path output)
            throws IOException {
        Path temporary = Files.createTempFile(output.getParent(), "unregistered-candidates-", ".tmp");
        try (BufferedReader registeredReader = Files.newBufferedReader(registered, StandardCharsets.UTF_8);
                BufferedReader candidateReader = Files.newBufferedReader(candidates, StandardCharsets.UTF_8);
                BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
            String registeredKey = registeredReader.readLine();
            String candidate;
            while ((candidate = candidateReader.readLine()) != null) {
                String key = firstColumn(candidate);
                while (registeredKey != null && registeredKey.compareTo(key) < 0) {
                    registeredKey = registeredReader.readLine();
                }
                if (!key.equals(registeredKey)) {
                    String[] parts = candidate.split("\t", -1);
                    LogicalBinaryIdentifier identifier = LogicalBinaryIdentifier.parseKey(key);
                    writer.write(key + "\t" + parts[1] + "\t" + parts[2] + "\t"
                            + identifier.toFedoraUri(fedoraBaseUri));
                    writer.newLine();
                }
            }
        }
        ManifestFiles.moveIntoPlace(temporary, output);
    }

    /**
     * Extracts, sorts, and deduplicates verified Fedora URIs for AMQ submission.
     *
     * @param verified verified manifest records.
     * @param output destination for one URI per line.
     * @throws IOException if a manifest cannot be read or written.
     */
    public void writeRegistrationInput(Path verified, Path output) throws IOException {
        Path raw = Files.createTempFile(output.getParent(), "registration-", ".tmp");
        try (BufferedReader reader = Files.newBufferedReader(verified, StandardCharsets.UTF_8);
                BufferedWriter writer = Files.newBufferedWriter(raw, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split("\t", -1);
                if (parts.length >= 2) {
                    writer.write(parts[1]);
                    writer.newLine();
                }
            }
        }
        ManifestFiles.sortDistinct(raw, output);
        Files.deleteIfExists(raw);
    }

    /**
     * Combines input and Fedora-validation failures into a sorted rejection report.
     *
     * @param inputExceptions malformed Longleaf or Solr records.
     * @param validationRejected failed Fedora validations.
     * @param output destination for the combined report.
     * @throws IOException if a report cannot be read or written.
     */
    public void mergeRejectedRecords(Path inputExceptions, Path validationRejected, Path output) throws IOException {
        Path raw = Files.createTempFile(output.getParent(), "rejected-", ".tmp");
        try (BufferedWriter writer = Files.newBufferedWriter(raw, StandardCharsets.UTF_8)) {
            copy(inputExceptions, writer);
            copy(validationRejected, writer);
        }
        ManifestFiles.sortDistinct(raw, output);
        Files.deleteIfExists(raw);
    }

    /**
     * Writes JSON and text summaries with a timestamp for a completed or partial run.
     *
     * @param output output directory for summary files.
     * @param values configuration and count values to record.
     * @throws IOException if a summary cannot be written.
     */
    public void writeSummary(Path output, Map<String, Object> values) throws IOException {
        Map<String, Object> summary = new LinkedHashMap<>(values);
        summary.put("runTimestamp", Instant.now().toString());
        mapper.writerWithDefaultPrettyPrinter().writeValue(output.resolve("summary.json").toFile(), summary);
        StringBuilder text = new StringBuilder();
        summary.forEach((key, value) -> text.append(key).append(": ").append(value).append('\n'));
        Files.writeString(output.resolve("summary.txt"), text.toString(), StandardCharsets.UTF_8);
    }

    static long countLines(Path file) throws IOException {
        if (!Files.exists(file)) {
            return 0;
        }
        try (var lines = Files.lines(file, StandardCharsets.UTF_8)) {
            return lines.count();
        }
    }

    private static void copy(Path source, BufferedWriter writer) throws IOException {
        if (!Files.exists(source)) {
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(source, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                writer.write(line);
                writer.newLine();
            }
        }
    }

    private static String firstColumn(String value) {
        int separator = value.indexOf('\t');
        return separator == -1 ? value : value.substring(0, separator);
    }
}
