package edu.unc.lib.boxc.operations.impl.bulkMove;

import com.samskivert.mustache.Template;
import edu.unc.lib.boxc.auth.api.Permission;
import edu.unc.lib.boxc.auth.api.models.AccessGroupSet;
import edu.unc.lib.boxc.auth.api.models.AgentPrincipals;
import edu.unc.lib.boxc.auth.api.services.AccessControlService;
import edu.unc.lib.boxc.fcrepo.utils.FedoraTransaction;
import edu.unc.lib.boxc.fcrepo.utils.TransactionManager;
import edu.unc.lib.boxc.model.api.ids.PID;
import edu.unc.lib.boxc.model.api.objects.FileObject;
import edu.unc.lib.boxc.model.api.objects.RepositoryObjectLoader;
import edu.unc.lib.boxc.model.api.objects.WorkObject;
import edu.unc.lib.boxc.model.fcrepo.ids.PIDs;
import edu.unc.lib.boxc.operations.api.events.PremisLoggerFactory;
import edu.unc.lib.boxc.operations.jms.OperationsMessageSender;
import edu.unc.lib.boxc.search.solr.services.ObjectPathFactory;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.springframework.mail.javamail.JavaMailSender;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.MockitoAnnotations.openMocks;

public class BulkMoveObjectsJobTest {
    private static final String HEADER = String.join(",", BulkMoveObjectsJob.CSV_HEADERS) + "\n";
    private static final String USER = "user@example.com";
    private static final String ADMIN = "admin@example.com";
    private static final String FROM = "reply@example.com";

    private static final PID DEST1 = PIDs.get("ae0091e0-192d-46f9-a8ad-8b0dc82f33ad");
    private static final PID DEST2 = PIDs.get("b75e416f-0ca8-4138-94ca-0a99bbd8e710");
    private static final PID FILE1 = PIDs.get("43dcb37a-27fc-425b-9c00-76cee952507c");
    private static final PID FILE2 = PIDs.get("12cf8647-d99c-4076-b824-b5a6918f2153");
    private static final PID SOURCE = PIDs.get("39bd4404-205b-431f-bdf4-98e194820ffc");

    private BulkMoveObjectsJob job;
    private AutoCloseable closeable;
    private File csvFile;

    @TempDir
    Path tempDir;

    @Mock
    private AgentPrincipals agent;
    @Mock
    private AccessGroupSet accessSet;
    @Mock
    private AccessControlService acl;
    @Mock
    private RepositoryObjectLoader loader;
    @Mock
    private TransactionManager transactions;
    @Mock
    private FedoraTransaction tx;
    @Mock
    private OperationsMessageSender sender;
    @Mock
    private JavaMailSender mailSender;
    @Mock
    private Template completeTemplate;
    @Mock
    private Template failedTemplate;
    @Mock
    private MimeMessage message;

    @BeforeEach
    public void setup() throws Exception {
        closeable = openMocks(this);

        when(agent.getUsername()).thenReturn("testuser");
        when(agent.getPrincipals()).thenReturn(accessSet);
        when(transactions.startTransaction()).thenReturn(tx);
        when(completeTemplate.execute(any())).thenReturn("Completed");
        when(failedTemplate.execute(any())).thenReturn("Failed");

        message = new MimeMessage((Session) null);
        when(mailSender.createMimeMessage()).thenReturn(message);
    }

    @AfterEach
    public void closeService() throws Exception {
        closeable.close();
    }

    @Test
    public void parsesMultipleFilesForOneDestination() throws Exception {
        setupJob(USER);
        assertEquals(Map.of(DEST1, List.of(FILE1, FILE2)), parse(HEADER + row(DEST1, FILE1) + row(DEST1, FILE2)));
    }

    @Test
    public void groupsInterleavedDestinationsInFirstSeenOrder() throws Exception {
        setupJob(USER);
        Map<PID, List<PID>> moves = parse(HEADER + row(DEST1, FILE1) + row(DEST2, FILE2));

        assertEquals(List.of(DEST1, DEST2), List.copyOf(moves.keySet()));
        assertEquals(List.of(FILE1), moves.get(DEST1));
        assertEquals(List.of(FILE2), moves.get(DEST2));
    }

    @Test
    public void readsColumnsByHeaderName() throws Exception {
        setupJob(USER);
        assertEquals(Map.of(DEST1, List.of(FILE1)), parse("destination_work_id,file_id\n" + row(DEST1, FILE1)));
    }

    @Test
    public void rejectsInvalidCsv() throws Exception {
        setupJob(USER);

        List<String> invalidCsvs = List.of(
                "",
                HEADER,
                "destination,file_id\n" + row(DEST1, FILE1),
                "destination_work_id,file_id,extra\n"
                        + DEST1.getId() + "," + FILE1.getId() + ",extra\n",
                HEADER + DEST1.getId() + "\n",
                HEADER + DEST1.getId() + ",\n",
                HEADER + "," + FILE1.getId() + "\n",
                HEADER + row(DEST1, FILE1) + row(DEST1, FILE1),
                HEADER + row(DEST1, FILE1) + row(DEST2, FILE1));

        for (String csv : invalidCsvs) {
            assertThrows(RuntimeException.class, () -> parse(csv), csv);
        }
    }

