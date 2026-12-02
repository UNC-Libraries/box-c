package edu.unc.lib.boxc.deposit.impl.model;

import edu.unc.lib.boxc.model.api.ids.PID;
import edu.unc.lib.boxc.model.fcrepo.ids.PIDs;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.Resource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author bbpennel
 */
public class DepositModelManagerTest {
    private static final String DEPOSIT_ID = "0f71ea28-b44e-41f4-a7d6-6666da8ad140";
    private static final String DEPOSIT2_ID = "7ab3c4d5-1234-5678-abcd-ef0123456789";
    private static final String SUBJECT_URI = "http://example.com/subject/1";
    private static final String PROPERTY_URI = "http://example.com/prop/label";
    private static final String VALUE = "test value";

    @TempDir
    public Path tmpFolder;

    private DepositModelManager manager;
    private PID depositPid;
    private PID deposit2Pid;

    @BeforeEach
    void setUp() {
        manager = DepositModelManager.inMemoryManager();
        depositPid = PIDs.get(DEPOSIT_ID);
        deposit2Pid = PIDs.get(DEPOSIT2_ID);
    }

    @AfterEach
    void tearDown() {
        manager.close();
    }

    @Test
    void testGetWriteModel_WrittenDataPersistedAfterCommit() {
        Model writeModel = manager.getWriteModel(depositPid);
        assertNotNull(writeModel, "Write model should not be null");
        addTriple(writeModel);
        manager.commit();

        Model readModel = manager.getReadModel(depositPid);
        assertTrue(containsTriple(readModel), "Written triple should be readable after commit");
        manager.end();
    }

    @Test
    void testGetWriteModel_MultipleDepositsIndependent() {
        Model model1 = manager.getWriteModel(depositPid);
        addTriple(model1);
        manager.commit();

        Model readModel2 = manager.getReadModel(deposit2Pid);
        assertFalse(containsTriple(readModel2), "Second deposit model should not contain data from first deposit");
        manager.end();
    }

    @Test
    void testGetReadModel_EmptyWhenNothingWritten() {
        Model readModel = manager.getReadModel(depositPid);
        assertNotNull(readModel, "Read model should not be null");
        assertTrue(readModel.isEmpty(), "New deposit model should be empty");
        manager.end();
    }

    @Test
    void testCommitNoArgs_WhenNotInTransaction_DoesNotThrow() {
        assertDoesNotThrow(() -> manager.commit(),
                "commit() should not throw when not in a transaction");
    }

    @Test
    void testCommitRunnable_PersistsChanges() {
        // Establish the named model, then get a reference while in a READ tx
        manager.getWriteModel(depositPid);
        manager.commit();

        // commit(Runnable) ends the read tx, starts write, runs runnable, commits, restarts read
        Model readModel = manager.getReadModel(depositPid);
        manager.commit(() -> addTriple(readModel));
        assertTrue(containsTriple(readModel), "Data should be persisted after commit with runnable");
        manager.end();

        Model readModel2 = manager.getReadModel(depositPid);
        assertTrue(containsTriple(readModel2), "Data should still be persisted in fresh model");
        manager.end();
    }

    @Test
    void testCommitRunnableNotInTx_PersistsChanges() {
        // Establish the named model
        manager.getWriteModel(depositPid);
        manager.commit();

        Model readModel = manager.getReadModel(depositPid);
        manager.end(); // end the read tx so we're not in a transaction before calling commit

        // commit(Runnable, false) does not assume or restore any surrounding transaction
        manager.commit(() -> addTriple(readModel), false);

        Model verifyModel = manager.getReadModel(depositPid);
        assertTrue(containsTriple(verifyModel), "Data should be persisted after commit(Runnable, false)");
        manager.end();
    }

    @Test
    void testCommitOrAbortFalse_CommitsChanges() {
        Model writeModel = manager.getWriteModel(depositPid);
        addTriple(writeModel);
        manager.commitOrAbort(false);

        Model readModel = manager.getReadModel(depositPid);
        assertTrue(containsTriple(readModel), "Data should be persisted when commitOrAbort is called with false");
        manager.end();
    }

    @Test
    void testCommitOrAbortTrue_AbortsChanges() {
        Model writeModel = manager.getWriteModel(depositPid);
        addTriple(writeModel);
        manager.commitOrAbort(true);

        Model readModel = manager.getReadModel(depositPid);
        assertFalse(containsTriple(readModel), "Data should NOT be persisted when commitOrAbort is called with true");
        manager.end();
    }

