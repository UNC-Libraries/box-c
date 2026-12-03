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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Produces the merge result and stable handoff files.
 *
 * @author bbpennel
 */
public class ReconciliationManifestWriter {
    private static final Logger log = LoggerFactory.getLogger(ReconciliationManifestWriter.class);
    private final ObjectMapper mapper = new ObjectMapper();

    /**
     * Writes candidates that are absent from the normalized Longleaf inventory.
     *
     * @param registered Path to file containing sorted normalized Longleaf keys.
     * @param candidates Path to file containing sorted Solr candidate keys.
     * @param fedoraBaseUri Fedora base URI used to construct candidate URIs.
     * @param output destination for unregistered candidate records.
     * @throws IOException if an inventory or manifest cannot be read or written.
     */
    public void writeUnregisteredCandidates(Path registered, Path candidates, String fedoraBaseUri, Path output)
            throws IOException {
        int unregisterdCount = 0;
        int candidateCount = 0;
        Path temporary = Files.createTempFile(output.getParent(), "unregistered-candidates-", ".tmp");
        try (BufferedReader registeredReader = Files.newBufferedReader(registered, StandardCharsets.UTF_8);
                BufferedReader candidateReader = Files.newBufferedReader(candidates, StandardCharsets.UTF_8);
                BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
            String registeredKey = registeredReader.readLine();
            String candidate;
            // Looping through solr candidates to see if longleaf already has them registered
            while ((candidate = candidateReader.readLine()) != null) {
                candidateCount++;
                // Keep reading through registered files until we find one that matches a candidate, or is after
                while (registeredKey != null && registeredKey.compareTo(candidate) < 0) {
                    registeredKey = registeredReader.readLine();
                }
                // Solr candidate was not found in longleaf, so it potentially needs to be registered
                if (!candidate.equals(registeredKey)) {
                    LogicalBinaryIdentifier identifier = LogicalBinaryIdentifier.parseKey(candidate);
                    writer.write(candidate + "\t" + identifier.toFedoraUri(fedoraBaseUri));
                    writer.newLine();
                    unregisterdCount++;
                }
            }
        }
        ManifestFiles.moveIntoPlace(temporary, output);
        log.info("Wrote {} unregistered candidates from original set of {} candidates",
                unregisterdCount, candidateCount);
    }

    /**
     * Extracts verified Fedora URIs for AMQ submission.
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
        ManifestFiles.moveIntoPlace(raw, output);
    }

    /**
     * Combines input and Fedora-validation failures into a rejection report.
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
        ManifestFiles.moveIntoPlace(raw, output);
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

}
