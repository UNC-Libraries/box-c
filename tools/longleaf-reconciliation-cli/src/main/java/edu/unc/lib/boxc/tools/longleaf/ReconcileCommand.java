package edu.unc.lib.boxc.tools.longleaf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;

import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Executes the staged Longleaf reconciliation workflow.
 *
 * @author bbpennel
 */
@Command(name = "reconcile", mixinStandardHelpOptions = true,
        description = "Find indexed internal binaries absent from a Longleaf export.")
public class ReconcileCommand implements Callable<Integer> {
    private static final Logger log = LoggerFactory.getLogger(ReconcileCommand.class);

    @ParentCommand
    private LongleafReconciliationCli parent;

    @Option(names = "--solr-url")
    private String solrUrl;
    @Option(names = "--solr-query")
    private String solrQuery;
    @Option(names = "--solr-page-size")
    private Integer solrPageSize;
    @Option(names = "--solr-username")
    private String solrUsername;
    @Option(names = "--solr-password")
    private String solrPassword;
    @Option(names = "--longleaf-export")
    private Path longleafExport;
    @Option(names = "--longleaf-storage-root")
    private String longleafStorageRoot;
    @Option(names = "--fcrepo-base-uri")
    private String fcrepoBaseUri;
    @Option(names = "--fcrepo-username")
    private String fcrepoUsername;
    @Option(names = "--fcrepo-password")
    private String fcrepoPassword;
    @Option(names = "--fcrepo-retry-count")
    private Integer fcrepoRetryCount;
    @Option(names = "--max-concurrent-requests")
    private Integer maxConcurrentRequests;
    @Option(names = "--max-solr-documents")
    private Integer maxSolrDocuments;
    @Option(names = "--output")
    private Path output;
    @Option(names = "--skip-fedora-validation")
    private boolean skipFedoraValidation;

