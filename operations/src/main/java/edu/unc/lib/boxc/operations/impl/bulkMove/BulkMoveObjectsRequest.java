package edu.unc.lib.boxc.operations.impl.bulkMove;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import edu.unc.lib.boxc.auth.api.models.AccessGroupSet;
import edu.unc.lib.boxc.auth.api.models.AgentPrincipals;
import edu.unc.lib.boxc.auth.fcrepo.models.AccessGroupSetImpl;
import edu.unc.lib.boxc.auth.fcrepo.models.AgentPrincipalsImpl;

import java.io.File;

/**
 * Request to perform a bulk move of files
 *
 * @author krwong
 *
 */
public class BulkMoveObjectsRequest {
    private String userEmail;
    @JsonDeserialize(as = AccessGroupSetImpl.class)
    private AccessGroupSet principals;
    private String username;
    private File bulkMoveFile;

    public BulkMoveObjectsRequest(String userEmail, AgentPrincipals agent, File bulkMoveFile) {
        this.userEmail = userEmail;
        this.username = agent.getUsername();
        this.principals = agent.getPrincipals();
        this.bulkMoveFile = bulkMoveFile;
    }

    /**
     * @return the userEmail
     */
    public String getUserEmail() {
        return userEmail;
    }

    /**
     * @param userEmail the userEmail to set
     */
    public void setUserEmail(String userEmail) {
        this.userEmail = userEmail;
    }

    /**
     * @return the agent
     */
    @JsonIgnore
    public AgentPrincipals getAgent() {
        return new AgentPrincipalsImpl(username, principals);
    }

    /**
     * @return the principals
     */
    public AccessGroupSet getPrincipals() {
        return principals;
    }

    /**
     * @param principals the principals to set
     */
    public void setPrincipals(AccessGroupSet principals) {
        this.principals = principals;
    }

    /**
     * @return the username
     */
    public String getUsername() {
        return username;
    }

    /**
     * @param username the username to set
     */
    public void setUsername(String username) {
        this.username = username;
    }

    /**
     * @return the bulkMoveFile
     */
    public File getbulkMoveFile() {
        return bulkMoveFile;
    }

    /**
     * @param bulkMoveFile the bulkMoveFile to set
     */
    public void setbulkMoveFile(File bulkMoveFile) {
        this.bulkMoveFile = bulkMoveFile;
    }
}