    @Test
    public void movesMultipleFilesAndReportsFileCount() throws Exception {
        setupJob(USER);
        writeCsv(HEADER + row(DEST1, FILE1) + row(DEST1, FILE2));
        WorkObject destination = destination(DEST1);
        FileObject first = file(FILE1, SOURCE);
        FileObject second = file(FILE2, SOURCE);

        job.run();

        verify(destination).addMember(first);
        verify(destination).addMember(second);
        verify(tx).close();
        verify(tx, never()).cancel(any());
        verify(sender).sendMoveOperation(
                "testuser", List.of(SOURCE), DEST1, List.of(FILE1, FILE2), null);

        assertEquals(Map.of(DEST1.getId(), List.of(FILE1.getId(), FILE2.getId())), job.getMoved());

        Map<String, Object> data = completedData();
        assertEquals(2, data.get("movedFilesCount"));
        assertNull(data.get("failed"));
        assertNull(data.get("issues"));
        assertEquals("Bulk move completed: moves.csv", message.getSubject());
        assertRecipients(USER);
        assertEquals(FROM, message.getFrom()[0].toString());
        verify(mailSender).send(message);
        assertFalse(csvFile.exists());
    }

    @Test
    public void skipsFilesAlreadyAtDestination() throws Exception {
        setupJob(USER);
        writeCsv(HEADER + row(DEST1, FILE1));
        WorkObject destination = destination(DEST1);
        file(FILE1, DEST1);

        job.run();

        verify(destination, never()).addMember(any());
        verifyNoInteractions(sender);
        assertTrue(job.getMoved().isEmpty());

        Map<String, Object> data = completedData();
        assertEquals(0, data.get("movedFilesCount"));
        assertEquals(1, data.get("skippedCount"));
        assertNull(data.get("failed"));
    }

    @Test
    public void rejectsNonWorkDestination() throws Exception {
        setupJob(USER);
        writeCsv(HEADER + row(DEST1, FILE1));

        FileObject invalidDestination = mock(FileObject.class);
        when(loader.getRepositoryObject(DEST1)).thenReturn(invalidDestination);

        job.run();

        assertTrue(job.getMoved().isEmpty());
        assertTrue(job.getFailed().get(FILE1.getId()).contains("is not a work"));
        verifyNoInteractions(transactions, sender);
        assertEquals(1, completedData().get("failedCount"));
        assertRecipients(USER, ADMIN);
    }

    @Test
    public void checksDestinationPermission() throws Exception {
        setupJob(USER);
        writeCsv(HEADER + row(DEST1, FILE1));

        doThrow(new IllegalStateException("Access denied"))
                .when(acl).assertHasAccess(
                        anyString(), eq(DEST1), eq(accessSet), eq(Permission.move));

        job.run();

        assertTrue(job.getFailed().containsKey(FILE1.getId()));
        verifyNoInteractions(loader, transactions, sender);
        assertEquals(Boolean.TRUE, completedData().get("issues"));
    }

    @Test
    public void validatesEntireGroupBeforeMoving() throws Exception {
        setupJob(USER);
        writeCsv(HEADER + row(DEST1, FILE1) + row(DEST1, FILE2));
        WorkObject destination = destination(DEST1);
        file(FILE1, SOURCE);
        when(loader.getRepositoryObject(FILE2)).thenReturn(mock(WorkObject.class));

        job.run();

        verify(destination, never()).addMember(any());
        verify(tx).cancel(any());
        verify(tx).close();
        verifyNoInteractions(sender);
        assertTrue(job.getMoved().isEmpty());
        assertEquals(2, job.getFailed().size());
    }

    @Test
    public void failedGroupDoesNotPreventAnotherDestination() throws Exception {
        setupJob(USER);
        writeCsv(HEADER + row(DEST1, FILE1) + row(DEST2, FILE2));
        WorkObject firstDestination = destination(DEST1);
        WorkObject secondDestination = destination(DEST2);
        FileObject first = file(FILE1, SOURCE);
        FileObject second = file(FILE2, SOURCE);

        FedoraTransaction firstTx = mock(FedoraTransaction.class);
        FedoraTransaction secondTx = mock(FedoraTransaction.class);
        when(transactions.startTransaction()).thenReturn(firstTx, secondTx);
        doThrow(new IllegalStateException("Move failed")).when(firstDestination).addMember(first);

        job.run();

        verify(firstTx).cancel(any());
        verify(firstTx).close();
        verify(secondTx).close();
        verify(secondTx, never()).cancel(any());
        verify(secondDestination).addMember(second);

        assertEquals(Map.of(DEST2.getId(), List.of(FILE2.getId())), job.getMoved());
        assertTrue(job.getFailed().containsKey(FILE1.getId()));
        assertEquals(1, completedData().get("movedFilesCount"));
        assertRecipients(USER, ADMIN);
    }