    /**
     * Runs reusable inventory stages, Fedora validation, and final manifest generation.
     *
     * @return process exit code.
     * @throws Exception if configuration, external reads, or local manifest writes fail.
     */
    @Override
    public Integer call() throws Exception {
        String resolvedSolrUrl = required("solr.url", solrUrl);
        Path resolvedExport = Path.of(required("longleaf.export", pathValue(longleafExport)));
        String resolvedStorageRoot = required("longleaf.storageRoot", longleafStorageRoot);
        String resolvedFedoraBase = required("fcrepo.baseUri", fcrepoBaseUri);
        Path resolvedOutput = Path.of(required("output", pathValue(output)));
        Files.createDirectories(resolvedOutput);

        String query = parent.configuration("solr.query", solrQuery, "*:*");
        int pageSize = integer("solr.pageSize", solrPageSize, 500);
        Integer limit = integerOrNull("solr.maxDocuments", maxSolrDocuments);
        int concurrency = integer("fcrepo.maxConcurrentRequests", maxConcurrentRequests, 10);
        int retryCount = integer("fcrepo.retryCount", fcrepoRetryCount, 0);
        if (pageSize < 1 || concurrency < 1 || retryCount < 0 || (limit != null && limit < 1)) {
            throw new IllegalArgumentException("Page size, concurrency, and document limit must be positive");
        }

        Path llRegisteredNormalized = resolvedOutput.resolve("longleaf-llRegisteredNormalized-normalized.txt");
        Path solrCandidates = resolvedOutput.resolve("solr-candidates.txt");
        Path unregisteredCandidates = resolvedOutput.resolve("unregistered-candidates.tsv");
        Path inputExceptions = resolvedOutput.resolve("input-exceptions.tsv");
        String solrCursor = "unavailable";
        // Stage 1 normalization of longleaf paths if not already complete
        if (!Files.exists(llRegisteredNormalized)) {
            log.info("Stage 1/5: Normalizing Longleaf export");
            new LongleafExportReader().readInventory(resolvedExport, resolvedStorageRoot,
                    llRegisteredNormalized, inputExceptions);
        } else {
            log.info("Stage 1/5: Reusing normalized Longleaf export");
        }
        // Stage 2 find fedora binaries known to solr if not previously completed
        if (!Files.exists(solrCandidates)) {
            log.info("Stage 2/5: Reading Solr candidates");
            if (!Files.exists(inputExceptions)) {
                Files.writeString(inputExceptions, "");
            }
            String solrUser = parent.configuration("solr.username", solrUsername, null);
            String solrPass = parent.configuration("solr.password", solrPassword, null);
            SolrCandidateReader.ScanResult scan = new SolrCandidateReader().readCandidates(
                    resolvedSolrUrl, query, pageSize, limit, solrUser, solrPass, solrCandidates, inputExceptions);
            solrCursor = scan.initialCursor() + "\t" + scan.completionCursor();
        } else {
            log.info("Stage 2/5: Reusing Solr candidates");
        }
        // Stage 3 compare solr versus longleaf files to identify unregistered candidates, if not previously completed
        ReconciliationManifestWriter manifests = new ReconciliationManifestWriter();
        if (!Files.exists(unregisteredCandidates)) {
            log.info("Stage 3/5: Identifying unregistered candidates");
            manifests.writeUnregisteredCandidates(llRegisteredNormalized, solrCandidates, resolvedFedoraBase, unregisteredCandidates);
        } else {
            log.info("Stage 3/5: Reusing unregistered candidates");
        }

        // Stage 4 check for candidates in fedora to make sure they exist
        Path progress = resolvedOutput.resolve("validation-progress.tsv");
        Path verified = resolvedOutput.resolve("verified.tsv");
        Path validationRejected = resolvedOutput.resolve("validation-rejected.tsv");
        if (!skipFedoraValidation) {
            log.info("Stage 4/5: Validating candidates in Fedora");
            String fedoraUser = parent.configuration("fcrepo.username", fcrepoUsername, null);
            String fedoraPass = parent.configuration("fcrepo.password", fcrepoPassword, null);
            new FedoraBinaryValidator().validateCandidates(unregisteredCandidates, progress, concurrency, retryCount,
                    fedoraUser, fedoraPass);
            new FedoraBinaryValidator().writeFinalManifests(progress, verified, validationRejected);
            manifests.writeRegistrationInput(verified, resolvedOutput.resolve("registration-input.txt"));
        } else {
            log.info("Stage 4/5: Skipping Fedora validation");
        }
        log.info("Stage 5/5: Writing final manifests");
        manifests.mergeRejectedRecords(inputExceptions, validationRejected, resolvedOutput.resolve("rejected.tsv"));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("solrUrl", resolvedSolrUrl);
        summary.put("solrQuery", query);
        summary.put("solrPageSize", pageSize);
        summary.put("solrSort", "id asc");
        summary.put("solrCursor", solrCursor);
        summary.put("maximumSolrDocuments", limit);
        summary.put("fedoraRetryCount", retryCount);
        summary.put("registeredCount", ReconciliationManifestWriter.countLines(llRegisteredNormalized));
        summary.put("candidateCount", ReconciliationManifestWriter.countLines(solrCandidates));
        summary.put("unregisteredCandidateCount", ReconciliationManifestWriter.countLines(unregisteredCandidates));
        summary.put("verifiedCount", ReconciliationManifestWriter.countLines(verified));
        summary.put("rejectedCount", ReconciliationManifestWriter.countLines(resolvedOutput.resolve("rejected.tsv")));
        summary.put("fedoraValidationSkipped", skipFedoraValidation);
        manifests.writeSummary(resolvedOutput, summary);
        log.info("Reconciliation complete: {}", resolvedOutput);
        return 0;
    }

    private String required(String key, String value) throws Exception {
        String resolved = parent.configuration(key, value, null);
        if (resolved == null || resolved.isBlank()) {
            throw new IllegalArgumentException("--" + key.replace('.', '-') + " or " + key + " is required");
        }
        return resolved;
    }

    private int integer(String key, Integer option, int defaultValue) throws Exception {
        String optionValue = option == null ? null : option.toString();
        String value = parent.configuration(key, optionValue, Integer.toString(defaultValue));
        return Integer.parseInt(value);
    }

    private Integer integerOrNull(String key, Integer option) throws Exception {
        String value = parent.configuration(key, option == null ? null : option.toString(), null);
        return value == null || value.isBlank() ? null : Integer.parseInt(value);
    }

    private static String pathValue(Path value) {
        return value == null ? null : value.toString();
    }
}
