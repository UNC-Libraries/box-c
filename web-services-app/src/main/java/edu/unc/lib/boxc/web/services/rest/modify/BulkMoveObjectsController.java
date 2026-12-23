package edu.unc.lib.boxc.web.services.rest.modify;

import edu.unc.lib.boxc.auth.api.models.AgentPrincipals;
import edu.unc.lib.boxc.auth.fcrepo.models.AgentPrincipalsImpl;
import edu.unc.lib.boxc.auth.fcrepo.services.GroupsThreadStore;
import edu.unc.lib.boxc.operations.impl.bulkMove.BulkMoveObjectsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * API endpoint that accepts a CSV file containing destination work ids and existing file ids,
 * starts the bulk move of files, and sends an email with a report of objects that were/were not able to be moved.
 *
 * @author krwong
 */
@Controller
public class BulkMoveObjectsController {
    private static final Logger log = LoggerFactory.getLogger(BulkMoveObjectsController.class);

    @Autowired
    private BulkMoveObjectsService bulkMoveObjectsService;

    /**
     * Accepts a CSV file with destination work ids and file ids for a bulk move
     *
     * @param csvFile
     * @return response entity with result and response code
     */
    @PostMapping(value = "/edit/bulkMove", consumes = "multipart/form-data")
    @ResponseBody
    public ResponseEntity<Object> bulkMoveObjects(@RequestParam("file") MultipartFile csvFile) {
        AgentPrincipals agent = AgentPrincipalsImpl.createFromThread();
        String userEmail = GroupsThreadStore.getEmail();
        log.info("User with email {} has submitted a bulk move objects package", userEmail);

        Map<String, Object> results = new HashMap<>();
        results.put("action", "bulk move objects");
        results.put("username", agent.getUsername());
        results.put("user email", userEmail);

        if (csvFile == null || csvFile.isEmpty()) {
            results.put("error", "CSV file is required");
            return new ResponseEntity<>(results, HttpStatus.BAD_REQUEST);
        }

        try (InputStream csvStream = csvFile.getInputStream()) {
            bulkMoveObjectsService.pushJobToQueue(csvStream, agent, userEmail);
        } catch (IllegalArgumentException e) {
            results.put("error", e.getMessage());
            return new ResponseEntity<>(results, HttpStatus.BAD_REQUEST);
        } catch (Exception e) {
            results.put("error", "Failed to submit bulk move operation");
            log.error("Failed to submit bulk move operation", e);
            return new ResponseEntity<>(
                    results, HttpStatus.INTERNAL_SERVER_ERROR);
        }
        results.put("message", "Bulk move of objects has begun. " + userEmail
                + " will be emailed when the bulk move completes");
        results.put("timestamp", System.currentTimeMillis());

        return new ResponseEntity<>(results, HttpStatus.OK);
    }
}
