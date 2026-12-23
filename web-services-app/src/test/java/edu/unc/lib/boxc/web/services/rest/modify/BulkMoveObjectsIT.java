package edu.unc.lib.boxc.web.services.rest.modify;

import edu.unc.lib.boxc.auth.fcrepo.services.GroupsThreadStore;
import edu.unc.lib.boxc.operations.impl.bulkMove.BulkMoveObjectsJob;
import edu.unc.lib.boxc.operations.impl.bulkMove.BulkMoveObjectsService;
import edu.unc.lib.boxc.web.services.rest.MvcTestHelpers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.jms.core.MessageCreator;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.ContextHierarchy;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ContextHierarchy({
        @ContextConfiguration("/spring-test/cdr-client-container.xml"),
        @ContextConfiguration("/bulk-move-it-servlet.xml")
})
public class BulkMoveObjectsIT extends AbstractAPIIT {
    @TempDir
    public Path tmpFolder;

    @Autowired
    private BulkMoveObjectsService service;
    @Autowired
    private JmsTemplate jmsTemplate;

    @BeforeEach
    public void setup() throws Exception {
        reset(jmsTemplate);
        service.setDataDir(tmpFolder.toString());
        service.setJmsTemplate(jmsTemplate);
        service.init();
    }

    @Test
    public void submitsBulkMove() throws Exception {
        MvcResult result = mvc.perform(multipart("/edit/bulkMove")
                        .file(createCsvFile()))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> response = MvcTestHelpers.getMapFromResponse(result);
        assertEquals("bulk move objects", response.get("action"));
        assertEquals(GroupsThreadStore.getUsername(), response.get("username"));
        assertEquals(GroupsThreadStore.getEmail(), response.get("user email"));
        assertEquals("Bulk move of objects has begun. " + GroupsThreadStore.getEmail()
                        + " will be emailed when the bulk move completes", response.get("message"));
        assertTrue(response.containsKey("timestamp"));

        verify(jmsTemplate).send(any(MessageCreator.class));
    }

    @Test
    public void rejectsEmptyFile() throws Exception {
        MockMultipartFile file =
                new MockMultipartFile("file", "moves.csv", "text/csv", new byte[0]);

        MvcResult result = mvc.perform(multipart("/edit/bulkMove").file(file))
                .andExpect(status().isBadRequest())
                .andReturn();

        Map<String, Object> response = MvcTestHelpers.getMapFromResponse(result);
        assertEquals("CSV file is required", response.get("error"));
        verifyNoInteractions(jmsTemplate);
    }

    @Test
    public void rejectsMissingFile() throws Exception {
        mvc.perform(multipart("/edit/bulkMove")).andExpect(status().isBadRequest());

        verifyNoInteractions(jmsTemplate);
    }

    @Test
    public void illegalQueueArgumentReturnsBadRequest() throws Exception {
        doThrow(new IllegalArgumentException("Invalid queue")).when(jmsTemplate).send(any(MessageCreator.class));

        MvcResult result = mvc.perform(multipart("/edit/bulkMove").file(createCsvFile()))
                .andExpect(status().isBadRequest())
                .andReturn();

        Map<String, Object> response = MvcTestHelpers.getMapFromResponse(result);
        assertEquals("bulk move objects", response.get("action"));
        assertEquals(GroupsThreadStore.getUsername(), response.get("username"));
        assertFalse(response.containsKey("timestamp"));
        verify(jmsTemplate).send(any(MessageCreator.class));
    }

    @Test
    public void unexpectedQueueFailureReturnsServerError() throws Exception {
        doThrow(new IllegalStateException("Broker unavailable")).when(jmsTemplate).send(any(MessageCreator.class));

        MvcResult result = mvc.perform(multipart("/edit/bulkMove").file(createCsvFile()))
                .andExpect(status().isInternalServerError())
                .andReturn();

        Map<String, Object> response = MvcTestHelpers.getMapFromResponse(result);
        assertEquals("Failed to submit bulk move operation", response.get("error"));
        assertFalse(response.containsKey("timestamp"));
        verify(jmsTemplate).send(any(MessageCreator.class));
    }

    private MockMultipartFile createCsvFile() {
        String destination = UUID.randomUUID().toString();
        String csv = String.join(",", BulkMoveObjectsJob.CSV_HEADERS) + "\n"
                + destination + "," + UUID.randomUUID() + "\n"
                + destination + "," + UUID.randomUUID() + "\n";

        return new MockMultipartFile(
                "file", "moves.csv", "text/csv", csv.getBytes(UTF_8));
    }
}