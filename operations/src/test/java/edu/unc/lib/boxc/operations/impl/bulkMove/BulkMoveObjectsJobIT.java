package edu.unc.lib.boxc.operations.impl.bulkMove;

import com.samskivert.mustache.Template;
import edu.unc.lib.boxc.auth.api.models.AccessGroupSet;
import edu.unc.lib.boxc.auth.api.models.AgentPrincipals;
import edu.unc.lib.boxc.auth.api.services.AccessControlService;
import edu.unc.lib.boxc.fcrepo.utils.TransactionManager;
import edu.unc.lib.boxc.model.api.ids.PID;
import edu.unc.lib.boxc.model.api.objects.FileObject;
import edu.unc.lib.boxc.model.api.objects.RepositoryObjectLoader;
import edu.unc.lib.boxc.model.api.objects.WorkObject;
import edu.unc.lib.boxc.model.api.services.RepositoryObjectFactory;
import edu.unc.lib.boxc.model.fcrepo.ids.PIDs;
import edu.unc.lib.boxc.model.fcrepo.test.TestHelper;
import edu.unc.lib.boxc.operations.api.events.PremisLoggerFactory;
import edu.unc.lib.boxc.operations.jms.OperationsMessageSender;
import edu.unc.lib.boxc.search.solr.services.ObjectPathFactory;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.ContextHierarchy;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.nio.file.Path;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.MockitoAnnotations.openMocks;

@ExtendWith(SpringExtension.class)
@ContextHierarchy({
        @ContextConfiguration("/spring-test/cdr-client-container.xml"),
        @ContextConfiguration("/spring-test/bulk-move-job-it.xml")
})
public class BulkMoveObjectsJobIT {
    private static final String HEADER = String.join(",", BulkMoveObjectsJob.CSV_HEADERS) + "\n";

    @Autowired
    private RepositoryObjectFactory factory;
    @Autowired
    private RepositoryObjectLoader loader;
    @Autowired
    private TransactionManager transactionManager;
    @Autowired
    private String baseAddress;

    @Mock
    private AgentPrincipals agent;
    @Mock
    private AccessGroupSet mockAccessSet;
    @Mock
    private AccessControlService aclService;
    @Mock
    private OperationsMessageSender operationsMessageSender;
    @Mock
    private ObjectPathFactory objectPathFactory;
    @Mock
    private PremisLoggerFactory premisLoggerFactory;
    @Mock
    private JavaMailSender mailSender;
    @Mock
    private Template completeTemplate;
    @Mock
    private Template failedTemplate;

    @TempDir
    Path tempDir;

    private AutoCloseable mocks;
    private BulkMoveObjectsJob job;
    private File csvFile;

    @BeforeEach
    public void setup() throws Exception {
        mocks = openMocks(this);
        TestHelper.setContentBase(baseAddress);

        when(agent.getUsername()).thenReturn("testuser");
        when(agent.getPrincipals()).thenReturn(mockAccessSet);
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
        when(completeTemplate.execute(any())).thenReturn("Completed");
        when(failedTemplate.execute(any())).thenReturn("Failed");
    }

    @AfterEach
    public void teardown() throws Exception {
        mocks.close();
    }

    @Test
    public void movesMultipleFilesToEmptyWork() throws Exception {
        WorkObject source = createWork();
        WorkObject destination = createWork();
        FileObject first = createFile(source);
        FileObject second = createFile(source);

        createJob(HEADER
                + row(destination.getPid(), first.getPid())
                + row(destination.getPid(), second.getPid()));

        job.run();

        assertParent(first.getPid(), destination.getPid());
        assertParent(second.getPid(), destination.getPid());
        assertEquals(Map.of(destination.getPid().getId(), List.of(first.getPid().getId(), second.getPid().getId())),
                job.getMoved());
        assertTrue(job.getFailed().isEmpty());
        verify(operationsMessageSender).sendMoveOperation(
                "testuser", List.of(source.getPid()), destination.getPid(),
                List.of(first.getPid(), second.getPid()), null);
        verify(mailSender).send(any(MimeMessage.class));
        assertFalse(csvFile.exists());
    }

    @Test
    public void movesFilesToDifferentDestinations() throws Exception {
        WorkObject source = createWork();
        WorkObject firstDestination = createWork();
        WorkObject secondDestination = createWork();
        FileObject first = createFile(source);
        FileObject second = createFile(source);

        createJob(HEADER
                + row(firstDestination.getPid(), first.getPid())
                + row(secondDestination.getPid(), second.getPid()));

        job.run();

        assertParent(first.getPid(), firstDestination.getPid());
        assertParent(second.getPid(), secondDestination.getPid());
        assertEquals(2, job.getMoved().size());
        assertTrue(job.getFailed().isEmpty());
        verify(operationsMessageSender, times(2)).sendMoveOperation(
                eq("testuser"), anyList(), any(PID.class), anyList(), isNull());
    }

