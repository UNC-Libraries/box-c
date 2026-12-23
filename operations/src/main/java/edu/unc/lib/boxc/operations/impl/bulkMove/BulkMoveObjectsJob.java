package edu.unc.lib.boxc.operations.impl.bulkMove;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.samskivert.mustache.Template;
import edu.unc.lib.boxc.auth.api.Permission;
import edu.unc.lib.boxc.auth.api.models.AgentPrincipals;
import edu.unc.lib.boxc.auth.api.services.AccessControlService;
import edu.unc.lib.boxc.common.metrics.TimerFactory;
import edu.unc.lib.boxc.common.util.DateTimeUtil;
import edu.unc.lib.boxc.fcrepo.exceptions.ServiceException;
import edu.unc.lib.boxc.fcrepo.utils.FedoraTransaction;
import edu.unc.lib.boxc.fcrepo.utils.TransactionManager;
import edu.unc.lib.boxc.model.api.exceptions.RepositoryException;
import edu.unc.lib.boxc.model.api.ids.PID;
import edu.unc.lib.boxc.model.api.objects.ContentObject;
import edu.unc.lib.boxc.model.api.objects.ContentContainerObject;
import edu.unc.lib.boxc.model.api.objects.FileObject;
import edu.unc.lib.boxc.model.api.objects.RepositoryObject;
import edu.unc.lib.boxc.model.api.objects.RepositoryObjectLoader;
import edu.unc.lib.boxc.model.api.objects.WorkObject;
import edu.unc.lib.boxc.model.api.rdf.Premis;
import edu.unc.lib.boxc.model.fcrepo.ids.AgentPids;
import edu.unc.lib.boxc.model.fcrepo.ids.PIDs;
import edu.unc.lib.boxc.operations.api.events.PremisLoggerFactory;
import edu.unc.lib.boxc.operations.jms.OperationsMessageSender;
import edu.unc.lib.boxc.search.api.models.ObjectPath;
import edu.unc.lib.boxc.search.api.models.ObjectPathEntry;
import edu.unc.lib.boxc.search.solr.services.ObjectPathFactory;
import io.dropwizard.metrics5.Timer;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.IOException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import java.util.stream.Collectors;

/**
 * Bulk move objects job
 *
 * @author krwong
 *
 */
public class BulkMoveObjectsJob implements Runnable {
    private static final Logger log = LoggerFactory.getLogger(BulkMoveObjectsJob.class);
    private static final Logger bulkMoveLog = LoggerFactory.getLogger("bulkMoves");

    private AccessControlService aclService;
    private RepositoryObjectLoader repositoryObjectLoader;
    private TransactionManager transactionManager;
    private OperationsMessageSender operationsMessageSender;
    private ObjectPathFactory objectPathFactory;
    private PremisLoggerFactory premisLoggerFactory;

    private int objectCount = 0;

    private final String userEmail;
    private AgentPrincipals agent;
    private final File bulkMoveFile;

    private JavaMailSender mailSender;
    private Template completeTemplate;
    private Template failedTemplate;
    private String fromAddress;
    private String adminAddress;
    private MimeMessage mimeMsg;
    private MimeMessageHelper msg;

    private String username;

    private Map<String, List<String>> moved;
    private Map<String, String> failed;
    private Map<String, String> skipped;
    private Map<String, Collection<PID>> sourceToPid;;

    private String bulkMoveId;

    private static final Timer timer = TimerFactory.createTimerForClass(BulkMoveObjectsJob.class);

    public static final String[] CSV_HEADERS = new String[] {"destination_work_id", "file_id"};

    public BulkMoveObjectsJob(BulkMoveObjectsRequest request) {
        if (request == null || request.getAgent() == null
                || request.getAgent().getUsername() == null
                || request.getAgent().getPrincipals() == null) {
            throw new IllegalArgumentException("Must provide agent identification information");
        }
        if (request.getbulkMoveFile() == null) {
            throw new IllegalArgumentException("Must provide a bulk move CSV");
        }

        this.userEmail = request.getUserEmail();
        this.agent = request.getAgent();
        this.bulkMoveFile = request.getbulkMoveFile();
        this.username = agent.getUsername();

        this.moved = new LinkedHashMap<>();
        this.failed = new LinkedHashMap<>();
        this.skipped = new LinkedHashMap<>();
        this.sourceToPid = new LinkedHashMap<>();
        this.bulkMoveId = UUID.randomUUID().toString();
    }

