package edu.unc.lib.boxc.tools.longleaf;

import java.io.BufferedWriter;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Base64;
import java.util.TreeSet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import edu.unc.lib.boxc.model.api.DatastreamType;
import edu.unc.lib.boxc.model.api.StoragePolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads current content documents from Solr using cursor pagination.
 *
 * @author bbpennel
 */
public class SolrCandidateReader {
    private static final Logger log = LoggerFactory.getLogger(SolrCandidateReader.class);
    private final HttpClient client;
    private final ObjectMapper mapper;

    public SolrCandidateReader() {
        this(HttpClient.newHttpClient(), new ObjectMapper());
    }

    SolrCandidateReader(HttpClient client, ObjectMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    /**
     * Cursor-paginates Solr, writing sorted unique internal-binary candidates and malformed or unknown values.
     *
     * @param baseUrl URL of the access core.
     * @param query Solr query to execute.
     * @param pageSize cursor page size.
     * @param maximumDocuments optional retrieval limit.
     * @param username optional HTTP basic-auth user.
     * @param password optional HTTP basic-auth password.
     * @param output destination for candidate records.
     * @param exceptions destination for malformed or ineligible values.
     * @return count and cursor bounds for the completed scan.
     * @throws IOException if Solr or local files cannot be read or written.
     * @throws InterruptedException if the request thread is interrupted.
     */
    public ScanResult readCandidates(String baseUrl, String query, int pageSize, Integer maximumDocuments,
                                     String username, String password, Path output, Path exceptions)
            throws IOException, InterruptedException {
        Path temporary = Files.createTempFile(output.getParent(), "solr-", ".tmp");
        String cursor = "*";
        int documentCount = 0;
        boolean complete = false;
        try (BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8);
                BufferedWriter errorWriter = Files.newBufferedWriter(exceptions, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            while (!complete && (maximumDocuments == null || documentCount < maximumDocuments)) {
                int rows = maximumDocuments == null ? pageSize : Math.min(pageSize, maximumDocuments - documentCount);
                URI requestUri = URI.create(selectUrl(baseUrl, query, rows, cursor));
                HttpRequest request = buildRequest(requestUri, username, password);
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IOException("Solr returned HTTP " + response.statusCode());
                }
                JsonNode responseJson = mapper.readTree(response.body());
                JsonNode documents = responseJson.path("response").path("docs");
                JsonNode qtimeNode = responseJson.path("responseHeader").path("QTime");
                log.info("Reading solr result page starting at {} which loaded in {}", documentCount, qtimeNode.asInt());
                for (JsonNode document : documents) {
                    documentCount++;
                    emitCandidates(document, writer, errorWriter);
                }
                String nextCursor = responseJson.path("nextCursorMark").asText();
                complete = documents.isEmpty() || nextCursor.equals(cursor);
                cursor = nextCursor;
            }
        }
        ManifestFiles.moveIntoPlace(temporary, output);
        return new ScanResult(documentCount, "*", cursor);
    }

    private HttpRequest buildRequest(URI requestUri, String username, String password) {
        HttpRequest.Builder request = HttpRequest.newBuilder(requestUri)
                .timeout(Duration.ofSeconds(60)).GET();
        if (username != null) {
            String value = username + ":" + (password == null ? "" : password);
            request.header("Authorization", "Basic " + Base64.getEncoder()
                    .encodeToString(value.getBytes(StandardCharsets.UTF_8)));
        }
        return request.build();
    }

    private void emitCandidates(JsonNode document, BufferedWriter writer, BufferedWriter errors) throws IOException {
        String id = document.path("id").asText(null);
        if (id == null) {
            writeError(errors, "", "", "missing document id");
            return;
        }
        try {
            java.util.UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            writeError(errors, id, "", "invalid document UUID");
            return;
        }
        JsonNode datastreams = document.path("datastream");
        if (!datastreams.isArray()) {
            writeError(errors, id, "", "missing datastream field");
            return;
        }
        // TreeSet stores the candidates in sorted order and unique
        TreeSet<String> candidates = new TreeSet<>();
        for (JsonNode value : datastreams) {
            String raw = value.asText();
            int separator = raw.indexOf('|');
            if (separator <= 0) {
                writeError(errors, id, raw, "malformed datastream value");
                continue;
            }
            String[] fields = raw.split("\\|", -1);
            if (fields.length > 6 && !fields[6].isBlank() && !fields[6].equals(id)) {
                continue;
            }
            String datastreamId = fields[0];
            DatastreamType type = DatastreamType.getByIdentifier(datastreamId);
            if (type == null) {
                writeError(errors, id, datastreamId, "unknown datastream");
            } else if (type.getStoragePolicy() == StoragePolicy.INTERNAL) {
                LogicalBinaryIdentifier identifier = new LogicalBinaryIdentifier(id, type.getContainer(), datastreamId);
                candidates.add(identifier.toKey());
            }
        }
        for (String candidate : candidates) {
            writer.write(candidate);
            writer.newLine();
        }
    }

    private String selectUrl(String baseUrl, String query, int rows, String cursor) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return base + "/select?q=" + encode(query) + "&fl=id,datastream&sort=id%20asc&rows=" + rows
                + "&cursorMark=" + encode(cursor) + "&wt=json";
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static void writeError(BufferedWriter writer, String id, String datastream, String reason)
            throws IOException {
        writer.write("solr" + "\t" + LongleafExportReader.clean(id) + "\t" + LongleafExportReader.clean(datastream)
                + "\t" + LongleafExportReader.clean(reason));
        writer.newLine();
    }

    public record ScanResult(int documentCount, String initialCursor, String completionCursor) {
    }
}
