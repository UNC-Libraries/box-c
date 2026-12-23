package edu.unc.lib.boxc.services.camel.bulkMove;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.samskivert.mustache.Template;
import edu.unc.lib.boxc.auth.api.models.AccessGroupSet;
import edu.unc.lib.boxc.auth.api.models.AgentPrincipals;
import edu.unc.lib.boxc.model.api.ids.PID;
import edu.unc.lib.boxc.model.api.objects.FileObject;
import edu.unc.lib.boxc.model.api.objects.RepositoryObjectLoader;
import edu.unc.lib.boxc.model.api.objects.WorkObject;
import edu.unc.lib.boxc.model.api.services.RepositoryObjectFactory;
import edu.unc.lib.boxc.model.fcrepo.ids.PIDs;
import edu.unc.lib.boxc.model.fcrepo.test.TestHelper;
import edu.unc.lib.boxc.model.fcrepo.test.TestRepositoryDeinitializer;
import edu.unc.lib.boxc.operations.impl.bulkMove.BulkMoveObjectsJob;
import edu.unc.lib.boxc.operations.impl.bulkMove.BulkMoveObjectsRequest;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.test.spring.junit5.CamelSpringTestSupport;
import org.fcrepo.client.FcrepoClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.context.support.ClassPathXmlApplicationContext;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.mail.javamail.JavaMailSender;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.MockitoAnnotations.openMocks;

public class BulkMoveObjectsIT extends CamelSpringTestSupport {
    private static final String USER_EMAIL = "user@example.com";
    private static final String HEADER = String.join(",", BulkMoveObjectsJob.CSV_HEADERS) + "\n";

    @TempDir
    public Path tmpFolder;

    @Mock
    private AgentPrincipals agent;
    @Mock
    private AccessGroupSet mockAccessSet;

    private AutoCloseable closeable;
    private RepositoryObjectFactory factory;
    private RepositoryObjectLoader loader;
    private CamelContext bulkMoveContext;
    private JmsTemplate bulkMoveJmsTemplate;
    private JavaMailSender mailSender;
    private Template completeTemplate;
    private Template failedTemplate;
    private FcrepoClient fcrepoClient;

    @Override
    protected AbstractApplicationContext createApplicationContext() {
        return new ClassPathXmlApplicationContext(
                "spring-test/cdr-client-container.xml",
                "spring-test/jms-context.xml",
                "bulk-move-it-context.xml");
    }

    @BeforeEach
    public void setup() throws Exception {
        closeable = openMocks(this);

        TestHelper.setContentBase(applicationContext.getBean("baseAddress", String.class));

        factory = applicationContext.getBean(RepositoryObjectFactory.class);
        loader = applicationContext.getBean("repositoryObjectLoader", RepositoryObjectLoader.class);
        fcrepoClient = applicationContext.getBean(FcrepoClient.class);
        bulkMoveContext = applicationContext.getBean("cdrBulkMove", CamelContext.class);
        bulkMoveJmsTemplate = applicationContext.getBean("bulkMoveJmsTemplate", JmsTemplate.class);

        BulkMoveObjectsProcessor processor = applicationContext.getBean(BulkMoveObjectsProcessor.class);

        mailSender = applicationContext.getBean(JavaMailSender.class);
        completeTemplate = mock(Template.class);
        failedTemplate = mock(Template.class);
        processor.setUpdateCompleteTemplate(completeTemplate);
        processor.setUpdateFailedTemplate(failedTemplate);

        when(agent.getUsername()).thenReturn("testuser");
        when(agent.getPrincipals()).thenReturn(mockAccessSet);
        when(mailSender.createMimeMessage()).thenAnswer(invocation -> new MimeMessage((Session) null));
        when(completeTemplate.execute(any())).thenReturn("Completed");
        when(failedTemplate.execute(any())).thenReturn("Failed");
    }

    @AfterEach
    public void closeService() throws Exception {
        try {
            TestRepositoryDeinitializer.cleanup(fcrepoClient);
        } finally {
            closeable.close();
        }
    }

    @Test
    public void movesMultipleFilesToOneWork() throws Exception {
        WorkObject source = createWork();
        WorkObject destination = createWork();
        FileObject first = createFile(source);
        FileObject second = createFile(source);

        Path csv = submit(HEADER
                + row(destination.getPid(), first.getPid())
                + row(destination.getPid(), second.getPid()));

        assertParent(first.getPid(), destination.getPid());
        assertParent(second.getPid(), destination.getPid());
        verify(completeTemplate).execute(any());
        verifyNoInteractions(failedTemplate);
        verify(mailSender).send(any(MimeMessage.class));
        assertFalse(Files.exists(csv));
    }

    @Test
    public void movesFilesToDifferentWorks() throws Exception {
        WorkObject source = createWork();
        WorkObject firstDestination = createWork();
        WorkObject secondDestination = createWork();
        FileObject first = createFile(source);
        FileObject second = createFile(source);

        submit(HEADER
                + row(firstDestination.getPid(), first.getPid())
                + row(secondDestination.getPid(), second.getPid()));

        assertParent(first.getPid(), firstDestination.getPid());
        assertParent(second.getPid(), secondDestination.getPid());
        verify(completeTemplate).execute(any());
        verifyNoInteractions(failedTemplate);
    }

    @Test
    public void duplicateMovesDoNotModifyRepository() throws Exception {
        WorkObject source = createWork();
        WorkObject destination = createWork();
        FileObject file = createFile(source);
        String move = row(destination.getPid(), file.getPid());

        Path csv = submit(HEADER + move + move);

        assertParent(file.getPid(), source.getPid());
        verify(failedTemplate).execute(any());
        verifyNoInteractions(completeTemplate);
        verify(mailSender).send(any(MimeMessage.class));
        assertFalse(Files.exists(csv));
    }

    private Path submit(String csvContent) throws Exception {
        Path csv = tmpFolder.resolve("moves.csv");
        Files.writeString(csv, csvContent, UTF_8);

        BulkMoveObjectsRequest request = new BulkMoveObjectsRequest(
                USER_EMAIL, agent, csv.toFile());
        String json = new ObjectMapper().writeValueAsString(request);

        // Register before sending so a fast consumer cannot finish first.
        NotifyBuilder notify = new NotifyBuilder(bulkMoveContext)
                .fromRoute("BulkMoveObjects")
                .whenDone(1)
                .create();

        bulkMoveJmsTemplate.send(session -> session.createTextMessage(json));

        assertTrue(notify.matches(10, TimeUnit.SECONDS),
                "Bulk move JMS processing did not finish");
        return csv;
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
        FileObject file = (FileObject) loader.getRepositoryObject(filePid);
        assertEquals(expectedParent, file.getParent().getPid());
    }

    private PID newPid() {
        return PIDs.get(UUID.randomUUID().toString());
    }

    private String row(PID destination, PID file) {
        return destination.getId() + "," + file.getId() + "\n";
    }
}