    @Test
    void testEnd_WhenNotInTransaction_DoesNotThrow() {
        assertDoesNotThrow(() -> manager.end(), "end() should not throw when not in a transaction");
    }

    @Test
    void testEnd_EndsActiveTransaction() {
        manager.getReadModel(depositPid);
        manager.end();
        // Should be able to start a fresh transaction after ending the previous one
        assertDoesNotThrow(() -> {
            manager.getReadModel(depositPid);
            manager.end();
        });
    }

    @Test
    void testRemoveModel_ModelIsEmpty() {
        Model writeModel = manager.getWriteModel(depositPid);
        addTriple(writeModel);
        manager.commit();

        manager.removeModel(depositPid);

        Model readModel = manager.getReadModel(depositPid);
        assertFalse(containsTriple(readModel), "Model should be empty after removal");
        manager.end();
    }

    @Test
    void testRemoveModel_OtherModelsUnaffected() {
        Model model1 = manager.getWriteModel(depositPid);
        addTriple(model1);
        manager.commit();

        Model model2 = manager.getWriteModel(deposit2Pid);
        addTriple(model2);
        manager.commit();

        manager.removeModel(depositPid);

        Model readModel2 = manager.getReadModel(deposit2Pid);
        assertTrue(containsTriple(readModel2), "Other deposit model should be unaffected by removal");
        manager.end();
    }

    @Test
    void testRemoveModel_AlreadyInWriteTransaction() {
        Model model1 = manager.getWriteModel(depositPid);
        addTriple(model1);
        manager.commit();
        // Start a write tx on the dataset
        manager.getWriteModel(depositPid);
        manager.removeModel(depositPid);

        Model readModel = manager.getReadModel(depositPid);
        assertFalse(containsTriple(readModel), "Model should be empty after removal");
        manager.end();
    }

    @Test
    void testRemoveModel_AlreadyInReadTransaction() {
        Model model1 = manager.getWriteModel(depositPid);
        addTriple(model1);
        manager.commit();
        // Start a read tx on the dataset
        manager.getReadModel(depositPid);
        manager.removeModel(depositPid);

        Model readModel = manager.getReadModel(depositPid);
        assertFalse(containsTriple(readModel), "Model should be empty after removal");
        manager.end();
    }

    @Test
    void testLoadDataset_PersistsDataAcrossReload() {
        try (DepositModelManager diskManager = new DepositModelManager(tmpFolder)) {
            Model writeModel = diskManager.getWriteModel(depositPid);
            addTriple(writeModel);
            diskManager.commit();
        }

        // Reload from the same path and verify data is still present
        try (DepositModelManager reloadedManager = new DepositModelManager(tmpFolder)) {
            reloadedManager.loadDataset();
            Model readModel = reloadedManager.getReadModel(depositPid);
            assertTrue(containsTriple(readModel), "Data written before reload should still be present after loadDataset");
            reloadedManager.end();
        }
    }

    @Test
    void testLoadDataset_CreatesDirectoryIfAbsent() {
        Path newDir = tmpFolder.resolve("new-dataset-dir");
        try (DepositModelManager diskManager = new DepositModelManager(newDir)) {
            assertTrue(newDir.toFile().exists(), "Dataset directory should be created by loadDataset");
        }
    }

    @Test
    void testCompactDataset_DataPersistsAndOldFilesDeleted() throws Exception {
        try (DepositModelManager diskManager = new DepositModelManager(tmpFolder)) {
            Model writeModel = diskManager.getWriteModel(depositPid);
            addTriple(writeModel);
            diskManager.commit();

            java.io.File[] beforeDataDirs = listDataDirs(tmpFolder);
            assertTrue(beforeDataDirs.length > 0, "Expected at least one Data-* directory before compaction");

            diskManager.compactDataset();

            java.io.File[] afterDataDirs = listDataDirs(tmpFolder);
            assertTrue(afterDataDirs.length > 0, "Expected at least one Data-* directory after compaction");
            for (java.io.File beforeDir : beforeDataDirs) {
                assertFalse(java.util.Arrays.asList(afterDataDirs).contains(beforeDir),
                        "Old data directory " + beforeDir + " should have been deleted after compaction");
            }

            Model readModel = diskManager.getReadModel(depositPid);
            assertTrue(containsTriple(readModel), "Data should still be present after compaction");
            diskManager.end();
        }
    }

