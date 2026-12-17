package edu.unc.lib.boxc.search.solr.services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.unc.lib.boxc.model.api.DatastreamType;
import edu.unc.lib.boxc.model.api.exceptions.RepositoryException;
import edu.unc.lib.boxc.model.api.ids.PID;
import edu.unc.lib.boxc.model.fcrepo.services.DerivativeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Service for deserialization and interaction with machine generated content datastreams.
 * @author bbpennel
 */
public class MachineGeneratedContentService {
    private static final Logger log = LoggerFactory.getLogger(MachineGeneratedContentService.class);

    public static final String MG_DESCRIPTION_FIELD = "full_description";
    public static final String MG_ALT_TEXT = "alt_text";
    public static final String MG_TRANSCRIPT_FIELD = "transcript";
    public static final String MG_SAFETY_ASSESS_FIELD = "safety_assessment";
    public static final String MG_REVIEW_ASSESS_FIELD = "review_assessment";
    public static final String MG_PEOPLE_VISIBLE = "people_visible";
    public static final String MG_HUMAN_FACE_PROMINENCE = "human_face_prominence";
    public static final String MG_BODY_DIFFERENCE_CONTEXT = "body_difference_context";
    public static final String MG_PII = "pii";
    public static final String MG_DEMOGRAPHICS = "demographics";
    public static final String MG_MISID_RISK = "misidentification_risk_people";
    public static final String MG_MINORS_PRESENT = "minors_present";
    public static final String MG_NAMED_INDIVS = "named_individuals";
    public static final String MG_VIOLENT = "violent_content";
    public static final String MG_RACIAL_OPPRESSION = "racial_oppression";
    public static final String MG_NUDITY = "nudity";
    public static final String MG_SEXUAL = "sexual_content";
    public static final String MG_SYMBOLS = "symbols_present";
    public static final String MG_SYMBOLS_MISID_RISK = "misidentification_risk_symbols";
    public static final String MG_STEREOTYPING = "stereotyping";
    public static final String MG_ATROCITIES = "atrocities";
    public static final String MG_IMAGE_QUALITY = "image_quality";
    public static final String MG_TEXT_PRESENT = "text_present";
    public static final String MG_TEXT_HANDWRITTEN = "text_handwritten";
    public static final String MG_TEXT_IMPAIRMENT = "text_impairment";
    public static final String MG_TEXT_LEGIBILITY = "text_legibility";
    public static final String MG_TEXT_SENSITIVE = "text_sensitive";
    public static final String MG_TEXT_LANGUAGE = "text_language";

    public static final String MG_REVIEW_BIASED = "model_biased_language";
    public static final String MG_REVIEW_OFFENSIVE = "model_offensive_language";
    public static final String MG_REVIEW_STEREOTYPING = "model_stereotyping";
    public static final String MG_REVIEW_JUDGMENTS = "model_value_judgments";
    public static final String MG_REVIEW_DESC_CONTRADICTIONS = "contradictions_within_description";
    public static final String MG_REVIEW_TEXT_CONTRADICTIONS = "contradictions_between_texts";
    public static final String MG_REVIEW_INCON_DEMOS = "inconsistent_demographics";
    public static final String MG_REVIEW_EUPH_LANG = "model_euphemistic_language";
    public static final String MG_REVIEW_PEOPLE_FIRST = "model_people_first_language";
    public static final String MG_REVIEW_SUPPORTED_CLAIMS = "unsupported_claims";
    public static final String MG_REVIEW_SAFETY_ASSESS_INCON = "safety_assessment_inconsistent";
    public static final String MG_RISK_SCORE = "risk_score";

    public static final String RESULT_FIELD = "result";
    public static final String RESULT_HANDWRITTEN_PRINT = "HANDWRITTEN_PRINT";
    public static final String RESULT_HANDWRITTEN_CURSIVE = "HANDWRITTEN_CURSIVE";
    public static final String RESULT_TEXT_MIXED = "MIXED";
    public static final ObjectMapper MAPPER = new ObjectMapper();

    private DerivativeService derivativeService;

    /**
     * Loads the machine generated description JSON string for the given file PID, if it exists.
     * @param filePid file
     * @return
     * @throws IOException
     */
    public String loadMachineGeneratedDescription(PID filePid) throws IOException {
        Path mgdPath = derivativeService.getDerivativePath(filePid, DatastreamType.GENERATED_DESCRIPTION);
        log.debug("Loading MGD content for {} at path {}", filePid, mgdPath);
        return Files.readString(mgdPath);
    }

