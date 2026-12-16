package edu.unc.lib.boxc.fcrepo.utils;

import static edu.unc.lib.boxc.common.test.TestHelpers.setField;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.MockitoAnnotations.openMocks;

import java.io.IOException;
import java.net.URI;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.http.HttpStatus;
import org.apache.http.client.methods.HttpRequestBase;
import org.apache.http.impl.client.CloseableHttpClient;
import org.fcrepo.client.FcrepoClient;
import org.fcrepo.client.FcrepoOperationFailedException;
import org.fcrepo.client.FcrepoResponse;
import org.fcrepo.client.PostBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;

import edu.unc.lib.boxc.model.api.exceptions.FedoraException;
import edu.unc.lib.boxc.persist.api.transfer.BinaryTransferService;

public class TransactionManagerTest {
    private static final URI TX_URI = URI.create("http://localhost:48085/rest/tx:test");
    private static final URI COMMIT_URI = URI.create(TX_URI + "/fcr:tx/fcr:commit");
    private static final URI ROLLBACK_URI = URI.create(TX_URI + "/fcr:tx/fcr:rollback");

    @Mock
    private FcrepoClient client;
    @Mock
    private PostBuilder request;
    @Mock
    private FcrepoResponse response;
    @Mock
    private BinaryTransferService binaryTransferService;

    private TransactionManager txManager;
    private AutoCloseable closeable;

    @BeforeEach
    public void setup() throws Exception {
        closeable = openMocks(this);
        txManager = new TransactionManager();
        txManager.setClient(client);
        txManager.setBinaryTransferService(binaryTransferService);
        when(client.post(COMMIT_URI)).thenReturn(request);
        when(client.post(ROLLBACK_URI)).thenReturn(request);
        when(request.perform()).thenReturn(response);
        when(response.getStatusCode()).thenReturn(HttpStatus.SC_NO_CONTENT);
    }

    @AfterEach
    public void cleanup() throws Exception {
        closeable.close();
    }

    @Test
    public void commitTransactionSuccess() throws Exception {
        txManager.commitTransaction(TX_URI);

        verify(client).post(COMMIT_URI);
        verify(response).close();
        verify(binaryTransferService).commitTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    // Replicates BXC-6001
    @Test
    public void commitSucceedsOnServerButResponseIsLost() throws Exception {
        var serverCommitted = new AtomicBoolean();
        var lostResponse = new IOException("Connection lost after Fedora committed");
        var httpClient = mock(CloseableHttpClient.class);
        var fedoraClient = FcrepoClient.client().build();
        setField(fedoraClient, "httpclient", httpClient);
        txManager.setClient(fedoraClient);
        when(httpClient.execute(any(HttpRequestBase.class))).thenAnswer(invocation -> {
            HttpRequestBase commitRequest = invocation.getArgument(0);
            assertEquals(COMMIT_URI, commitRequest.getURI());
            assertEquals("POST", commitRequest.getMethod());
            // Fedora persists the transaction, but the client never receives its response.
            serverCommitted.set(true);
            throw lostResponse;
        });

        var exception = assertThrows(FedoraException.class, () -> txManager.commitTransaction(TX_URI));

        assertTrue(serverCommitted.get());
        var cause = (FcrepoOperationFailedException) exception.getCause();
        assertEquals(-1, cause.getStatusCode());
        assertEquals(lostResponse.getMessage(), cause.getStatusText());
        // Rollback would asynchronously delete binaries still referenced by committed metadata.
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
        verify(httpClient).execute(any(HttpRequestBase.class));
        verifyNoMoreInteractions(httpClient);
    }

    @Test
    public void commitRejectedPreservesBinaries() throws Exception {
        when(response.getStatusCode()).thenReturn(HttpStatus.SC_INTERNAL_SERVER_ERROR);
        when(response.getHeaderValues("Status")).thenReturn(Collections.emptyList());

        var exception = assertThrows(FedoraException.class, () -> txManager.commitTransaction(TX_URI));

        assertInstanceOf(FcrepoOperationFailedException.class, exception.getCause());
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void commitResponseCloseFailurePreservesBinaries() throws Exception {
        var closeFailure = new IOException("Connection lost while closing commit response");
        doThrow(closeFailure).when(response).close();

        var exception = assertThrows(FedoraException.class, () -> txManager.commitTransaction(TX_URI));

        assertSame(closeFailure, exception.getCause());
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void confirmedRollbackCleansUpBinaries() throws Exception {
        txManager.cancelTransaction(TX_URI);

        verify(client).post(ROLLBACK_URI);
        verify(response).close();
        verify(binaryTransferService).rollbackTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void rollbackRequestFailurePreservesBinaries() throws Exception {
        var lostResponse = new FcrepoOperationFailedException(ROLLBACK_URI, -1,
                "Connection lost during rollback");
        when(request.perform()).thenThrow(lostResponse);

        var exception = assertThrows(FedoraException.class, () -> txManager.cancelTransaction(TX_URI));

        assertSame(lostResponse, exception.getCause());
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void rollbackRejectedPreservesBinaries() throws Exception {
        when(response.getStatusCode()).thenReturn(HttpStatus.SC_INTERNAL_SERVER_ERROR);
        when(response.getHeaderValues("Status")).thenReturn(Collections.emptyList());

        var exception = assertThrows(FedoraException.class, () -> txManager.cancelTransaction(TX_URI));

        assertInstanceOf(FcrepoOperationFailedException.class, exception.getCause());
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void confirmedRollbackResponseCloseFailureStillCleansUpBinaries() throws Exception {
        var closeFailure = new IOException("Connection lost while closing rollback response");
        doThrow(closeFailure).when(response).close();

        var exception = assertThrows(FedoraException.class, () -> txManager.cancelTransaction(TX_URI));

        assertSame(closeFailure, exception.getCause());
        verify(binaryTransferService).rollbackTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void rollbackRejectedWithResponseCloseFailurePreservesBinaries() throws Exception {
        when(response.getStatusCode()).thenReturn(HttpStatus.SC_INTERNAL_SERVER_ERROR);
        when(response.getHeaderValues("Status")).thenReturn(Collections.emptyList());
        var closeFailure = new IOException("Connection lost while closing rollback response");
        doThrow(closeFailure).when(response).close();

        var exception = assertThrows(FedoraException.class, () -> txManager.cancelTransaction(TX_URI));

        assertInstanceOf(FcrepoOperationFailedException.class, exception.getCause());
        assertEquals(1, exception.getCause().getSuppressed().length);
        assertSame(closeFailure, exception.getCause().getSuppressed()[0]);
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void evictionFailureDoesNotMaskCommitFailure() throws Exception {
        var commitFailure = new FcrepoOperationFailedException(COMMIT_URI, -1, "Connection lost");
        when(request.perform()).thenThrow(commitFailure);
        var evictionFailure = new IllegalStateException("Unable to evict transfer records");
        doThrow(evictionFailure).when(binaryTransferService).evictTransaction(TX_URI);

        var exception = assertThrows(FedoraException.class, () -> txManager.commitTransaction(TX_URI));

        assertSame(commitFailure, exception.getCause());
        assertEquals(1, commitFailure.getSuppressed().length);
        assertSame(evictionFailure, commitFailure.getSuppressed()[0]);
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void unexpectedRollbackRequestFailureEvictsRecords() throws Exception {
        var failure = new IllegalStateException("Unable to read rollback response");
        when(response.getStatusCode()).thenThrow(failure);

        var exception = assertThrows(FedoraException.class, () -> txManager.cancelTransaction(TX_URI));

        assertSame(failure, exception.getCause());
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }
}
