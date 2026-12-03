package edu.unc.lib.boxc.tools.longleaf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import picocli.CommandLine;

public class ReconcileCommandTest {
    private static final String ID = "000000ad-84dd-45cc-be7c-b399eb1a7c7e";
    private HttpServer server;
    private int solrRequestCount;

    @AfterEach
    public void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void normalizesLongleafPathsAndBuildsFedoraUris() {
        LongleafExportReader reader = new LongleafExportReader();
        LogicalBinaryIdentifier identifier = reader.normalize("/storage/00/00/00/ad/" + ID
                + "/datafs/original_file", "/storage");
        assertEquals(ID + "/datafs/original_file", identifier.toKey());
        assertEquals("https://fedora.example/rest/content/00/00/00/ad/" + ID + "/datafs/original_file",
                identifier.toFedoraUri("https://fedora.example/rest").toString());
        assertThrows(IllegalArgumentException.class,
                () -> reader.normalize("/other/aa/bb/cc/dd/" + ID + "/datafs/original_file", "/storage"));
    }

    @Test
    public void rejectsLongleafExportsThatAreNotOrderedByFilePath() throws Exception {
        LongleafExportReader reader = new LongleafExportReader();
        Path directory = Files.createTempDirectory("longleaf-export-");
        Path export = directory.resolve("paths.txt");
        Files.writeString(export, "/storage/00/00/00/ad/" + ID + "/datafs/original_file\n"
                + "/storage/00/00/00/ac/000000ac-84dd-45cc-be7c-b399eb1a7c7e/datafs/original_file\n",
                StandardCharsets.UTF_8);

        assertThrows(IOException.class, () -> reader.readInventory(export, "/storage", directory.resolve("inventory.txt"),
                directory.resolve("exceptions.tsv")));
    }

    @Test
    public void reconcilesWithSolrAndFedoraFixtures() throws Exception {
        startServer();
        Path directory = Files.createTempDirectory("longleaf-reconcile-");
        Path export = directory.resolve("paths.txt");
        Files.writeString(export, "/storage/00/00/00/ad/" + ID + "/datafs/original_file\n", StandardCharsets.UTF_8);

        int result = new CommandLine(new LongleafReconciliationCli()).execute("reconcile", "--solr-url", baseUrl()
                + "/solr/access", "--longleaf-export", export.toString(), "--longleaf-storage-root", "/storage",
                "--fcrepo-base-uri", baseUrl() + "/rest", "--output", directory.toString());

        assertEquals(0, result);
        assertEquals(List.of(ID + "/datafs/techmd_fits"),
                Files.readAllLines(directory.resolve("solr-candidates.txt"), StandardCharsets.UTF_8));
        assertEquals(List.of(baseUrl() + "/rest/content/00/00/00/ad/" + ID + "/datafs/techmd_fits"),
                Files.readAllLines(directory.resolve("registration-input.txt"), StandardCharsets.UTF_8));
        assertEquals(List.of(), Files.readAllLines(directory.resolve("rejected.tsv"), StandardCharsets.UTF_8));
        assertEquals(2, solrRequestCount);
    }

    @Test
    public void reconcilesUsingPropertiesFile() throws Exception {
        startServer();
        Path directory = Files.createTempDirectory("longleaf-reconcile-config-");
        Path export = directory.resolve("paths.txt");
        Path output = directory.resolve("output");
        Path config = directory.resolve("reconcile.properties");
        Files.writeString(export, "/storage/00/00/00/ad/" + ID + "/datafs/original_file\n", StandardCharsets.UTF_8);
        Files.writeString(config, "solr.url=" + baseUrl() + "/solr/access\n"
                + "longleaf.export=" + export + "\n"
                + "longleaf.storageRoot=/storage\n"
                + "fcrepo.baseUri=" + baseUrl() + "/rest\n"
                + "output=" + output + "\n", StandardCharsets.UTF_8);

        int result = new CommandLine(new LongleafReconciliationCli()).execute("--config", config.toString(), "reconcile");

        assertEquals(0, result);
        assertEquals(List.of(baseUrl() + "/rest/content/00/00/00/ad/" + ID + "/datafs/techmd_fits"),
                Files.readAllLines(output.resolve("registration-input.txt"), StandardCharsets.UTF_8));
        assertEquals(2, solrRequestCount);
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
        String path = exchange.getRequestURI().getPath();
        if (path.equals("/solr/access/select")) {
            solrRequestCount++;
            String query = exchange.getRequestURI().getQuery();
            String docs;
            if (query.contains("cursorMark=*")) {
                docs = "[{\"id\":\"" + ID + "\",\"datastream\":[\"techmd_fits|x|x|x|x|x||\","
                        + "\"original_file|x|x|x|x|x|19f02d58-7bb8-4b9d-b79b-953d77460da9|\",\"jp2|x\"]}]";
            } else if (query.contains("cursorMark=next")) {
                docs = "[]";
            } else {
                exchange.sendResponseHeaders(400, -1);
                exchange.close();
                return;
            }
            byte[] body = ("{\"response\":{\"docs\":" + docs + "},\"nextCursorMark\":\"next\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
            return;
        }
        if (path.endsWith("/techmd_fits")) {
            exchange.getResponseHeaders().set("Content-Location", "file:/storage/00/00/00/ad/" + ID
                    + "/datafs/techmd_fits.20261130");
            exchange.sendResponseHeaders(200, -1);
        } else {
            exchange.sendResponseHeaders(404, -1);
        }
        exchange.close();
    }
}