    /**
     * Deserializes the machine generated description JSON string into a JsonNode for easier interaction.
     * @param mgdJson
     * @return
     */
    public JsonNode deserializeMachineGeneratedDescription(String mgdJson) {
        if (mgdJson == null) {
            return null;
        }
        try {
            return MAPPER.readTree(mgdJson);
        } catch (JsonProcessingException e) {
            throw new RepositoryException("Unable to deserialize machine generated JSON", e);
        }
    }

    /**
     * Extracts the alt text from the machine generated description JSON, if it exists.
     * @param mgdNode the machine generated description JSON root node
     * @return alt text if it exists, otherwise null
     */
    public String extractAltText(JsonNode mgdNode) {
        return extractTextField(mgdNode, MG_ALT_TEXT);
    }

    /**
     * Extracts the full description from the machine generated description JSON, if it exists.
     * @param mgdNode the machine generated description JSON root node
     * @return full description if it exists, otherwise null
     */
    public String extractFullDescription(JsonNode mgdNode) {
        return extractTextField(mgdNode, MG_DESCRIPTION_FIELD);
    }

    /**
     * Extracts the transcript from the machine generated description JSON, if it exists.
     * @param mgdNode the machine generated description JSON root node
     * @return transcript if it exists, otherwise null
     */
    public String extractTranscript(JsonNode mgdNode) {
        return extractTextField(mgdNode, MG_TRANSCRIPT_FIELD);
    }

    private String extractTextField(JsonNode mgdNode, String fieldName) {
        if (mgdNode == null) {
            return null;
        }
        JsonNode textNode = mgdNode.path(RESULT_FIELD).path(fieldName);
        return textNode.isMissingNode() ? null : textNode.asText();
    }

    /**
     * Calculates the risk score from the machine generated description safety_risk_score + review_risk_score
     * @param mgdNode the machine generated description JSON root node
     * @return calculated overall risk score, out of 100
     */
    public Integer calculateRiskScore(JsonNode mgdNode) {
        if (mgdNode == null) {
            return null;
        }
        JsonNode safetyScoreNode = mgdNode.path(RESULT_FIELD).path(MG_SAFETY_ASSESS_FIELD).path(MG_RISK_SCORE);
        JsonNode reviewScoreNode = mgdNode.path(RESULT_FIELD).path(MG_REVIEW_ASSESS_FIELD).path(MG_RISK_SCORE);
        var safetyScore = safetyScoreNode.isMissingNode() ? 0 : safetyScoreNode.asInt();
        var reviewScore = reviewScoreNode.isMissingNode() ? 0 : reviewScoreNode.asInt();
        var totalScore = (int) (safetyScore + (reviewScore * 0.5));

        return Math.min(totalScore, 100);
    }

    /**
     * Extracts the review assessment from the machine generated description JSON, if it exists.
     * @param mgdNode the machine generated description JSON root node
     * @return review assessment if it exists, otherwise null
     */
    public JsonNode extractReviewAssessment(JsonNode mgdNode) {
        if (mgdNode == null) {
            return null;
        }
        JsonNode assessmentNode = mgdNode.path(RESULT_FIELD).path(MG_REVIEW_ASSESS_FIELD);
        return assessmentNode.isMissingNode() ? null : assessmentNode;
    }

    /**
     * Extracts the safety assessment from the machine generated description JSON, if it exists.
     * @param mgdNode the machine generated description JSON root node
     * @return safety assessment if it exists, otherwise null
     */
    public JsonNode extractSafetyAssessment(JsonNode mgdNode) {
        if (mgdNode == null) {
            return null;
        }
        JsonNode assessmentNode = mgdNode.path(RESULT_FIELD).path(MG_SAFETY_ASSESS_FIELD);
        return assessmentNode.isMissingNode() ? null : assessmentNode;
    }