    @Test
    void testCompactDataset_AlreadyInTransaction() throws Exception {
        try (DepositModelManager diskManager = new DepositModelManager(tmpFolder)) {
            Model writeModel = diskManager.getWriteModel(depositPid);
            addTriple(writeModel);
            diskManager.commit();

            // Start a transaction and leave it open before compacting
            diskManager.getReadModel(depositPid);

            assertDoesNotThrow(diskManager::compactDataset,
                    "compactDataset should handle an already open transaction");

            Model readModel = diskManager.getReadModel(depositPid);
            assertTrue(containsTriple(readModel), "Data should still be present after compaction");
            diskManager.end();
        }
    }

    /**
     * Ensures compaction waiting for TDB access does not block model removal
     * on DepositModelManager's Java monitor. Previously compaction held that monitor
     * due to calling a synchronized method while waiting for open read transactions.
     * A cleanup job held one of those read transactions and then blocked entering
     * removeModel(), where it would release and replace that transaction with a
     * write transaction. Neither operation could progress.
     */
    @Test
    void testCompactionDoesNotBlockModelRemovalMonitor() throws Exception {
        // Coordinate the test so compaction starts only after the reader has an open transaction,
        // then keep that transaction open until both competing operations are waiting.
        CountDownLatch readerStarted = new CountDownLatch(1);
        CountDownLatch releaseReader = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();

        try (DepositModelManager diskManager = new DepositModelManager(tmpFolder)) {
            // Persist data so this uses a real on-disk TDB database that has work to compact.
            Model writeModel = diskManager.getWriteModel(depositPid);
            addTriple(writeModel);
            diskManager.commit();

            Thread reader = new Thread(() -> {
                try {
                    // Hold a TDB read transaction so compaction must wait for exclusive access.
                    diskManager.getReadModel(depositPid);
                    // Tell the main test thread that compaction can now be started safely.
                    readerStarted.countDown();
                    // Do not release the read lock until the compactor and remover are both waiting.
                    releaseReader.await();
                    diskManager.end();
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                }
            });
            reader.start();
            assertTrue(readerStarted.await(5, TimeUnit.SECONDS));

            // Start the compaction request in the background
            Thread compactor = new Thread(() -> {
                try {
                    diskManager.compactDataset();
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                }
            });
            compactor.start();
            // Prep another thread to try to remove a model from jena in the background, but don't start it immediately
            Thread remover = new Thread(() -> {
                try {
                    diskManager.removeModel(deposit2Pid);
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                }
            });
            try {
                // Confirm compaction is waiting inside TDB before attempting model removal.
                assertTrue(waitForStackFrame(compactor, "DatabaseOps", "compaction"));
                remover.start();
                // The removal must reach TDB's lock; it used to block on compactDataset's monitor instead.
                assertTrue(waitForState(remover, Thread.State.WAITING),
                        "Model removal should wait for TDB, not block on the compaction monitor");
            } finally {
                // Let compaction obtain exclusivity and ensure every test thread terminates.
                releaseReader.countDown();
                reader.join(5000);
                compactor.join(5000);
                remover.join(5000);
            }
            assertFalse(reader.isAlive());
            assertFalse(compactor.isAlive());
            assertFalse(remover.isAlive());
            assertNull(failure.get());
        }
    }

    private boolean waitForStackFrame(Thread thread, String className, String methodName) throws InterruptedException {
        for (int i = 0; i < 500; i++) {
            for (StackTraceElement frame : thread.getStackTrace()) {
                if (frame.getClassName().contains(className) && frame.getMethodName().equals(methodName)) {
                    return true;
                }
            }
            Thread.sleep(10);
        }
        return false;
    }

    private boolean waitForState(Thread thread, Thread.State expectedState) throws InterruptedException {
        for (int i = 0; i < 500; i++) {
            if (thread.getState() == expectedState) {
                return true;
            }
            Thread.sleep(10);
        }
        return false;
    }

    private java.io.File[] listDataDirs(Path basePath) {
        java.io.File[] files = basePath.toFile().listFiles((dir, name) -> name.startsWith("Data-"));
        return files == null ? new java.io.File[0] : files;
    }

    private void addTriple(Model model) {
        Resource subject = model.createResource(SUBJECT_URI);
        Property property = model.createProperty(PROPERTY_URI);
        subject.addProperty(property, VALUE);
    }

    private boolean containsTriple(Model model) {
        Resource subject = model.createResource(SUBJECT_URI);
        Property property = model.createProperty(PROPERTY_URI);
        return model.contains(subject, property, VALUE);
    }
}