    @Override
    public void run() {
        long startTime = System.currentTimeMillis();

        try {
            mimeMsg = mailSender.createMimeMessage();
            msg = new MimeMessageHelper(mimeMsg, MimeMessageHelper.MULTIPART_MODE_MIXED);

            try (Timer.Context context = timer.time();
                 InputStream stream = new FileInputStream(bulkMoveFile))
            {
                bulkMoveObjects(stream);
            } catch (IOException | RuntimeException e) {
                log.error("Failed to process bulk move CSV {}", bulkMoveFile, e);
                failed.put(bulkMoveFile.getAbsolutePath(), failureMessage(e));
                sendValidationFailureEmail(failed);
                return;
            }

            log.info("Finished bulk move for {} objects in {}ms for user {}",
                    objectCount, System.currentTimeMillis() - startTime, username);
            sendCompletedEmail();
        } catch (MessagingException | RuntimeException e) {
            log.error("Failed to initialize or send bulk move notification for {}", bulkMoveFile, e);
        } finally {
            cleanup();
        }
    }

    private void bulkMoveObjects(InputStream bulkMoveStream) {
        Map<PID, List<PID>> moveDestinationsAndFiles = parseCsv(bulkMoveStream);

        for (Map.Entry<PID, List<PID>> move : moveDestinationsAndFiles.entrySet()) {
            PID destination = move.getKey();
            List<PID> files = move.getValue();

            sourceToPid.clear();
            List<PID> pending = new ArrayList<>();
            List<PID> alreadyThere = new ArrayList<>();

            try {
                aclService.assertHasAccess("Agent " + username + " cannot move objects into " + destination,
                        destination, agent.getPrincipals(), Permission.move);

                RepositoryObject destinationObject = repositoryObjectLoader.getRepositoryObject(destination);

                if (!(destinationObject instanceof WorkObject)) {
                    throw new IllegalArgumentException("Destination " + destination.getId() + " is not a work");
                }

                ContentContainerObject destinationContainer = (ContentContainerObject) destinationObject;

                FedoraTransaction tx = transactionManager.startTransaction();
                try {
                    // Validate the entire group before moving files
                    for (PID filePid : files) {
                        aclService.assertHasAccess("Agent " + username + " cannot move file " + filePid,
                                filePid, agent.getPrincipals(), Permission.move);

                        RepositoryObject object = repositoryObjectLoader.getRepositoryObject(filePid);

                        if (!(object instanceof FileObject)) {
                            throw new IllegalArgumentException("Object " + filePid.getId() + " is not a file");
                        }

                        FileObject file = (FileObject) object;
                        if (file.getParent() == null) {
                            throw new IllegalArgumentException("File " + filePid.getId() + " has no parent");
                        }

                        if (destination.equals(file.getParent().getPid())) {
                            alreadyThere.add(filePid);
                        } else {
                            pending.add(filePid);
                        }
                    }

                    for (PID filePid : pending) {
                        moveObject(destination, destinationContainer, filePid);
                    }
                } catch (Exception e) {
                    tx.cancel(e);
                    throw new RepositoryException("Move group failed for destination " + destination.getId(), e);
                } finally {
                    tx.close();
                }
            } catch (Exception e) {
                log.error("Failed bulk move group to destination {}", destination, e);
                for (PID file : files) {
                    failed.put(file.getId(), "Move to " + destination.getId() + " failed: " + failureMessage(e));
                }
                sourceToPid.clear();
                continue;
            }

            // Record success only after the transaction closes successfully.
            for (PID file : alreadyThere) {
                skipped.put(file.getId(), "Already at destination " + destination.getId());
            }

            if (pending.isEmpty()) {
                continue;
            }

            moved.put(destination.getId(), pending.stream()
                    .map(PID::getId)
                    .collect(Collectors.toList()));
            objectCount += pending.size();

            // Notification failure must not turn committed moves into failed moves.
            try {
                List<PID> sources = sourceToPid.keySet().stream()
                        .map(PIDs::get)
                        .collect(Collectors.toList());

                operationsMessageSender.sendMoveOperation(username, sources, destination, pending, null);
            } catch (RuntimeException e) {
                log.error("Moves committed, but notification failed for destination {}", destination, e);
            }

            logMoveAction(destination);
        }
    }