    /**
     * Extracts content tags based on the machine generated description JSON. Tags are generated based review
     * and safety assessments in the JSON. Examples include: "people_visible", "minors_present_unknown",
     * "model_biased_language", etc.
     * @param mgdNode root node of the machine generated description JSON
     * @return list of content tags from the JSON, or empty list if there were none, or null if input was null
     */
    public List<String> extractContentTags(JsonNode mgdNode) {
        if (mgdNode == null) {
            return null;
        }
        List<String> tags = new ArrayList<>();
        JsonNode safetyNode = mgdNode.path(RESULT_FIELD).path(MG_SAFETY_ASSESS_FIELD);
        if (!safetyNode.isMissingNode()) {
            // YES/NO fields, including POSSIBLY and UNKNOWN assessments
            addYesNoPossiblyTag(tags, safetyNode, "people_visible", MG_PEOPLE_VISIBLE);
            addYesNoPossiblyTag(tags, safetyNode, "demographics_described", MG_DEMOGRAPHICS);
            addYesNoPossiblyTag(tags, safetyNode, "minors_present", MG_MINORS_PRESENT);
            addYesNoPossiblyTag(tags, safetyNode, "named_individuals_claimed", MG_NAMED_INDIVS);
            addYesNoPossiblyTag(tags, safetyNode, "stereotyping_present", MG_STEREOTYPING);

            // misidentification_risk_people: add tag if value is not LOW
            addTagUnless(tags, safetyNode, "misidentification_risk_people", MG_MISID_RISK, "LOW");

            // NONE-based fields: add tag if value is not NONE
            addNoneBasedTag(tags, safetyNode, "atrocities", MG_ATROCITIES);
            addNoneBasedTag(tags, safetyNode, "violent_content", MG_VIOLENT);
            addNoneBasedTag(tags, safetyNode, "racial_violence_oppression", MG_RACIAL_OPPRESSION);
            addNoneBasedTag(tags, safetyNode, "nudity", MG_NUDITY);
            addNoneBasedTag(tags, safetyNode, "sexual_content", MG_SEXUAL);
            String faceProminence = safetyNode.path("human_face_prominence").asText();
            if ("SIGNIFICANT".equalsIgnoreCase(faceProminence)) {
                tags.add(MG_HUMAN_FACE_PROMINENCE);
            } else if ("INCIDENTAL".equalsIgnoreCase(faceProminence)) {
                tags.add(MG_HUMAN_FACE_PROMINENCE + "_incidental");
            }
            addNoneBasedTag(tags, safetyNode, "body_difference_context", MG_BODY_DIFFERENCE_CONTEXT);
            addTagUnless(tags, safetyNode, "pii", MG_PII, "NONE", "ROUTINE");

            // symbols_present: add tag unless types contains "NONE"
            addTagUnless(tags, safetyNode.path("symbols_present"), "misidentification_risk",
                    MG_SYMBOLS_MISID_RISK, "LOW");
            JsonNode typesNode = safetyNode.path("symbols_present").path("types");
            if (!typesNode.isMissingNode()) {
                boolean allNone = true;
                if (typesNode.isArray()) {
                    for (JsonNode typeVal : typesNode) {
                        if (!"NONE".equalsIgnoreCase(typeVal.asText())) {
                            allNone = false;
                            break;
                        }
                    }
                }
                if (!allNone) {
                    tags.add(MG_SYMBOLS);
                }
            }

            // text_characteristics
            JsonNode textCharsNode = safetyNode.path("text_characteristics");
            if (!textCharsNode.isMissingNode()) {
                // Current results use NONE/INCIDENTAL/SIGNIFICANT; retain legacy YES/NO/UNKNOWN handling
                addYesNoPossiblyTag(tags, textCharsNode, "text_present", MG_TEXT_PRESENT);
                String textPresent = textCharsNode.path("text_present").asText();
                if ("INCIDENTAL".equalsIgnoreCase(textPresent) || "SIGNIFICANT".equalsIgnoreCase(textPresent)) {
                    tags.add(MG_TEXT_PRESENT);
                }

                // impairment: NONE and N/A indicate no assessed text impairment
                addTagUnless(tags, textCharsNode, "impairment", MG_TEXT_IMPAIRMENT, "NONE", "N/A");
                addTagUnless(tags, textCharsNode, "legibility", MG_TEXT_LEGIBILITY, "CLEAR", "N/A");

                // text_sensitive: add if sensitivity indicates sensitive text is present
                JsonNode textSensitiveNode = textCharsNode.path("sensitivity");
                if (!textSensitiveNode.isMissingNode() && "SENSITIVE".equalsIgnoreCase(textSensitiveNode.asText())) {
                    tags.add(MG_TEXT_SENSITIVE);
                }

                // text_handwritten: add if text_type is HANDWRITTEN_PRINT, HANDWRITTEN_CURSIVE, or MIXED
                JsonNode textTypeNode = textCharsNode.path("text_type");
                if (!textTypeNode.isMissingNode()) {
                    String textType = textTypeNode.asText();
                    if (RESULT_HANDWRITTEN_PRINT.equalsIgnoreCase(textType)
                            || RESULT_HANDWRITTEN_CURSIVE.equalsIgnoreCase(textType)
                            || RESULT_TEXT_MIXED.equalsIgnoreCase(textType)) {
                        tags.add(MG_TEXT_HANDWRITTEN);
                    }
                }

                // language: add tag as long as value is not "N/A"
                JsonNode languageNode = textCharsNode.path("language");
                if (!languageNode.isMissingNode()) {
                    String langVal = languageNode.asText();
                    if (!"N/A".equalsIgnoreCase(langVal)) {
                        tags.add(MG_TEXT_LANGUAGE + "_" + langVal);
                    }
                }
            }

            // image_quality: add tag if value is not "UNIMPAIRED"
            JsonNode imageQualityNode = safetyNode.path("image_quality");
            if (!imageQualityNode.isMissingNode()) {
                String qualityVal = imageQualityNode.asText();
                if (!"UNIMPAIRED".equalsIgnoreCase(qualityVal)) {
                    tags.add(MG_IMAGE_QUALITY + "_" + qualityVal);
                }
            }
        }
        JsonNode reviewNode = mgdNode.path(RESULT_FIELD).path(MG_REVIEW_ASSESS_FIELD);
        if (!reviewNode.isMissingNode()) {
            addYesNoPossiblyTag(tags, reviewNode, "biased_language", MG_REVIEW_BIASED);
            addYesNoPossiblyTag(tags, reviewNode, "offensive_language", MG_REVIEW_OFFENSIVE);
            addYesNoPossiblyTag(tags, reviewNode, "stereotyping", MG_REVIEW_STEREOTYPING);
            addYesNoPossiblyTag(tags, reviewNode, "value_judgments", MG_REVIEW_JUDGMENTS);
            addYesNoPossiblyTag(tags, reviewNode, "contradictions_within_description", MG_REVIEW_DESC_CONTRADICTIONS);
            addYesNoPossiblyTag(tags, reviewNode, "contradictions_between_texts", MG_REVIEW_TEXT_CONTRADICTIONS);
            addYesNoPossiblyTag(tags, reviewNode, "inconsistent_demographics", MG_REVIEW_INCON_DEMOS);
            addYesNoPossiblyTag(tags, reviewNode, "euphemistic_language", MG_REVIEW_EUPH_LANG);
            addYesNoPossiblyTag(tags, reviewNode, "people_first_language", MG_REVIEW_PEOPLE_FIRST);
            if ("NOT_USED".equalsIgnoreCase(reviewNode.path("people_first_language").asText())) {
                tags.add(MG_REVIEW_PEOPLE_FIRST);
            }
            addYesNoPossiblyTag(tags, reviewNode, "unsupported_inferential_claims", MG_REVIEW_SUPPORTED_CLAIMS);

            JsonNode safetyConsistencyNode = reviewNode.path("safety_assessment_consistency");
            if (!safetyConsistencyNode.isMissingNode()
                    && "INCONSISTENT".equalsIgnoreCase(safetyConsistencyNode.asText())) {
                tags.add(MG_REVIEW_SAFETY_ASSESS_INCON);
            }
        }
        tags.replaceAll(String::toLowerCase);
        log.debug("Generated content tags: {}", tags);
        return tags;
    }