    @Test
    public void skipsFileAlreadyAtDestination() throws Exception {
        WorkObject destination = createWork();
        FileObject file = createFile(destination);
        createJob(HEADER + row(destination.getPid(), file.getPid()));

        job.run();

        assertParent(file.getPid(), destination.getPid());
        assertTrue(job.getMoved().isEmpty());
        assertTrue(job.getFailed().isEmpty());
        verifyNoInteractions(operationsMessageSender);
        verify(completeTemplate).execute(any());
    }

    @Test
    public void rollsBackGroupWhenSecondMoveFails() throws Exception {
        WorkObject source = createWork();
        WorkObject destination = createWork();
        FileObject first = createFile(source);
        FileObject second = createFile(source);

        createJob(HEADER
                + row(destination.getPid(), first.getPid())
                + row(destination.getPid(), second.getPid()));

        WorkObject failingDestination = spy(destination);
        doThrow(new IllegalStateException("Forced second move failure"))
                .when(failingDestination).addMember(
                        argThat(object -> second.getPid().equals(object.getPid())));

        RepositoryObjectLoader jobLoader = spy(loader);
        doReturn(failingDestination).when(jobLoader).getRepositoryObject(destination.getPid());
        job.setRepositoryObjectLoader(jobLoader);

        job.run();

        // Verify the first move was attempted, then rolled back in Fedora.
        verify(failingDestination).addMember(argThat(object -> first.getPid().equals(object.getPid())));
        assertParent(first.getPid(), source.getPid());
        assertParent(second.getPid(), source.getPid());
        assertTrue(job.getMoved().isEmpty());
        assertEquals(2, job.getFailed().size());
        verifyNoInteractions(operationsMessageSender);
    }

    @Test
    public void failedDestinationDoesNotPreventSuccessfulGroup() throws Exception {
        WorkObject source = createWork();
        WorkObject destination = createWork();
        FileObject first = createFile(source);
        FileObject second = createFile(source);
        PID missingDestination = newPid();

        createJob(HEADER
                + row(missingDestination, first.getPid())
                + row(destination.getPid(), second.getPid()));

        job.run();

        assertParent(first.getPid(), source.getPid());
        assertParent(second.getPid(), destination.getPid());
        assertTrue(job.getFailed().containsKey(first.getPid().getId()));
        assertEquals(Map.of(destination.getPid().getId(), List.of(second.getPid().getId())), job.getMoved());
        verify(completeTemplate).execute(any());
        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    public void duplicateCsvMovesDoNotModifyRepository() throws Exception {
        WorkObject source = createWork();
        WorkObject destination = createWork();
        FileObject file = createFile(source);
        String move = row(destination.getPid(), file.getPid());

        createJob(HEADER + move + move);

        job.run();

        assertParent(file.getPid(), source.getPid());
        assertTrue(job.getMoved().isEmpty());
        assertTrue(job.getFailed().containsKey(csvFile.getAbsolutePath()));
        verify(failedTemplate).execute(any());
        verifyNoInteractions(operationsMessageSender);
        assertFalse(csvFile.exists());
    }

    private void createJob(String csv) throws Exception {
        csvFile = tempDir.resolve("moves.csv").toFile();
        Files.writeString(csvFile.toPath(), csv, UTF_8);

        BulkMoveObjectsRequest request = mock(BulkMoveObjectsRequest.class);
        when(request.getUserEmail()).thenReturn("user@example.com");
        when(request.getAgent()).thenReturn(agent);
        when(request.getbulkMoveFile()).thenReturn(csvFile);

        job = new BulkMoveObjectsJob(request);
        job.setAclService(aclService);
        job.setRepositoryObjectLoader(loader);
        job.setTransactionManager(transactionManager);
        job.setOperationsMessageSender(operationsMessageSender);
        job.setObjectPathFactory(objectPathFactory);
        job.setPremisLoggerFactory(premisLoggerFactory);
        job.setMailSender(mailSender);
        job.setCompleteTemplate(completeTemplate);
        job.setFailedTemplate(failedTemplate);
        job.setFromAddress("no-reply@example.com");
        job.setAdminAddress("admin@example.com");
    }

    private WorkObject createWork() {
        return factory.createWorkObject(newPid(), null);
    }

    private FileObject createFile(WorkObject parent) {
        FileObject file = factory.createFileObject(newPid(), null);
        parent.addMember(file);
        return file;
    }

    private void assertParent(PID filePid, PID expectedParent) {
        FileObject reloaded = (FileObject) loader.getRepositoryObject(filePid);
        assertEquals(expectedParent, reloaded.getParent().getPid());
    }

    private PID newPid() {
        return PIDs.get(UUID.randomUUID().toString());
    }

    private String row(PID destination, PID file) {
        return destination.getId() + "," + file.getId() + "\n";
    }
}