    public Map<PID, List<PID>> parseCsv(InputStream csvStream) {
        Map<PID, List<PID>> moves = new LinkedHashMap<>();
        Map<PID, PID> fileDestinations = new HashMap<>();
        Map<PID, Long> fileFirstRecords = new HashMap<>();

        try (var csvParser = parser(csvStream)) {
            List<String> headers = csvParser.getHeaderNames();
            if (headers.size() != 2 || !headers.contains(CSV_HEADERS[0]) || !headers.contains(CSV_HEADERS[1])) {
                throw new IllegalArgumentException("CSV must have exactly two columns: destination_work_id,file_id");
            }

            for (CSVRecord csvRecord : csvParser) {
                if (!csvRecord.isConsistent()) {
                    throw new IllegalArgumentException("CSV record " + csvRecord.getRecordNumber()
                            + " must contain exactly two fields");
                }

                String destinationId = csvRecord.get(0);
                String fileId = csvRecord.get(1);

                if (StringUtils.isBlank(destinationId) || StringUtils.isBlank(fileId)) {
                    throw new IllegalArgumentException("CSV record " + csvRecord.getRecordNumber()
                            + " must provide a destination work ID and file ID");
                }

                PID destination = PIDs.get(destinationId);
                PID file = PIDs.get(fileId);
                PID previousDestination = fileDestinations.get(file);

                if (previousDestination != null) {
                    String issue = previousDestination.equals(destination)
                            ? "Duplicate move" : "Conflicting destinations";
                    throw new IllegalArgumentException(issue + " for file " + file.getId()
                            + " in CSV records " + fileFirstRecords.get(file)
                            + " and " + csvRecord.getRecordNumber());
                }

                fileDestinations.put(file, destination);
                fileFirstRecords.put(file, csvRecord.getRecordNumber());
                moves.computeIfAbsent(destination, key -> new ArrayList<>()).add(file);
            }
        } catch (IOException e) {
            throw new ServiceException("Failed to read bulk move CSV", e);
        }

        if (moves.isEmpty()) {
            throw new IllegalArgumentException("Bulk move CSV must contain at least one move");
        }

        return moves;
    }

