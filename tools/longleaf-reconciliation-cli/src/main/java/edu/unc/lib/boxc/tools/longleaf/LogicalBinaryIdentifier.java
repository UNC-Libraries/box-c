package edu.unc.lib.boxc.tools.longleaf;

import java.net.URI;
import java.util.UUID;

/**
 * Immutable logical identity shared by Solr, Longleaf, and Fedora stages.
 *
 * @author bbpennel
 */
public record LogicalBinaryIdentifier(String uuid, String container, String datastreamId) {
    public LogicalBinaryIdentifier {
        uuid = UUID.fromString(uuid).toString();
        validateSegment(container, "container");
        validateSegment(datastreamId, "datastream identifier");
    }

    /**
     * Renders this identifier in the normalized Longleaf comparison-key format.
     *
     * @return UUID, container, and datastream identifier separated by slashes.
     */
    public String toKey() {
        return uuid + "/" + container + "/" + datastreamId;
    }

    /**
     * Builds the hashed Fedora content URI for this binary.
     *
     * @param baseUri Fedora base URI.
     * @return URI of this binary resource.
     */
    public URI toFedoraUri(String baseUri) {
        String base = baseUri.endsWith("/") ? baseUri.substring(0, baseUri.length() - 1) : baseUri;
        return URI.create(base + "/content/" + uuid.substring(0, 2) + "/" + uuid.substring(2, 4) + "/"
                + uuid.substring(4, 6) + "/" + uuid.substring(6, 8) + "/" + toKey());
    }

    /**
     * Parses a normalized Longleaf comparison key.
     *
     * @param key logical key containing UUID, container, and datastream identifier.
     * @return validated logical binary identifier.
     */
    public static LogicalBinaryIdentifier parseKey(String key) {
        String[] parts = key.split("/", -1);
        if (parts.length != 3) {
            throw new IllegalArgumentException("Logical key must contain UUID, container, and datastream identifier");
        }
        return new LogicalBinaryIdentifier(parts[0], parts[1], parts[2]);
    }

    private static void validateSegment(String value, String label) {
        if (value == null || value.isBlank() || value.indexOf('/') >= 0 || value.indexOf('\t') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("Invalid " + label);
        }
    }
}
