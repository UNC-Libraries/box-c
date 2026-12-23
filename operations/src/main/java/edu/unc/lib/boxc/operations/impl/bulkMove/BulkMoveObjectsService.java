package edu.unc.lib.boxc.operations.impl.bulkMove;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import edu.unc.lib.boxc.auth.api.models.AgentPrincipals;
import edu.unc.lib.boxc.model.api.objects.*;
import edu.unc.lib.boxc.operations.jms.MessageSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.InputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static java.io.File.createTempFile;
import static org.apache.commons.io.FileUtils.copyInputStreamToFile;

/**
 * A service for performing bulk moves of content objects between containers (only for files moving to works)
 *
 * @author krwong
 *
 */
public class BulkMoveObjectsService extends MessageSender {
    private static final Logger log = LoggerFactory.getLogger(BulkMoveObjectsService.class);

    private String dataDir;
    private Path storagePath;

    private static final ObjectWriter MAPPER = new ObjectMapper().writerFor(BulkMoveObjectsRequest.class);

    public void init() throws IOException {
        storagePath = Paths.get(dataDir, "bulkMoveObjects");
        // Explicit check if directory exists before creating, to avoid failure due to mounted permissions check
        if (!Files.exists(storagePath)) {
            Files.createDirectories(storagePath);
        }
    }

    public void pushJobToQueue(InputStream csvStream, AgentPrincipals agent, String userEmail) throws IOException {
        File bulkMoveFile = createTempFile("bulkMove", ".csv", storagePath.toFile());
        copyInputStreamToFile(csvStream, bulkMoveFile);

        BulkMoveObjectsRequest request = new BulkMoveObjectsRequest(userEmail, agent, bulkMoveFile);
        String messageBody = MAPPER.writeValueAsString(request);
        sendMessage(messageBody);
        log.info("Job to bulk move objects {} has been queued for {}", bulkMoveFile.getName(), agent.getUsername());
    }

    public void setDataDir(String dataDir) {
        this.dataDir = dataDir;
    }

    public String getDataDir() {
        return dataDir;
    }
}
