package edu.unc.lib.boxc.tools.longleaf;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Validates unregistered candidates against Fedora and persists per-candidate progress.
 *
 * @author bbpennel
 */
public class FedoraBinaryValidator {
    private static final Logger log = LoggerFactory.getLogger(FedoraBinaryValidator.class);
    private final HttpClient client;
    private final static Duration TIMEOUT = Duration.ofSeconds(60);
    private final static int LOG_RATE = 1000;

    public FedoraBinaryValidator() {
        this(HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build());
    }

    FedoraBinaryValidator(HttpClient client) {
        this.client = client;
    }

    /**
     * Validates unregistered candidates with bounded concurrent HEAD requests and appends durable progress records.
     *
     * @param unregisteredCandidates path to file containing unregistered candidate records.
     * @param progress Path where append-only validation result records log will be written.
     * @param concurrency maximum in-flight Fedora requests.
     * @param retryCount number of retries for connection failures and 5xx responses.
     * @param username optional HTTP basic-auth user.
     * @param password optional HTTP basic-auth password.
     * @throws IOException if progress cannot be read or written.
     * @throws InterruptedException if validation is interrupted.
     */
    public void validateCandidates(Path unregisteredCandidates, Path progress, int concurrency, int retryCount,
                                   String username, String password)
            throws IOException, InterruptedException {
        Set<String> completed = completedKeys(progress);
        ExecutorService workers = Executors.newFixedThreadPool(concurrency);
        ExecutorCompletionService<Void> completedTasks = new ExecutorCompletionService<>(workers);
        int inFlight = 0;
        AtomicInteger submitted = new AtomicInteger(0);
        try (BufferedWriter writer = Files.newBufferedWriter(progress, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            // Read through the list of candidates and concurrently look them up in fedora
            try (BufferedReader reader = Files.newBufferedReader(unregisteredCandidates, StandardCharsets.UTF_8)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String[] parts = line.split("\t", -1);
                    if (parts.length < 2 || completed.contains(parts[0])) {
                        continue;
                    }
                    // Submit task to look up fedora object
                    completedTasks.submit(() -> {
                        validateOne(parts[0], parts[1], retryCount, username, password, writer);
                        if (submitted.incrementAndGet() % LOG_RATE == 0) {
                            log.info("Validated {} candidates", submitted.get());
                        }
                        return null;
                    });
                    inFlight++;
                    if (inFlight == concurrency) {
                        awaitTask(completedTasks.take());
                        inFlight--;
                    }
                }
            }
            workers.shutdown();
            if (!workers.awaitTermination(7, TimeUnit.DAYS)) {
                throw new IOException("Fedora validation did not complete");
            }
            while (inFlight > 0) {
                awaitTask(completedTasks.take());
                inFlight--;
            }
        } finally {
            workers.shutdownNow();
        }
    }

    private void awaitTask(Future<Void> future) throws IOException, InterruptedException {
        try {
            future.get();
        } catch (ExecutionException e) {
            throw new IOException("Fedora validation failed", e.getCause());
        }
    }

    /**
     * Separates persisted validation progress into verified and rejected manifests.
     *
     * @param progress append-only validation result records.
     * @param verified destination for successful validations.
     * @param rejected destination for failed validations.
     * @throws IOException if progress or output manifests cannot be read or written.
     */
    public void writeFinalManifests(Path progress, Path verified, Path rejected) throws IOException {
        Path verifiedRaw = Files.createTempFile(verified.getParent(), "verified-", ".tmp");
        Path rejectedRaw = Files.createTempFile(rejected.getParent(), "rejected-", ".tmp");
        try (BufferedWriter verifiedWriter = Files.newBufferedWriter(verifiedRaw, StandardCharsets.UTF_8);
                BufferedWriter rejectedWriter = Files.newBufferedWriter(rejectedRaw, StandardCharsets.UTF_8)) {
            if (Files.exists(progress)) {
                try (BufferedReader reader = Files.newBufferedReader(progress, StandardCharsets.UTF_8)) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        String[] parts = line.split("\t", -1);
                        if (!isCompleteProgressRecord(parts)) {
                            continue;
                        }
                        if ("verified".equals(parts[0])) {
                            verifiedWriter.write(line.substring("verified\t".length()));
                            verifiedWriter.newLine();
                        } else {
                            rejectedWriter.write(line.substring("rejected\t".length()));
                            rejectedWriter.newLine();
                        }
                    }
                }
            }
        }
        ManifestFiles.moveIntoPlace(verifiedRaw, verified);
        ManifestFiles.moveIntoPlace(rejectedRaw, rejected);
    }

    private Set<String> completedKeys(Path progress) throws IOException {
        Set<String> keys = new HashSet<>();
        if (!Files.exists(progress)) {
            return keys;
        }
        try (BufferedReader reader = Files.newBufferedReader(progress, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split("\t", -1);
                if (isCompleteProgressRecord(parts)) {
                    keys.add(parts[1]);
                }
            }
        }
        return keys;
    }

    private static boolean isCompleteProgressRecord(String[] parts) {
        return parts.length >= 4 && ("verified".equals(parts[0]) || "rejected".equals(parts[0]))
                && !parts[1].isBlank() && !parts[2].isBlank() && !parts[3].isBlank();
    }

    private void validateOne(String key, String uri, int retryCount, String username, String password,
            BufferedWriter writer) {
        String result;
        for (int attempt = 0;; attempt++) {
            try {
                HttpRequest request = buildRequest(uri, username, password);
                HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
                if (response.statusCode() == 401) {
                    throw new AuthenticationException(uri, username);
                }
                if (response.statusCode() >= 500 && attempt < retryCount) {
                    continue;
                }
                String location = response.headers().firstValue("Content-Location").orElse(null);
                if (response.statusCode() >= 200 && response.statusCode() < 300 && isFileUri(location)) {
                    result = "verified\t" + key + "\t" + uri + "\t" + location;
                } else {
                    String reason = response.statusCode() < 200 || response.statusCode() >= 300
                            ? "HTTP " + response.statusCode()
                            : "missing or invalid file: Content-Location";
                    result = "rejected\t" + key + "\t" + uri + "\t" + reason;
                }
                break;
            } catch (AuthenticationException e) {
                throw e;
            } catch (Exception e) {
                if (attempt < retryCount) {
                    continue;
                }
                result = "rejected\t" + key + "\t" + uri + "\t" + LongleafExportReader.clean(e.toString());
                break;
            }
        }
        synchronized (writer) {
            try {
                writer.write(result);
                writer.newLine();
                writer.flush();
            } catch (IOException e) {
                throw new IllegalStateException("Unable to write validation progress", e);
            }
        }
    }

    private HttpRequest buildRequest(String uri, String username, String password) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(uri)).timeout(TIMEOUT)
                .method("HEAD", HttpRequest.BodyPublishers.noBody());
        if (username != null) {
            String credentials = username + ":" + (password == null ? "" : password);
            request.header("Authorization", "Basic " + java.util.Base64.getEncoder()
                    .encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
        }
        return request.build();
    }

    static boolean isFileUri(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            return "file".equalsIgnoreCase(URI.create(value).getScheme());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static class AuthenticationException extends RuntimeException {
        private AuthenticationException(String uri, String username) {
            super("Fedora authentication failed with HTTP 401 to " + uri + " for user " + username);
        }
    }
}
