package edu.unc.lib.boxc.fcrepo.utils;

import static edu.unc.lib.boxc.common.test.TestHelpers.setField;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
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

import org.apache.http.Header;
import org.apache.http.HttpStatus;
import org.apache.http.StatusLine;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpRequestBase;
import org.apache.http.impl.client.CloseableHttpClient;
import org.fcrepo.client.FcrepoClient;
import org.fcrepo.client.FcrepoOperationFailedException;
import org.fcrepo.client.FcrepoResponse;
import org.fcrepo.client.PostBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
    private PostBuilder rollbackRequest;
    @Mock
    private FcrepoResponse rollbackResponse;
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
        when(client.post(ROLLBACK_URI)).thenReturn(rollbackRequest);
        when(request.perform()).thenReturn(response);
        when(response.getStatusCode()).thenReturn(HttpStatus.SC_NO_CONTENT);
        when(rollbackRequest.perform()).thenReturn(rollbackResponse);
        when(rollbackResponse.getStatusCode()).thenReturn(HttpStatus.SC_NO_CONTENT);
    }

    @AfterEach
    public void cleanup() throws Exception {
        closeable.close();
    }

    @Test
    public void commitTransactionSuccess() throws Exception {
        txManager.commitTransaction(TX_URI);

        verify(client).post(COMMIT_URI);
        verifyNoMoreInteractions(client);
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
        var rollbackHttpResponse = mock(CloseableHttpResponse.class);
        var rollbackStatus = mock(StatusLine.class);
        when(rollbackHttpResponse.getStatusLine()).thenReturn(rollbackStatus);
        when(rollbackStatus.getStatusCode()).thenReturn(HttpStatus.SC_NOT_FOUND);
        when(rollbackStatus.getReasonPhrase()).thenReturn("Transaction already committed");
        when(rollbackHttpResponse.getAllHeaders()).thenReturn(new Header[0]);
        when(httpClient.execute(any(HttpRequestBase.class))).thenAnswer(invocation -> {
            HttpRequestBase httpRequest = invocation.getArgument(0);
            assertEquals("POST", httpRequest.getMethod());
            if (COMMIT_URI.equals(httpRequest.getURI())) {
                // Fedora persists the transaction, but the client never receives its response.
                serverCommitted.set(true);
                throw lostResponse;
            }
            assertEquals(ROLLBACK_URI, httpRequest.getURI());
            assertTrue(serverCommitted.get());
            // The committed transaction cannot be rolled back.
            return rollbackHttpResponse;
        });

        var exception = assertThrows(FedoraException.class, () -> txManager.commitTransaction(TX_URI));

        assertTrue(serverCommitted.get());
        var cause = (FcrepoOperationFailedException) exception.getCause();
        assertEquals(-1, cause.getStatusCode());
        assertEquals(lostResponse.getMessage(), cause.getStatusText());
        assertEquals(1, cause.getSuppressed().length);
        var rollbackFailure = assertInstanceOf(FedoraException.class, cause.getSuppressed()[0]);
        var rollbackCause = assertInstanceOf(FcrepoOperationFailedException.class, rollbackFailure.getCause());
        assertEquals(HttpStatus.SC_NOT_FOUND, rollbackCause.getStatusCode());
        // Rollback would asynchronously delete binaries still referenced by committed metadata.
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
        verify(httpClient).execute(argThat((HttpRequestBase r) -> COMMIT_URI.equals(r.getURI())));
        verify(httpClient).execute(argThat((HttpRequestBase r) -> ROLLBACK_URI.equals(r.getURI())));
        verifyNoMoreInteractions(httpClient);
    }

    @ParameterizedTest
    @ValueSource(ints = {HttpStatus.SC_NOT_FOUND, HttpStatus.SC_GONE, HttpStatus.SC_INTERNAL_SERVER_ERROR})
    public void commitRejectedWithRollbackRejectedPreservesBinaries(int rollbackStatus) throws Exception {
        when(response.getStatusCode()).thenReturn(HttpStatus.SC_INTERNAL_SERVER_ERROR);
        when(response.getHeaderValues("Status")).thenReturn(Collections.emptyList());
        when(rollbackResponse.getStatusCode()).thenReturn(rollbackStatus);
        when(rollbackResponse.getHeaderValues("Status")).thenReturn(Collections.emptyList());

        var exception = assertThrows(FedoraException.class, () -> txManager.commitTransaction(TX_URI));

        assertInstanceOf(FcrepoOperationFailedException.class, exception.getCause());
        verify(client).post(ROLLBACK_URI);
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void failedCommitFromTransactionCloseConfirmsRollbackAndCleansUpBinaries() throws Exception {
        var commitFailure = new FcrepoOperationFailedException(COMMIT_URI, -1,
                "Connection lost before commit reached Fedora");
        when(request.perform()).thenThrow(commitFailure);
        var tx = new FedoraTransaction(TX_URI, txManager);

        var exception = assertThrows(FedoraException.class, tx::close);

        assertSame(commitFailure, exception.getCause());
        assertEquals(0, commitFailure.getSuppressed().length);
        verify(client).post(COMMIT_URI);
        verify(client).post(ROLLBACK_URI);
        verifyNoMoreInteractions(client);
        verify(binaryTransferService).rollbackTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void commitRejectedWithConfirmedRollbackCleansUpBinaries() throws Exception {
        when(response.getStatusCode()).thenReturn(HttpStatus.SC_INTERNAL_SERVER_ERROR);
        when(response.getHeaderValues("Status")).thenReturn(Collections.emptyList());

        var exception = assertThrows(FedoraException.class, () -> txManager.commitTransaction(TX_URI));

        assertInstanceOf(FcrepoOperationFailedException.class, exception.getCause());
        verify(client).post(ROLLBACK_URI);
        verify(binaryTransferService).rollbackTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void failedCommitWithFailedRollbackPreservesOriginalErrorAndBinaries() throws Exception {
        var commitFailure = new FcrepoOperationFailedException(COMMIT_URI, -1, "Commit connection lost");
        var rollbackFailure = new FcrepoOperationFailedException(ROLLBACK_URI, -1, "Rollback connection lost");
        when(request.perform()).thenThrow(commitFailure);
        when(rollbackRequest.perform()).thenThrow(rollbackFailure);

        var exception = assertThrows(FedoraException.class, () -> txManager.commitTransaction(TX_URI));

        assertSame(commitFailure, exception.getCause());
        assertEquals(1, commitFailure.getSuppressed().length);
        var cancelFailure = assertInstanceOf(FedoraException.class, commitFailure.getSuppressed()[0]);
        assertSame(rollbackFailure, cancelFailure.getCause());
        verify(client).post(ROLLBACK_URI);
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void failedCommitWithConfirmedRollbackCloseFailureStillCleansUpBinaries() throws Exception {
        var commitFailure = new FcrepoOperationFailedException(COMMIT_URI, -1, "Commit connection lost");
        when(request.perform()).thenThrow(commitFailure);
        var closeFailure = new IOException("Unable to close confirmed rollback response");
        doThrow(closeFailure).when(rollbackResponse).close();

        var exception = assertThrows(FedoraException.class, () -> txManager.commitTransaction(TX_URI));

        assertSame(commitFailure, exception.getCause());
        assertEquals(1, commitFailure.getSuppressed().length);
        var cancelFailure = assertInstanceOf(FedoraException.class, commitFailure.getSuppressed()[0]);
        assertSame(closeFailure, cancelFailure.getCause());
        verify(binaryTransferService).rollbackTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void commitResponseCloseFailurePreservesBinaries() throws Exception {
        var closeFailure = new IOException("Connection lost while closing commit response");
        doThrow(closeFailure).when(response).close();

        var exception = assertThrows(FedoraException.class, () -> txManager.commitTransaction(TX_URI));

        assertSame(closeFailure, exception.getCause());
        verify(client).post(COMMIT_URI);
        verifyNoMoreInteractions(client);
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void confirmedRollbackCleansUpBinaries() throws Exception {
        txManager.cancelTransaction(TX_URI);

        verify(client).post(ROLLBACK_URI);
        verify(rollbackResponse).close();
        verify(binaryTransferService).rollbackTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void rollbackRequestFailurePreservesBinaries() throws Exception {
        var lostResponse = new FcrepoOperationFailedException(ROLLBACK_URI, -1,
                "Connection lost during rollback");
        when(rollbackRequest.perform()).thenThrow(lostResponse);

        var exception = assertThrows(FedoraException.class, () -> txManager.cancelTransaction(TX_URI));

        assertSame(lostResponse, exception.getCause());
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void rollbackRejectedPreservesBinaries() throws Exception {
        when(rollbackResponse.getStatusCode()).thenReturn(HttpStatus.SC_INTERNAL_SERVER_ERROR);
        when(rollbackResponse.getHeaderValues("Status")).thenReturn(Collections.emptyList());

        var exception = assertThrows(FedoraException.class, () -> txManager.cancelTransaction(TX_URI));

        assertInstanceOf(FcrepoOperationFailedException.class, exception.getCause());
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void confirmedRollbackResponseCloseFailureStillCleansUpBinaries() throws Exception {
        var closeFailure = new IOException("Connection lost while closing rollback response");
        doThrow(closeFailure).when(rollbackResponse).close();

        var exception = assertThrows(FedoraException.class, () -> txManager.cancelTransaction(TX_URI));

        assertSame(closeFailure, exception.getCause());
        verify(binaryTransferService).rollbackTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void rollbackRejectedWithResponseCloseFailurePreservesBinaries() throws Exception {
        when(rollbackResponse.getStatusCode()).thenReturn(HttpStatus.SC_INTERNAL_SERVER_ERROR);
        when(rollbackResponse.getHeaderValues("Status")).thenReturn(Collections.emptyList());
        var closeFailure = new IOException("Connection lost while closing rollback response");
        doThrow(closeFailure).when(rollbackResponse).close();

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
        var rollbackFailure = new FcrepoOperationFailedException(ROLLBACK_URI, -1, "Connection lost during rollback");
        when(rollbackRequest.perform()).thenThrow(rollbackFailure);
        var evictionFailure = new IllegalStateException("Unable to evict transfer records");
        doThrow(evictionFailure).when(binaryTransferService).evictTransaction(TX_URI);

        var exception = assertThrows(FedoraException.class, () -> txManager.commitTransaction(TX_URI));

        assertSame(commitFailure, exception.getCause());
        assertEquals(1, commitFailure.getSuppressed().length);
        var cancelFailure = assertInstanceOf(FedoraException.class, commitFailure.getSuppressed()[0]);
        assertSame(rollbackFailure, cancelFailure.getCause());
        assertEquals(1, rollbackFailure.getSuppressed().length);
        assertSame(evictionFailure, rollbackFailure.getSuppressed()[0]);
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }

    @Test
    public void unexpectedRollbackRequestFailureEvictsRecords() throws Exception {
        var failure = new IllegalStateException("Unable to read rollback response");
        when(rollbackResponse.getStatusCode()).thenThrow(failure);

        var exception = assertThrows(FedoraException.class, () -> txManager.cancelTransaction(TX_URI));

        assertSame(failure, exception.getCause());
        verify(binaryTransferService).evictTransaction(TX_URI);
        verifyNoMoreInteractions(binaryTransferService);
    }
}
