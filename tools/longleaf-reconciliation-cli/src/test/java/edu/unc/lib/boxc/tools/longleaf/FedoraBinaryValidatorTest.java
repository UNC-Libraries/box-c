package edu.unc.lib.boxc.tools.longleaf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

public class FedoraBinaryValidatorTest {
    private static final String REJECTED_KEY = "000000ac-84dd-45cc-be7c-b399eb1a7c7e/datafs/original_file";
    private static final String PENDING_KEY = "000000ad-84dd-45cc-be7c-b399eb1a7c7e/datafs/original_file";
    private HttpServer server;
    private final AtomicInteger requestCount = new AtomicInteger();

    @AfterEach
    public void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void writesRejectedCandidateToProgressAndFinalManifest() throws Exception {
        startServer();
        Path directory = Files.createTempDirectory("fedora-validator-");
        Path candidates = directory.resolve("unregistered-candidates.tsv");
        Path progress = directory.resolve("validation-progress.tsv");
        String uri = baseUrl() + "/missing";
        Files.writeString(candidates, REJECTED_KEY + "\t" + uri + "\n", StandardCharsets.UTF_8);

        FedoraBinaryValidator validator = new FedoraBinaryValidator();
        validator.validateCandidates(candidates, progress, 1, 0, null, null);
        validator.writeFinalManifests(progress, directory.resolve("verified.tsv"),
                directory.resolve("validation-rejected.tsv"));

        assertEquals(List.of("rejected\t" + REJECTED_KEY + "\t" + uri + "\tHTTP 404"),
                Files.readAllLines(progress, StandardCharsets.UTF_8));
        assertEquals(List.of(), Files.readAllLines(directory.resolve("verified.tsv"), StandardCharsets.UTF_8));
        assertEquals(List.of(REJECTED_KEY + "\t" + uri + "\tHTTP 404"),
                Files.readAllLines(directory.resolve("validation-rejected.tsv"), StandardCharsets.UTF_8));
    }

    @Test
    public void rejectsNonFileContentLocations() {
        assertFalse(FedoraBinaryValidator.isFileUri("https://storage.example.org/binary"));
    }

    @Test
    public void stopsValidationWhenFedoraReturnsUnauthorized() throws Exception {
        startServer();
        Path directory = Files.createTempDirectory("fedora-validator-");
        Path candidates = directory.resolve("unregistered-candidates.tsv");
        Path progress = directory.resolve("validation-progress.tsv");
        Files.writeString(candidates, REJECTED_KEY + "\t" + baseUrl() + "/unauthorized\n"
                + PENDING_KEY + "\t" + baseUrl() + "/pending\n", StandardCharsets.UTF_8);

        assertThrows(IOException.class,
                () -> new FedoraBinaryValidator().validateCandidates(candidates, progress, 1, 0, null, null));

        assertEquals(1, requestCount.get());
        assertEquals(List.of(), Files.readAllLines(progress, StandardCharsets.UTF_8));
    }

    @Test
    public void skipsCompletedCandidatesWhenResumingValidation() throws Exception {
        startServer();
        Path directory = Files.createTempDirectory("fedora-validator-");
        Path candidates = directory.resolve("unregistered-candidates.tsv");
        Path progress = directory.resolve("validation-progress.tsv");
        String completedUri = baseUrl() + "/completed";
        String pendingUri = baseUrl() + "/pending";
        Files.writeString(candidates, REJECTED_KEY + "\t" + completedUri + "\n"
                + PENDING_KEY + "\t" + pendingUri + "\n", StandardCharsets.UTF_8);
        Files.writeString(progress, "rejected\t" + REJECTED_KEY + "\t" + completedUri + "\tHTTP 404\n",
                StandardCharsets.UTF_8);

        new FedoraBinaryValidator().validateCandidates(candidates, progress, 1, 0, null, null);

        assertEquals(1, requestCount.get());
        assertEquals(List.of("rejected\t" + REJECTED_KEY + "\t" + completedUri + "\tHTTP 404",
                "verified\t" + PENDING_KEY + "\t" + pendingUri + "\tfile:/storage/pending"),
                Files.readAllLines(progress, StandardCharsets.UTF_8));
    }

    @Test
    public void revalidatesCandidatesWithIncompleteProgressRecords() throws Exception {
        startServer();
        Path directory = Files.createTempDirectory("fedora-validator-");
        Path candidates = directory.resolve("unregistered-candidates.tsv");
        Path progress = directory.resolve("validation-progress.tsv");
        String pendingUri = baseUrl() + "/pending";
        Files.writeString(candidates, PENDING_KEY + "\t" + pendingUri + "\n", StandardCharsets.UTF_8);
        Files.writeString(progress, "verified\t" + PENDING_KEY + "\n", StandardCharsets.UTF_8);

        FedoraBinaryValidator validator = new FedoraBinaryValidator();
        validator.validateCandidates(candidates, progress, 1, 0, null, null);
        validator.writeFinalManifests(progress, directory.resolve("verified.tsv"),
                directory.resolve("validation-rejected.tsv"));

        assertEquals(1, requestCount.get());
        assertEquals(List.of(PENDING_KEY + "\t" + pendingUri + "\tfile:/storage/pending"),
                Files.readAllLines(directory.resolve("verified.tsv"), StandardCharsets.UTF_8));
    }

    private void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/", this::respond);
        server.start();
    }

    private String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    private void respond(HttpExchange exchange) throws IOException {
        requestCount.incrementAndGet();
        if (exchange.getRequestURI().getPath().equals("/pending")) {
            exchange.getResponseHeaders().set("Content-Location", "file:/storage/pending");
            exchange.sendResponseHeaders(200, -1);
        } else if (exchange.getRequestURI().getPath().equals("/unauthorized")) {
            exchange.sendResponseHeaders(401, -1);
        } else {
            exchange.sendResponseHeaders(404, -1);
        }
        exchange.close();
    }
}
