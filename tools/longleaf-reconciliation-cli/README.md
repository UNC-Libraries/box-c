# Longleaf Reconciliation CLI

`longleaf-reconciliation-cli` finds current internal Box-c binaries indexed in Solr that are absent from a Longleaf storage export. It is a read-only reconciliation tool: it reads Solr, the export, and Fedora, then writes local manifests. It does not connect to Longleaf, ActiveMQ, or Fedora for writes.

The final `registration-input.txt` contains one Fedora binary URI per line. Review it before submitting it separately with `amq-utils longleaf-submit --action register`.

## Build and Run

Build the shaded executable from the repository root:

```bash
mvn -pl tools/longleaf-reconciliation-cli package
```

Run it with:

```bash
java -jar tools/longleaf-reconciliation-cli/target/longleaf-reconciliation-cli-6.0-SNAPSHOT.jar --help
```

## Usage

The Solr URL must identify the `access` core. The command appends `/select`.

```bash
java -jar tools/longleaf-reconciliation-cli/target/longleaf-reconciliation-cli-6.0-SNAPSHOT.jar \
  reconcile \
  --solr-url https://solr.example.org/solr/access \
  --longleaf-export /secure/exports/longleaf-paths.txt \
  --longleaf-storage-root /path/to/primary_storage \
  --fcrepo-base-uri http://localhost:8181/fcrepo/rest \
  --fcrepo-username repository-user \
  --fcrepo-password repository-password \
  --output /secure/reconciliation/2026-11-30
```

The configured Fedora base URI is used for both `HEAD` validation and the URIs in `registration-input.txt`; it may be a tunnel URL.

Use `--max-solr-documents` for a limited operational trial. Its result is intentionally incomplete and may contain no unregistered candidates.

```bash
java -jar tools/longleaf-reconciliation-cli/target/longleaf-reconciliation-cli-6.0-SNAPSHOT.jar \
  reconcile \
  --solr-url https://solr.example.org/solr/access \
  --longleaf-export /secure/exports/longleaf-paths.txt \
  --longleaf-storage-root /path/to/primary_storage \
  --fcrepo-base-uri http://localhost:8181/fcrepo/rest \
  --max-solr-documents 100 \
  --output /secure/reconciliation/trial
```

Use `--skip-fedora-validation` only to review unregistered candidates. It does not create `registration-input.txt`.

## Prepare Longleaf Export

Export paths in ascending bytewise `file_path` order. This order is required: it matches the normalized logical-key order used for the merge join, and `file_path` is the table's primary key. Use PostgreSQL's `C` collation so punctuation, including a leading `.`, is ordered consistently with the CLI.

```sql
select file_path from preserve_service_times where storage_location = 'bxc_primary_storage' order by file_path collate "C" ASC;
```

## Configuration File

Pass `--config <properties-file>` to supply values not provided on the command line. Command-line options override properties. The tool does not load configuration from environment variables.

```properties
solr.url=https://solr.example.org/solr/access
solr.query=*:*
solr.pageSize=500
solr.username=repository-user
solr.password=repository-password
solr.maxDocuments=100

longleaf.export=/secure/exports/longleaf-paths.txt
longleaf.storageRoot=/path/to/primary_storage

fcrepo.baseUri=http://localhost:8181/fcrepo/rest
fcrepo.username=repository-user
fcrepo.password=repository-password
fcrepo.retryCount=2
fcrepo.maxConcurrentRequests=10

output=/secure/reconciliation/2026-11-30
```

Run using that file:

```bash
java -jar tools/longleaf-reconciliation-cli/target/longleaf-reconciliation-cli-6.0-SNAPSHOT.jar \
  --config /secure/reconciliation/reconcile.properties reconcile
```

## Processing Stages

1. **Normalize Longleaf inventory**: Streams the UTF-8 export ordered by `file_path ASC`, requires paths beneath `longleaf.storageRoot`, and converts valid storage paths to `<uuid>/<container>/<datastream-id>` keys. It rejects an export whose normalized keys are not strictly ordered.
2. **Read Solr candidates**: Cursor-paginates the `access` core with `id ASC`, requests only `id,datastream`, and keeps only internal `DatastreamType` values with a container. It sorts and deduplicates each document's candidate records before writing them.
3. **Write unregistered candidates**: Merge-joins the sorted inventories and writes Solr candidates absent from Longleaf, including their intended Fedora URI.
4. **Validate Fedora binaries**: Sends bounded concurrent `HEAD` requests for unregistered candidates. A result is verified only when Fedora returns a 2xx response and a valid `file:` `Content-Location`. Progress is appended synchronously so incomplete validation can resume.
5. **Create handoff artifacts**: Sorts final validation records, produces the registration input, combines failures, and writes run summaries.

Stages 1 through 3 use temporary files and are published only after success. Existing final files are reused; delete a final stage file to run that stage again. Validation resumes using `validation-progress.tsv`; delete that file, `verified.tsv`, and `validation-rejected.tsv` to validate all current unregistered candidates again.

## Output Files

| File | Produced by | Contents |
| --- | --- | --- |
| `longleaf-registered-normalized.txt` | Stage 1 | Sorted, unique normalized Longleaf keys. |
| `solr-candidates.txt` | Stage 2 | Sorted, unique logical keys for candidates from Solr. |
| `unregistered-candidates.tsv` | Stage 3 | Unregistered candidate logical keys and intended Fedora URIs. |
| `validation-progress.tsv` | Stage 4 | Durable append-only verified/rejected results used for resume. |
| `verified.tsv` | Stage 4 | Verified records: logical key, Fedora URI, and `Content-Location`. |
| `validation-rejected.tsv` | Stage 4 | Fedora validation failures. |
| `registration-input.txt` | Stage 5 | Verified Fedora URIs. Review this before submission. |
| `input-exceptions.tsv` | Stages 1-2 | Malformed or ineligible Longleaf and Solr values. |
| `rejected.tsv` | Stage 5 | Combined input exceptions and Fedora validation failures. |
| `summary.json` / `summary.txt` | Stage 5 | Configuration, cursor, count, and run-time metadata. |

## Submission

After review, retain the output directory and submit a bounded copied slice of `registration-input.txt` with the separate AMQ utility:

```bash
amq-utils longleaf-submit --action register --no-lookup --input reviewed-batch-001.txt --execute
```

Confirm the batch in Longleaf before submitting the next slice.