    @Test
    public void transactionCloseFailureIsNotReportedAsSuccess() throws Exception {
        setupJob(USER);
        writeCsv(HEADER + row(DEST1, FILE1));
        destination(DEST1);
        file(FILE1, SOURCE);
        doThrow(new IllegalStateException("Commit failed")).when(tx).close();

        job.run();

        assertTrue(job.getMoved().isEmpty());
        assertTrue(job.getFailed().containsKey(FILE1.getId()));
        verifyNoInteractions(sender);
        assertEquals(0, completedData().get("movedFilesCount"));
    }

    @Test
    public void notificationFailureDoesNotChangeCommittedResults() throws Exception {
        setupJob(USER);
        writeCsv(HEADER + row(DEST1, FILE1));
        destination(DEST1);
        file(FILE1, SOURCE);
        doThrow(new IllegalStateException("Notification failed"))
                .when(sender).sendMoveOperation(anyString(), anyList(), any(PID.class), anyList(), isNull());

        job.run();

        assertEquals(Map.of(DEST1.getId(), List.of(FILE1.getId())), job.getMoved());
        assertTrue(job.getFailed().isEmpty());
        assertEquals(1, completedData().get("movedFilesCount"));
    }

    @Test
    public void invalidCsvSendsFailureEmailAndDeletesFile() throws Exception {
        setupJob(USER);
        writeCsv("wrong,headers\n");

        job.run();

        verify(failedTemplate).execute(any());
        verifyNoInteractions(completeTemplate, loader, transactions, sender);
        verify(mailSender).send(message);
        assertEquals("Bulk move failed", message.getSubject());
        assertRecipients(USER);
        assertFalse(csvFile.exists());
    }

    @Test
    public void missingFileSendsFailureEmail() throws Exception {
        setupJob(USER);

        job.run();

        verify(failedTemplate).execute(any());
        verify(mailSender).send(message);
        assertTrue(job.getFailed().containsKey(csvFile.getAbsolutePath()));
        assertEquals("Bulk move failed", message.getSubject());
    }

    @Test
    public void missingUserEmailFallsBackToAdmin() throws Exception {
        setupJob(" ");
        writeCsv(HEADER + row(DEST1, FILE1));
        destination(DEST1);
        file(FILE1, SOURCE);

        job.run();

        assertRecipients(ADMIN);
        assertEquals(1, completedData().get("movedFilesCount"));
    }

    private void setupJob(String email) {
        csvFile = tempDir.resolve("moves.csv").toFile();

        BulkMoveObjectsRequest request = mock(BulkMoveObjectsRequest.class);
        when(request.getUserEmail()).thenReturn(email);
        when(request.getAgent()).thenReturn(agent);
        when(request.getbulkMoveFile()).thenReturn(csvFile);

        job = new BulkMoveObjectsJob(request);
        job.setAclService(acl);
        job.setRepositoryObjectLoader(loader);
        job.setTransactionManager(transactions);
        job.setOperationsMessageSender(sender);
        job.setObjectPathFactory(mock(ObjectPathFactory.class));
        job.setPremisLoggerFactory(mock(PremisLoggerFactory.class));
        job.setMailSender(mailSender);
        job.setCompleteTemplate(completeTemplate);
        job.setFailedTemplate(failedTemplate);
        job.setFromAddress(FROM);
        job.setAdminAddress(ADMIN);
    }

    private WorkObject destination(PID pid) {
        WorkObject work = mock(WorkObject.class);
        when(loader.getRepositoryObject(pid)).thenReturn(work);
        return work;
    }

    private FileObject file(PID pid, PID parentPid) {
        WorkObject parent = mock(WorkObject.class);
        when(parent.getPid()).thenReturn(parentPid);

        FileObject file = mock(FileObject.class);
        when(file.getParent()).thenReturn(parent);
        when(loader.getRepositoryObject(pid)).thenReturn(file);
        return file;
    }

    private void writeCsv(String csv) throws Exception {
        Files.writeString(csvFile.toPath(), csv, StandardCharsets.UTF_8);
    }

    private Map<PID, List<PID>> parse(String csv) {
        return job.parseCsv(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
    }

    private String row(PID destination, PID file) {
        return destination.getId() + "," + file.getId() + "\n";
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Map<String, Object> completedData() {
        ArgumentCaptor<Map<String, Object>> captor =
                ArgumentCaptor.forClass((Class) Map.class);
        verify(completeTemplate).execute(captor.capture());
        return captor.getValue();
    }

    private void assertRecipients(String... expected) throws Exception {
        List<String> actual = Arrays.stream(
                        message.getRecipients(Message.RecipientType.TO))
                .map(Object::toString)
                .collect(Collectors.toList());

        assertEquals(expected.length, actual.size());
        assertEquals(Set.of(expected), Set.copyOf(actual));
    }
}
