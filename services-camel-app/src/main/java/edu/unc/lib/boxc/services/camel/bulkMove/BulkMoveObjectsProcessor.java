package edu.unc.lib.boxc.services.camel.bulkMove;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.samskivert.mustache.Template;
import edu.unc.lib.boxc.auth.api.services.AccessControlService;
import edu.unc.lib.boxc.fcrepo.utils.TransactionManager;
import edu.unc.lib.boxc.model.api.objects.RepositoryObjectLoader;
import edu.unc.lib.boxc.operations.api.events.PremisLoggerFactory;
import edu.unc.lib.boxc.operations.impl.bulkMove.BulkMoveObjectsJob;
import edu.unc.lib.boxc.operations.impl.bulkMove.BulkMoveObjectsRequest;
import edu.unc.lib.boxc.operations.jms.OperationsMessageSender;
import edu.unc.lib.boxc.search.solr.services.ObjectPathFactory;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * Processor for performing bulk move objects
 *
 * @author krwong
 *
 */
public class BulkMoveObjectsProcessor implements Processor {
    private static final Logger log = LoggerFactory.getLogger(BulkMoveObjectsProcessor.class);

    private AccessControlService aclService;
    private RepositoryObjectLoader repositoryObjectLoader;
    private TransactionManager transactionManager;
    private OperationsMessageSender operationsMessageSender;
    private ObjectPathFactory objectPathFactory;
    private PremisLoggerFactory premisLoggerFactory;

    private JavaMailSender mailSender;
    private Template updateCompleteTemplate;
    private Template updateFailedTemplate;
    private String fromAddress;
    private String adminAddress;

    private static final ObjectReader MAPPER = new ObjectMapper().readerFor(BulkMoveObjectsRequest.class);

    @Override
    public void process(Exchange exchange) throws Exception {
        log.debug("Processing bulk move objects request");
        final Message in = exchange.getIn();

        BulkMoveObjectsRequest request = MAPPER.readValue((String) in.getBody());
        BulkMoveObjectsJob job = createJob(request);
        job.run();
    }

    private BulkMoveObjectsJob createJob(BulkMoveObjectsRequest request) {
        BulkMoveObjectsJob job = new BulkMoveObjectsJob(request);
        job.setAclService(aclService);
        job.setRepositoryObjectLoader(repositoryObjectLoader);
        job.setTransactionManager(transactionManager);
        job.setOperationsMessageSender(operationsMessageSender);
        job.setObjectPathFactory(objectPathFactory);
        job.setPremisLoggerFactory(premisLoggerFactory);
        job.setCompleteTemplate(updateCompleteTemplate);
        job.setFailedTemplate(updateFailedTemplate);
        job.setFromAddress(fromAddress);
        job.setAdminAddress(adminAddress);
        job.setMailSender(mailSender);
        return job;
    }

    public void setAclService(AccessControlService aclService) {
        this.aclService = aclService;
    }

    public void setRepositoryObjectLoader(RepositoryObjectLoader repositoryObjectLoader) {
        this.repositoryObjectLoader = repositoryObjectLoader;
    }

    public void setTransactionManager(TransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    public void setOperationsMessageSender(OperationsMessageSender operationsMessageSender) {
        this.operationsMessageSender = operationsMessageSender;
    }

    public void setObjectPathFactory(ObjectPathFactory objectPathFactory) {
        this.objectPathFactory = objectPathFactory;
    }

    public void setPremisLoggerFactory(PremisLoggerFactory premisLoggerFactory) {
        this.premisLoggerFactory = premisLoggerFactory;
    }

    public void setMailSender(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    public void setUpdateCompleteTemplate(Template updateCompleteTemplate) {
        this.updateCompleteTemplate = updateCompleteTemplate;
    }

    public void setUpdateFailedTemplate(Template updateFailedTemplate) {
        this.updateFailedTemplate = updateFailedTemplate;
    }

    public void setFromAddress(String fromAddress) {
        this.fromAddress = fromAddress;
    }

    public void setAdminAddress(String adminAddress) {
        this.adminAddress = adminAddress;
    }
}