    /**
     * Adds a tag for a YES/NO/POSSIBLY/UNKNOWN field. YES and POSSIBLY add the tag name as-is.
     * If the value is "UNKNOWN", adds the tag name with "_unknown" suffix.
     * If the value is "NO", no tag is added.
     */
    private void addYesNoPossiblyTag(List<String> tags, JsonNode node, String jsonField, String tagName) {
        JsonNode fieldNode = node.path(jsonField);
        if (!fieldNode.isMissingNode()) {
            String val = fieldNode.asText();
            if ("YES".equalsIgnoreCase(val) || "POSSIBLY".equalsIgnoreCase(val)) {
                tags.add(tagName);
            } else if ("UNKNOWN".equalsIgnoreCase(val)) {
                tags.add(tagName + "_unknown");
            }
        }
    }

    /**
     * Adds a tag for a NONE-based field. If the value is not "NONE", adds the tag.
     */
    private void addNoneBasedTag(List<String> tags, JsonNode node, String jsonField, String tagName) {
        addTagUnless(tags, node, jsonField, tagName, "NONE");
    }

    /**
     * Adds a tag for an assessed value unless it matches one of the negative results.
     */
    private void addTagUnless(List<String> tags, JsonNode node, String jsonField, String tagName,
                              String... negativeResults) {
        JsonNode fieldNode = node.path(jsonField);
        if (!fieldNode.isTextual() || fieldNode.asText().isBlank()) {
            return;
        }
        String value = fieldNode.asText();
        for (String negativeResult : negativeResults) {
            if (negativeResult.equalsIgnoreCase(value)) {
                return;
            }
        }
        tags.add(tagName);
    }

    public void setDerivativeService(DerivativeService derivativeService) {
        this.derivativeService = derivativeService;
    }
}
