package edu.unc.lib.boxc.persist.impl.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.util.ReflectionTestUtils.getField;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.fcrepo.client.FcrepoClient;
import org.fcrepo.client.FcrepoOperationFailedException;
import org.fcrepo.client.PostBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import edu.unc.lib.boxc.fcrepo.utils.FedoraTransaction;
import edu.unc.lib.boxc.fcrepo.utils.TransactionManager;
import edu.unc.lib.boxc.model.api.exceptions.FedoraException;
import edu.unc.lib.boxc.persist.api.storage.StorageLocationManager;
import edu.unc.lib.boxc.persist.api.transfer.BinaryTransferOutcome;

public class BinaryTransferServiceImplTest {
    private static final URI TX_URI = URI.create("http://localhost:48085/rest/tx:test");
    private BinaryTransferServiceImpl transferService;
    private StorageLocationManager storageManager;

    @TempDir
    public Path tempDir;

    @BeforeEach
    public void setup() {
        transferService = new BinaryTransferServiceImpl();
        storageManager = mock(StorageLocationManager.class);
        transferService.setStorageLocationManager(storageManager);
    }

    @Test
    public void evictTransactionRemovesOnlyItsRecordsAndPreservesBinaries() throws Exception {
        Path binary = Files.writeString(tempDir.resolve("binary.txt"), "transferred content");
        registerTransfer(TX_URI, binary);
        URI otherTxUri = URI.create("http://localhost:48085/rest/tx:other");
        registerTransfer(otherTxUri, binary);
        assertEquals(2, getTransferCache().size());

        transferService.evictTransaction(TX_URI);

        assertFalse(getTransferCache().containsKey(TX_URI.toString()));
        assertTrue(getTransferCache().containsKey(otherTxUri.toString()));
        assertEquals("transferred content", Files.readString(binary));
        // Evicted records cannot schedule binary deletion, even if rollback is later requested.
        transferService.rollbackTransaction(TX_URI);
        verifyNoInteractions(storageManager);
    }

    @Test
    public void evictTransactionIsIdempotent() throws Exception {
        Path binary = Files.writeString(tempDir.resolve("binary.txt"), "transferred content");
        registerTransfer(TX_URI, binary);

        transferService.evictTransaction(TX_URI);
        transferService.evictTransaction(TX_URI);
        transferService.evictTransaction(URI.create("http://localhost:48085/rest/tx:unknown"));

        assertTrue(getTransferCache().isEmpty());
        assertTrue(Files.exists(binary));
        verifyNoInteractions(storageManager);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    public void abandonedTransactionsDoNotAccumulateRecords(boolean cancel) throws Exception {
        var client = mock(FcrepoClient.class);
        var request = mock(PostBuilder.class);
        when(client.post(any(URI.class))).thenReturn(request);
        var failure = new FcrepoOperationFailedException(TX_URI, -1, "Connection lost");
        when(request.perform()).thenThrow(failure);
        var txManager = new TransactionManager();
        txManager.setClient(client);
        txManager.setBinaryTransferService(transferService);

        for (int i = 0; i < 25; i++) {
            URI txUri = URI.create("http://localhost:48085/rest/tx:failed-" + i);
            Path binary = Files.writeString(tempDir.resolve("binary-" + i + ".txt"), "transferred content");
            var tx = new FedoraTransaction(txUri, txManager);
            transferService.registerOutcome(outcome(binary));
            assertEquals(1, getTransferCache().size());

            var exception = assertThrows(FedoraException.class, () -> {
                if (cancel) {
                    tx.cancelAndIgnore();
                } else {
                    // Normal callers commit in finally via close(), without a subsequent cancel.
                    tx.close();
                }
            });

            assertSame(failure, exception.getCause());
            assertFalse(FedoraTransaction.isStillAlive());
            assertTrue(getTransferCache().isEmpty());
            assertEquals("transferred content", Files.readString(binary));
        }
        verifyNoInteractions(storageManager);
    }

    private void registerTransfer(URI txUri, Path binary) {
        var tx = new FedoraTransaction(txUri, mock(TransactionManager.class));
        try {
            transferService.registerOutcome(outcome(binary));
        } finally {
            tx.close();
        }
    }

    private BinaryTransferOutcome outcome(Path binary) {
        var outcome = mock(BinaryTransferOutcome.class);
        when(outcome.getDestinationUri()).thenReturn(binary.toUri());
        when(outcome.getDestinationId()).thenReturn("storage");
        return outcome;
    }

    private Map<?, ?> getTransferCache() {
        return (Map<?, ?>) getField(transferService, "txTransferCache");
    }
}