    private CSVParser parser(InputStream stream) throws IOException {
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8));

        return new CSVParser(reader, CSVFormat.DEFAULT
                .withFirstRecordAsHeader()
                .withTrim());
    }

    private String failureMessage(Throwable e) {
        return StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName());
    }

    private void moveObject(PID destination, ContentContainerObject destinationContainer, PID filePid) {
        // Store the pid of the current parent as the move source for this object
        FileObject file = (FileObject) repositoryObjectLoader.getRepositoryObject(filePid);
        addPidToSource(filePid, file.getParent().getPid());

        // Write a premis event if object moves between admin units
        adminUnitMove(filePid, destination, file);

        // Add the object to its destination, which clears the previous parent as well
        destinationContainer.addMember(file);
    }

    private void adminUnitMove(PID sourcePid, PID destinationPid, ContentObject moveObj) {
        Map<String, String> destContainerInfo = getContainerInfo(destinationPid, 1);
        String destAdminUnit = destContainerInfo.get("adminUnit");

        Map<String, String> currentContainerInfo = getContainerInfo(sourcePid, 2);
        String currentAdminUnit = currentContainerInfo.get("adminUnit");

        if (currentAdminUnit != null && destAdminUnit != null && !currentAdminUnit.equals(destAdminUnit)) {
            premisLoggerFactory.createPremisLogger(moveObj)
                    .buildEvent(Premis.MetadataModification)
                    .addAuthorizingAgent(AgentPids.forPerson(agent))
                    .addEventDetail("Object moved from source {0} ({1}) in Admin Unit {2} ({3}) " +
                                    "to destination {4} ({5}) in Admin Unit {6} ({7})",
                            currentContainerInfo.get("container"), currentContainerInfo.get("containerTitle"),
                            currentAdminUnit, currentContainerInfo.get("adminUnitTitle"),
                            destContainerInfo.get("container"), destContainerInfo.get("containerTitle"),
                            destAdminUnit, destContainerInfo.get("adminUnitTitle"))
                    .writeAndClose();
        }
    }

    /**
     * Retrieves Map of admin unit and parent container UUIDs and titles
     * for the requested PID
     *
     * @param pid pid to get path for
     * @param entry offset from the end of the list for which entry in the list to retrieve
     * @return Map of admin unit and container UUIDs and titles
     */
    private Map<String, String> getContainerInfo(PID pid, int entry) {
        ObjectPath objPath = objectPathFactory.getPath(pid);

        String objAdminUnit = null;
        String objAdminUnitTitle = "";
        String objContainer = "";
        String objContainerTitle = "";

        if (objPath != null) {
            List<ObjectPathEntry> objPathList = objPath.getEntries();
            if (objPathList.size() > 1) {
                ObjectPathEntry destEntry = objPathList.get(1);
                objAdminUnit = destEntry.getPid();
                objAdminUnitTitle = destEntry.getName();

                ObjectPathEntry objContainerEntry = objPathList.get(objPathList.size() - entry);
                objContainer = objContainerEntry.getPid();
                objContainerTitle = objContainerEntry.getName();
            }
        }

        Map<String, String> entryValues = new HashMap<>();
        entryValues.put("adminUnit", objAdminUnit);
        entryValues.put("adminUnitTitle", objAdminUnitTitle);
        entryValues.put("container", objContainer);
        entryValues.put("containerTitle", objContainerTitle);

        return entryValues;
    }

    private void addPidToSource(PID pid, PID sourcePid) {
        String sourceId = sourcePid.getId();
        Collection<PID> pidsForSource = sourceToPid.get(sourceId);
        if (pidsForSource == null) {
            pidsForSource = new ArrayList<>();
            sourceToPid.put(sourceId, pidsForSource);
        }
        pidsForSource.add(pid);
    }

    private void logMoveAction(PID destination) {
        Map<String, Object> logEntry = new HashMap<>();
        logEntry.put("event", "moved");
        logEntry.put("timestamp", DateTimeUtil.formatDateToUTC(new Date()));
        logEntry.put("bulk_move_id", bulkMoveId);
        logEntry.put("user", agent.getUsername());

        logEntry.put("destination_id", destination.getId());
        ObjectPath destPath = objectPathFactory.getPath(destination);
        if (destPath != null) {
            logEntry.put("destination_path", destPath.toNamePath());
        }

        // Log moved objects grouped by source
        Map<String, Map<String, Object>> sourcesLog = new HashMap<>();
        for (String sourceId : sourceToPid.keySet()) {
            PID sourcePid = PIDs.get(sourceId);
            Map<String, Object> sourceLog = new HashMap<>();
            ObjectPath sourcePath = objectPathFactory.getPath(sourcePid);
            if (sourcePath != null) {
                sourceLog.put("path", sourcePath.toNamePath());
            }

            List<String> idList = sourceToPid.get(sourceId).stream()
                    .map(p -> p.getId()).collect(Collectors.toList());
            sourceLog.put("objects", idList);

            sourcesLog.put(sourceId, sourceLog);
        }

        logEntry.put("sources", sourcesLog);

        ObjectMapper mapper = new ObjectMapper();
        try {
            bulkMoveLog.info(mapper.writeValueAsString(logEntry));
        } catch (IOException e) {
            log.error("Failed to serialize log entry for bulk move operation {}", bulkMoveId, e);
        }
    }

    private void cleanup() {
        if (bulkMoveFile != null) {
            try {
                Files.delete(bulkMoveFile.toPath());
            } catch (IOException e) {
                log.error("Failed to cleanup import file {}", bulkMoveFile.getAbsolutePath(), e);
            }
        }
    }

    private void sendCompletedEmail() {
        try {
            msg.setFrom(fromAddress);
            log.info("Sending email to '{}'", userEmail);
            if (userEmail == null || userEmail.trim().length() == 0) {
                // No email provided, send to admins instead
                msg.addTo(adminAddress);
            } else {
                msg.addTo(userEmail);
            }

            Map<String, Object> data = new HashMap<>();
            data.put("fileName", bulkMoveFile.getPath());

            data.put("moved", moved);

            int movedCount = moved.values().stream().mapToInt(List::size).sum();
            data.put("movedFilesCount", movedCount);

            if (skipped.size() > 0) {
                data.put("skippedCount", skipped.size());
                data.put("skipped", skipped.entrySet());
            }

            if (failed.size() > 0) {
                data.put("failedCount", failed.size());
                data.put("failed", failed.entrySet());
            }

            if (failed.size() > 0) {
                data.put("issues", true);
                msg.setSubject("Bulk move completed with issues:" + bulkMoveFile.getName());
                msg.addTo(adminAddress);
            } else {
                msg.setSubject("Bulk move completed: " + bulkMoveFile.getName());
            }

            String html = completeTemplate.execute(data);
            msg.setText(html, true);

            mailSender.send(mimeMsg);
        } catch (MessagingException e) {
            log.error("Failed to send email to " + userEmail
                    + " for bulk move " + bulkMoveFile.getAbsolutePath(), e);
        }
    }

    private void sendValidationFailureEmail(Map<String, String> problems) {
        try {
            msg.setFrom(fromAddress);
            if (userEmail == null || userEmail.trim().length() == 0) {
                // No email provided, send to admins instead
                msg.addTo(adminAddress);
            } else {
                msg.addTo(userEmail);
            }

            msg.setSubject("Bulk move failed");

            Map<String, Object> data = new HashMap<>();
            data.put("fileName", bulkMoveFile.getPath());
            data.put("problems", problems.entrySet());
            data.put("problemCount", problems.size());

            String html = failedTemplate.execute(data);
            try {
                msg.setText(html, true);
            } catch (IllegalArgumentException e) {
                log.error("Text of failure email was null, probably due to bad filepath of submission");
                msg.setText("Please check the filepath of your submission and try again", true);
            }

            mailSender.send(mimeMsg);
        } catch (MessagingException e) {
            log.error("Failed to send email to " + userEmail
                    + " for bulk move " + bulkMoveFile.getAbsolutePath(), e);
        }
    }

    public JavaMailSender getMailSender() {
        return mailSender;
    }

    public void setMailSender(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    public Template getCompleteTemplate() {
        return completeTemplate;
    }

    public void setCompleteTemplate(Template completeTemplate) {
        this.completeTemplate = completeTemplate;
    }

    public Template getFailedTemplate() {
        return failedTemplate;
    }

    public void setFailedTemplate(Template failedTemplate) {
        this.failedTemplate = failedTemplate;
    }

    public String getFromAddress() {
        return fromAddress;
    }

    public void setFromAddress(String fromAddress) {
        this.fromAddress = fromAddress;
    }

    public void setAdminAddress(String adminAddress) {
        this.adminAddress = adminAddress;
    }

    public MimeMessage getMimeMessage() {
        return mimeMsg;
    }

    public void setMimeMessage(MimeMessage mimeMsg) {
        this.mimeMsg = mimeMsg;
    }

    public MimeMessageHelper getMessageHelper() {
        return msg;
    }

    public void setMessageHelper(MimeMessageHelper msg) {
        this.msg = msg;
    }

    public Map<String, List<String>> getMoved() {
        return moved;
    }

    public Map<String, String> getFailed() {
        return failed;
    }

    /**
     * @param aclService the aclService to set
     */
    public void setAclService(AccessControlService aclService) {
        this.aclService = aclService;
    }

    /**
     * @param repositoryObjectLoader the repositoryObjectLoader to set
     */
    public void setRepositoryObjectLoader(RepositoryObjectLoader repositoryObjectLoader) {
        this.repositoryObjectLoader = repositoryObjectLoader;
    }

    /**
     * @param transactionManager the transactionManager to set
     */
    public void setTransactionManager(TransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    /**
     * @param operationsMessageSender the operationsMessageSender to set
     */
    public void setOperationsMessageSender(OperationsMessageSender operationsMessageSender) {
        this.operationsMessageSender = operationsMessageSender;
    }

    /**
     * @param objectPathFactory the objectPathFactory to set
     */
    public void setObjectPathFactory(ObjectPathFactory objectPathFactory) {
        this.objectPathFactory = objectPathFactory;
    }

    public void setPremisLoggerFactory(PremisLoggerFactory premisLoggerFactory) {
        this.premisLoggerFactory = premisLoggerFactory;
    }
}
